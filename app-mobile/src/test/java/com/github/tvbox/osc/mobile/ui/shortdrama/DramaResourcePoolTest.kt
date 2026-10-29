package com.github.tvbox.osc.mobile.ui.shortdrama

import org.junit.Assert.*
import org.junit.Test

class DramaResourcePoolTest {
    private class Resource { var disposed = 0 }

    @Test fun promotionReusesWarmResourceAndKeepsTwoDecoderCeiling() {
        val pool = DramaResourcePool<String, Resource>(2) { it.disposed++ }
        val first = pool.acquire("first", true) { Resource() }!!
        val next = pool.acquire("next", false) { Resource() }!!
        assertSame(next, pool.acquire("next", true) { error("Warm decoder must be reused") })
        pool.acquire("third", false) {
            assertEquals("Evict before allocating the next decoder", 1, first.disposed)
            Resource()
        }
        assertEquals(0, next.disposed)
        assertEquals(2, pool.size)
        assertEquals(2, pool.peakSize)
    }

    @Test fun speculativeRequestCannotEvictForegroundOrDemoteItsLease() {
        val pool = DramaResourcePool<String, Resource>(1) { it.disposed++ }
        val current = pool.acquire("current", true) { Resource() }!!
        assertSame(current, pool.acquire("current", false) { error("Duplicate resource") })
        assertNull(pool.acquire("speculative", false) { error("Foreground must be protected") })
        assertEquals(0, current.disposed)
        pool.acquire("new current", true) { Resource() }
        assertEquals(1, current.disposed)
    }

    @Test fun releaseOfStaleResourceDoesNotDisposeItsReplacement() {
        val pool = DramaResourcePool<String, Resource>(2) { it.disposed++ }
        val old = pool.acquire("same", true) { Resource() }!!
        pool.release(old)
        val replacement = pool.acquire("same", true) { Resource() }!!
        pool.release(old)
        assertEquals(1, old.disposed)
        assertEquals(0, replacement.disposed)
        pool.clear()
        pool.clear()
        assertEquals(1, replacement.disposed)
        assertEquals(0, pool.size)
    }
}
