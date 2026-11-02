package com.github.tvbox.osc.mobile.data.shortdrama

import org.junit.Assert.assertEquals
import org.junit.Test

class DramaDanmakuExtensionTest {

    @Test fun inlineXmlIsReturnedAsIs() {
        val xml = "<i><d p=\"1.5,1,25,16777215\">这一集好短</d></i>"
        assertEquals(xml, ShortDramaRepository.danmakuText(xml))
    }

    @Test fun jsonAliasesAreAccepted() {
        for (key in listOf("danmaku", "danmu", "url", "xml")) {
            assertEquals("https://example.com/a.xml", ShortDramaRepository.danmakuText("""{"$key":"https://example.com/a.xml"}"""))
        }
    }

    @Test fun firstNonBlankAliasWins() {
        assertEquals("inline", ShortDramaRepository.danmakuText("""{"danmaku":"","danmu":"inline"}"""))
    }

    @Test fun htmlAndGarbageAreDropped() {
        assertEquals("", ShortDramaRepository.danmakuText("<!DOCTYPE html><html><body>404</body></html>"))
        assertEquals("", ShortDramaRepository.danmakuText("not json"))
        assertEquals("", ShortDramaRepository.danmakuText("""{"list":[]}"""))
        assertEquals("", ShortDramaRepository.danmakuText("""{"danmaku":"  "}"""))
    }
}
