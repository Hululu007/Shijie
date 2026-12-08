package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import android.util.Log
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuAiring
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMeta
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuProgress
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSeasonProgress
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuCleanTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuNormalizeTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuEpisodeTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuScheduleWindow
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Trakt 有没有收录这部剧：Missing 不能追更；Unknown（连不上 Trakt、没配 Client ID）不拦 */
enum class TraktAvailability { Available, Missing, Unknown }

/** 同步状态，账号页和周历顶栏显示 */
data class TraktSyncStatus(
    val running: Boolean = false,
    val lastSyncAt: Long? = null,
    /** 待推给 Trakt 的操作数 */
    val pending: Int = 0,
    /** 卡住、需要用户处理的操作（如待看列表满了） */
    val blocked: Int = 0,
    val error: String? = null,
    /** Trakt 待看列表里的剧集 + 电影数 */
    val watchlistCount: Int? = null,
    /** 本机有、Trakt 上还没有的追更 */
    val localOnly: Int = 0,
    /** 还在待同步队列里的追更 key（追更卡显示「待同步」） */
    val pendingKeys: Set<String> = emptySet(),
    /** Trakt 没收录的剧（TMDB 有、Trakt 查不到）：不能追更，追更卡里给出说明 */
    val untrackedKeys: Set<String> = emptySet(),
)

/**
 * 追更 ⇄ Trakt 双向同步。本机 [ZhuijuFollowStore] 是 Trakt 的离线缓存，界面只读它。
 *
 * 推送：本地每次操作先生效，再进待同步队列（持久化），联网后按序推：
 *   追更 = 加进待看 + 解除日历隐藏；取消 = 移出待看 + 从日历隐藏（看过的剧不再出现在 Trakt 日历）；
 *   标记看过 / 取消看过 = /sync/history（/remove）。
 *   同一部剧保留最后一次追更意图；旧请求在途时也必须补发反向操作。420（账号上限）不自动重试，等用户处理。
 * 拉取：先比 /sync/last_activities，变了才取对应数据：
 *   待看变了 → 待看列表（Trakt 新加的剧加到本机，Trakt 删掉的同步删掉）；
 *   看过变了 → 每部剧的 progress/watched（已看集、已播集数、下一集）；
 *   日历每 3 小时或跨天取一次（今天前 7 天到后 26 天），写成每部剧的播出时刻。
 * 没连接 Trakt 时什么都不做，追更照常存在本机（本地模式）。
 */
object TraktSync {

    private const val TAG = "TraktSync"
    private const val KEY_OUTBOX = "trakt_outbox"
    private const val KEY_REMOTE = "trakt_remote_keys"
    /** 「我的日历」带进来的剧（Trakt 上看过、不在待看里），不算「本机独有」 */
    private const val KEY_CALENDAR_KEYS = "trakt_calendar_keys"
    private const val KEY_ACTIVITIES = "trakt_last_activities"
    private const val KEY_WATCHED_ACTIVITY = "trakt_watched_activity"
    private const val KEY_LAST_SYNC = "trakt_last_sync"
    private const val KEY_CALENDAR_AT = "trakt_calendar_at"
    private const val KEY_WATCHLIST_COUNT = "trakt_watchlist_count"
    private const val KEY_RECONCILE_AFTER_RESTORE = "trakt_reconcile_after_restore"
    /** Trakt 未收录的剧：key → 上次确认的时间。Trakt 会陆续从 TMDB 补剧，过 [UNTRACKED_RECHECK] 再查一次 */
    private const val KEY_UNTRACKED = "trakt_untracked"
    private const val UNTRACKED_RECHECK = 3 * 24 * 3600_000L
    private const val MIN_INTERVAL = 5 * 60_000L
    private const val CALENDAR_TTL = 3 * 3600_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val outboxLock = Any()
    /** 还没开始的同步（防抖用，可以取消）；已经在跑的同步不取消，跑完再补一次 */
    private var pendingJob: Job? = null
    @Volatile private var again = false

    private val _status = MutableStateFlow(TraktSyncStatus())
    val status: StateFlow<TraktSyncStatus> = _status.asStateFlow()

    /** 插件注册时调用：读回上次的同步状态 */
    fun init() {
        if (Hawk.get(KEY_RECONCILE_AFTER_RESTORE, false)) {
            clearSyncCheckpoints()
            Hawk.delete(KEY_RECONCILE_AFTER_RESTORE)
        }
        // 旧版把「Trakt 上没有」记成卡住的操作，界面一直显示同步失败：记为「未收录」并移出追更
        val ops = loadOutbox()
        val stale = ops.filter { it.blocked && it.error?.startsWith("Trakt 上没有") == true }
        if (stale.isNotEmpty()) {
            stale.forEach { markUntracked(it.key) }
            val keys = stale.map { it.key }.toSet()
            mutateOutbox { current -> current.filterNot { it.key in keys } }
        }
        // 未收录的剧不留在追更里：没有 Trakt 就拿不到可靠的播出排期，本地追没有意义
        loadUntracked().keys.forEach { ZhuijuFollowStore.remove(it, fromSync = true) }
        publish()
    }

    /** 这部剧 Trakt 上没有 */
    fun isUntracked(key: String): Boolean = key in loadUntracked()

