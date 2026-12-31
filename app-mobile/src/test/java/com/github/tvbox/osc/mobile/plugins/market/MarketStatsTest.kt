package com.github.tvbox.osc.mobile.plugins.market

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarketStatsTest {
    // 夹具用中性地址：只作为 parseMarketCatalog 的相对链接基准，不指向任何真实服务。
    private val sampleCatalogSource = "https://example.com/market/catalog.json"

    private fun minimalCatalogJson(statsEndpointField: String?): String {
        val extra = if (statsEndpointField != null) """"statsEndpoint": $statsEndpointField,""" else ""
        return """
            {
              "schemaVersion": 1,
              "name": "Shijie Market",
              $extra
              "entries": [
                {
                  "id": "ui",
                  "name": "UI",
                  "kind": "plugin",
                  "versions": [
                    {
                      "version": "1.0.0",
                      "abi": "arm64-v8a",
                      "url": "./packages/ui/1.0.0/arm64-v8a/ui.koreplugin",
                      "size": 1024,
                      "sha256": "${"a".repeat(64)}"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
    }

    @Test
    fun parsesValidHttpsStatsEndpoint() {
        val catalog = parseMarketCatalog(
            minimalCatalogJson(""""https://stats.example.com/hit""""),
            sampleCatalogSource,
        )
        assertEquals("https://stats.example.com/hit", catalog.statsEndpoint)
    }

    @Test
    fun ignoresMissingHttpOrMalformedStatsEndpointWithoutBreakingCatalog() {
        assertEquals("", parseMarketCatalog(minimalCatalogJson(null), sampleCatalogSource).statsEndpoint)
        assertEquals("", parseMarketCatalog(minimalCatalogJson(""""http://insecure.example.com/hit""""), sampleCatalogSource).statsEndpoint)
        assertEquals("", parseMarketCatalog(minimalCatalogJson(""""not a url://bad""""), sampleCatalogSource).statsEndpoint)
    }

    @Test
    fun reportDownloadPostsMinimalAnonymousPayloadAndSkipsNonHttps() {
        var capturedRequest: Request? = null
        val fakeFactory = Call.Factory { request ->
            capturedRequest = request
            object : Call {
                override fun request(): Request = request
                override fun execute(): Response = throw UnsupportedOperationException()
                override fun enqueue(responseCallback: Callback) {
                    val response = Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ResponseBody.create(null, """{"ok":true}"""))
                        .build()
                    responseCallback.onResponse(this, response)
                }
                override fun cancel() = Unit
                override fun isExecuted(): Boolean = true
                override fun isCanceled(): Boolean = false
                override fun timeout() = okio.Timeout.NONE
                override fun clone(): Call = this
            }
        }

        val network = MarketNetwork(statsCalls = fakeFactory)
        val entry = MarketEntry(id = "ui", name = "UI", kind = "plugin")
        val version = MarketVersion(
            version = "1.2.3",
            abi = "arm64-v8a",
            url = "https://example.com/ui.koreplugin",
            size = 1024,
            sha256 = "a".repeat(64),
        )

        network.reportDownload("", entry, version)
        assertNull(capturedRequest)

        network.reportDownload("http://insecure.example.com/hit", entry, version)
        assertNull(capturedRequest)

        network.reportDownload("https://stats.example.com/hit", entry, version)
        val request = capturedRequest!!
        assertEquals("POST", request.method())
        assertEquals("https://stats.example.com/hit", request.url().toString())
        val buffer = Buffer()
        request.body()!!.writeTo(buffer)
        val json = JSONObject(buffer.readUtf8())
        assertEquals("ui", json.getString("id"))
        assertEquals("plugin", json.getString("kind"))
        assertEquals("1.2.3", json.getString("version"))
        assertEquals("arm64-v8a", json.getString("abi"))
        assertEquals(4, json.length())
    }
}
