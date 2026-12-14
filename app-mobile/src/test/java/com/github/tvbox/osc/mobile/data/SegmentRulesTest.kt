package com.github.tvbox.osc.mobile.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SegmentRulesTest {
    private val primary = JSONObject("""{"intro":[{"start_ms":228664,"end_ms":246511}]}""")
    private val secondary = JSONObject("""{"intro":{"start_ms":229000,"end_ms":247000}}""")

    @Test fun agreementPreservesColdOpen() {
        assertEquals(Segment("intro", 229000, 246511, true),
            segmentRules(primary, secondary, 3500000, false).single())
    }

    @Test fun explicitNegativeBlocksCountdown() {
        assertFalse(segmentRules(primary, JSONObject("""{"no_intro":true}"""), 3500000, false).single().auto)
        assertTrue(segmentRules(primary, null, 3500000, false).single().auto)
    }

    @Test fun missingPrimaryStillAllowsCountdown() {
        assertTrue(segmentRules(null, secondary, 3500000, false).single().auto)
    }

    @Test fun distantTimesDoNotTrigger() {
        secondary.getJSONObject("intro").put("start_ms", 10000).put("end_ms", 20000)
        assertTrue(segmentRules(primary, secondary, 3500000, false).isEmpty())
    }

    @Test fun disagreementIsManual() {
        secondary.getJSONObject("intro").put("start_ms", 235000)
        assertFalse(segmentRules(primary, secondary, 3500000, false).single().auto)
    }

    @Test fun invalidRangesIgnored() {
        val body = JSONObject("""{"intro":[{"start_ms":0,"end_ms":0},{"start_ms":-1,"end_ms":9000}]}""")
        assertTrue(segmentRules(body, secondary, 10000, false).isEmpty())
    }

    @Test fun overlappingKindsStayAvailable() {
        primary.put("recap", primary.getJSONArray("intro"))
        assertEquals(setOf("recap", "intro"),
            segmentRules(primary, secondary, 3500000, false).map { it.kind }.toSet())
    }

    @Test fun creditsRespectMovieAndBonus() {
        val credits = JSONObject("""{"credits":[{"start_ms":50000,"end_ms":null}]}""")
        assertEquals(Segment("credits", 50000, 60000, false),
            segmentRules(credits, null, 60000, true).single())
        assertEquals("next", segmentRules(credits, null, 60000, false).single().kind)
        val bonus = JSONObject("""{"post_credits":{"start_ms":55000}}""")
        assertEquals(Segment("bonus", 50000, 55000), segmentRules(credits, bonus, 60000, true).single())
    }

    @Test fun resumeAfterEndCredits() {
        val body = JSONObject("""{"outro":{"start_ms":50000,"end_ms":56000}}""")
        assertEquals(Segment("credits", 50000, 56000), segmentRules(null, body, 60000, false).single())
    }

    @Test fun fourKindsExposeRealLabels() {
        val body = JSONObject(
            """{"recap":[{"start_ms":0,"end_ms":10000}],"intro":[{"start_ms":10001,"end_ms":40000}],
               "preview":[{"start_ms":41000,"end_ms":50000}],"credits":[{"start_ms":51000,"end_ms":58000}]}"""
        )
        val parts = segmentRules(body, null, 62000, false)
        assertEquals(listOf("回顾", "片头", "预告", "片尾"), parts.map { it.label })
    }

    @Test fun secondarySuppliesPreview() {
        val body = JSONObject("""{"preview":{"start_ms":41000,"end_ms":49000}}""")
        assertEquals(Segment("preview", 41000, 49000), segmentRules(null, body, 60000, false).single())
    }
}
