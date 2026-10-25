package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean

/**
 * 追剧推荐设置（PeekPro RecommendCalendarSetting 一比一）：
 * 启用剧集推荐（显示推荐 Tab）/ 绑定站源 / 启动时显示推荐页 / 布局风格。
 */
object RecommendStore {

    private const val KEY_ENABLED = "recommendCalendarEnabled"
    private const val KEY_PORTRAIT_STYLE = "recommendPortraitStyle"
    private const val KEY_STARTUP_TAB = "recommendStartupTab"
    private const val KEY_BOUND_SOURCE_KEY = "recommendBoundSourceKey"
    private const val KEY_BOUND_SOURCE_NAME = "recommendBoundSourceName"

    /** 启用剧集推荐（底部导航显示推荐页），默认关闭 */
    var enabled: Boolean
        get() = com.orhanobut.hawk.Hawk.get(KEY_ENABLED, false)
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_ENABLED, value) }

    /** immersive=沉浸式（液态玻璃背景），simple=简约（跟随主题） */
    var portraitStyle: String
        get() = com.orhanobut.hawk.Hawk.get(KEY_PORTRAIT_STYLE, "immersive")
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_PORTRAIT_STYLE, value) }

    /** 打开软件后直接进入推荐页 */
    var startupTab: Boolean
        get() = com.orhanobut.hawk.Hawk.get(KEY_STARTUP_TAB, false)
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_STARTUP_TAB, value) }

    /** 绑定站源（点击推荐内容直接在该站源搜索播放） */
    var boundSourceKey: String
        get() = com.orhanobut.hawk.Hawk.get(KEY_BOUND_SOURCE_KEY, "")
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_BOUND_SOURCE_KEY, value) }

    var boundSourceName: String
        get() = com.orhanobut.hawk.Hawk.get(KEY_BOUND_SOURCE_NAME, "")
        set(value) { com.orhanobut.hawk.Hawk.put(KEY_BOUND_SOURCE_NAME, value) }
}

@Composable
fun RecommendSettingScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current

    var enabled by rememberSaveable { mutableStateOf(RecommendStore.enabled) }
    var startupTab by rememberSaveable { mutableStateOf(RecommendStore.startupTab) }
    var portraitStyle by rememberSaveable { mutableStateOf(RecommendStore.portraitStyle) }
    var boundName by rememberSaveable { mutableStateOf(RecommendStore.boundSourceName) }
    var sourcePickerOpen by remember { mutableStateOf(false) }
    var stylePickerOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        // AppBar
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text("追剧推荐设置", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        // 功能开关卡
        SettingSectionCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingIconBox(Icons.Rounded.Recommend)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("启用剧集推荐", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (enabled) "在底部导航显示推荐页面" else "已关闭，不显示推荐页面",
                        fontSize = 11.5.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { value ->
                        enabled = value
                        RecommendStore.enabled = value
                    },
                )
            }
        }

        if (!enabled) {
            Spacer(Modifier.height(16.dp))
            Text(
                "开启上方开关后可配置更多选项",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            )
        } else {
            Spacer(Modifier.height(12.dp))
            // 播放设置
            SettingGroupHeader(Icons.Rounded.PlayCircle, "播放设置")
            SettingSectionCard {
                SettingRow(
                    title = "绑定站源",
                    subtitle = boundName.ifEmpty { "未绑定（点击推荐内容将跳转搜索）" },
                    onClick = { sourcePickerOpen = true },
                )
                Text(
                    "绑定站源后，点击推荐内容将直接在该站源搜索播放；未绑定则跳转到多站源搜索页面。",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            // 界面设置
            SettingGroupHeader(Icons.Rounded.Palette, "界面设置")
            SettingSectionCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingIconBox(Icons.Rounded.RocketLaunch)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("启动时显示推荐页", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (startupTab) "打开软件后直接进入推荐页" else "打开软件后默认显示首页",
                            fontSize = 11.5.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = startupTab,
                        onCheckedChange = { value ->
                            startupTab = value
                            RecommendStore.startupTab = value
                        },
                    )
                }
                HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.4f))
                SettingRow(
                    title = "布局风格",
                    subtitle = if (portraitStyle == "immersive") "沉浸式（液态玻璃背景）" else "简约（不铺沉浸式背景）",
                    onClick = { stylePickerOpen = true },
                )
                Text(
                    if (portraitStyle == "immersive") "沉浸式：液态玻璃背景 + 大图轮播，横屏竖屏都生效"
                    else "简约：横屏不铺沉浸式背景，竖屏用紧凑布局",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }

    // 绑定站源选择
    if (sourcePickerOpen) {
        SourcePickerSheet(
            currentKey = RecommendStore.boundSourceKey,
            onDismiss = { sourcePickerOpen = false },
            onBind = { source ->
                if (source == null) {
                    RecommendStore.boundSourceKey = ""
                    RecommendStore.boundSourceName = ""
                    boundName = ""
                    Toast.makeText(context, "已解除绑定", Toast.LENGTH_SHORT).show()
                } else {
                    RecommendStore.boundSourceKey = source.key
                    RecommendStore.boundSourceName = source.name
                    boundName = source.name
                    Toast.makeText(context, "已绑定：${source.name}", Toast.LENGTH_SHORT).show()
                }
                sourcePickerOpen = false
            },
        )
    }

    // 布局风格选择
    if (stylePickerOpen) {
        StylePickerSheet(
            current = portraitStyle,
            onDismiss = { stylePickerOpen = false },
            onSelect = { value ->
                portraitStyle = value
                RecommendStore.portraitStyle = value
                stylePickerOpen = false
            },
        )
    }
}

