package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/** 宿主给 PeekStickyGrid 的回调：滚到底部附近加载下一页、共享滚动状态 */
class RfwScrollHost(
    val onNearEnd: () -> Unit = {},
    val gridState: LazyListState? = null,
)

val LocalRfwScrollHost = compositionLocalOf { RfwScrollHost() }

/** 视口：Flutter 的 RenderViewport 总是占满父约束（biggest） */
private fun Modifier.viewportFill(): Modifier = layout { m, c ->
    val w = if (c.hasBoundedWidth) c.maxWidth else c.minWidth
    val h = if (c.hasBoundedHeight) c.maxHeight else c.minHeight
    val p = m.measure(Constraints.fixed(w, h))
    layout(w, h) { p.place(0, 0) }
}

/**
 * ListView.builder：SliverList 给每个子节点的约束是“交叉轴紧、主轴无界”。
 * Compose 的 LazyRow 给的交叉轴是松的（0..max），横向分类栏里的胶囊会因此变矮、文字位置也跟着变，
 * 所以每一项都包一层强制交叉轴紧约束。
 */
@Composable
internal fun RfwListView(e: RfwElement, modifier: Modifier) {
    val horizontal = e.string("scrollDirection") == "horizontal"
    val reverse = e.bool("reverse") == true
    val shrinkWrap = e.bool("shrinkWrap") == true
    val explicit = RfwArgs.edgeInsets(e.args["padding"])
    val media = LocalRfwMediaPadding.current
    val padding = explicit ?: if (horizontal) REdges(media.left, 0f, media.right, 0f) else REdges(0f, media.top, 0f, media.bottom)
    val innerMedia = if (explicit != null) media
    else if (horizontal) media.copy(left = 0f, right = 0f) else media.copy(top = 0f, bottom = 0f)
    val itemExtent = e.double("itemExtent")?.toFloat()
    val children = e.children()
    val density = LocalDensity.current

    CompositionLocalProvider(LocalRfwMediaPadding provides innerMedia) {
        BoxWithConstraints(modifier, propagateMinConstraints = true) {
            val mainBounded = if (horizontal) constraints.hasBoundedWidth else constraints.hasBoundedHeight
            val crossBounded = if (horizontal) constraints.hasBoundedHeight else constraints.hasBoundedWidth
            val contentPadding = PaddingValues(padding.left.dp, padding.top.dp, padding.right.dp, padding.bottom.dp)
            val itemTransform: androidx.compose.ui.unit.Density.(Constraints) -> Constraints = { c ->
                val ext = itemExtent?.let { px(it) }
                if (horizontal) fc(ext ?: 0, ext ?: INF, c.maxHeight.takeIf { it != INF } ?: 0, c.maxHeight)
                else fc(c.maxWidth.takeIf { it != INF } ?: 0, c.maxWidth, ext ?: 0, ext ?: INF)
            }
            if (mainBounded && crossBounded && !shrinkWrap) {
                if (horizontal) {
                    LazyRow(Modifier.viewportFill(), contentPadding = contentPadding, reverseLayout = reverse, userScrollEnabled = !LocalRfwStatic.current) {
                        items(children.size) { i -> FForce(transform = itemTransform) { RfwNode(children[i]) } }
                    }
                } else {
                    LazyColumn(Modifier.viewportFill(), contentPadding = contentPadding, reverseLayout = reverse, userScrollEnabled = !LocalRfwStatic.current) {
                        items(children.size) { i -> FForce(transform = itemTransform) { RfwNode(children[i]) } }
                    }
                }
            } else {
                // shrinkWrap 或者放在无界方向里：Flutter 会报错，这里退化成按内容排开
                val scroll = rememberScrollState()
                val scrollMod = when {
                    !mainBounded -> Modifier
                    horizontal -> Modifier.horizontalScroll(scroll, reverseScrolling = reverse)
                    else -> Modifier.verticalScroll(scroll, reverseScrolling = reverse)
                }
                Layout(
                    contents = children.map { c -> @Composable { RfwNode(c) } },
                    modifier = Modifier.clipToBounds().then(scrollMod),
                ) { groups, c ->
                    val pl = with(density) { px(padding.left) }
                    val pt = with(density) { px(padding.top) }
                    val pr = with(density) { px(padding.right) }
                    val pb = with(density) { px(padding.bottom) }
                    val crossMax = if (horizontal) c.maxHeight else c.maxWidth
                    val crossInner = if (crossMax == INF) INF else max(0, crossMax - if (horizontal) pt + pb else pl + pr)
                    val ps = groups.mapNotNull { g ->
                        g.firstOrNull()?.measure(
                            if (horizontal) fc(0, INF, crossInner.takeIf { it != INF } ?: 0, crossInner)
                            else fc(crossInner.takeIf { it != INF } ?: 0, crossInner, 0, INF),
                        )
                    }
                    val main = ps.sumOf { if (horizontal) it.width else it.height } + if (horizontal) pl + pr else pt + pb
                    val cross = (ps.maxOfOrNull { if (horizontal) it.height else it.width } ?: 0) + if (horizontal) pt + pb else pl + pr
                    val w = if (horizontal) c.constrainW(main) else c.constrainW(if (crossMax == INF) cross else INF)
                    val h = if (horizontal) c.constrainH(if (crossMax == INF) cross else INF) else c.constrainH(main)
                    layout(w, h) {
                        var pos = if (horizontal) pl else pt
                        ps.forEach { p ->
                            if (horizontal) p.place(pos, pt) else p.place(pl, pos)
                            pos += if (horizontal) p.width else p.height
                        }
                    }
                }
            }
        }
    }
}

