package com.github.tvbox.osc.mobile.data.shortdrama

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SharedRequestCacheTest {
    @Test fun foregroundSharesPrefetchAndSurvivesItsCancellation() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(3_000) {
                val cache = SharedRequestCache<String, String>(scope, 2, 10_000)
                val started = CompletableDeferred<Unit>()
                val finish = CompletableDeferred<String>()
                val requests = AtomicInteger()
                val prefetch = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.get("episode") { requests.incrementAndGet(); started.complete(Unit); finish.await() }
                }
                started.await()
                val foreground = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.get("episode") { error("Must reuse the running prefetch") }
                }
                prefetch.cancelAndJoin()
                finish.complete("resolved")
                assertEquals("resolved", foreground.await())
                assertEquals("resolved", cache.get("episode") { error("Must use cached result") })
                assertEquals(1, requests.get())
            }
        } finally { scope.cancel() }
    }

    @Test fun foregroundCanPromoteOrphanDuringGracePeriod() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(3_000) {
                val cache = SharedRequestCache<String, String>(scope, 2, 10_000, idleGraceMs = 200)
                val started = CompletableDeferred<Unit>()
                val finish = CompletableDeferred<String>()
                val prefetch = launch(start = CoroutineStart.UNDISPATCHED) {
                    cache.get("episode") { started.complete(Unit); finish.await() }
                }
                started.await()
                prefetch.cancelAndJoin()
                val foreground = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.get("episode") { error("The grace period must retain the running request") }
                }
                finish.complete("promoted")
                assertEquals("promoted", foreground.await())
            }
        } finally { scope.cancel() }
    }

    @Test fun lastWaiterLeavingCancelsUnderlyingRequestAfterGrace() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(3_000) {
                val cache = SharedRequestCache<String, String>(scope, 2, 10_000, idleGraceMs = 10)
                val started = CompletableDeferred<Unit>()
                val cancelled = CompletableDeferred<Unit>()
                val prefetch = launch(start = CoroutineStart.UNDISPATCHED) {
                    cache.get("episode") {
                        started.complete(Unit)
                        try { awaitCancellation() } finally { cancelled.complete(Unit) }
                    }
                }
                started.await()
                prefetch.cancelAndJoin()
                cancelled.await()
                assertEquals("fresh", cache.get("episode") { "fresh" })
            }
        } finally { scope.cancel() }
    }

    @Test fun invalidatingDoesNotCancelCurrentWaiterOrAllowOldCacheWrite() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(3_000) {
                val cache = SharedRequestCache<String, String>(scope, 2, 10_000)
                val started = CompletableDeferred<Unit>()
                val oldResult = CompletableDeferred<String>()
                val current = async(start = CoroutineStart.UNDISPATCHED) {
                    cache.get("episode") { started.complete(Unit); oldResult.await() }
                }
                started.await()
                cache.invalidate("episode")
                assertEquals("new", cache.get("episode") { "new" })
                oldResult.complete("old")
                assertEquals("old", current.await())
                assertEquals("new", cache.get("episode") { error("Old request must not replace refreshed cache") })
            }
        } finally { scope.cancel() }
    }

    @Test fun boundedCacheUsesLruAndExpiresWithClock() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val now = AtomicLong(0)
            val cache = SharedRequestCache<String, String>(scope, 2, 100, nowMs = now::get)
            assertEquals("a1", cache.get("a") { "a1" })
            assertEquals("b1", cache.get("b") { "b1" })
            assertEquals("a1", cache.get("a") { error("a should be cached") })
            cache.get("c") { "c1" }
            assertEquals("b2", cache.get("b") { "b2" })
            now.set(101)
            assertEquals("c2", cache.get("c") { "c2" })
        } finally { scope.cancel() }
    }

    @Test fun failedRequestCanRetryAndZeroTtlIsNotCached() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val cache = SharedRequestCache<String, String>(scope, 2, 100, valueTtlMs = { 0 })
            try {
                cache.get("episode") { error("failed") }
                fail("Failure must reach the caller")
            } catch (expected: IllegalStateException) { assertEquals("failed", expected.message) }
            assertEquals("first", cache.get("episode") { "first" })
            assertEquals("second", cache.get("episode") { "second" })
        } finally { scope.cancel() }
    }

    @Test fun requestTimeoutIsRecoverableButParentTimeoutRemainsCancellation() = runBlocking {
        try {
            withShortDramaRequestTimeout(10, "play") { awaitCancellation() }
            fail("Request must time out")
        } catch (expected: ShortDramaRequestTimeoutException) {
            assertTrue(currentCoroutineContext().isActive)
        }
        try {
            withTimeout(10) { withShortDramaRequestTimeout(1_000, "play") { awaitCancellation() } }
            fail("Parent must cancel")
        } catch (expected: TimeoutCancellationException) {
            assertTrue(currentCoroutineContext().isActive)
        }
        assertNull(withShortDramaRequestTimeout(100, "optional") { null })
    }
}