    private val availabilityCache = java.util.concurrent.ConcurrentHashMap<String, TraktAvailability>()

    /**
     * 查 Trakt 有没有收录这部剧（不用登录）。没收录的记 3 天，之后再查；
     * 查到了顺手把 trakt id 记到追更条目上。网络错误等返回 Unknown，调用方不要因此拦用户。
     */
    suspend fun availability(tmdb: Int, isMovie: Boolean): TraktAvailability {
        if (tmdb <= 0) return TraktAvailability.Unknown
        val key = "tmdb:$tmdb"
        availabilityCache[key]?.let { return it }
        loadUntracked()[key]?.let { at ->
            if (System.currentTimeMillis() - at < UNTRACKED_RECHECK) return TraktAvailability.Missing
        }
        return try {
            val ids = TraktApi.lookupByTmdb(tmdb, isMovie, auth = false)
            if (ids == null) {
                markUntracked(key)
                availabilityCache[key] = TraktAvailability.Missing
                TraktAvailability.Missing
            } else {
                clearUntracked(key)
                ids.trakt?.let { id ->
                    if (ZhuijuFollowStore.byKey(key)?.traktId == null) ZhuijuFollowStore.update(key) { it.copy(traktId = id) }
                }
                availabilityCache[key] = TraktAvailability.Available
                TraktAvailability.Available
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TraktAvailability.Unknown
        }
    }

    /** Trakt 搜索结果里出现过的剧：肯定收录了，省一次查询 */
    internal fun markAvailable(tmdb: Int) {
        val key = "tmdb:$tmdb"
        availabilityCache[key] = TraktAvailability.Available
        clearUntracked(key)
    }

    /** 确认 Trakt 没收录：记下来、清掉排队的操作、移出本机追更 */
    private fun dropUntracked(vararg keys: String) {
        val set = keys.filter { it.isNotEmpty() }.toSet()
        set.forEach {
            markUntracked(it)
            availabilityCache[it] = TraktAvailability.Missing
        }
        mutateOutbox { ops -> ops.filterNot { it.key in set } }
        set.forEach { ZhuijuFollowStore.remove(it, fromSync = true) }
    }

    private fun loadUntracked(): Map<String, Long> = runCatching {
        val obj = JSONObject(Hawk.get(KEY_UNTRACKED, "{}"))
        obj.keys().asSequence().associateWith { obj.optLong(it) }
    }.getOrDefault(emptyMap())

    private fun saveUntracked(map: Map<String, Long>) {
        if (map.isEmpty()) Hawk.delete(KEY_UNTRACKED)
        else Hawk.put(KEY_UNTRACKED, JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }.toString())
    }

    private fun markUntracked(key: String) = saveUntracked(loadUntracked() + (key to System.currentTimeMillis()))
    private fun clearUntracked(key: String) {
        val map = loadUntracked()
        if (key in map) saveUntracked(map - key)
    }

    // ------------------------------------------------------------ 本地变更 → 队列

    /** 本机新加了一部追更 */
    internal fun onLocalFollow(follow: ZhuijuFollow) {
        if (!TraktAuth.isConnected) return
        // 追更卡会先拦住未收录的剧；万一漏进来（比如查询时连不上 Trakt），这里直接移出
        if (isUntracked(follow.key)) { ZhuijuFollowStore.remove(follow.key, fromSync = true); return }
        enqueue(Op.FOLLOW, follow)
    }

    /** 本机取消了一部追更 */
    internal fun onLocalUnfollow(follow: ZhuijuFollow) {
        if (!TraktAuth.isConnected) return
        if (isUntracked(follow.key)) {
            // Trakt 上本来就没有：不用推，顺手把排着的操作清掉
            clearUntracked(follow.key)
            mutateOutbox { ops -> ops.filterNot { it.key == follow.key } }
            return
        }
        enqueue(Op.UNFOLLOW, follow)
    }

    /** 本机标记 / 取消标记了几集 */
    internal fun onLocalWatch(follow: ZhuijuFollow, season: Int, episodes: List<Int>, watched: Boolean, at: Long) {
        if (!TraktAuth.isConnected || follow.isMovie || episodes.isEmpty()) return
        if (isUntracked(follow.key)) return
        val action = if (watched) Op.WATCH else Op.UNWATCH
        val opposite = if (watched) Op.UNWATCH else Op.WATCH
        mutateOutbox { current ->
            val ops = current.toMutableList()
            var remaining = episodes.toSet()
            // 未推出去的反向操作：重叠的集互相抵消
            ops.replaceAll { op ->
                if (op.key == follow.key && op.action == opposite && op.season == season && op.episodes.any { it in remaining }) {
                    val overlap = op.episodes.filter { it in remaining }.toSet()
                    remaining = remaining - overlap
                    op.copy(episodes = op.episodes - overlap)
                } else op
            }
            ops.removeAll { it.action in WATCH_OPS && it.episodes.isEmpty() }
            if (remaining.isNotEmpty()) {
                val same = ops.indexOfFirst { it.key == follow.key && it.action == action && it.season == season && !it.blocked }
                if (same >= 0) {
                    ops[same] = ops[same].copy(episodes = (ops[same].episodes + remaining).distinct().sorted(), at = at)
                } else {
                    ops += Op(
                        id = UUID.randomUUID().toString(),
                        action = action,
                        key = follow.key,
                        tmdbId = follow.tmdbId?.toIntOrNull(),
                        traktId = follow.traktId,
                        isMovie = false,
                        title = follow.title,
                        year = follow.year,
                        at = at,
                        season = season,
                        episodes = remaining.sorted(),
                    )
                }
            }
            ops
        }
        requestSync(force = true, delayMs = 1500)
    }