/** SingleChildScrollView：交叉轴沿用父约束，主轴无界 */
@Composable
internal fun RfwSingleChildScrollView(e: RfwElement, modifier: Modifier) {
    val horizontal = e.string("scrollDirection") == "horizontal"
    val reverse = e.bool("reverse") == true
    val padding = RfwArgs.edgeInsets(e.args["padding"]) ?: REdges.Zero
    val scroll = rememberScrollState()
    val m = modifier.clipToBounds().then(
        if (horizontal) Modifier.horizontalScroll(scroll, reverseScrolling = reverse)
        else Modifier.verticalScroll(scroll, reverseScrolling = reverse),
    )
    FProxy(m) { FPadding(padding, content = slot(e.child())) }
}

/** GridView.builder + SliverGridDelegateWithFixedCrossAxisCount / MaxCrossAxisExtent */
@Composable
internal fun RfwGridView(e: RfwElement, modifier: Modifier) {
    val delegate = e.map("gridDelegate")
    val type = delegate?.get("type") as? String
    val padding = RfwArgs.edgeInsets(e.args["padding"]) ?: REdges.Zero
    val mainSpacing = (RfwValues.strictDouble(delegate?.get("mainAxisSpacing")) ?: 0.0).toFloat()
    val crossSpacing = (RfwValues.strictDouble(delegate?.get("crossAxisSpacing")) ?: 0.0).toFloat()
    val ratio = (RfwValues.strictDouble(delegate?.get("childAspectRatio")) ?: 1.0).toFloat()
    val mainExtent = RfwValues.strictDouble(delegate?.get("mainAxisExtent"))?.toFloat()
    val children = e.children()
    BoxWithConstraints(modifier.viewportFill(), propagateMinConstraints = true) {
        val crossTotal = constraints.maxWidth / LocalDensity.current.density - padding.horizontal
        val count = if (type == "maxCrossAxisExtent") {
            val maxExtent = (RfwValues.strictDouble(delegate?.get("maxCrossAxisExtent")) ?: 200.0).toFloat()
            kotlin.math.ceil(crossTotal / (maxExtent + crossSpacing)).toInt().coerceAtLeast(1)
        } else {
            (RfwValues.strictLong(delegate?.get("crossAxisCount")) ?: 2L).toInt().coerceAtLeast(1)
        }
        val geometry = GridGeometry(count, ratio, mainSpacing, crossSpacing, padding.left, padding.right, mainExtent)
        LazyColumn(Modifier.fillViewport(), userScrollEnabled = !LocalRfwStatic.current) {
            item { FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(padding.top)) }) {} }
            gridRows(children, geometry)
            item { FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(padding.bottom)) }) {} }
        }
    }
}

private fun Modifier.fillViewport(): Modifier = viewportFill()

/** SliverGridDelegateWithFixedCrossAxisCount 的几何 */
internal data class GridGeometry(
    val columns: Int,
    val aspectRatio: Float,
    val mainSpacing: Float,
    val crossSpacing: Float,
    val paddingLeft: Float,
    val paddingRight: Float,
    val mainExtent: Float? = null,
)

/** 一行网格：每格紧约束 (childCrossExtent, childMainExtent)，行间距记在除最后一行外的行底 */
private fun androidx.compose.foundation.lazy.LazyListScope.gridRows(children: List<RfwElement>, g: GridGeometry) {
    if (children.isEmpty()) return
    val rows = (children.size + g.columns - 1) / g.columns
    items(rows) { row ->
        val from = row * g.columns
        val to = minOf(children.size, from + g.columns)
        val cells = children.subList(from, to)
        GridRow(cells, g, isLast = row == rows - 1)
    }
}

