package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/** 关于弹窗顶部要有项目主页入口 */
class AboutDialogProjectLinkTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun projectRowIsShownOnTop() {
        rule.setContent {
            AboutDialog(version = "1.1.3", onDismiss = {})
        }

        rule.onNodeWithText("项目主页").assertIsDisplayed()
        rule.onNodeWithText("源码、下载与更新日志").assertIsDisplayed()
        // 横屏弹窗正文会滚动，版本区在首屏之外，只确认还在
        rule.onNodeWithText("版本 1.1.3").assertExists()
    }
}