    private fun enqueue(action: String, follow: ZhuijuFollow) {
        mutateOutbox { ops ->
            val previous = ops.lastOrNull { it.key == follow.key }
            // 旧操作可能已经发出，不能只把正反操作抵消。用新 ID 保留最终意图，
            // 旧请求完成时只能清理自己的 ID，不能删掉用户刚做的更改。
            ops.filterNot { it.key == follow.key && it.action in FOLLOW_OPS } + Op(
                id = UUID.randomUUID().toString(),
                action = action,
                key = follow.key,
                tmdbId = follow.tmdbId?.toIntOrNull() ?: previous?.tmdbId,
                traktId = follow.traktId ?: previous?.traktId,
                isMovie = follow.isMovie,
                title = follow.title,
                year = follow.year,
                at = System.currentTimeMillis(),
            )
        }
        requestSync(force = true, delayMs = 800)
    }

    /** 把本机还不在 Trakt 上的追更（连同本机标过的已看集）全部推上去（首次连接后由用户确认） */
    fun uploadLocalOnly() {
        val remote = loadRemote() + loadKeys(KEY_CALENDAR_KEYS)
        val queued = loadOutbox().map { it.key }.toSet()
        val untracked = loadUntracked().keys
        ZhuijuFollowStore.all()
            .filter { it.key !in remote && it.key !in queued && it.key !in untracked }
            .forEach { follow ->
                enqueue(Op.FOLLOW, follow)
                follow.progress.seasons.filter { it.number > 0 && it.watched.isNotEmpty() }.forEach { s ->
                    onLocalWatch(follow, s.number, s.watched.sorted(), true, follow.progress.lastWatchedAt ?: System.currentTimeMillis())
                }
            }
    }

    /** 这部剧还有没推出去的操作 */
    fun isPending(key: String): Boolean = key in _status.value.pendingKeys

    /** 重试卡住的操作（用户在 Trakt 上腾出空间后） */
    fun retryBlocked() {
        mutateOutbox { ops -> ops.map { it.copy(blocked = false, error = null) } }
        requestSync(force = true)
    }

    /** 丢掉卡住的操作，本机保留 */
    fun discardBlocked() {
        mutateOutbox { ops -> ops.filterNot { it.blocked } }
    }

    // ------------------------------------------------------------ 触发

    internal fun onConnected() {
        Hawk.delete(KEY_ACTIVITIES)
        Hawk.delete(KEY_WATCHED_ACTIVITY)
        Hawk.delete(KEY_CALENDAR_AT)
        requestSync(force = true)
    }

    /** 备份复制了另一台设备的同步水位；恢复后必须重新对齐远端数据。 */
    fun markBackupRestoreForReconciliation() {
        Hawk.put(KEY_RECONCILE_AFTER_RESTORE, true)
    }

    private fun clearSyncCheckpoints() {
        listOf(KEY_LAST_SYNC, KEY_ACTIVITIES, KEY_WATCHED_ACTIVITY, KEY_CALENDAR_AT, KEY_WATCHLIST_COUNT)
            .forEach(Hawk::delete)
    }

    internal fun onDisconnected() {
        // 本机追更和已看记录全部保留，变成本地模式；队列和远端快照作废
        listOf(KEY_OUTBOX, KEY_REMOTE, KEY_UNTRACKED, KEY_CALENDAR_KEYS, KEY_ACTIVITIES, KEY_WATCHED_ACTIVITY, KEY_CALENDAR_AT, KEY_WATCHLIST_COUNT)
            .forEach { Hawk.delete(it) }
        _status.value = TraktSyncStatus()
        // Trakt 给的精确排期不再更新，换回 TMDB 兜底
        ZhuijuMeta.requestRefresh(force = true)
    }