@Composable
private fun GridRow(cells: List<RfwElement>, g: GridGeometry, isLast: Boolean) {
    Layout(contents = cells.map { c -> @Composable { RfwNode(c) } }) { groups, c ->
        val d = density
        val width = c.maxWidth
        val crossExtent = width / d - g.paddingLeft - g.paddingRight
        val childCross = ((crossExtent - g.crossSpacing * (g.columns - 1)) / g.columns).coerceAtLeast(0f)
        val childMain = g.mainExtent ?: (childCross / g.aspectRatio)
        val cw = (childCross * d).roundToInt()
        val ch = (childMain * d).roundToInt()
        val rowHeight = if (isLast) ch else (childMain * d + g.mainSpacing * d).roundToInt()
        val ps = groups.map { it.firstOrNull()?.measure(Constraints.fixed(cw, ch)) }
        layout(width, rowHeight) {
            ps.forEachIndexed { i, p ->
                val x = ((g.paddingLeft + i * (childCross + g.crossSpacing)) * d).roundToInt()
                p?.place(x, 0)
            }
        }
    }
}

/**
 * PeekStickyGrid：CustomScrollView[hero, 吸顶 header, section header, SliverGrid / SliverFillRemaining]。
 * 外层 Padding(viewPadding.top / bottom)：只缩进滚动前景，背景仍铺满系统栏下方。
 * 吸顶用 LazyColumn 的 stickyHeader，与 SliverPersistentHeader(pinned, min = max) 行为一致。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PeekStickyGrid(e: RfwElement, modifier: Modifier) {
    val heroHeight = (e.double("heroHeight") ?: 0.0).toFloat()
    val pinnedHeight = (e.double("pinnedHeight") ?: 54.0).toFloat()
    val sectionHeight = (e.double("sectionHeight") ?: 42.0).toFloat()
    val columns = (e.int("crossAxisCount") ?: 3).coerceAtLeast(1)
    val aspect = (e.double("childAspectRatio") ?: 0.58).toFloat().takeIf { it > 0f } ?: 0.58f
    val mainSpacing = (e.double("mainAxisSpacing") ?: 8.0).toFloat()
    val crossSpacing = (e.double("crossAxisSpacing") ?: 12.0).toFloat()
    val hPad = (e.double("horizontalPadding") ?: 16.0).toFloat()
    val bottomPad = (e.double("bottomPadding") ?: 90.0).toFloat()
    val hero = e.child("hero")
    val pinned = e.child("pinnedHeader")
    val section = e.child("sectionHeader")
    val empty = e.child("empty")
    val children = e.children()
    val view = LocalRfwViewPadding.current
    val host = LocalRfwScrollHost.current
    val state = host.gridState ?: rememberLazyListState()
    val geometry = GridGeometry(columns, aspect, mainSpacing, crossSpacing, hPad, hPad)
    val nearEnd = rememberUpdatedState(host.onNearEnd)
    val density = LocalDensity.current

    // 对齐宿主的 ScrollNotification：extentAfter < 360 时请求下一页
    LaunchedEffect(state, children.size) {
        snapshotFlow {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull() ?: return@snapshotFlow Float.MAX_VALUE
            val avg = info.visibleItemsInfo.map { it.size }.average().toFloat().coerceAtLeast(1f)
            val remainingItems = (info.totalItemsCount - 1 - last.index).coerceAtLeast(0)
            val tail = (last.offset + last.size - info.viewportEndOffset).coerceAtLeast(0)
            (remainingItems * avg + tail) / density.density
        }.collect { after -> if (after < 360f) nearEnd.value() }
    }

    FPadding(REdges(0f, view.top, 0f, view.bottom), modifier) {
        BoxWithConstraints(propagateMinConstraints = true) {
            val viewportH = constraints.maxHeight
            LazyColumn(Modifier.viewportFill(), state = state, userScrollEnabled = !LocalRfwStatic.current) {
                if (heroHeight > 0f) {
                    item(key = "hero", contentType = "hero") {
                        FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(heroHeight)) }) { RfwNode(hero) }
                    }
                }
                stickyHeader(key = "pinned", contentType = "pinned") {
                    CompositionLocalProvider(LocalRfwMediaPadding provides REdges.Zero) {
                        FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(pinnedHeight)) }) { RfwNode(pinned) }
                    }
                }
                if (sectionHeight > 0f) {
                    item(key = "section", contentType = "section") {
                        FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(sectionHeight)) }) { RfwNode(section) }
                    }
                }
                if (children.isEmpty()) {
                    item(key = "empty", contentType = "empty") {
                        FForce(transform = { c ->
                            val used = px(heroHeight.coerceAtLeast(0f)) + px(pinnedHeight) + px(sectionHeight.coerceAtLeast(0f))
                            val remaining = if (viewportH == INF) 0 else max(0, viewportH - used)
                            Constraints.fixed(c.maxWidth, remaining)
                        }) { RfwNode(empty) }
                    }
                } else {
                    item(key = "gridTop", contentType = "gap") {
                        FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(9f)) }) {}
                    }
                    gridRows(children, geometry)
                    item(key = "gridBottom", contentType = "gap") {
                        FForce(transform = { c -> Constraints.fixed(c.maxWidth, px(bottomPad)) }) {}
                    }
                }
            }
        }
    }
}
