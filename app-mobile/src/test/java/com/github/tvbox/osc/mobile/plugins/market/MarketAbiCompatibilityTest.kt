package com.github.tvbox.osc.mobile.plugins.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 市场 ABI 匹配的回归测试。
 *
 * 背景：build-plugin-market.ps1 曾把 universal 本体的 abi 写成 arm64-v8a，
 * 32 位设备（deviceAbis 只有 armeabi-v7a）因此匹配不到任何本体版本。
 * 这里把匹配规则钉死，避免以后再出现「32 位拿不到本体」。
 */
class MarketAbiCompatibilityTest {

    private fun version(
        abi: String,
        version: String = "1.0.0",
        minSdk: Int = 26,
        versionCode: Long? = null,
    ) = MarketVersion(
        version = version,
        abi = abi,
        url = "https://example.com/$abi.pkg",
        size = 1024,
        sha256 = "0".repeat(64),
        minSdk = minSdk,
        versionCode = versionCode,
    )

    private fun state(
        entry: MarketEntry,
        supportedAbis: List<String>,
        deviceAbis: List<String>,
        sdkInt: Int = 30,
        hostVersionCode: Long = 0,
    ) = PluginMarketState(
        catalog = MarketCatalog(name = "t", entries = listOf(entry)),
        hostVersion = "1.0.0",
        hostVersionCode = hostVersionCode,
        supportedAbis = supportedAbis,
        deviceAbis = deviceAbis,
        sdkInt = sdkInt,
    )

    private fun hostEntry(abi: String, minSdk: Int = 26) = MarketEntry(
        id = "host",
        name = "本体",
        kind = "host",
        versions = listOf(version(abi, minSdk = minSdk)),
    )

    private fun pluginEntry(abi: String) = MarketEntry(
        id = "ui",
        name = "界面",
        kind = "plugin",
        versions = listOf(version(abi)),
    )

    @Test
    fun universalHostFitsPureArmeabiDevice() {
        val entry = hostEntry("universal")
        val s = state(entry, supportedAbis = listOf("armeabi-v7a", "armeabi"), deviceAbis = listOf("armeabi-v7a", "armeabi"))
        assertNull(s.compatibility(entry.versions.single()))
    }

    @Test
    fun arm64HostDoesNotFitPureArmeabiDevice() {
        // 修复前的目录形态：universal APK 被标成 arm64-v8a
        val entry = hostEntry("arm64-v8a")
        val s = state(entry, supportedAbis = listOf("armeabi-v7a", "armeabi"), deviceAbis = listOf("armeabi-v7a", "armeabi"))
        assertEquals("与当前设备架构不匹配", s.compatibility(entry.versions.single()))
    }

    @Test
    fun universalHostFitsArm64Device() {
        val entry = hostEntry("universal")
        val s = state(entry, supportedAbis = listOf("arm64-v8a"), deviceAbis = listOf("arm64-v8a", "armeabi-v7a"))
        assertNull(s.compatibility(entry.versions.single()))
    }

    @Test
    fun pluginMatchesRunningProcessNotDeviceAbis() {
        // 64 位设备跑 32 位进程时，只有 armeabi-v7a 的插件才可用
        val entry = pluginEntry("arm64-v8a")
        val s = state(entry, supportedAbis = listOf("armeabi-v7a"), deviceAbis = listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("与当前设备架构不匹配", s.compatibility(entry.versions.single()))
    }

    @Test
    fun hostBelowMinSdkReportsAndroidVersion() {
        val entry = hostEntry("universal", minSdk = 26)
        val s = state(entry, supportedAbis = listOf("armeabi-v7a"), deviceAbis = listOf("armeabi-v7a"), sdkInt = 25)
        assertEquals("需要 Android API 26 或更高版本", s.compatibility(entry.versions.single()))
    }

    @Test
    fun updatesPickUniversalHostOn32BitDevice() {
        val entry = hostEntry("universal")
        val s = state(entry, supportedAbis = listOf("armeabi-v7a"), deviceAbis = listOf("armeabi-v7a"))
            .copy(installedVersions = emptyMap(), hostVersion = "0.9.0")
        // 本体更新按 deviceAbis 过滤，universal 必须命中
        assertEquals(listOf("host"), s.updates.map { it.entryId })
    }
}