    /**
     * 请求同步：进周历、开账号页、App 启动时调用。[force] = false 时 5 分钟内同步过且队列为空就跳过。
     */
    @Synchronized
    fun requestSync(force: Boolean = false, delayMs: Long = 0) {
        if (!TraktAuth.isConnected) return
        if (!force && loadOutbox().isEmpty()) {
            val last = Hawk.get(KEY_LAST_SYNC, 0L)
            if (System.currentTimeMillis() - last < MIN_INTERVAL) return
        }
        if (mutex.isLocked) {
            again = true
            return
        }
        pendingJob?.cancel()
        pendingJob = scope.launch {
            if (delayMs > 0) delay(delayMs)
            val context = currentCoroutineContext()
            synchronized(this@TraktSync) {
                context.ensureActive()
                // 防抖只能取消尚未开始的任务，不能在网络请求发出后撤掉同步。
                pendingJob = null
            }
            do {
                again = false
                try {
                    sync(force)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "同步失败: ${e.message}")
                }
            } while (again && TraktAuth.isConnected)
        }
    }

    /** 立即同步并等待结果；失败返回错误文案 */
    suspend fun syncNow(): String? {
        do {
            again = false
            sync(force = true)
        } while (again && TraktAuth.isConnected)
        return _status.value.error
    }

    private suspend fun sync(force: Boolean) = mutex.withLock {
        if (!TraktAuth.isConnected) return@withLock
        _status.value = _status.value.copy(running = true)
        var error: String? = null
        try {
            recheckUntracked()
            val result = flush()
            error = result.error
            if (TraktAuth.isConnected) pull(force, result.watchedKeys)
            Hawk.put(KEY_LAST_SYNC, System.currentTimeMillis())
        } catch (e: TraktException) {
            error = e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "同步异常", e)
            error = e.message ?: "同步失败"
        } finally {
            publish(running = false, error = error)
        }
        // 新拉下来的剧补中文资料
        ZhuijuMeta.requestRefresh()
    }

    // ------------------------------------------------------------ 推送

    private class FlushResult(val error: String?, val watchedKeys: Set<String>)

    /** 按序推队列；网络错误时停下，下次再推 */
    private suspend fun flush(): FlushResult {
        var firstError: String? = null
        val watchedKeys = HashSet<String>()
        val untracked = loadUntracked().keys
        for (op in loadOutbox()) {
            if (op.blocked || !isCurrentOp(op)) continue
            if (op.key in untracked && op.action in WATCH_OPS) {
                removeOp(op.id)
                continue
            }
            try {
                val ids = resolveIds(op)
                if (ids?.tmdb != null && op.action in FOLLOW_OPS) rememberResolvedTmdb(op.key, ids.tmdb)
                if (!isCurrentOp(op)) continue
                if (ids == null) {
                    // Missing local metadata does not prove the remote item is absent. Keep the
                    // intent visible until an ID can be resolved instead of reporting success.
                    updateOp(op.copy(blocked = true, error = "无法识别「${op.title}」的 Trakt 条目，操作未同步；补全匹配后重试"))
                    continue
                }
                val key = ids.tmdb?.let { "tmdb:$it" } ?: op.key
                when (op.action) {
                    Op.FOLLOW -> {
                        val missing = TraktApi.addToWatchlist(ids, op.isMovie)
                        if (missing > 0) {
                            // Trakt 没收录这部（国产剧常见）：不算同步失败，但也不能追（拿不到排期）——移出追更
                            dropUntracked(key, op.key)
                            continue
                        }
                        clearUntracked(key)
                        if (!op.isMovie) TraktApi.unhideFromCalendar(ids)
                        // 旧标题身份的追更可能在请求途中被取消，后续取消操作也要
                        // 认得刚解析出的身份，不能让日历换个 key 把同一部剧加回来。
                        rememberResolvedTmdb(op.key, ids.tmdb)
                        ZhuijuFollowStore.confirmUnfollow(op.key, ids.tmdb, System.currentTimeMillis())
                        // 本机用标题当 key 的条目，换成 tmdb key，免得下次拉取时当成新剧再加一份
                        if (op.key != key) ZhuijuFollowStore.rekey(op.key, key, ids.tmdb.toString())
                        saveRemote(loadRemote() + key)
                    }
                    Op.UNFOLLOW -> {
                        ZhuijuFollowStore.confirmUnfollow(op.key, ids.tmdb, op.at)
                        TraktApi.removeFromWatchlist(ids, op.isMovie)
                        // 隐藏失败时保留整条取消操作，下次重试；否则有观看记录的剧
                        // 仍会出现在远端日历，不能把移出待看当作取消已同步。
                        if (!op.isMovie) TraktApi.hideFromCalendar(ids)
                        ZhuijuFollowStore.confirmUnfollow(op.key, ids.tmdb, System.currentTimeMillis())
                        saveRemote(loadRemote() - key - op.key)
                        saveKeys(KEY_CALENDAR_KEYS, loadKeys(KEY_CALENDAR_KEYS) - key - op.key)
                    }
                    Op.WATCH -> {
                        val missing = TraktApi.addHistory(ids, op.season, op.episodes, op.at)
                        // 整部剧都认不出来才算未收录；只是个别集没对上（Trakt 分集和 TMDB 不同）就算了
                        if (missing > 0 && availability(ids.tmdb ?: 0, isMovie = false) == TraktAvailability.Missing) dropUntracked(key, op.key)
                        watchedKeys += key
                    }
                    Op.UNWATCH -> {
                        TraktApi.removeHistory(ids, op.season, op.episodes)
                        watchedKeys += key
                    }
                }
                removeOp(op.id)
            } catch (e: TraktException) {
                when (e.code) {
                    420 -> {
                        val limit = TraktAuth.user?.watchlistLimit
                        updateOp(op.copy(blocked = true, error = "Trakt 待看列表满了" + (limit?.let { "（上限 $it 部）" } ?: "") + "，在 Trakt 删掉一些后重试"))
                    }
                    401 -> return FlushResult(e.message, watchedKeys)
                    else -> {
                        updateOp(op.copy(attempts = op.attempts + 1, error = e.message))
                        return FlushResult(e.message, watchedKeys)
                    }
                }
                if (firstError == null) firstError = e.message
            }
        }
        return FlushResult(firstError, watchedKeys)
    }

    /** 「未收录」记录过期就删掉，下次打开追更卡会重新查（Trakt 会陆续从 TMDB 补剧） */
    private fun recheckUntracked() {
        val now = System.currentTimeMillis()
        val map = loadUntracked()
        val fresh = map.filter { now - it.value < UNTRACKED_RECHECK }
        if (fresh.size != map.size) {
            (map.keys - fresh.keys).forEach { availabilityCache.remove(it) }
            saveUntracked(fresh)
        }
    }

    /** tmdb id 不知道时用 TMDB 按「片名 + 年份」查一次 */
    private suspend fun resolveIds(op: Op): TraktIds? {
        val follow = ZhuijuFollowStore.byKey(op.key)
        val tmdbId = op.tmdbId ?: follow?.tmdbInt
        val traktId = op.traktId ?: follow?.traktId
        if (tmdbId != null || traktId != null) return TraktIds(tmdb = tmdbId, trakt = traktId)
        if (!TmdbApi.isConfigured || op.title.isBlank()) return null
        val name = zhuijuCleanTitle(op.title)
        val wanted = zhuijuNormalizeTitle(name)
        val results = runCatching {
            if (op.isMovie) TmdbApi.searchMovie(name).results else TmdbApi.searchTv(name).results
        }.getOrNull().orEmpty()
        val year = op.year.take(4)
        fun yearOf(date: String?) = date?.take(4).orEmpty()
        val match = results.firstOrNull { item ->
            val title = item.name ?: item.title ?: ""
            zhuijuNormalizeTitle(title) == wanted && (year.isEmpty() || yearOf(item.firstAirDate ?: item.releaseDate) == year)
        } ?: results.firstOrNull { item -> year.isNotEmpty() && yearOf(item.firstAirDate ?: item.releaseDate) == year && zhuijuNormalizeTitle(item.name ?: item.title ?: "").contains(wanted) }
        return match?.let { TraktIds(tmdb = it.id, trakt = traktId) }
    }

    // ------------------------------------------------------------ 拉取

    private suspend fun pull(force: Boolean, pushedWatchKeys: Set<String>) {
        val firstPull = !Hawk.contains(KEY_ACTIVITIES)
        val activities = TraktApi.lastActivities()
        val fingerprint = listOf(
            activities.optJSONObject("watchlist")?.optString("updated_at"),
            activities.optJSONObject("shows")?.optString("watchlisted_at"),
            activities.optJSONObject("movies")?.optString("watchlisted_at"),
            activities.optJSONObject("shows")?.optString("hidden_at"),
        ).joinToString("|")
        val watchedStamp = activities.optJSONObject("episodes")?.optString("watched_at").orEmpty()
        val listsChanged = force || fingerprint != Hawk.get(KEY_ACTIVITIES, "")
        val watchedChanged = force || watchedStamp != Hawk.get(KEY_WATCHED_ACTIVITY, "")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val calendarAt = Hawk.get(KEY_CALENDAR_AT, 0L)
        val calendarDay = Instant.ofEpochMilli(calendarAt).atZone(zone).toLocalDate()
        val calendarStale = listsChanged || System.currentTimeMillis() - calendarAt > CALENDAR_TTL || calendarDay != today

        if (listsChanged) {
            val watchlist = TraktApi.watchlist()
            Hawk.put(KEY_WATCHLIST_COUNT, watchlist.size)
            val remoteNow = watchlist.mapNotNull { it.followKey }.toSet()
            val known = loadRemote()
            // Trakt 上删掉了：上次还在待看里、这次不在、本机也没有待推的添加
            known.filter { it !in remoteNow && !hasPendingFollow(it) }.forEach { key ->
                ZhuijuFollowStore.removeImported(key)
            }
            addMissing(watchlist)
            rememberTraktIds(watchlist)
            saveRemote(remoteNow)
            Hawk.put(KEY_ACTIVITIES, fingerprint)
        }

        if (calendarStale) {
            // 月历要整月数据：本月初（或 7 天前）起取两段 33 天（Trakt 一次最多 33 天）
            val (from, through) = zhuijuScheduleWindow(today)
            val start = from.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDate()
            val end = through.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDate()
            val calendarItems = ArrayList<TraktCalendarItem>()
            var cursor = start
            while (!cursor.isAfter(end)) {
                val days = (ChronoUnit.DAYS.between(cursor, end) + 1).coerceAtMost(33).toInt()
                calendarItems += TraktApi.myCalendar(cursor.format(DateTimeFormatter.ISO_LOCAL_DATE), days)
                cursor = cursor.plusDays(days.toLong())
            }
            val items = calendarItems.distinctBy { "${it.show.ids.tmdb ?: it.show.ids.trakt}:${it.season}:${it.number}" }
            // 日历里有、本机还没有的剧（Trakt 上看过、还在播）：也算追更
            val shows = items.map { it.show }.distinctBy { it.ids.tmdb }.filter { it.followKey != null }
            addMissing(shows)
            rememberTraktIds(shows)
            saveKeys(KEY_CALENDAR_KEYS, loadKeys(KEY_CALENDAR_KEYS) + shows.mapNotNull { it.followKey })
            applyCalendar(items, zone, from)
            Hawk.put(KEY_CALENDAR_AT, System.currentTimeMillis())
        }

        if (watchedChanged) {
            val onTrakt = loadRemote() + loadKeys(KEY_CALENDAR_KEYS)
            val candidates = ZhuijuFollowStore.all().filter { !it.isMovie && it.tmdbInt != null && it.key in onTrakt && !hasPendingFollow(it.key) }
            // 只是自己刚推了几集：只刷这几部；否则（别处有改动 / 手动同步）全刷
            val targets = if (!force && !firstPull && pushedWatchKeys.isNotEmpty() && watchedStamp.isNotEmpty() && Hawk.contains(KEY_WATCHED_ACTIVITY)) {
                candidates.filter { it.key in pushedWatchKeys }
            } else candidates
            val gate = Semaphore(4)
            val results = coroutineScope {
                targets.map { follow ->
                    async {
                        gate.withPermit {
                            runCatching { pullProgress(follow, merge = firstPull) }
                                .onFailure { if (it is CancellationException) throw it }
                        }
                    }
                }.awaitAll()
            }
            val failure = results.firstOrNull { it.isFailure }?.exceptionOrNull()
            if (failure != null) throw failure
            if (results.any { it.getOrNull() != true }) {
                throw TraktException(404, "部分剧集无法解析 Trakt 身份，观看进度未完成同步；之后会重试")
            }
            // Advance the activity watermark only after every target has been fetched and applied.
            Hawk.put(KEY_WATCHED_ACTIVITY, watchedStamp)
        }
    }

    /** 拉一部剧的观看进度；[merge] 为 true（首次连接）时本机多出来的已看集保留并推上去，而不是被 Trakt 覆盖 */
    private suspend fun pullProgress(follow: ZhuijuFollow, merge: Boolean): Boolean {
        val id = follow.traktId?.toString() ?: run {
            val ids = TraktApi.lookupByTmdb(follow.tmdbInt ?: return false, isMovie = false) ?: return false
            ids.trakt?.let { traktId -> ZhuijuFollowStore.update(follow.key) { it.copy(traktId = traktId) } }
            ids.trakt?.toString() ?: ids.slug ?: return false
        }
        val json = TraktApi.showProgress(id)
        val remoteSeasons = json.optJSONArray("seasons")?.objects().orEmpty().mapNotNull { season ->
            val number = season.optInt("number", -1).takeIf { it > 0 } ?: return@mapNotNull null
            val watched = season.optJSONArray("episodes")?.objects().orEmpty()
                .filter { it.optBoolean("completed") }
                .map { it.optInt("number") }
                .filter { it > 0 }
                .toSet()
            ZhuijuSeasonProgress(number = number, aired = season.optInt("aired"), watched = watched)
        }
        val lastWatched = parseInstant(json.optString("last_watched_at"))
        // 还没推出去的本机操作叠在 Trakt 结果上
        val pending = loadOutbox().filter { it.key == follow.key && it.action in WATCH_OPS }
        val localExtra = HashMap<Int, Set<Int>>()
        ZhuijuFollowStore.update(follow.key) { item ->
            val old = item.progress
            val seasons = remoteSeasons.map { remote ->
                val local = old.season(remote.number)
                var watched = remote.watched
                if (merge && local != null) {
                    val extra = local.watched - remote.watched
                    if (extra.isNotEmpty()) localExtra[remote.number] = extra
                    watched = watched + extra
                }
                pending.filter { it.season == remote.number }.forEach { op ->
                    watched = if (op.action == Op.WATCH) watched + op.episodes else watched - op.episodes.toSet()
                }
                remote.copy(total = local?.total ?: 0, aired = maxOf(remote.aired, local?.aired ?: 0), watched = watched)
            }
            // Trakt 没返回的季（还没播的新季、特别篇）保留本机的集数信息
            val kept = old.seasons.filter { s -> remoteSeasons.none { it.number == s.number } }
                .map { if (merge) it else it.copy(watched = it.watched.filter { e -> pending.any { op -> op.season == it.number && op.action == Op.WATCH && e in op.episodes } }.toSet()) }
            item.copy(
                traktId = item.traktId ?: id.toLongOrNull(),
                progress = ZhuijuProgress(
                    seasons = (seasons + kept).sortedBy { it.number },
                    lastWatchedAt = listOfNotNull(lastWatched, old.lastWatchedAt.takeIf { merge || pending.isNotEmpty() }).maxOrNull(),
                ),
            )
        }
        if (merge) {
            ZhuijuFollowStore.byKey(follow.key)?.let { updated ->
                localExtra.forEach { (season, eps) -> onLocalWatch(updated, season, eps.sorted(), true, updated.progress.lastWatchedAt ?: System.currentTimeMillis()) }
            }
        }
        return true
    }

    /** Trakt 列表里带着 trakt id，记到本机条目上（查进度要用） */
    private fun rememberTraktIds(media: List<TraktMedia>) {
        val byKey = media.filter { it.followKey != null && it.ids.trakt != null }.associate { it.followKey!! to it.ids.trakt!! }
        if (byKey.isEmpty()) return
        ZhuijuFollowStore.all().filter { it.traktId == null && it.key in byKey }.forEach { follow ->
            ZhuijuFollowStore.update(follow.key) { it.copy(traktId = byKey[follow.key]) }
        }
    }

    /** 把 Trakt 有、本机没有的剧加到本机；剧名、海报等中文资料由 [ZhuijuMeta] 随后补上 */
    private suspend fun addMissing(media: List<TraktMedia>) {
        val existing = ZhuijuFollowStore.all().mapNotNull { it.tmdbId }.toSet()
        val missing = media.filter { it.ids.tmdb != null && it.ids.tmdb.toString() !in existing }.distinctBy { it.ids.tmdb }
        if (missing.isEmpty()) return
        val gate = Semaphore(4)
        val built = coroutineScope {
            missing.map { item -> async { gate.withPermit { buildFollow(item) to item.listedAt } } }.awaitAll()
        }
        // 元数据请求期间也可能取消追更。提交时在 Store 的同一把锁内检查
        // 持久化取消记录，旧待看/日历结果不能重新创建用户刚删掉的条目。
        built.forEach { (follow, listedAt) -> ZhuijuFollowStore.importFollow(follow, listedAt) }
    }

    private suspend fun buildFollow(item: TraktMedia): ZhuijuFollow {
        val tmdb = item.ids.tmdb!!
        val now = System.currentTimeMillis()
        var title = item.title
        var poster = ""
        var backdrop = ""
        var year = item.year?.toString().orEmpty()
        if (TmdbApi.isConfigured) {
            runCatching {
                if (item.isMovie) {
                    val detail = TmdbApi.getMovieDetail(tmdb)
                    detail.title?.takeIf { it.isNotBlank() }?.let { title = it }
                    poster = TmdbApi.getImageUrl(detail.posterPath, "w342")
                    backdrop = TmdbApi.getImageUrl(detail.backdropPath, "w1280")
                    detail.releaseDate?.take(4)?.takeIf { it.length == 4 }?.let { year = it }
                } else {
                    val detail = ZhuijuMeta.tv(tmdb) ?: return@runCatching
                    detail.name?.takeIf { it.isNotBlank() }?.let { title = it }
                    poster = TmdbApi.getImageUrl(detail.posterPath, "w342")
                    backdrop = TmdbApi.getImageUrl(detail.backdropPath, "w1280")
                    detail.firstAirDate?.take(4)?.takeIf { it.length == 4 }?.let { year = it }
                }
            }.onFailure { Log.w(TAG, "TMDB 资料取不到 $tmdb: ${it.message}") }
        }
        return ZhuijuFollow(
            key = "tmdb:$tmdb",
            title = title,
            year = year,
            poster = poster,
            backdrop = backdrop,
            tmdbId = tmdb.toString(),
            traktId = item.ids.trakt,
            isMovie = item.isMovie,
            addedAt = now,
            updatedAt = now,
        )
    }

    /**
     * Trakt 日历（UTC）→ 每部剧的播出时刻；Trakt 这段时间没有排期的剧保留 TMDB 兜底的排期。
     * 本地正好 00:00 的多半是 Trakt 不知道几点播（国产剧常见），按「只知道日期」处理。
     */
    private fun applyCalendar(items: List<TraktCalendarItem>, zone: ZoneId, from: LocalDate) {
        val byShow = items.filter { it.show.ids.tmdb != null }.groupBy { it.show.ids.tmdb!!.toString() }
        val now = System.currentTimeMillis()
        val windowStart = from.atStartOfDay(zone).toInstant().toEpochMilli()
        ZhuijuFollowStore.all().filter { !it.isMovie && it.tmdbId != null }.forEach { follow ->
            val episodes = byShow[follow.tmdbId].orEmpty()
                .filter { it.firstAired >= windowStart && it.number > 0 }
                .sortedBy { it.firstAired }
            ZhuijuFollowStore.update(follow.key) { item ->
                if (episodes.isEmpty()) {
                    item.copy(airs = item.airs.filter { it.source == ZhuijuAiring.SOURCE_TMDB }, scheduleFetchedAt = now)
                } else {
                    item.copy(
                        airs = episodes.map {
                            val local = Instant.ofEpochMilli(it.firstAired).atZone(zone)
                            val timeKnown = !(local.hour == 0 && local.minute == 0)
                            ZhuijuAiring(
                                season = it.season,
                                number = it.number,
                                airsAt = if (timeKnown) it.firstAired else local.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(),
                                timeKnown = timeKnown,
                                title = zhuijuEpisodeTitle(it.episodeTitle),
                                source = ZhuijuAiring.SOURCE_TRAKT,
                            )
                        },
                        scheduleFetchedAt = now,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------ 存取

    private data class Op(
        val id: String,
        val action: String,
        val key: String,
        val tmdbId: Int?,
        val traktId: Long? = null,
        val isMovie: Boolean,
        val title: String,
        val year: String,
        val at: Long,
        val attempts: Int = 0,
        val error: String? = null,
        val blocked: Boolean = false,
        /** 标记看过 / 取消看过用 */
        val season: Int = 0,
        val episodes: List<Int> = emptyList(),
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("action", action).put("key", key).put("tmdbId", tmdbId ?: -1).put("traktId", traktId ?: -1)
            .put("isMovie", isMovie).put("title", title).put("year", year).put("at", at)
            .put("attempts", attempts).put("error", error ?: "").put("blocked", blocked)
            .put("season", season).put("episodes", JSONArray(episodes))

        companion object {
            const val FOLLOW = "follow"
            const val UNFOLLOW = "unfollow"
            const val WATCH = "watch"
            const val UNWATCH = "unwatch"

            fun fromJson(json: JSONObject) = Op(
                id = json.optString("id"),
                action = json.optString("action"),
                key = json.optString("key"),
                tmdbId = json.optInt("tmdbId", -1).takeIf { it > 0 },
                traktId = json.optLong("traktId", -1).takeIf { it > 0 },
                isMovie = json.optBoolean("isMovie"),
                title = json.optString("title"),
                year = json.optString("year"),
                at = json.optLong("at"),
                attempts = json.optInt("attempts"),
                error = json.optString("error").takeIf { it.isNotBlank() },
                blocked = json.optBoolean("blocked"),
                season = json.optInt("season"),
                episodes = json.optJSONArray("episodes")?.let { arr -> (0 until arr.length()).map { arr.optInt(it) }.filter { it > 0 } }.orEmpty(),
            )
        }
    }

    private val WATCH_OPS = setOf(Op.WATCH, Op.UNWATCH)
    private val FOLLOW_OPS = setOf(Op.FOLLOW, Op.UNFOLLOW)

    private fun loadOutbox(): List<Op> = synchronized(outboxLock) { readOutbox() }

    private fun readOutbox(): List<Op> = runCatching {
        JSONArray(Hawk.get(KEY_OUTBOX, "[]")).objects().map(Op::fromJson).filter { it.id.isNotEmpty() }
    }.getOrDefault(emptyList())

    private fun mutateOutbox(transform: (List<Op>) -> List<Op>) {
        val changed = synchronized(outboxLock) {
            val current = readOutbox()
            val ops = transform(current)
            if (ops == current) return@synchronized false
            if (ops.isEmpty()) Hawk.delete(KEY_OUTBOX)
            else Hawk.put(KEY_OUTBOX, JSONArray().apply { ops.forEach { put(it.toJson()) } }.toString())
            true
        }
        // Store 的写操作会入队；发布状态要放在队列锁外，避免和 Store 反向拿锁。
        if (changed) publish()
    }

    private fun updateOp(op: Op) = mutateOutbox { ops ->
        ops.map { if (it.id == op.id) it.copy(attempts = op.attempts, error = op.error, blocked = op.blocked) else it }
    }
    private fun removeOp(id: String) = mutateOutbox { ops -> ops.filterNot { it.id == id } }
    private fun isCurrentOp(op: Op): Boolean = loadOutbox().any { it.id == op.id }
    internal fun hasPendingFollow(key: String): Boolean = loadOutbox().any {
        it.action == Op.FOLLOW && (it.key == key || it.tmdbId?.let { id -> "tmdb:$id" } == key)
    }
    internal fun hasPendingUnfollow(key: String): Boolean = loadOutbox().any {
        it.action == Op.UNFOLLOW && (it.key == key || it.tmdbId?.let { id -> "tmdb:$id" } == key)
    }
    private fun rememberResolvedTmdb(key: String, tmdbId: Int?) {
        if (tmdbId == null) return
        mutateOutbox { ops -> ops.map { if (it.key == key && it.tmdbId == null) it.copy(tmdbId = tmdbId) else it } }
    }

    private fun loadRemote(): Set<String> = loadKeys(KEY_REMOTE)
    private fun saveRemote(keys: Set<String>) = saveKeys(KEY_REMOTE, keys)

    private fun loadKeys(name: String): Set<String> = runCatching {
        val arr = JSONArray(Hawk.get(name, "[]"))
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())

    private fun saveKeys(name: String, keys: Set<String>) {
        Hawk.put(name, JSONArray(keys.toList()).toString())
    }

    private fun publish(running: Boolean = _status.value.running, error: String? = _status.value.error) {
        val ops = loadOutbox()
        val remote = loadRemote() + loadKeys(KEY_CALENDAR_KEYS)
        val queued = ops.map { it.key }.toSet()
        val untracked = loadUntracked().keys
        val connected = TraktAuth.isConnected
        _status.value = TraktSyncStatus(
            running = running,
            lastSyncAt = Hawk.get(KEY_LAST_SYNC, 0L).takeIf { it > 0 && connected },
            pending = ops.count { !it.blocked },
            blocked = ops.count { it.blocked },
            error = error ?: ops.firstOrNull { it.blocked }?.error,
            watchlistCount = if (connected) Hawk.get(KEY_WATCHLIST_COUNT, -1).takeIf { it >= 0 } else null,
            localOnly = if (connected && Hawk.contains(KEY_ACTIVITIES)) {
                ZhuijuFollowStore.all().count { it.key !in remote && it.key !in queued && it.key !in untracked }
            } else 0,
            pendingKeys = queued,
            untrackedKeys = if (connected) untracked else emptySet(),
        )
    }

}
