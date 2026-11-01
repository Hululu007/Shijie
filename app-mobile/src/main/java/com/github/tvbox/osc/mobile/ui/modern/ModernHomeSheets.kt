package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.CategoryItem
import com.github.tvbox.osc.mobile.data.SiteFilter
import com.github.tvbox.osc.mobile.data.SiteItem
import com.orhanobut.hawk.Hawk
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems

private const val KeyGridMode = "sourceDialogGridMode"
private const val KeyTag = "sourceDialogSelectedTag"

/** 换站源：搜索框 + TAG 胶囊 + 单列/双列（记忆项与经典弹窗共用） */
@Composable
internal fun ModernSiteSheet(sites: List<SiteItem>, activeKey: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val palette = modernPalette()
    var keyword by remember { mutableStateOf("") }
    var gridMode by remember { mutableStateOf(Hawk.get<Boolean>(KeyGridMode, false)) }
    val tags = remember(sites) { SiteFilter.tags(sites) }
    // 旧接口记下的标签在新接口里不存在时回退「全部」，免得过滤成空白
    var tag by remember(sites) {
        val saved = Hawk.get<String>(KeyTag, "").orEmpty()
        mutableStateOf(if (saved.isEmpty() || saved in tags) saved else "")
    }
    val shown = remember(sites, tag, keyword) { SiteFilter.apply(sites, tag, keyword) }
    val listHeight = com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.58f, 0.62f)

    ModernSheet(
        onDismiss = onDismiss,
        title = "选择站源",
        subtitle = "共 ${sites.size} 个",
        actions = {
            ModernIconButton(
                if (gridMode) ModernIcons.ListRows else ModernIcons.Grid,
                if (gridMode) "切换单列" else "切换双列",
                onClick = {
                    gridMode = !gridMode
                    Hawk.put(KeyGridMode, gridMode)
                },
                size = 30.dp,
                iconSize = 15.dp,
            )
        },
    ) {
        ModernSearchField(keyword, { keyword = it }, "搜索站源", Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        if (tags.isNotEmpty()) {
            LazyRow(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item { ModernChip("全部", tag.isEmpty(), onClick = { tag = ""; Hawk.put(KeyTag, "") }) }
                itemsIndexed(tags, key = { index, item -> "$item#$index" }) { _, item ->
                    ModernChip(item, tag == item, onClick = { tag = item; Hawk.put(KeyTag, item) })
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(listHeight).padding(top = 8.dp)) {
            when {
                shown.isEmpty() -> ModernEmpty(
                    icon = ModernIcons.Search,
                    title = if (keyword.isBlank()) "暂无站源" else "未找到匹配的站源",
                    modifier = Modifier.align(Alignment.Center),
                )
                gridMode -> SiteGrid(shown, activeKey, onPick)
                else -> SiteList(shown, activeKey, onPick)
            }
        }
    }
}

@Composable
private fun SiteList(sites: List<SiteItem>, activeKey: String, onPick: (String) -> Unit) {
    val listState = rememberLazyListState()
    LaunchedEffect(sites, activeKey) {
        val index = sites.indexOfFirst { it.key == activeKey }
        if (index > 0) listState.scrollToItem(index - 1)
    }
    // 行自带 16 的左右内边距，列表本身不再加，站名与上面的搜索框、标题同一条边
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        listItems(sites, key = { it.key }) { site ->
            val selected = site.key == activeKey
            ModernCell(
                title = site.name,
                subtitle = if (site.searchable) null else "不可搜索",
                checked = selected,
                titleColor = if (selected) modernPalette().accent else null,
                onClick = { onPick(site.key) },
            )
        }
    }
}

@Composable
private fun SiteGrid(sites: List<SiteItem>, activeKey: String, onPick: (String) -> Unit) {
    val palette = modernPalette()
    val gridState = rememberLazyGridState()
    LaunchedEffect(sites, activeKey) {
        val index = sites.indexOfFirst { it.key == activeKey }
        if (index > 1) gridState.scrollToItem(index - 1)
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItems(sites, key = { it.key }) { site ->
            val selected = site.key == activeKey
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .modernClick(pressed = 0.96f) { onPick(site.key) }
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) palette.accentSoft else palette.fill)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    site.name,
                    color = if (selected) palette.accent else palette.label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!site.searchable) Text("不可搜索", color = palette.tertiary, fontSize = 11.sp)
            }
        }
    }
}

/** 全部分类 */
@Composable
internal fun ModernCategorySheet(classes: List<CategoryItem>, selectedTypeId: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModernOptionSheet(
        title = "全部分类",
        subtitle = "共 ${classes.size} 个",
        options = classes.map { it.id to it.name },
        selected = selectedTypeId,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}
