package com.github.tvbox.osc.mobile.tmdb

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 列表自动刮削：分类/筛选数据到齐后在后台匹配 TMDB，命中即写入匹配记忆。
 * 一比一移植 PeekPro TmdbAutoScraper：并发 2、间隔 300ms、延迟 500ms 启动。
 */
object TmdbAutoScraper {

    private const val TAG = "TmdbAutoScraper"
    private const val MAX_CONCURRENCY = 2
    private const val REQUEST_GAP_MS = 300L
    private const val START_DELAY_MS = 500L

    private data class Task(val sourceKey: String?, val vodId: String, val title: String, val key: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val queue = ArrayDeque<Task>()
    private val queuedKeys = HashSet<String>()
    private val unmatchedKeys = HashSet<String>()

    private var activeWorkers = 0
    private var sessionId = 0
    private var sessionKey: String? = null
    private var writeJob: Job? = null

    val enabled: Boolean get() = TmdbStore.autoScrapeEnabled && TmdbApi.isConfigured

    fun isConfirmedUnmatched(sourceKey: String?, vodId: String): Boolean =
        unmatchedKeys.contains(taskKey(sourceKey, vodId))

    /** 分类/筛选列表数据到齐后调用；sessionKey 变化表示换了分类/筛选/站源 */
    fun scrapeList(sourceKey: String?, sessionKey: String, items: List<Triple<String, String, Boolean>>) {
        // items: (vodId, name, isScrapable)
        if (!enabled) {
            stop()
            return
        }
        scope.launch {
            mutex.withLock {
                if (this@TmdbAutoScraper.sessionKey != sessionKey) {
                    this@TmdbAutoScraper.sessionKey = sessionKey
                    sessionId++
                    queue.clear()
                    queuedKeys.clear()
                }
                val saved = TmdbStore.allSavedMatches()
                for ((vodId, name, scrapable) in items) {
                    if (!scrapable) continue
                    val key = taskKey(sourceKey, vodId)
                    if (queuedKeys.contains(key) || unmatchedKeys.contains(key)) continue
                    if (saved.containsKey(TmdbStore.savedMatchKey(sourceKey, vodId))) continue
                    queuedKeys.add(key)
                    queue.add(Task(sourceKey, vodId, name, key))
                }
                if (queue.isEmpty()) return@launch
                val id = sessionId
                delay(START_DELAY_MS)
                pump(id)
            }
        }
    }

    /** 丢弃待刮削队列，已保存的匹配和未匹配记忆保留 */
    fun stop() {
        sessionKey = null
        sessionId++
        scope.launch {
            mutex.withLock {
                queue.clear()
                queuedKeys.clear()
            }
        }
    }

    /** 清空未匹配记忆与匹配缓存（改过 Token/代理，或重新打开开关时调用） */
    fun reset() {
        stop()
        scope.launch {
            mutex.withLock { unmatchedKeys.clear() }
        }
        TmdbMatcher.clearCache()
    }

    private fun pump(id: Int) {
        while (activeWorkers < MAX_CONCURRENCY && queue.isNotEmpty()) {
            activeWorkers++
            scope.launch { drain(id) }
        }
    }

    private suspend fun drain(id: Int) {
        try {
            while (true) {
                val task = mutex.withLock {
                    if (id != sessionId || queue.isEmpty()) return@withLock null
                    queue.removeFirst().also { queuedKeys.remove(it.key) }
                } ?: break
                try {
                    matchOne(task)
                } catch (e: Exception) {
                    Log.w(TAG, "刮削异常: $e")
                }
                mutex.withLock { if (id == sessionId && queue.isEmpty()) return@withLock }
                if (queue.isEmpty()) break
                delay(REQUEST_GAP_MS)
            }
        } finally {
            mutex.withLock {
                activeWorkers--
                if (queue.isNotEmpty() && id == sessionId) pump(id)
            }
        }
    }

    private suspend fun matchOne(task: Task) {
        val outcome = TmdbMatcher.matchOutcome(task.title)
        when (outcome) {
            is TmdbMatchOutcome.Matched -> {
                val r = outcome.result
                TmdbStore.saveMatch(
                    task.sourceKey, task.vodId,
                    TmdbStore.SavedMatch(r.id, r.isMovie, r.title, r.posterPath, null),
                )
                mutex.withLock { unmatchedKeys.remove(task.key) }
                Log.d(TAG, "匹配成功: ${task.title} -> ${r.title}")
            }
            is TmdbMatchOutcome.NotFound -> {
                mutex.withLock { unmatchedKeys.add(task.key) }
                Log.d(TAG, "未匹配: ${task.title}")
            }
            TmdbMatchOutcome.Failed -> Unit // 请求失败不算未匹配，下次列表刷新还会重试
        }
    }

    private fun taskKey(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}|$vodId"
}
