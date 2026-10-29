package com.github.tvbox.osc.mobile.ui.shortdrama

import com.github.tvbox.osc.mobile.data.shortdrama.DramaCategory
import com.github.tvbox.osc.mobile.data.shortdrama.DramaHome
import com.github.tvbox.osc.mobile.data.shortdrama.DramaItem
import com.github.tvbox.osc.mobile.data.shortdrama.DramaPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

/** One recommendation generation. Sources keep their cursors when an inactive tab cancels a batch. */
internal class ShortDramaFeedLoader(
    sourceKeys: List<String>,
    private val loadHome: suspend (String) -> DramaHome,
    private val loadCategory: suspend (String, String, Int) -> DramaPage,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val random: Random = Random.Default,
    private val requestTimeoutMs: Long = 12_000,
    private val batchTimeoutMs: Long = 20_000,
) {
    private class Cursor(val sourceKey: String) {
        var home: DramaHome? = null
        var categories: List<DramaCategory> = emptyList()
        var categoryIndex = 0
        val pages = mutableMapOf<String, Int>()
        val exhausted = mutableSetOf<String>()
        val pending = mutableListOf<DramaItem>()
        var availableAt = 0L
        var failures = 0

        val hasMore: Boolean get() = home == null || pending.isNotEmpty() || categories.any { it.id !in exhausted }
    }

    private val cursors = sourceKeys.distinct().map(::Cursor)
    private val seen = mutableSetOf<String>()
    private val batchLock = Mutex()
    private var availableAt = 0L

    /** Null means every declared category was exhausted; a positive delay prevents empty-batch loops. */
    fun retryDelayMs(): Long? {
        val sourceAt = cursors.filter { it.hasMore }.minOfOrNull { it.availableAt } ?: return null
        return (maxOf(availableAt, sourceAt) - now()).coerceAtLeast(0)
    }

    /** Publish each ready source immediately; a slow source never holds already usable titles. */
    suspend fun append(count: Int, onItems: (List<DramaItem>) -> Unit): Int = batchLock.withLock {
        if (count <= 0 || (retryDelayMs() ?: return@withLock 0) > 0) return@withLock 0
        var appended = 0
        withTimeoutOrNull(batchTimeoutMs) {
            // A single configured source can fill the buffer too, using its next page/pending titles.
            for (round in 0 until 3) {
                val eligible = cursors.filter { it.hasMore && it.availableAt <= now() }.shuffled(random)
                if (eligible.isEmpty() || appended >= count) break
                loadRound(eligible) { cursor, items ->
                    val fresh = items.filter { it.key !in seen }.distinctBy { it.key }.take(count - appended)
                    if (fresh.isNotEmpty()) {
                        coroutineContext.ensureActive()
                        onItems(fresh)
                        seen += fresh.map { it.key }
                        appended += fresh.size
                    }
                    // Unpublished titles stay queued if a faster source filled this batch first.
                    cursor.pending.removeAll { it.key in seen }
                    appended < count
                }
            }
        }
        availableAt = if (appended == 0) now() + EMPTY_BATCH_BACKOFF_MS else 0L
        appended
    }

    private suspend fun loadRound(
        sources: List<Cursor>,
        consume: suspend (Cursor, List<DramaItem>) -> Boolean,
    ) = coroutineScope {
        val queue = Channel<Cursor>(Channel.UNLIMITED)
        sources.forEach { queue.trySend(it) }
        queue.close()
        val ready = Channel<Pair<Cursor, List<DramaItem>>>(Channel.UNLIMITED)
        val workers = List(minOf(SOURCE_CONCURRENCY, sources.size)) {
            launch {
                for (cursor in queue) {
                    val items = try {
                        withTimeoutOrNull(requestTimeoutMs) { nextItems(cursor) }
                            ?: throw IllegalStateException("推荐源请求超时")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        cursor.failures = (cursor.failures + 1).coerceAtMost(4)
                        cursor.availableAt = now() + (5_000L shl cursor.failures).coerceAtMost(60_000L)
                        emptyList()
                    }
                    ready.send(cursor to items)
                }
            }
        }
        try {
            for (index in sources.indices) {
                val (cursor, items) = ready.receive()
                if (!consume(cursor, items)) break
            }
        } finally {
            workers.forEach { it.cancel() }
            workers.joinAll()
            queue.cancel()
            ready.cancel()
        }
    }

    private suspend fun nextItems(cursor: Cursor): List<DramaItem> {
        if (cursor.pending.isNotEmpty()) return cursor.pending.take(TITLES_PER_SOURCE)
        val home = cursor.home ?: loadHome(cursor.sourceKey).also {
            coroutineContext.ensureActive()
            cursor.home = it
            cursor.categories = it.categories.distinctBy { category -> category.id }.shuffled(random)
        }
        val remaining = cursor.categories.filter { it.id !in cursor.exhausted }
        if (remaining.isEmpty()) return emptyList()
        val category = remaining[cursor.categoryIndex.mod(remaining.size)]
        val items = if (category.id == "recommend") {
            cursor.exhausted += category.id
            home.items
        } else {
            val page = cursor.pages[category.id] ?: 1
            val result = loadCategory(cursor.sourceKey, category.id, page)
            coroutineContext.ensureActive()
            if (result.items.isEmpty() || (result.pageCount > 0 && page >= result.pageCount)) {
                cursor.exhausted += category.id
            } else {
                cursor.pages[category.id] = page + 1
            }
            result.items
        }
        cursor.categoryIndex++
        cursor.failures = 0
        cursor.availableAt = 0L
        cursor.pending += items.filter { it.id.isNotBlank() && !it.isFolder && it.tag != "action" && it.action.isEmpty() }
            .distinctBy { it.key }.shuffled(random).take(MAX_PENDING_TITLES)
        return cursor.pending.take(TITLES_PER_SOURCE)
    }

    private companion object {
        const val SOURCE_CONCURRENCY = 2
        const val TITLES_PER_SOURCE = 3
        const val MAX_PENDING_TITLES = 64
        const val EMPTY_BATCH_BACKOFF_MS = 5_000L
    }
}
