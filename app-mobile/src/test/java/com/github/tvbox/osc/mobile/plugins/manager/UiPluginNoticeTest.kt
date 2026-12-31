package com.github.tvbox.osc.mobile.plugins.manager

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 兜底页把「界面插件为什么没起来」说清楚：有被拒原因就用原因原文，没有就说没装。
 * 这条判据很窄但很关键——文案写错就等于用户只看到一棵文件树。
 */
class UiPluginNoticeTest {
    @Test
    fun rejectionReasonIsShownVerbatim() {
        assertEquals(
            "此插件接口版本不受本体支持",
            uiPluginNoticeReason(mapOf("ui" to "此插件接口版本不受本体支持")),
        )
    }

    @Test
    fun rejectionReasonIsTrimmed() {
        assertEquals(
            "插件缺少本体需要的接口，请更新此插件",
            uiPluginNoticeReason(mapOf("ui" to "  插件缺少本体需要的接口，请更新此插件 \n")),
        )
    }

    @Test
    fun missingUiFallsBackToInstallHint() {
        assertEquals("尚未安装界面插件", uiPluginNoticeReason(emptyMap()))
    }

    @Test
    fun blankReasonFallsBackToInstallHint() {
        assertEquals("尚未安装界面插件", uiPluginNoticeReason(mapOf("ui" to "   ")))
    }

    @Test
    fun otherPluginFailuresDoNotLeakIntoTheUiNotice() {
        assertEquals(
            "尚未安装界面插件",
            uiPluginNoticeReason(mapOf("ijk" to "IJK 准备失败：IOException")),
        )
    }

    /** 截断包实测抛的就是这句英文（1.0.52 真机复验拿到的原文）。 */
    @Test
    fun engineEnglishReasonGetsAChineseShellButKeepsTheEvidence() {
        assertEquals(
            "界面插件加载失败（zip END header not found）。请到插件市场重新下载安装",
            uiPluginNoticeReason(mapOf("ui" to "zip END header not found")),
        )
    }
}
