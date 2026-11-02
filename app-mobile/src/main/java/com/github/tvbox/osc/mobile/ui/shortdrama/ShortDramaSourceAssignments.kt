package com.github.tvbox.osc.mobile.ui.shortdrama

import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsFootnote
import com.github.tvbox.osc.mobile.ui.settings.SettingsGroupTitle
import com.github.tvbox.osc.mobile.ui.settings.SettingsIntro
import com.github.tvbox.osc.mobile.ui.settings.SettingsRow
import com.github.tvbox.osc.mobile.ui.settings.SettingsTextField
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopAction
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopBar
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.settings.settingsGroupItem

/**
 * 设置 → 短剧源归类：自动识别的源只读展示，其余源可勾选手动加入。
 * 背景和壁纸配色由 MobileRoot 的 WallpaperBackground 提供。
 */
@Composable
fun ShortDramaSourceAssignments(onBack: () -> Unit) {
    val revision by ShortDramaRepository.sourceRevision.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(revision) { ShortDramaRepository.allSources() }
    val selected = remember(revision) { ShortDramaRepository.sources().map { it.key }.toSet() }
    val automatic = remember(all) { all.filter(ShortDramaRepository::isAutomatic) }
    val manual = remember(all) { all.filterNot(ShortDramaRepository::isAutomatic) }
    val manualCount = manual.count { it.key in selected }
    val keyword = query.trim()
    val visibleAutomatic = automatic.filter { keyword.isEmpty() || it.name.contains(keyword, ignoreCase = true) }
    val visibleManual = manual.filter { keyword.isEmpty() || it.name.contains(keyword, ignoreCase = true) }
    val wallpaper by WallpaperStore.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    // 浅色普通页明确声明深色图标；深色主题、壁纸文字模式使用各自对应的图标亮度
    SystemBarIconClaim(lightIcons = if (wallpaper.isActive) wallpaper.useLightText else scheme.background.isDarkTone())

    // 横屏/平板：让开挖孔，整页限宽居中
    Column(Modifier.fillMaxSize().adaptivePage().imePadding()) {
        SettingsTopBar(title = "短剧源归类", onBack = onBack) {
            SettingsTopAction("重置手动", onClick = { ShortDramaRepository.clearManual() }, enabled = manualCount > 0)
        }
        SettingsTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索站源",
            leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } }
            } else {
                null
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
        ) {
            item(key = "summary") {
                SettingsIntro(
                    "已归类 ${selected.size} 个源（自动 ${automatic.size} · 手动 $manualCount）。" +
                        "源声明为短剧（category 或 genre）或名称含 [短] 时自动归类，其它源可手动加入；只对当前接口生效。",
                )
            }
            if (visibleAutomatic.isNotEmpty()) {
                item(key = "automatic") { SettingsGroupTitle("自动归类 · ${visibleAutomatic.size}") }
                itemsIndexed(visibleAutomatic, key = { _, it -> "automatic:${it.key}" }) { index, source ->
                    AssignmentRow(
                        source = source,
                        selected = true,
                        automatic = true,
                        first = index == 0,
                        last = index == visibleAutomatic.lastIndex,
                    ) {}
                }
                item(key = "automatic-foot") { SettingsFootnote("由源自身识别，始终保留") }
            }
            if (visibleManual.isNotEmpty()) {
                item(key = "manual") { SettingsGroupTitle("手动归类 · ${visibleManual.size}") }
                itemsIndexed(visibleManual, key = { _, it -> "manual:${it.key}" }) { index, source ->
                    AssignmentRow(
                        source = source,
                        selected = source.key in selected,
                        automatic = false,
                        first = index == 0,
                        last = index == visibleManual.lastIndex,
                    ) { ShortDramaRepository.setManual(source, it) }
                }
            }
            if (visibleAutomatic.isEmpty() && visibleManual.isEmpty()) {
                item(key = "empty") {
                    if (all.isEmpty()) {
                        SettingsEmpty(Icons.Rounded.VideoLibrary, "当前接口暂无可归类的源")
                    } else {
                        SettingsEmpty(Icons.Rounded.Search, "没有匹配的站源", action = "清空搜索", onAction = { query = "" })
                    }
                }
            }
        }
    }
}

@Composable
private fun AssignmentRow(
    source: SourceBean,
    selected: Boolean,
    automatic: Boolean,
    first: Boolean,
    last: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    SettingsRow(
        title = source.name,
        subtitle = if (automatic) "自动归类" else if (selected) "已加入短剧" else "点击加入短剧",
        divider = !last,
        modifier = Modifier.fillMaxWidth().settingsGroupItem(first, last),
        onClick = if (automatic) null else ({ onCheckedChange(!selected) }),
        trailing = {
            if (automatic) {
                Icon(Icons.Rounded.CheckCircle, "已自动归类", tint = accent, modifier = Modifier.size(22.dp))
            } else {
                Checkbox(
                    checked = selected,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = accent,
                        // 壁纸上强调色就是壁纸文字色（纯白或纯黑），勾按亮度取反
                        checkmarkColor = when {
                            accent == scheme.primary -> scheme.onPrimary
                            accent.luminance() > 0.5f -> Color.Black
                            else -> Color.White
                        },
                        uncheckedColor = scheme.onSurfaceVariant,
                    ),
                )
            }
        },
    )
}
