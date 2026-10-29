package com.github.tvbox.osc.mobile.ui.shortdrama

import com.github.tvbox.osc.mobile.data.shortdrama.DramaCategory
import com.github.tvbox.osc.mobile.data.shortdrama.DramaHome
import com.github.tvbox.osc.mobile.data.shortdrama.DramaItem
import com.github.tvbox.osc.mobile.data.shortdrama.DramaPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ShortDramaFeedLoaderTest {
    private fun item(source: String, id: String) = DramaItem(sourceKey = source, id = id, name = id)
    private fun home(source: String) = DramaHome(
        categories = listOf(DramaCategory("recommend", "推荐")),
        items = listOf(item(source, "1")),
    )

    @Test fun readySourcePublishesWithoutWaitingForSlowSourceAndCancelsUnusedWork() = runBlocking {
        val slowStarted = CompletableDeferred<Unit>()
        val slowCancelled = CompletableDeferred<Unit>()
        val loader = ShortDramaFeedLoader(
            sourceKeys = listOf("slow", "fast"),
            loadHome = { source ->
                if (source == "slow") {
                    slowStarted.complete(Unit)
                    try { awaitCancellation() } finally { slowCancelled.complete(Unit) }
                } else {
                    slowStarted.await()
                    home(source)
                }
            },
            loadCategory = { _, _, _ -> error("Home recommendations should not fetch categories") },
        )
        val published = mutableListOf<DramaItem>()
        val count = withTimeout(2_000) {
            loader.append(1) {
                assertFalse(slowCancelled.isCompleted)
                published += it
            }
        }
        assertEquals(1, count)
        assertEquals("fast", published.single().sourceKey)
        assertTrue(slowCancelled.isCompleted)
    }

    @Test fun largeSourceCatalogHasAtMostTwoConcurrentRequests() = runBlocking {
        var running = 0
        var peak = 0
        val loader = ShortDramaFeedLoader(
            sourceKeys = (1..8).map(Int::toString),
            loadHome = { source ->
                running++
                peak = maxOf(peak, running)
                try { delay(10); home(source) } finally { running-- }
            },
            loadCategory = { _, _, _ -> error("Unexpected category") },
        )
        assertEquals(8, withTimeout(2_000) { loader.append(8) {} })
        assertEquals(2, peak)
        assertEquals(0, running)
    }

    @Test fun paginationKeepsUnpublishedTitlesAndNeverRepeatsSeenContent() = runBlocking {
        val pages = mutableListOf<Int>()
        val loader = ShortDramaFeedLoader(
            sourceKeys = listOf("source"),
            loadHome = { DramaHome(categories = listOf(DramaCategory("series", "短剧"))) },
            loadCategory = { source, _, page ->
                pages += page
                val ids = if (page == 1) listOf("1", "2", "3", "4") else listOf("3", "4", "5")
                DramaPage(ids.map { item(source, it) }, page = page, pageCount = 2)
            },
            random = Random(7),
        )
        val published = mutableListOf<DramaItem>()
        assertEquals(3, loader.append(3) { published += it })
        assertEquals(2, loader.append(3) { published += it })
        assertEquals(listOf(1, 2), pages)
        assertEquals(setOf("1", "2", "3", "4", "5"), published.map { it.id }.toSet())
        assertEquals(5, published.size)
        assertNull(loader.retryDelayMs())
    }

    @Test fun ownRequestTimeoutEndsBatchAndBacksOffInsteadOfRetryingImmediately() = runBlocking {
        var calls = 0
        val loader = ShortDramaFeedLoader(
            sourceKeys = listOf("slow"),
            loadHome = { calls++; awaitCancellation() },
            loadCategory = { _, _, _ -> error("Unexpected category") },
            requestTimeoutMs = 25,
            batchTimeoutMs = 1_000,
        )
        assertEquals(0, withTimeout(2_000) { loader.append(6) {} })
        assertTrue(loader.retryDelayMs()!! > 0)
        assertEquals(0, loader.append(6) {})
        assertEquals(1, calls)
    }

    @Test fun parentCancellationStopsAllRequestsAndReleasesBatchLockForResume() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        var shouldWait = true
        val loader = ShortDramaFeedLoader(
            sourceKeys = listOf("source"),
            loadHome = { source ->
                if (shouldWait) {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { stopped.complete(Unit) }
                } else home(source)
            },
            loadCategory = { _, _, _ -> error("Unexpected category") },
        )
        val batch = launch { loader.append(6) { error("Cancelled batch must not publish") } }
        withTimeout(2_000) { started.await() }
        batch.cancelAndJoin()
        assertTrue(stopped.isCompleted)
        shouldWait = false
        val resumed = async { loader.append(1) {} }
        assertEquals(1, withTimeout(2_000) { resumed.await() })
    }
}
