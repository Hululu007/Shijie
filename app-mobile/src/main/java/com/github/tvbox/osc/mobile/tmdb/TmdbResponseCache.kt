package com.github.tvbox.osc.mobile.tmdb

import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.mobile.cache.CachePrefs
import com.github.tvbox.osc.mobile.cache.CacheStats
import com.github.tvbox.osc.mobile.cache.DiskJsonCache
import com.github.tvbox.osc.mobile.cache.KpCacheDirs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * TMDB 响应的持久缓存，冷启动后匹配过的海报、横图、简介不用再联网。
 *
 * - 保鲜期内直接返回，不发请求；
 * - 过了保鲜期但还在可用期内：先返回旧的，后台悄悄换新（下次就是新的）；
 * - 联网失败时有旧的就用旧的，没网也能看已经匹配过的资料；
 * - 同一个请求同时只发一次，后到的直接等那一次的结果。
 *
 * key 只看接口路径和参数，不含 Token 和代理地址：换代理不会把缓存作废。
 */
internal object TmdbResponseCache {

    private const val HOUR = 60L * 60 * 1000
    private const val DAY = 24 * HOUR
    private const val MAX_BYTES = 64L * 1024 * 1024

    private val disk = DiskJsonCache(
        directory = { dir() },
        maxBytes = MAX_BYTES,
        memoryChars = 3L * 1024 * 1024,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inflight = ConcurrentHashMap<String, Deferred<String>>()

    class Policy(val freshMs: Long, val usableMs: Long)

    fun dir(): File = KpCacheDirs.tmdb(App.getInstance())

    fun key(endpoint: String, query: Map<String, String?>): String {
        val params = query.filterValues { it != null }.toSortedMap()
        return buildString {
            append(endpoint).append("?language=zh-CN")
            params.forEach { (k, v) -> append('&').append(k).append('=').append(v) }
        }
    }

    /** 趋势/热门变得快；剧集详情和季信息里有新集数；其余（搜索、电影详情、图片、演员）按用户设的保鲜期 */
    fun policyOf(endpoint: String): Policy {
        val user = CachePrefs.tmdbFreshDays * DAY
        val usable = maxOf(user * 4, 90 * DAY)
        return when {
            endpoint.startsWith("/imdb/trailers/") -> Policy(HOUR, usable)
            endpoint.startsWith("/trending/") || endpoint.endsWith("/popular") -> Policy(3 * HOUR, 7 * DAY)
            endpoint.contains("/season/") && !endpoint.endsWith("/images") -> Policy(minOf(user, 12 * HOUR), usable)
            endpoint.startsWith("/mdblist/") || endpoint.startsWith("/douban/match/") || TV_DETAIL.matches(endpoint) -> Policy(minOf(user, DAY), usable)
            else -> Policy(user, usable)
        }
    }

    suspend fun get(endpoint: String, key: String, fetch: suspend () -> String): String {
        val policy = policyOf(endpoint)
        val cached = disk.read(key)
        if (cached != null) {
            val age = System.currentTimeMillis() - cached.savedAt
            if (age in 0 until policy.freshMs) {
                CacheStats.tmdbHit()
                return cached.body
            }
            if (age in 0 until policy.usableMs) {
                CacheStats.tmdbStale()
                revalidate(key, fetch)
                return cached.body
            }
        }
        return try {
            load(key, fetch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cached == null) throw e
            CacheStats.tmdbStale()
            cached.body
        }
    }

    fun cachedBody(key: String): String? = disk.read(key)?.body

    /** 首帧只读取可用期内的内存快照；磁盘读取和后台更新仍由 [get] 处理。 */
    fun peekBody(endpoint: String, key: String): String? {
        val cached = disk.peek(key) ?: return null
        val age = System.currentTimeMillis() - cached.savedAt
        return cached.body.takeIf { age in 0 until policyOf(endpoint).usableMs }
    }

    fun clear() {
        inflight.clear()
        disk.clear()
    }

    fun dropMemory() = disk.dropMemory()

    /** 删掉超过可用期的条目、把总量压回上限 */
    fun trim(): Long = disk.trim(olderThan = System.currentTimeMillis() - maxOf(CachePrefs.tmdbFreshDays * 4 * DAY, 90 * DAY))

    fun usage(): DiskJsonCache.Usage =
        disk.usage(expiredBefore = System.currentTimeMillis() - maxOf(CachePrefs.tmdbFreshDays * 4 * DAY, 90 * DAY))

    /** 调用方被取消时请求照样跑完、照样写缓存，下次进来就有了 */
    private suspend fun load(key: String, fetch: suspend () -> String): String {
        val deferred = inflight.computeIfAbsent(key) {
            scope.async(start = CoroutineStart.LAZY) {
                val body = fetch()
                disk.write(key, body)
                CacheStats.tmdbNetwork()
                body
            }.also { created -> created.invokeOnCompletion { inflight.remove(key, created) } }
        }
        deferred.start()
        return deferred.await()
    }

    private fun revalidate(key: String, fetch: suspend () -> String) {
        if (inflight.containsKey(key)) return
        scope.launch { runCatching { load(key, fetch) } }
    }

    private val TV_DETAIL = Regex("""^/tv/\d+$""")
}
