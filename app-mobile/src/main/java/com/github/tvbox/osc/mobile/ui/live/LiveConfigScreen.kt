package com.github.tvbox.osc.mobile.ui.live

import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.data.live.LiveConfigEntry
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.settings.SettingsBadge
import com.github.tvbox.osc.mobile.ui.settings.SettingsDivider
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsIntro
import com.github.tvbox.osc.mobile.ui.settings.SettingsSurface
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopBar
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopIcon
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.settings.settingsIdleFill
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.util.OkGoHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/** 直播配置页（PeekPro T4IptvConfigPage）：增删改、设为当前、JSON 子配置 */
@Composable
fun LiveConfigScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val configs by LiveConfigStore.configs.collectAsStateWithLifecycle()
    val currentId by LiveConfigStore.currentId.collectAsStateWithLifecycle()
    val variantIndexes by LiveConfigStore.variantIndexes.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LiveConfigEntry?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<LiveConfigEntry?>(null) }
    val expanded = remember { mutableStateOf(setOf<String>()) }

    // 横屏/平板：让开挖孔，整页限宽居中
    Column(Modifier.fillMaxSize().adaptivePage()) {
        SettingsTopBar(title = "直播配置", onBack = onBack) {
            SettingsTopIcon(Icons.Rounded.Add, "添加直播源") {
                editing = null
                showEditor = true
            }
        }

        if (configs.isEmpty()) {
            SettingsEmpty(
                icon = Icons.Rounded.LiveTv,
                title = "暂无直播配置",
                detail = "支持 TVBox 直播 JSON、m3u / txt 订阅和本地文件",
                action = "添加直播源",
                onAction = {
                    editing = null
                    showEditor = true
                },
                modifier = Modifier.padding(top = 60.dp),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    SettingsIntro("点一下即可切换为当前直播源。支持 TVBox 直播 JSON（含 lives 子配置）、m3u / txt 订阅和本地文件。")
                }
                items(configs, key = { it.id }) { entry ->
                    val isCurrent = entry.id == currentId
                    ConfigCard(
                        entry = entry,
                        current = isCurrent,
                        variantIndex = variantIndexes[entry.url] ?: LiveConfigStore.variantIndex(entry),
                        expanded = entry.id in expanded.value,
                        onClick = {
                            if (!isCurrent) {
                                LiveConfigStore.setCurrent(entry.id)
                                Toast.makeText(context, "已切换到「${entry.name}」", Toast.LENGTH_SHORT).show()
                            }
                            if (entry.variants.size > 1) expanded.value = expanded.value + entry.id
                        },
                        onToggleExpand = {
                            expanded.value = if (entry.id in expanded.value) expanded.value - entry.id else expanded.value + entry.id
                        },
                        onVariant = { index ->
                            LiveConfigStore.setVariantIndex(entry, index)
                            LiveConfigStore.setCurrent(entry.id)
                            Toast.makeText(context, "已切换到「${entry.name} · ${entry.variants[index]}」", Toast.LENGTH_SHORT).show()
                        },
                        onEdit = {
                            editing = entry
                            showEditor = true
                        },
                        onCopy = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                                ?.setPrimaryClip(ClipData.newPlainText("live", entry.url))
                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = { deleting = entry },
                    )
                }
            }
        }
    }

    if (showEditor) {
        LiveConfigEditor(
            original = editing,
            onDismiss = { showEditor = false },
            onSave = { entry, isNew ->
                val first = LiveConfigStore.configs.value.isEmpty()
                LiveConfigStore.upsert(entry)
                if (isNew) LiveConfigStore.setCurrent(entry.id)
                showEditor = false
                Toast.makeText(context, if (isNew) "已添加直播源" else "已更新直播源", Toast.LENGTH_SHORT).show()
                // 第一个源添加完直接去频道页看；之后的增改留在本页继续管理
                if (first) onSaved()
            },
        )
    }
    deleting?.let { entry ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { deleting = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("删除直播源") },
                text = { Text("确定要删除「${entry.name}」吗？") },
                confirmButton = {
                    TextButton(onClick = {
                        LiveConfigStore.delete(entry.id)
                        deleting = null
                        Toast.makeText(context, "已删除直播源", Toast.LENGTH_SHORT).show()
                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun ConfigCard(
    entry: LiveConfigEntry,
    current: Boolean,
    variantIndex: Int,
    expanded: Boolean,
    onClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onVariant: (Int) -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val hasVariants = entry.variants.size > 1
    val accent = settingsAccent()
    SettingsSurface(selected = current) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 14.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (entry.isLocal) SettingsTint.Amber else SettingsTint.Red),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (entry.isLocal) Icons.Rounded.Folder else Icons.Rounded.Language,
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.name,
                        color = scheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (current) {
                        Spacer(Modifier.width(8.dp))
                        SettingsBadge("使用中")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        if (entry.fromApi) append("接口自带 · ")
                        append(if (entry.isLocal) "本地文件" else "在线链接")
                        if (entry.formatTag != "AUTO") append(" · ${entry.formatTag}")
                        if (hasVariants) {
                            append(" · ${entry.variants.size} 个子配置")
                            if (current) entry.variants.getOrNull(variantIndex)?.let { append(" · $it") }
                        }
                    },
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    displayUrl(entry.url),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            if (hasVariants) {
                IconButton(onClick = onToggleExpand) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        if (expanded) "收起子配置" else "展开子配置",
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, "更多", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                BaseThemeOverlay {
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("编辑") }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text("复制链接") }, onClick = { menu = false; onCopy() })
                        DropdownMenuItem(text = { Text("删除", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
        }
        AnimatedVisibility(visible = expanded && hasVariants) {
            Column(Modifier.fillMaxWidth()) {
                SettingsDivider(start = 14.dp)
                Text(
                    "子配置",
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
                )
                Column(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    entry.variants.forEachIndexed { i, name ->
                        val on = current && i == variantIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) accent.copy(alpha = 0.14f) else settingsIdleFill())
                                .then(if (on) Modifier.border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp)) else Modifier)
                                .clickable { onVariant(i) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                null,
                                tint = if (on) accent else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                name,
                                color = if (on) accent else scheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun displayUrl(url: String): String = com.github.tvbox.osc.mobile.ui.local.LocalConfig.display(url)

// ---------------------------------------------------------------- 编辑

@Composable
private fun LiveConfigEditor(
    original: LiveConfigEntry?,
    onDismiss: () -> Unit,
    onSave: (LiveConfigEntry, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(original?.name.orEmpty()) }
    var url by remember { mutableStateOf(original?.url.orEmpty()) }
    var ua by remember { mutableStateOf(original?.ua.orEmpty()) }
    var epg by remember { mutableStateOf(original?.epg.orEmpty()) }
    var logo by remember { mutableStateOf(original?.logo.orEmpty()) }
    var advanced by remember { mutableStateOf(original != null && (original.ua + original.epg + original.logo).isNotBlank()) }
    var saving by remember { mutableStateOf(false) }

    val pickLocal = com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigPicker("选择直播配置文件") { api, fileName ->
        url = api
        if (name.isBlank()) name = fileName
    }

    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { if (!saving) onDismiss() },
            containerColor = scheme.surface,
            title = { Text(if (original == null) "添加直播源" else "编辑直播源", color = scheme.onSurface) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !saving,
                        label = { Text("名称") },
                        placeholder = { Text("例如：家庭 IPTV") },
                        shape = RoundedCornerShape(12.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            modifier = Modifier.weight(1f),
                            minLines = 1,
                            maxLines = 3,
                            enabled = !saving,
                            label = { Text("链接或本地文件") },
                            placeholder = { Text("http(s) / .json / .m3u / .txt") },
                            shape = RoundedCornerShape(12.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                            EditorIcon(Icons.Rounded.ContentPaste, "粘贴") {
                                val text = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                                    ?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                if (text.isNullOrBlank()) Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show() else url = text
                            }
                            EditorIcon(Icons.Rounded.FolderOpen, "本地文件", onClick = pickLocal)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("支持直接直播源，也支持含 lives 的 TVBox 配置", color = scheme.onSurfaceVariant, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { advanced = !advanced }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("高级选项", color = scheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Icon(if (advanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                    }
                    AnimatedVisibility(visible = advanced) {
                        Column {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(ua, { ua = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = !saving, label = { Text("UA（可选）") }, placeholder = { Text("例如：okhttp/3.15") }, shape = RoundedCornerShape(12.dp))
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(epg, { epg = it }, Modifier.fillMaxWidth(), maxLines = 2, enabled = !saving, label = { Text("EPG（可选）") }, placeholder = { Text("http://…/?ch={name}&date={date}") }, shape = RoundedCornerShape(12.dp))
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(logo, { logo = it }, Modifier.fillMaxWidth(), maxLines = 2, enabled = !saving, label = { Text("台标（可选）") }, placeholder = { Text("https://…/{name}.png") }, shape = RoundedCornerShape(12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving,
                    onClick = {
                        val cleanUrl = url.trim()
                        if (cleanUrl.isEmpty()) {
                            Toast.makeText(context, "请输入直播源链接或选择文件", Toast.LENGTH_SHORT).show()
                            return@TextButton
                        }
                        saving = true
                        scope.launch {
                            val probe = withContext(Dispatchers.IO) { probe(cleanUrl, ua.trim()) }
                            saving = false
                            if (probe.error != null) {
                                Toast.makeText(context, "直播源校验失败：${probe.error}", Toast.LENGTH_SHORT).show()
                                return@launch
                            }
                            val urlChanged = original?.url != cleanUrl
                            onSave(
                                LiveConfigEntry(
                                    id = original?.id ?: System.currentTimeMillis().toString(),
                                    name = name.trim().ifBlank { LiveConfigStore.defaultName(cleanUrl) },
                                    url = cleanUrl,
                                    ua = ua.trim(),
                                    epg = epg.trim(),
                                    logo = logo.trim(),
                                    formatHint = probe.format.ifBlank { if (urlChanged) "" else original.formatHint.orEmpty() },
                                    variants = if (probe.format.isNotBlank() || urlChanged) probe.variants else original.variants.orEmpty(),
                                ),
                                original == null,
                            )
                        }
                    },
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("保存")
                }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("取消") } },
        )
    }
}

@Composable
private fun EditorIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.primary.copy(alpha = 0.12f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = scheme.primary, modifier = Modifier.size(20.dp))
    }
}

private data class ProbeResult(val format: String, val variants: List<String>, val error: String?)

/**
 * 保存前先拉一次内容识别格式和子配置（PeekPro previewT4IptvSourceFromLocation）。
 * 本地文件、clan:// 和拉取失败都不拦截保存，交给频道页加载时由 core 兜底。
 */
private fun probe(url: String, ua: String): ProbeResult {
    val local = !url.startsWith("http://") && !url.startsWith("https://")
    val body = runCatching {
        if (local) {
            localFile(url).takeIf { it.isFile }?.readText()
        } else {
            val client = OkGoHelper.getDefaultClient() ?: com.github.catvod.net.OkHttp.client()
            val req = Request.Builder().url(url).apply { if (ua.isNotBlank()) header("User-Agent", ua) }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ProbeResult("", emptyList(), "HTTP ${resp.code()}")
                resp.body()?.string()
            }
        }
    }.getOrElse { e -> return ProbeResult("", emptyList(), if (local) null else (e.message ?: "无法访问")) }
        ?: return ProbeResult("", emptyList(), null)

    val text = body.trim().removePrefix("﻿").trim()
    if (text.startsWith("{")) {
        val lives = runCatching {
            com.google.gson.JsonParser.parseString(text).asJsonObject.getAsJsonArray("lives")
        }.getOrNull()
        val names = lives?.mapIndexed { i, el ->
            runCatching { el.asJsonObject.get("name").asString }.getOrNull() ?: "线路${i + 1}"
        }.orEmpty()
        return ProbeResult("JSON", names, null)
    }
    if (text.startsWith("[")) return ProbeResult("JSON", emptyList(), null)
    if (text.startsWith("#EXTM3U")) return ProbeResult("M3U", emptyList(), null)
    if (text.contains("#genre#") || text.lineSequence().any { it.contains(",http") || it.contains(",rtmp") || it.contains(",rtsp") }) {
        return ProbeResult("TXT", emptyList(), null)
    }
    if (text.startsWith("<")) return ProbeResult("", emptyList(), "返回的是网页，不是直播源")
    return ProbeResult("", emptyList(), null)
}

private fun localFile(url: String): File =
    com.github.tvbox.osc.mobile.ui.local.LocalConfig.fromApi(url) ?: File(url)
