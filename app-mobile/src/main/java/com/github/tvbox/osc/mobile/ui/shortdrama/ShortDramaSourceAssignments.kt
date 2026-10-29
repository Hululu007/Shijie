package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperCardBorder

/** 普通设置路由，由 MobileRoot 的 WallpaperBackground 提供背景和壁纸配色。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortDramaSourceAssignments(onBack: () -> Unit) {
    val revision by ShortDramaRepository.sourceRevision.collectAsStateWithLifecycle()
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(revision) { ShortDramaRepository.allSources() }
    val selected = remember(revision) { ShortDramaRepository.sources().map { it.key }.toSet() }
    val automatic = remember(all) { all.filter(ShortDramaRepository::isAutomatic) }
    val manual = remember(all) { all.filterNot(ShortDramaRepository::isAutomatic) }
    val manualCount = manual.count { it.key in selected }
    val keyword = query.trim()
    val visibleAutomatic = automatic.filter { keyword.isEmpty() || it.name.contains(keyword, ignoreCase = true) }
    val visibleManual = manual.filter { keyword.isEmpty() || it.name.contains(keyword, ignoreCase = true) }
    val accent = if (wallpaper.isActive) scheme.onSurface else scheme.primary
    val checkmark = if (wallpaper.isActive) {
        if (wallpaper.useLightText) Color.Black else Color.White
    } else scheme.onPrimary
    val cardBorder = wallpaperCardBorder()

    // 浅色普通页明确声明深色图标；深色主题、壁纸文字模式使用各自对应的图标亮度。
    // 页面和声明都在 Activity 中，退出时自动释放，不再遗漏 Dialog 的独立 Window。
    SystemBarIconClaim(lightIcons = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isDarkTone())

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = scheme.onSurface,
        topBar = {
            TopAppBar(
                title = { Text("短剧源归类", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                },
                actions = {
                    TextButton(
                        onClick = { ShortDramaRepository.clearManual() },
                        enabled = manualCount > 0,
                        colors = ButtonDefaults.textButtonColors(contentColor = accent, disabledContentColor = scheme.onSurface.copy(alpha = .38f)),
                    ) { Text("重置手动") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    titleContentColor = scheme.onSurface,
                    navigationIconContentColor = scheme.onSurface,
                    actionIconContentColor = scheme.onSurface,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索站源") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } }
                } else null,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = scheme.onSurface,
                    unfocusedTextColor = scheme.onSurface,
                    cursorColor = accent,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = scheme.outlineVariant,
                    focusedLeadingIconColor = scheme.onSurfaceVariant,
                    unfocusedLeadingIconColor = scheme.onSurfaceVariant,
                    focusedTrailingIconColor = scheme.onSurfaceVariant,
                    unfocusedTrailingIconColor = scheme.onSurfaceVariant,
                    focusedPlaceholderColor = scheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = scheme.onSurfaceVariant,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "summary") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
                        Text("已归类 ${selected.size} 个源", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "自动 ${automatic.size} 个 · 手动 $manualCount 个",
                            fontSize = 12.sp, color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "源声明为短剧或名称含 [短] 时自动归类；其它源可手动加入。设置仅对当前接口生效。",
                            fontSize = 13.sp, lineHeight = 19.sp, color = scheme.onSurfaceVariant,
                        )
                    }
                }
                if (visibleAutomatic.isNotEmpty()) {
                    item(key = "automatic") { AssignmentSection("自动归类", "由源识别，自动保留", visibleAutomatic.size) }
                    items(visibleAutomatic, key = { "automatic:${it.key}" }) { source ->
                        AssignmentRow(source, selected = true, automatic = true, accent = accent, checkmark = checkmark, border = cardBorder) {}
                    }
                }
                if (visibleManual.isNotEmpty()) {
                    item(key = "manual") { AssignmentSection("手动归类", "选择要加入短剧的源", visibleManual.size) }
                    items(visibleManual, key = { "manual:${it.key}" }) { source ->
                        AssignmentRow(source, source.key in selected, automatic = false, accent = accent, checkmark = checkmark, border = cardBorder) {
                            ShortDramaRepository.setManual(source, it)
                        }
                    }
                }
                if (visibleAutomatic.isEmpty() && visibleManual.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Rounded.Search, null, Modifier.size(32.dp), tint = scheme.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            Text(if (all.isEmpty()) "当前接口暂无可归类的源" else "没有匹配的站源", color = scheme.onSurfaceVariant)
                            if (query.isNotEmpty()) {
                                TextButton(onClick = { query = "" }, colors = ButtonDefaults.textButtonColors(contentColor = accent)) { Text("清空搜索") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssignmentSection(title: String, subtitle: String, count: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 12.sp, color = scheme.onSurfaceVariant)
        }
        Text("$count 个", fontSize = 12.sp, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun AssignmentRow(
    source: SourceBean,
    selected: Boolean,
    automatic: Boolean,
    accent: Color,
    checkmark: Color,
    border: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(scheme.surfaceContainer)
            .border(1.dp, border, shape)
            .then(if (automatic) Modifier else Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = onCheckedChange))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(source.name, fontSize = 15.sp, color = scheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                if (automatic) "自动归类" else if (selected) "已加入短剧" else "点击加入短剧",
                fontSize = 12.sp, color = scheme.onSurfaceVariant,
            )
        }
        if (automatic) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.CheckCircle, "已自动归类", tint = accent, modifier = Modifier.size(24.dp))
            }
        } else {
            Checkbox(
                checked = selected, onCheckedChange = null,
                colors = CheckboxDefaults.colors(checkedColor = accent, checkmarkColor = checkmark, uncheckedColor = scheme.onSurfaceVariant),
                modifier = Modifier.size(48.dp),
            )
        }
    }
}
