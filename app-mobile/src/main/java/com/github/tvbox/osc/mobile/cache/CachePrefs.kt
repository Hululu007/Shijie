package com.github.tvbox.osc.mobile.cache

import android.content.Context
import com.orhanobut.hawk.Hawk
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** 壳子自己的持久缓存都放这里：免备份目录，系统清理空间时不会动，卸载时一起删 */
object KpCacheDirs {
    fun root(context: Context): File = File(context.noBackupFilesDir, "kp_cache")
    fun tmdb(context: Context): File = File(root(context), "tmdb")
    fun tmdbArt(context: Context): File = File(root(context), "tmdb_art.json")
    fun home(context: Context): File = File(root(context), "home")
}

/**
 * 缓存策略。频繁读的值（每个 TMDB 请求都要看保鲜期）在内存里留一份，Hawk 每次读都要反序列化。
 */
object CachePrefs {
    /** 图片缓存上限；MobileApp 属于本体、不能引用这里，用同一个字面量读，改名要两边一起改 */
    const val KEY_IMAGE_MB = "kp_cache_image_mb"
    private const val KEY_HOME_INSTANT = "kp_cache_home_instant"
    private const val KEY_TMDB_DAYS = "kp_cache_tmdb_days"
    private const val KEY_AUTO_MAINTAIN = "kp_cache_auto_maintain"
    private const val KEY_LAST_MAINTAIN = "kp_cache_last_maintain"
    private const val KEY_LAST_CLEAN = "kp_cache_last_clean"
    private const val KEY_LAST_CLEAN_BYTES = "kp_cache_last_clean_bytes"

    val tmdbDayOptions = listOf(1, 3, 7, 30)
    val imageMbOptions = listOf(256, 512, 1024, 2048)

    @Volatile private var homeInstantCache: Boolean? = null
    @Volatile private var tmdbDaysCache: Int? = null

    var homeInstant: Boolean
        get() = homeInstantCache ?: read(KEY_HOME_INSTANT, true).also { homeInstantCache = it }
        set(value) { homeInstantCache = value; Hawk.put(KEY_HOME_INSTANT, value) }

    var tmdbFreshDays: Int
        get() = tmdbDaysCache ?: read(KEY_TMDB_DAYS, 7).coerceIn(1, 90).also { tmdbDaysCache = it }
        set(value) { tmdbDaysCache = value.coerceIn(1, 90); Hawk.put(KEY_TMDB_DAYS, value.coerceIn(1, 90)) }

    var imageCacheMb: Int
        get() = read(KEY_IMAGE_MB, 512).coerceIn(64, 4096)
        set(value) { Hawk.put(KEY_IMAGE_MB, value.coerceIn(64, 4096)) }

    var autoMaintain: Boolean
        get() = read(KEY_AUTO_MAINTAIN, true)
        set(value) { Hawk.put(KEY_AUTO_MAINTAIN, value) }

    var lastMaintainAt: Long
        get() = read(KEY_LAST_MAINTAIN, 0L)
        set(value) { Hawk.put(KEY_LAST_MAINTAIN, value) }

    var lastCleanAt: Long
        get() = read(KEY_LAST_CLEAN, 0L)
        set(value) { Hawk.put(KEY_LAST_CLEAN, value) }

    var lastCleanBytes: Long
        get() = read(KEY_LAST_CLEAN_BYTES, 0L)
        set(value) { Hawk.put(KEY_LAST_CLEAN_BYTES, value) }

    private fun <T> read(key: String, fallback: T): T = runCatching { Hawk.get(key, fallback) }.getOrNull() ?: fallback
}

/**
 * 缓存效果统计：TMDB 命中/联网次数、冷启动首页出现的时间。
 * 计数先在内存里累加，攒够一批或页面来读时才写进 Hawk。
 */
object CacheStats {
    private const val KEY = "kp_cache_stats_v1"

    class Totals(
        val tmdbHits: Long,
        val tmdbStale: Long,
        val tmdbNetwork: Long,
        /** 最近一次冷启动：上次的首页出现用了多久，-1 表示那次没有快照可用 */
        val homeInstantMs: Long,
        /** 同一次冷启动：最新内容到齐用了多久 */
        val homeLiveMs: Long,
        val homeStartupAt: Long,
    ) {
        val tmdbServed: Long get() = tmdbHits + tmdbStale
        val tmdbHitRate: Float get() = (tmdbServed + tmdbNetwork).let { if (it == 0L) 0f else tmdbServed.toFloat() / it }
    }

    private val hits = AtomicLong()
    private val stale = AtomicLong()
    private val network = AtomicLong()
    private val pending = AtomicInteger()
    private val lock = Any()
    @Volatile private var base: Totals? = null
    /** 冷启动耗时这类不走计数器的改动，等下一次落盘 */
    private var dirty = false

    fun tmdbHit() = bump(hits)
    fun tmdbStale() = bump(stale)
    fun tmdbNetwork() = bump(network)

    fun recordHomeStartup(instantMs: Long, liveMs: Long) = synchronized(lock) {
        val b = base()
        base = Totals(b.tmdbHits, b.tmdbStale, b.tmdbNetwork, instantMs, liveMs, System.currentTimeMillis())
        dirty = true
        flushLocked()
    }

    fun snapshot(): Totals = synchronized(lock) {
        flushLocked()
        base()
    }

    fun reset() = synchronized(lock) {
        hits.set(0); stale.set(0); network.set(0); pending.set(0)
        base = Totals(0, 0, 0, -1, -1, 0)
        runCatching { Hawk.delete(KEY) }
    }

    private fun bump(counter: AtomicLong) {
        counter.incrementAndGet()
        if (pending.incrementAndGet() >= 24) synchronized(lock) { flushLocked() }
    }

    private fun flushLocked() {
        val h = hits.getAndSet(0)
        val s = stale.getAndSet(0)
        val n = network.getAndSet(0)
        pending.set(0)
        val b = base()
        if (h == 0L && s == 0L && n == 0L && !dirty) return
        dirty = false
        val next = Totals(b.tmdbHits + h, b.tmdbStale + s, b.tmdbNetwork + n, b.homeInstantMs, b.homeLiveMs, b.homeStartupAt)
        base = next
        runCatching {
            Hawk.put(KEY, JSONObject()
                .put("hits", next.tmdbHits).put("stale", next.tmdbStale).put("network", next.tmdbNetwork)
                .put("instant", next.homeInstantMs).put("live", next.homeLiveMs).put("at", next.homeStartupAt)
                .toString())
        }
    }

    private fun base(): Totals = base ?: runCatching {
        val o = JSONObject(Hawk.get<String>(KEY) ?: "{}")
        Totals(
            o.optLong("hits"), o.optLong("stale"), o.optLong("network"),
            o.optLong("instant", -1), o.optLong("live", -1), o.optLong("at"),
        )
    }.getOrElse { Totals(0, 0, 0, -1, -1, 0) }.also { base = it }
}
