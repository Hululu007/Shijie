package com.github.tvbox.osc.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.data.SiteFilter
import com.github.tvbox.osc.mobile.data.SiteItem
import com.orhanobut.hawk.Hawk

private const val KEY_GRID_MODE = "sourceDialogGridMode"
private const val KEY_TAG = "sourceDialogSelectedTag"

/** 站源弹窗：搜索 + TAG 归类 + 单列/双列切换，样式对应 _SourceSelectorDialog */
@Composable
fun SitePickerDialog(
    sites: List<SiteItem>,
    activeKey: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var keyword by remember { mutableStateOf("") }
    var gridMode by remember { mutableStateOf(Hawk.get<Boolean>(KEY_GRID_MODE, false)) }
    val tags = remember(sites) { SiteFilter.tags(sites) }
    // 标签记忆只在它存在于当前接口时才沿用；换接口后旧标签不在新接口里会过滤出
    // 0 个站源导致弹窗空白，此时回退"全部"
    var tag by remember(sites) {
        val saved = Hawk.get<String>(KEY_TAG, "").orEmpty()
        mutableStateOf(if (saved.isEmpty() || saved in tags) saved else "")
    }
    val shown = remember(sites, tag, keyword) { SiteFilter.apply(sites, tag, keyword) }

    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = scheme.surface,
            shape = RoundedCornerShape(16.dp),
            // 横屏：高度按屏高收（手机横放 500dp 放不下），宽度放到 560dp 排三列
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = if (com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape) 560.dp else 360.dp)
                .height(minOf(500.dp, com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.8f, 0.86f))),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = {
                            Text("搜索源...", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = scheme.surfaceVariant,
                            unfocusedContainerColor = scheme.surfaceVariant,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = scheme.primary,
                            focusedTextColor = scheme.onSurface,
                            unfocusedTextColor = scheme.onSurface,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            gridMode = !gridMode
                            Hawk.put(KEY_GRID_MODE, gridMode)
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = scheme.surfaceVariant,
                            contentColor = scheme.primary,
                        ),
                    ) {
                        Icon(
                            if (gridMode) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = if (gridMode) "切换单列" else "切换双列",
                        )
                    }
                }

                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            TagChip(
                                text = "全部",
                                selected = tag.isEmpty(),
                                onClick = {
                                    tag = ""
                                    Hawk.put(KEY_TAG, "")
                                },
                            )
                        }
                        itemsIndexed(tags, key = { index, item -> "$item#$index" }) { _, item ->
                            TagChip(
                                text = if (item == "ds" || item == "cat" || item == "hipy") item else "[$item]",
                                selected = tag == item,
                                onClick = {
                                    tag = item
                                    Hawk.put(KEY_TAG, item)
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                when {
                    shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (keyword.isBlank()) "暂无站源" else "未找到匹配的站源",
                            fontSize = 14.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }

                    gridMode -> SiteGrid(shown, activeKey, onPick)
                    else -> SiteList(shown, activeKey, onPick)
                }
            }
        }
    }
    }
}

@Composable
private fun SiteList(sites: List<SiteItem>, activeKey: String, onPick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(sites, activeKey) {
        val index = sites.indexOfFirst { it.key == activeKey }
        if (index > 0) listState.scrollToItem(index - 1)
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        items(sites, key = { it.key }) { site ->
            val selected = site.key == activeKey
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                    .clickable { onPick(site.key) }
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = site.name,
                        fontSize = 14.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!site.searchable) {
                        Text(
                            text = "不可搜索",
                            fontSize = 11.5.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (!site.searchable) {
                    Icon(
                        Icons.Rounded.SearchOff,
                        contentDescription = "不可搜索",
                        tint = scheme.outline,
                        modifier = Modifier.size(20.dp),
                    )
                } else if (selected) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = "使用中",
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SiteGrid(sites: List<SiteItem>, activeKey: String, onPick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val gridState = rememberLazyGridState()
    LaunchedEffect(sites, activeKey) {
        val index = sites.indexOfFirst { it.key == activeKey }
        if (index > 1) gridState.scrollToItem(index - 1)
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(if (com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape) 3 else 2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItems(sites, key = { it.key }) { site ->
            val selected = site.key == activeKey
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) scheme.primaryContainer.copy(alpha = 0.7f) else scheme.surfaceVariant.copy(alpha = 0.3f))
                    .border(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .clickable { onPick(site.key) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = site.name,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!site.searchable) {
                        Text(
                            text = "不可搜索",
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (!site.searchable) {
                    Icon(
                        Icons.Rounded.SearchOff,
                        contentDescription = "不可搜索",
                        tint = scheme.outline,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.5f))
            .then(
                if (selected) Modifier.border(1.5.dp, scheme.primary, RoundedCornerShape(16.dp)) else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
