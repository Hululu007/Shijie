package com.github.tvbox.osc.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryPagingTest {

    @Test fun hugePageCountIsCapped() {
        assertEquals(9_999, pageCountOf(Int.MAX_VALUE, 1, false))
    }

    @Test fun emptyPageEndsPaging() {
        assertEquals(2, pageCountOf(Int.MAX_VALUE, 2, true))
    }

    @Test fun normalPageCountIsKept() {
        assertEquals(3, pageCountOf(3, 2, false))
    }

    @Test fun pageBeyondReportedCountStaysAtCurrentPage() {
        assertEquals(3, pageCountOf(1, 3, false))
    }

    @Test fun missingPageCountStopsAtFirstPage() {
        assertEquals(1, pageCountOf(0, 1, false))
    }

    @Test fun echoedPageStuckAtFirstStillAdvances() {
        assertEquals(2, loadedPageOf(1, 2))
    }

    @Test fun echoedPageAheadIsTrusted() {
        assertEquals(3, loadedPageOf(3, 2))
    }
}
