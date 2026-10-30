package com.github.tvbox.osc.mobile.ui.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.theme.AccentPresets
import com.github.tvbox.osc.mobile.ui.theme.CornerStyle
import com.github.tvbox.osc.mobile.ui.theme.DarkStyle
import com.github.tvbox.osc.mobile.ui.theme.FontScale
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.MotionSpeed
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeMode
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.accentTones
import com.github.tvbox.osc.mobile.ui.theme.parseHexColor
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import com.github.tvbox.osc.mobile.ui.theme.toHexColor
import com.github.tvbox.osc.mobile.ui.theme.toHsv

/** 设置页入口副标题：强调色名 · 外观模式 */
fun themeSubtitle(config: ThemeConfig): String {
    val accent = if (config.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        "壁纸取色"
    } else {
        AccentPresets.nameOf(config.accent) ?: config.accent.toHexColor()
    }
    return "$accent · ${config.mode.label}"
}

/**
 * 主题与外观：外观模式 / 强调色（快捷色 + 取色盘 + 壁纸取色）/ 背景染色 /
 * 字号 / 圆角 / 底栏文字 / 动画速度 / 触感 / 模块品牌色 / 主题代码导入导出。
 * 所有改动即时生效，顶部预览卡同步展示。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val config by ThemeState.config.collectAsStateWithLifecycle()
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicOn = config.dynamicColor && dynamicSupported

    var pickerInitial by remember { mutableStateOf<Int?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
            }
            Spacer(Modifier.width(4.dp))
            Text("主题与外观", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showReset = true }) { Text("恢复默认", color = scheme.primary) }
            Spacer(Modifier.width(8.dp))
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)
                .navigationBarsPadding(),
        ) {
            ThemePreviewCard()
            Spacer(Modifier.height(16.dp))

            ThemeSection("外观模式") {
                OptionRow(ThemeMode.entries, config.mode, { it.label }) { mode ->
                    ThemeState.update { it.copy(mode = mode) }
                }
                if (config.mode != ThemeMode.LIGHT) {
                    Spacer(Modifier.height(14.dp))
                    FieldLabel("深色底色", "纯黑更省电，适合 OLED 屏幕")
                    OptionRow(DarkStyle.entries, config.darkStyle, { it.label }) { style ->
                        ThemeState.update { it.copy(darkStyle = style) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            ThemeSection("强调色") {
                if (dynamicSupported) {
                    ToggleRow(
                        title = "跟随系统壁纸取色",
                        subtitle = "根据桌面壁纸自动生成强调色",
                        checked = config.dynamicColor,
                        onChange = { on -> ThemeState.update { it.copy(dynamicColor = on) } },
                    )
                    Spacer(Modifier.height(12.dp))
                }
                FlowRow(
                    Modifier.fillMaxWidth().alpha(if (dynamicOn) 0.45f else 1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AccentPresets.all.forEach { preset ->
                        Swatch(
                            color = Color(preset.argb),
                            label = preset.name,
                            selected = !dynamicOn && config.accent == preset.argb,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                ThemeState.setAccent(preset.argb)
                            },
                        )
                    }
                    PickerSwatch(onClick = { pickerInitial = config.accent })
                }
                if (config.customColors.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    FieldLabel("最近自定义", "长按可移除")
                    FlowRow(
                        Modifier.fillMaxWidth().alpha(if (dynamicOn) 0.45f else 1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        config.customColors.forEach { argb ->
                            Swatch(
                                color = Color(argb),
                                label = argb.toHexColor().removePrefix("#"),
                                selected = !dynamicOn && config.accent == argb,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ThemeState.setAccent(argb)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    ThemeState.update { it.copy(customColors = it.customColors - argb) }
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            ThemeSection("背景染色") {
                FieldLabel("让页面底色和卡片带上一点强调色", null)
                SliderWithValue(
                    value = config.tint,
                    label = if (config.tint <= 0f) "关闭" else "${(config.tint * 100).toInt()}%",
                    onChange = { v -> ThemeState.update { it.copy(tint = v) } },
                )
            }
            Spacer(Modifier.height(16.dp))

            ThemeSection("界面") {
                FieldLabel("字体大小", "叠加在系统字体大小之上；弹窗内的字号重启后同步")
                OptionRow(FontScale.entries, config.fontScale, { it.label }) { scale ->
                    ThemeState.update { it.copy(fontScale = scale) }
                }
                Spacer(Modifier.height(14.dp))
                FieldLabel("卡片圆角", "海报、列表卡片和底部导航栏")
                OptionRow(CornerStyle.entries, config.corner, { it.label }) { corner ->
                    ThemeState.update { it.copy(corner = corner) }
                }
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    title = "底部导航显示文字",
                    subtitle = "关闭后只显示图标",
                    checked = config.navLabels,
                    onChange = { on -> ThemeState.update { it.copy(navLabels = on) } },
                )
            }
            Spacer(Modifier.height(16.dp))

            ThemeSection("动效与反馈") {
                FieldLabel("界面切换动画", "页面、面板和标签页的切换速度")
                OptionRow(MotionSpeed.entries, config.motion, { it.label }) { speed ->
                    ThemeState.update { it.copy(motion = speed) }
                }
                Spacer(Modifier.height(10.dp))
                ToggleRow(
                    title = "触感反馈",
                    subtitle = "长按、切换分类等操作时轻微振动",
                    checked = config.haptics,
                    onChange = { on -> ThemeState.update { it.copy(haptics = on) } },
                )
            }
            Spacer(Modifier.height(16.dp))

            ThemeSection("模块配色") {
                ToggleRow(
                    title = "保留模块品牌色",
                    subtitle = "短剧使用红橙色、直播全屏面板使用蓝色；关闭后统一使用强调色",
                    checked = config.brandColors,
                    onChange = { on -> ThemeState.update { it.copy(brandColors = on) } },
                )
            }
            Spacer(Modifier.height(16.dp))

            ThemeSection("分享主题") {
                FieldLabel("把当前配置复制成主题代码发给别人，或导入别人的主题", null)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(ThemeState.exportCode()))
                            Toast.makeText(context, "主题代码已复制", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导出")
                    }
                    OutlinedButton(onClick = { showImport = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("导入")
                    }
                }
            }
        }
    }

    pickerInitial?.let { initial ->
        ColorPickerDialog(
            initial = initial,
            onDismiss = { pickerInitial = null },
            onConfirm = { argb ->
                pickerInitial = null
                ThemeState.setAccent(argb, remember = AccentPresets.nameOf(argb) == null)
            },
        )
    }

    if (showImport) {
        ImportThemeDialog(
            initial = clipboard.getText()?.text?.trim()?.takeIf { it.startsWith("{") }.orEmpty(),
            onDismiss = { showImport = false },
            onImport = { code ->
                if (ThemeState.importCode(code)) {
                    showImport = false
                    Toast.makeText(context, "已应用主题", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "主题代码无效", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            containerColor = scheme.surface,
            title = { Text("恢复默认外观", color = scheme.onSurface) },
            text = { Text("强调色、深浅模式和界面选项都会恢复默认，最近自定义的颜色会保留。", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    ThemeState.reset()
                }) { Text("恢复", color = scheme.primary) }
            },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text("取消") } },
        )
    }
}

/** 预览卡：海报、标签、按钮、开关、进度条和底栏，所有选项改动在这里即时可见 */
@Composable
private fun ThemePreviewCard() {
    val scheme = MaterialTheme.colorScheme
    val config = LocalThemeConfig.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Text("预览", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("正在热播", "新番", "纪录片").forEachIndexed { index, name ->
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.75f)
                            .clip(themedShape(8.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(scheme.primaryContainer, scheme.primary.copy(alpha = 0.55f + index * 0.15f)),
                                ),
                            ),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        if (index == 0) {
                            Text(
                                "更新至 12 集",
                                fontSize = 10.sp,
                                color = Color.White,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.4f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PreviewChip("全部", selected = true)
            PreviewChip("电影", selected = false)
            PreviewChip("剧集", selected = false)
            Spacer(Modifier.weight(1f))
            Switch(checked = true, onCheckedChange = null)
        }
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(progress = { 0.62f }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {}) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("立即播放")
            }
            Spacer(Modifier.width(12.dp))
            // 迷你底栏
            Row(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(themedShape(22.dp))
                    .background(scheme.surfaceVariant)
                    .border(1.dp, scheme.outlineVariant, themedShape(22.dp)),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(Icons.Rounded.Home to "首页", Icons.Rounded.Favorite to "收藏", Icons.Rounded.Settings to "设置")
                    .forEachIndexed { index, (icon, label) ->
                        val tint = if (index == 0) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.6f)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                            if (config.navLabels) {
                                Text(label, fontSize = 9.sp, lineHeight = 10.sp, color = tint)
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun PreviewChip(text: String, selected: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) scheme.primary else scheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

@Composable
private fun ThemeSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainer)
            .padding(16.dp),
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun FieldLabel(title: String, hint: String?) {
    val scheme = MaterialTheme.colorScheme
    Text(title, fontSize = 12.sp, color = scheme.onSurfaceVariant)
    if (hint != null) {
        Text(hint, fontSize = 11.sp, color = scheme.outline)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun <T> OptionRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val isSelected = option == selected
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHighest)
                    .then(if (isSelected) Modifier.border(1.5.dp, scheme.primary, shape) else Modifier)
                    .clickable {
                        if (!isSelected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(option)
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = scheme.onSurface)
            Text(subtitle, fontSize = 11.sp, color = scheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderWithValue(value: Float, label: String, onChange: (Float) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(value = value, onValueChange = onChange, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .width(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(scheme.primaryContainer.copy(alpha = 0.7f))
                .padding(vertical = 2.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Swatch(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .then(if (selected) Modifier.border(2.dp, scheme.onSurface, CircleShape) else Modifier)
                .padding(if (selected) 4.dp else 0.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    null,
                    tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 色盘入口：彩虹环 + 加号 */
@Composable
private fun PickerSwatch(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(HueStops)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(scheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "自定义颜色", tint = scheme.onSurface, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("自定义", fontSize = 10.sp, lineHeight = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

private val HueStops = listOf(
    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00), Color(0xFF00FFFF),
    Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
)

/**
 * 取色盘：饱和度/明度面板 + 色相条 + HEX 输入。下方展示这个颜色在浅色和深色模式下
 * 实际上屏的样子——太浅或太深的颜色会被自动调亮度保证文字可读。
 */
@Composable
private fun ColorPickerDialog(initial: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val start = remember(initial) { Color(initial).toHsv() }
    var hue by remember { mutableFloatStateOf(start.first) }
    var sat by remember { mutableFloatStateOf(start.second) }
    var value by remember { mutableFloatStateOf(start.third) }
    var hex by remember { mutableStateOf(initial.toHexColor()) }
    val color = Color.hsv(hue, sat, value)
    val tones = remember(color) { accentTones(color.toArgb()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        title = { Text("自定义强调色", color = scheme.onSurface) },
        text = {
            Column {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        .pointerInput(Unit) {
                            fun pick(p: Offset) {
                                sat = (p.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (p.y / size.height).coerceIn(0f, 1f)
                                hex = Color.hsv(hue, sat, value).toArgb().toHexColor()
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                pick(down.position)
                                down.consume()
                                drag(down.id) { change ->
                                    pick(change.position)
                                    change.consume()
                                }
                            }
                        }
                        .drawWithContent {
                            drawContent()
                            val center = Offset(sat * size.width, (1f - value) * size.height)
                            drawCircle(Color.Black.copy(alpha = 0.35f), radius = 11.dp.toPx(), center = center, style = Stroke(4.dp.toPx()))
                            drawCircle(Color.White, radius = 11.dp.toPx(), center = center, style = Stroke(2.5.dp.toPx()))
                        },
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.horizontalGradient(HueStops))
                        .pointerInput(Unit) {
                            fun pick(p: Offset) {
                                hue = (p.x / size.width).coerceIn(0f, 1f) * 360f
                                hex = Color.hsv(hue, sat, value).toArgb().toHexColor()
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                pick(down.position)
                                down.consume()
                                drag(down.id) { change ->
                                    pick(change.position)
                                    change.consume()
                                }
                            }
                        }
                        .drawWithContent {
                            drawContent()
                            val r = size.height / 2f
                            val x = (hue / 360f * size.width).coerceIn(r, size.width - r)
                            drawCircle(Color.hsv(hue, 1f, 1f), radius = r - 3.dp.toPx(), center = Offset(x, r))
                            drawCircle(Color.White, radius = r - 2.dp.toPx(), center = Offset(x, r), style = Stroke(2.5.dp.toPx()))
                        },
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(color)
                            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { text ->
                            hex = text.take(7)
                            val digits = text.trim().removePrefix("#")
                            if (digits.length == 6) {
                                parseHexColor(digits)?.let { argb ->
                                    val (h, s, v) = Color(argb).toHsv()
                                    hue = h
                                    sat = s
                                    value = v
                                }
                            }
                        },
                        singleLine = true,
                        label = { Text("HEX") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, color = scheme.onSurface),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text("实际效果（已按底色自动调整亮度）", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToneSample("浅色模式", Color.White, tones.light, tones.onLight, Modifier.weight(1f))
                    ToneSample("深色模式", Color(0xFF0D0D12), tones.dark, tones.onDark, Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(color.toArgb()) }) { Text("使用", color = scheme.primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ToneSample(label: String, canvas: Color, accent: Color, onAccent: Color, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(canvas)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Aa",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = onAccent,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(accent)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 11.sp, color = accent, maxLines = 1)
    }
}

@Composable
private fun ImportThemeDialog(initial: String, onDismiss: () -> Unit, onImport: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var code by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        title = { Text("导入主题", color = scheme.onSurface) },
        text = {
            Column {
                Text("粘贴别人分享的主题代码", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = scheme.onSurface),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(code) }, enabled = code.isNotBlank()) { Text("应用", color = scheme.primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
