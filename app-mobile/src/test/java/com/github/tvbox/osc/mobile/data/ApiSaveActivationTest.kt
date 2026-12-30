package com.github.tvbox.osc.mobile.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R16 口径：新增接口默认只进列表，不抢当前接口；编辑当前接口才必须切换。 */
class ApiSaveActivationTest {

    private fun line(name: String, url: String) =
        ApiLine(name = name, url = url, raw = "$name\t$url")

    @Test
    fun newLine_withExistingActiveLine_doesNotSwitch() {
        assertFalse(
            shouldActivateOnSave(
                original = null,
                activeUrl = "http://192.168.0.124:3011/tvbox/api.php/provide/vod",
                targetUrl = "http://192.168.0.124:3011/tvbox/probe.json",
            ),
        )
    }

    @Test
    fun newLine_withoutActiveLine_switches() {
        assertTrue(shouldActivateOnSave(original = null, activeUrl = "", targetUrl = "http://x/api.json"))
        assertTrue(shouldActivateOnSave(original = null, activeUrl = "   ", targetUrl = "http://x/api.json"))
    }

    @Test
    fun editingActiveLine_switchesEvenWhenUrlChanges() {
        val active = "http://192.168.0.124:3011/tvbox/api.php/provide/vod"
        assertTrue(
            shouldActivateOnSave(
                original = line("猫源V3", active),
                activeUrl = active,
                targetUrl = "http://192.168.0.124:3011/tvbox/api2.php/provide/vod",
            ),
        )
    }

    @Test
    fun editingBackupLine_doesNotTouchCurrentLine() {
        val active = "http://192.168.0.124:3011/tvbox/api.php/provide/vod"
        assertFalse(
            shouldActivateOnSave(
                original = line("备用", "https://9280.kstore.vip/cat/index.js.md5"),
                activeUrl = active,
                targetUrl = "https://9280.kstore.vip/cat/index2.js.md5",
            ),
        )
    }
}
