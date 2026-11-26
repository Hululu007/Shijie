package com.github.tvbox.osc.mobile.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OAuthCallbackLinksTest {
    private val callback = "https://ingriddaleusag-dotcom.github.io/Koreplay-site/trakt/callback/"

    @Test fun routesProductionCallbackWithoutChangingEncodedOAuthParameters() {
        assertEquals(
            "koreplay://trakt/callback?code=a%2Bb%3D&state=kr.abc-123",
            OAuthCallbackLinks.route("$callback?code=a%2Bb%3D&state=kr.abc-123", "koreplay"),
        )
    }

    @Test fun routesCancellationAndKeepsDevelopmentSchemeWorking() {
        assertEquals(
            "koreplay-debug://trakt/callback?error=access_denied&state=kd.test",
            OAuthCallbackLinks.route("$callback?error=access_denied&state=kd.test", "koreplay-debug"),
        )
        val custom = "koreplay://trakt/callback?code=test&state=kr.test"
        assertEquals(custom, OAuthCallbackLinks.route(custom, "koreplay"))
        assertNull(OAuthCallbackLinks.route(custom, "koreplay-debug"))
    }

    @Test fun rejectsOtherOriginsPathsAndMalformedUrls() {
        val rejected = listOf(
            callback.replace("https://", "http://"),
            callback.replace(".github.io", ".github.io.evil.example"),
            callback.replace(".github.io", ".github.io:8443"),
            callback.replace("https://", "https://attacker@"),
            callback.replace("/Koreplay-site/", "/Other-site/"),
            callback + "extra",
            callback.removeSuffix("/"),
            callback.replace("callback/", "%63allback/"),
            callback + "?code=%zz",
        )
        rejected.forEach { assertNull(it, OAuthCallbackLinks.route(it, "koreplay")) }
    }
}