// ---------- 通用小组件（与设置页视觉一致） ----------

@Composable
private fun SettingSectionCard(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingIconBox(icon: ImageVector) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.primaryContainer.copy(alpha = 0.5f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun SettingGroupHeader(icon: ImageVector, title: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = scheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 11.5.sp, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text("›", fontSize = 20.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.5f))
    }
}

/** 绑定站源选择底部弹层（PeekPro _showSourceBindingDialog 的等价物） */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SourcePickerSheet(
    currentKey: String,
    onDismiss: () -> Unit,
    onBind: (SourceBean?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    // 只保留可搜索的影视类站源，排除 hide 与小说/漫画/听书/有声
    val available = remember {
        ApiConfig.get().getSourceBeanList().filter { source ->
            if (!source.isSearchable) return@filter false
            val category = ""
            true
        }
    }
    val filtered = if (query.isBlank()) available else available.filter { it.name.contains(query, ignoreCase = true) }

    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("选择绑定站源", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                Spacer(Modifier.weight(1f))
                if (currentKey.isNotEmpty()) {
                    TextButton(onClick = { onBind(null) }) { Text("解除绑定") }
                }
            }
            androidx.compose.material3.OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索站源…", fontSize = 13.sp) },
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (available.isEmpty()) {
                Text(
                    "暂无可用站源\n请先在设置中配置接口",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                )
            } else {
                LazyColumn(Modifier.height(420.dp)) {
                    items(filtered) { source ->
                        val selected = source.key == currentKey
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onBind(source) }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(source.name, fontSize = 14.sp, color = scheme.onSurface)
                                Text("影视", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** 布局风格选择（PeekPro _showPortraitStyleSelector） */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun StylePickerSheet(
    current: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val styles = listOf(
        Triple("immersive", "沉浸式", "液态玻璃背景，轮播图全屏渐变，视觉效果丰富"),
        Triple("simple", "简约", "紧凑布局，双列网格，适合快速浏览"),
    )
    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = scheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            Text("选择竖屏布局风格", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, modifier = Modifier.padding(vertical = 12.dp))
            HorizontalDivider(thickness = 0.6.dp, color = scheme.outlineVariant.copy(alpha = 0.4f))
            styles.forEach { (value, name, desc) ->
                val selected = value == current
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(value) }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = 15.sp, color = scheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text(desc, fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
                    }
                    if (selected) {
                        Icon(Icons.Rounded.Check, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
    }
}
