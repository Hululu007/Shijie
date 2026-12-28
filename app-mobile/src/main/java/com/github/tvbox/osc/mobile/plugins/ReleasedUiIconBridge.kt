package com.github.tvbox.osc.mobile.plugins

import androidx.annotation.Keep
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 已发布 ui 插件（1.0.18）仍然从本体取这几个 material 图标类。3b 把阅读 UI 换成上游版本后，
 * 本体内不再引用它们，R8 整包裁剪会连类一起删掉，老 ui 升到新本体就会缺必需二进制接口，
 * 发布门禁 check_installed_ui 会拦下来（这是它该拦的：符号真没了）。
 *
 * 这里只做可达性锚点，函数永不调用。刻意不用 proguard 的 -keep 整类：-keep 会把图标 facade
 * 固定成 public final（0x11），而 R8 正常裁剪这些只有静态成员的 facade 时产出的是
 * public abstract（0x401），老包导入清单记的是后者，形状对不上照样判不兼容。
 *
 * 以后有新 UI 版本退役图标，按发布门禁报出的缺口往这里补一行即可。
 */
@Keep
internal fun releasedUiIconBridge(): List<ImageVector> = listOf(
    Icons.AutoMirrored.Outlined.ArrowBack,
    Icons.Filled.Bookmark,
    Icons.Filled.Pause,
    Icons.Filled.PlayArrow,
    Icons.Outlined.Check,
    Icons.Outlined.ChevronLeft,
    Icons.Outlined.ChevronRight,
    Icons.Outlined.Close,
    Icons.Outlined.FilterAlt,
)
