package com.github.tvbox.osc.mobile.ui.shortdrama

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.shortdrama.DramaDetail
import com.github.tvbox.osc.mobile.data.shortdrama.DramaEpisode
import com.github.tvbox.osc.mobile.data.shortdrama.DramaItem
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val DramaDetailAccent = Color(0xFFFF6D3A)

/** The vod_detail snapshot is shown immediately; dramaInfo is requested only for lazy snapshots. */
@Composable
fun ShortDramaDetailScreen(
    detail: DramaDetail,
    onBack: () -> Unit,
    onPlay: (DramaItem) -> Unit,
) {
    val item = detail.item
    var info by remember(item.sourceKey, item.id) { mutableStateOf(detail.info ?: JSONObject()) }
    var refreshing by remember(item.sourceKey, item.id) { mutableStateOf(false) }
    var relatedLoading by remember(item.sourceKey, item.id) { mutableStateOf(true) }
    var related by remember(item.sourceKey, item.id) { mutableStateOf(emptyList<JSONObject>()) }
    var actor by remember(item.sourceKey, item.id) { mutableStateOf<JSONObject?>(null) }
    var allReviews by remember(item.sourceKey, item.id) { mutableStateOf(false) }
    var badge by remember { mutableStateOf<JSONObject?>(null) }
    val context = LocalContext.current
    val activity = remember(context) { dramaActivity(context) }
    DisposableEffect(activity) {
        val old = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        onDispose { if (old != null) activity.requestedOrientation = old }
    }
    LaunchedEffect(item.sourceKey, item.id) {
        if (info.optBoolean("lazy")) {
            refreshing = true
            try {
                ShortDramaRepository.info(item.sourceKey, item.id)?.takeIf { it.length() > 0 }?.let { info = it }
            } finally { refreshing = false }
        }
        try {
            val first = info.rows("celebrities").firstOrNull()
            if (first != null) {
                related = ShortDramaRepository.actor(item.sourceKey, first)?.rows("works")
                    .orEmpty().filter { it.text("id") != item.id }.take(12)
            }
        } finally { relatedLoading = false }
    }
    val back = { when { actor != null -> actor = null; allReviews -> allReviews = false; else -> onBack() } }
    BackHandler(onBack = back)
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 640 && config.screenWidthDp > config.screenHeightDp
    val scheme = MaterialTheme.colorScheme
    val accent = runCatching { Color(android.graphics.Color.parseColor(info.text("color"))) }.getOrDefault(scheme.primary)
    val luminance = accent.luminance()
    val headerTop = lerp(accent, Color.Black, when { luminance > .55f -> .62f; luminance > .35f -> .46f; else -> .34f })
    val title = info.text("title").ifEmpty { item.name }
    val cover = info.text("cover").ifEmpty { item.pic }
    val playWork: (JSONObject) -> Unit = { work -> onPlay(work.toDramaWork(item.sourceKey)) }
    SystemBarIconClaim(lightIcons = !wide || scheme.background.luminance() < .5f)
    Box(Modifier.fillMaxSize().background(scheme.background)) {
        if (wide) {
            Column(Modifier.fillMaxSize().background(lerp(accent, scheme.background, .93f))) {
                DramaDetailTopBar(title, onBack, scheme.onSurface)
                Row(Modifier.fillMaxSize().padding(16.dp, 16.dp, 16.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(
                        Modifier.width((config.screenWidthDp * .32f).coerceIn(280f, 400f).dp).fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.verticalGradient(listOf(headerTop, lerp(accent, Color.Black, .12f), lerp(accent, Color.Black, .4f))))
                            .verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        DramaPoster(cover, Modifier.width(118.dp).height(166.dp), 14.dp)
                        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        DramaSubtitle(info)
                        DramaTags(info, true)
                        DramaBadges(info.entries("badges"), true) { badge = it }
                        DramaStats(info.rows("stats"))
                        if (info.text("record").isNotEmpty()) Text("备案号 ${info.text("record")}", color = Color.White.copy(alpha = .45f), fontSize = 10.sp)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 36.dp)) {
                        DramaInfoBody(info, refreshing, related, relatedLoading, { actor = it }, { allReviews = true }, playWork)
                    }
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Box(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().height(470.dp).background(Brush.verticalGradient(
                            0f to headerTop, .38f to lerp(headerTop, accent, .45f),
                            .8f to lerp(accent, scheme.background, .82f), 1f to scheme.background,
                        )))
                        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().align(Alignment.TopCenter)
                            .statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 60.dp, bottom = 32.dp)) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                DramaPoster(cover, Modifier.width(108.dp).height(153.dp).shadow(14.dp, RoundedCornerShape(14.dp)), 14.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(title, color = Color.White, fontSize = 20.sp, lineHeight = 25.6.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    DramaSubtitle(info)
                                    DramaTags(info, true)
                                }
                            }
                            if (refreshing) { Spacer(Modifier.height(16.dp)); LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Color.White.copy(alpha = .7f)) }
                            if (info.entries("badges").isNotEmpty()) { Spacer(Modifier.height(18.dp)); DramaBadges(info.entries("badges"), true) { badge = it } }
                            if (info.rows("stats").isNotEmpty()) { Spacer(Modifier.height(14.dp)); DramaStats(info.rows("stats")) }
                            Spacer(Modifier.height(26.dp))
                            DramaInfoBody(info, false, related, relatedLoading, { actor = it }, { allReviews = true }, playWork)
                            if (info.text("record").isNotEmpty()) { Spacer(Modifier.height(26.dp)); Text("备案号 ${info.text("record")}", color = scheme.onSurfaceVariant.copy(alpha = .65f), fontSize = 10.5.sp) }
                        }
                    }
                }
            }
            DramaDetailTopBar(title.ifEmpty { "详情" }, onBack, Color.White)
        }
        if (allReviews) DramaReviewPage(item.sourceKey, item.id, info, { allReviews = false })
        actor?.let { celebrity -> DramaActorPage(item.sourceKey, celebrity, { actor = null }, playWork) }
    }
    badge?.let { value ->
        AlertDialog(onDismissRequest = { badge = null }, title = { Text(value.text("text"), fontSize = 16.sp) },
            text = { Text(value.text("intro"), fontSize = 13.sp) }, confirmButton = { TextButton(onClick = { badge = null }) { Text("知道") } })
    }
}

@Composable
private fun DramaInfoBody(info: JSONObject, loading: Boolean, related: List<JSONObject>, relatedLoading: Boolean,
    onActor: (JSONObject) -> Unit, onReviews: () -> Unit, onPlay: (JSONObject) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.height(18.dp)) }
    if (info.text("intro").isNotEmpty()) {
        DramaExpandableText("剧情简介", info.text("intro"), 3)
        Spacer(Modifier.height(26.dp))
    }
    val actors = info.rows("celebrities")
    if (actors.isNotEmpty()) {
        DramaSectionTitle("演员", actors.size.toString())
        Spacer(Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(actors) { _, celebrity ->
                Column(Modifier.width(70.dp).clickable { onActor(celebrity) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    DramaAvatar(celebrity.text("avatar"), 56.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(celebrity.text("name"), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (celebrity.text("role").isNotEmpty()) Text("饰 ${celebrity.text("role")}", fontSize = 10.5.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(26.dp))
    }
    val reviews = info.rows("reviews")
    val total = info.optInt("review_count")
    if (reviews.isNotEmpty() || total > 0 || info.text("score").toDoubleOrNull()?.let { it > 0 } == true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DramaSectionTitle("剧评", if (total > 0) total.toString() else "")
            Spacer(Modifier.weight(1f))
            Row(Modifier.clickable(onClick = onReviews).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("全部剧评", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = scheme.onSurfaceVariant)
            }
        }
        val score = info.text("score").toDoubleOrNull() ?: 0.0
        if (score > 0) {
            Spacer(Modifier.height(12.dp))
            DramaDetailCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (info.text("score_icon").isNotEmpty()) { DramaPicture(info.text("score_icon"), Modifier.size(22.dp), ContentScale.Fit); Spacer(Modifier.width(8.dp)) }
                    Text("%.1f".format(score), color = DramaDetailAccent, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
                    Text("分", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    Box(Modifier.padding(horizontal = 16.dp).width(.6.dp).height(30.dp).background(scheme.outlineVariant.copy(alpha = .5f)))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { DramaStars(score, 16.dp); Text("红果评分", fontSize = 11.sp, color = scheme.onSurfaceVariant) }
                }
            }
        }
        reviews.take(3).forEach { review -> Spacer(Modifier.height(10.dp)); DramaReviewCard(review, 4) }
        if (reviews.isEmpty() && total > 0) Text("查看 $total 条剧评", Modifier.clickable(onClick = onReviews).padding(top = 10.dp), color = DramaDetailAccent, fontSize = 12.sp)
        Spacer(Modifier.height(26.dp))
    }
    if (relatedLoading || related.isNotEmpty()) {
        DramaSectionTitle("相关作品")
        Spacer(Modifier.height(14.dp))
        if (relatedLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(related) { _, work -> DramaWorkCard(work, Modifier.width(96.dp), onPlay) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaTags(info: JSONObject, white: Boolean) {
    val tags = buildList { info.text("season").takeIf { it.isNotEmpty() }?.let { add(it) }; addAll(info.entries("tags").map { it.text("text") }) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { text ->
            Text(text, Modifier.clip(RoundedCornerShape(20.dp))
                .background(if (white) Color.White.copy(alpha = .14f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(1.dp, if (white) Color.White.copy(alpha = .16f) else Color.Transparent, RoundedCornerShape(20.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp), color = if (white) Color.White else MaterialTheme.colorScheme.onSurface,
                fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun DramaSubtitle(info: JSONObject) {
    val text = info.strings("sub_titles").joinToString("  ·  ")
    if (text.isNotEmpty()) Text(text, color = Color.White.copy(alpha = .78f), fontSize = 12.5.sp, lineHeight = 17.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaBadges(badges: List<JSONObject>, white: Boolean, onClick: (JSONObject) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        badges.forEach { badge ->
            Row(Modifier.clip(RoundedCornerShape(20.dp)).background(if (white) Color.White.copy(alpha = .14f) else DramaDetailAccent.copy(alpha = .10f))
                .border(1.dp, if (white) Color.White.copy(alpha = .16f) else DramaDetailAccent.copy(alpha = .1f), RoundedCornerShape(20.dp))
                .clickable(enabled = badge.text("intro").isNotEmpty()) { onClick(badge) }.padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (badge.text("icon").isNotEmpty()) { DramaPicture(badge.text("icon"), Modifier.size(16.dp), ContentScale.Fit); Spacer(Modifier.width(5.dp)) }
                Text(badge.text("text"), fontSize = 11.5.sp, color = if (white) Color.White else DramaDetailAccent, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun DramaStats(stats: List<JSONObject>) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        stats.forEachIndexed { index, stat ->
            if (index > 0) Box(Modifier.width(.6.dp).height(14.dp).background(Color.White.copy(alpha = .25f)))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(stat.text("value"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(5.dp))
                Text(stat.text("label"), color = Color.White.copy(alpha = .62f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DramaExpandableText(title: String, body: String, lines: Int) {
    var expanded by remember(body) { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DramaSectionTitle(title)
            Spacer(Modifier.weight(1f))
            if (body.length > 90) Row(Modifier.clickable { expanded = !expanded }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (expanded) "收起" else "展开", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(17.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        SelectionContainer { Text(body, fontSize = 13.5.sp, lineHeight = 23.6.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun DramaSectionTitle(title: String, count: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (count.isNotEmpty()) Text(count, Modifier.padding(start = 6.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DramaReviewPage(sourceKey: String, id: String, info: JSONObject, onBack: () -> Unit) {
    var reviews by remember(sourceKey, id) { mutableStateOf(info.rows("reviews")) }
    var cursor by remember(sourceKey, id) { mutableStateOf(info.text("reviews_cursor")) }
    var hasMore by remember(sourceKey, id) { mutableStateOf(info.optBoolean("reviews_has_more", reviews.isEmpty() && info.optInt("review_count") > 0)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var total by remember { mutableIntStateOf(info.optInt("review_count")) }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    fun loadMore() {
        if (loading || !hasMore) return
        loading = true
        error = ""
        scope.launch {
            try {
                val oldCursor = cursor
                val result = ShortDramaRepository.reviews(sourceKey, id, oldCursor)
                val rows = result.rows("list")
                val known = reviews.map { it.stableId() }.toMutableSet()
                val fresh = rows.filter { known.add(it.stableId()) }
                reviews = reviews + fresh
                cursor = result.text("cursor")
                hasMore = result.optBoolean("has_more") && rows.isNotEmpty() && (fresh.isNotEmpty() || cursor != oldCursor)
                total = maxOf(total, result.optInt("total"))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "剧评加载失败" }
            finally { loading = false }
        }
    }
    LaunchedEffect(reviews.size, hasMore, loading, error) {
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.distinctUntilChanged().collect { last ->
            if (last >= reviews.size - 3 && !loading && error.isEmpty()) loadMore()
        }
    }
    val scheme = MaterialTheme.colorScheme
    SystemBarIconClaim(scheme.background.red + scheme.background.green + scheme.background.blue < 1.5f)
    Column(Modifier.fillMaxSize().background(scheme.background)) {
        DramaDetailTopBar(if (total > 0) "剧评 · $total" else "剧评", onBack, scheme.onSurface)
        LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(reviews, key = { index, row -> "${row.stableId()}_$index" }) { _, review ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = 680.dp).fillMaxWidth()) { DramaReviewCard(review, 6) } }
            }
            item { DramaPagingFooter(loading, error, if (hasMore) "上滑加载更多" else "没有更多剧评了", ::loadMore) }
        }
    }
}

@Composable
private fun DramaReviewCard(review: JSONObject, previewLines: Int) {
    var expanded by remember(review.stableId()) { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val body = review.text("text")
    DramaDetailCard {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                DramaAvatar(review.text("avatar"), 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(review.text("author").ifEmpty { "匿名用户" }, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                        if (review.text("badge").isNotEmpty()) Text(review.text("badge"), Modifier.padding(start = 6.dp).background(DramaDetailAccent.copy(alpha = .12f), RoundedCornerShape(4.dp)).padding(5.dp, 1.dp), color = DramaDetailAccent, fontSize = 10.sp)
                    }
                    DramaStars(review.optDouble("star", 0.0), 12.5.dp)
                }
            }
            Spacer(Modifier.height(9.dp))
            SelectionContainer { Text(body, fontSize = 14.sp, lineHeight = 21.7.sp, maxLines = if (expanded) Int.MAX_VALUE else previewLines, overflow = TextOverflow.Ellipsis) }
            if (body.length > previewLines * 26) Text(if (expanded) "收起" else "展开", Modifier.clickable { expanded = !expanded }.padding(top = 6.dp), color = DramaDetailAccent, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(listOf(review.text("time"), review.text("subtitle")).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.weight(1f), fontSize = 11.sp, color = muted)
                if (review.optInt("likes") > 0) { Icon(Icons.Rounded.FavoriteBorder, null, Modifier.size(14.dp), tint = muted); Text(dramaDetailCount(review.optInt("likes")), Modifier.padding(start = 4.dp), color = muted, fontSize = 11.sp) }
                if (review.optInt("replies") > 0) { Spacer(Modifier.width(14.dp)); Icon(Icons.Rounded.ChatBubbleOutline, null, Modifier.size(14.dp), tint = muted); Text(dramaDetailCount(review.optInt("replies")), Modifier.padding(start = 4.dp), color = muted, fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun DramaStars(rawValue: Double, size: Dp) {
    val value = (if (rawValue > 5) rawValue / 2 else rawValue).coerceIn(0.0, 5.0)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(5) { index -> Icon(when { value >= index + 1 -> Icons.Rounded.Star; value > index + .25 -> Icons.Rounded.StarHalf; else -> Icons.Rounded.StarBorder }, null, Modifier.size(size), tint = Color(0xFFFFB300)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DramaActorPage(sourceKey: String, celebrity: JSONObject, onBack: () -> Unit, onPlay: (JSONObject) -> Unit) {
    var actor by remember(sourceKey, celebrity.stableId()) { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var badge by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(sourceKey, celebrity.stableId()) {
        try { actor = ShortDramaRepository.actor(sourceKey, celebrity) } finally { loading = false }
    }
    val current = actor ?: celebrity
    val name = current.text("name").ifEmpty { celebrity.text("name") }
    val avatar = current.text("avatar").ifEmpty { celebrity.text("avatar") }
    val intro = current.text("intro").ifEmpty { celebrity.text("intro") }
    val works = current.rows("works")
    val scheme = MaterialTheme.colorScheme
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 640 && config.screenWidthDp > config.screenHeightDp
    val columns = when { config.screenWidthDp >= 1100 -> 6; config.screenWidthDp >= 840 -> 5; config.screenWidthDp >= 600 -> 4; else -> 3 }
    val dark = scheme.background.red + scheme.background.green + scheme.background.blue < 1.5f
    val chipBg = Color.White.copy(alpha = if (dark) .14f else .62f)
    val actorTags = buildList {
        current.text("gender_text").takeIf { it.isNotEmpty() }?.let { add(JSONObject().put("text", it)) }
        addAll(current.entries("tags"))
    }.distinctBy { it.text("text") }
    SystemBarIconClaim(dark)
    @Composable fun header() {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(if (wide) 18.dp else 14.dp)) {
                Box(Modifier.background(Color.White.copy(alpha = .85f), CircleShape).padding(2.dp)) {
                    DramaAvatar(avatar, if (wide) 96.dp else 84.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name.ifEmpty { "演员" }, Modifier.padding(top = 4.dp), fontSize = if (wide) 24.sp else 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        actorTags.forEach { tag ->
                            Row(Modifier.background(chipBg, RoundedCornerShape(20.dp)).padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (tag.text("icon").isNotEmpty()) { DramaPicture(tag.text("icon"), Modifier.size(13.dp), ContentScale.Fit); Spacer(Modifier.width(4.dp)) }
                                Text(tag.text("text"), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        if (current.text("rank_title").isNotEmpty()) Text(current.text("rank_title"), Modifier.background(DramaDetailAccent.copy(alpha = .85f), RoundedCornerShape(20.dp)).padding(horizontal = 9.dp, vertical = 4.dp), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            val honors = current.entries("honors").distinctBy { it.text("text") }
            if (honors.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                honors.forEach { honor ->
                    Row(Modifier.clip(RoundedCornerShape(20.dp)).background(chipBg)
                        .clickable(enabled = honor.text("intro").isNotEmpty()) { badge = honor }
                        .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (honor.text("icon").isNotEmpty()) { DramaPicture(honor.text("icon"), Modifier.size(16.dp), ContentScale.Fit); Spacer(Modifier.width(5.dp)) }
                        Text(honor.text("text"), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (intro.isNotEmpty()) SelectionContainer { Text(intro, color = scheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 21.sp) }
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = .5f), thickness = 1.dp)
        }
    }
    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(0f to lerp(DramaDetailAccent, scheme.background, .18f), .62f to lerp(DramaDetailAccent, scheme.background, .72f), 1f to scheme.background)))
        if (wide) Column {
            DramaDetailTopBar(name, onBack, scheme.onSurface)
            Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.width((config.screenWidthDp * .34f).coerceIn(280f, 380f).dp).fillMaxHeight().clip(RoundedCornerShape(20.dp))
                    .background(lerp(DramaDetailAccent, scheme.background, .5f)).verticalScroll(rememberScrollState()).padding(20.dp)) { header() }
                LazyVerticalGrid(columns = GridCells.Adaptive(110.dp), modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(span = { GridItemSpan(maxLineSpan) }) { DramaSectionTitle("剧作", works.size.toString()) }
                    if (loading || works.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DramaPagingFooter(loading, "", "暂无可展示的剧作") {} }
                    gridItemsIndexed(works) { _, work -> DramaWorkCard(work, Modifier.fillMaxWidth(), onPlay) }
                }
            }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { header() }
                if (loading || works.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DramaPagingFooter(loading, "", "暂无可展示的剧作") {} }
                if (works.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DramaSectionTitle("剧作", works.size.toString()) }
                gridItemsIndexed(works) { _, work -> DramaWorkCard(work, Modifier.fillMaxWidth(), onPlay) }
            }
            DramaDetailTopBar(name, onBack, scheme.onSurface)
        }
    }
    badge?.let { value -> AlertDialog(onDismissRequest = { badge = null }, title = { Text(value.text("text")) }, text = { Text(value.text("intro")) }, confirmButton = { TextButton(onClick = { badge = null }) { Text("知道") } }) }
}

@Composable
private fun DramaWorkCard(work: JSONObject, modifier: Modifier, onPlay: (JSONObject) -> Unit) {
    Column(modifier.clickable(enabled = work.text("id").isNotEmpty()) { onPlay(work) }) {
        Box {
            DramaPoster(work.text("cover"), Modifier.fillMaxWidth().aspectRatio(1 / 1.42f), 10.dp)
            if (work.text("remarks").isNotEmpty()) Text(work.text("remarks"), Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .65f), RoundedCornerShape(topStart = 6.dp)).padding(5.dp, 2.dp), color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Text(work.text("name"), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
    }
}

@Composable
private fun DramaDetailCard(content: @Composable () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.red + MaterialTheme.colorScheme.background.green + MaterialTheme.colorScheme.background.blue < 1.5f
    Box(Modifier.fillMaxWidth().then(if (dark) Modifier else Modifier.shadow(4.dp, RoundedCornerShape(14.dp)))
        .clip(RoundedCornerShape(14.dp)).background(if (dark) Color.White.copy(alpha = .05f) else Color.White)
        .border(if (dark) 1.dp else 0.dp, if (dark) Color.White.copy(alpha = .06f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) { content() }
}

@Composable
private fun DramaDetailTopBar(title: String, onBack: () -> Unit, tint: Color) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = tint) }
        Text(title, color = tint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 16.dp))
    }
}

@Composable
private fun DramaPoster(url: String, modifier: Modifier, radius: Dp) {
    Box(modifier.clip(RoundedCornerShape(radius)).background(Color.Black.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MovieFilter, null, tint = Color.White.copy(alpha = .4f), modifier = Modifier.size(30.dp))
        DramaPicture(url, Modifier.fillMaxSize())
    }
}

@Composable
private fun DramaAvatar(url: String, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Person, null, Modifier.size(size * .6f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        DramaPicture(url, Modifier.fillMaxSize())
    }
}

@Composable
private fun DramaPicture(url: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    if (url.isNotEmpty()) AsyncImage(model = rememberPicModel(url), contentDescription = null, modifier = modifier, contentScale = scale)
}

@Composable
private fun DramaPagingFooter(loading: Boolean, error: String, label: String, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.4.dp, color = DramaDetailAccent)
        else if (error.isNotEmpty()) { Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); TextButton(onClick = retry) { Text("重试") } }
        else Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun JSONObject.text(key: String): String = opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim().orEmpty()
internal fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.let { rows -> (0 until rows.length()).mapNotNull { rows.optJSONObject(it) } }.orEmpty()
internal fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { rows -> (0 until rows.length()).mapNotNull { rows.opt(it)?.takeUnless { v -> v == JSONObject.NULL }?.toString()?.takeIf(String::isNotEmpty) } }.orEmpty()
internal fun JSONObject.entries(key: String): List<JSONObject> = optJSONArray(key)?.let { rows -> (0 until rows.length()).mapNotNull { index -> when (val entry = rows.opt(index)) { is JSONObject -> JSONObject(entry.toString()).apply { if (!has("text")) put("text", text("name")) }; is String -> JSONObject().put("text", entry); else -> null } } }.orEmpty()
internal fun JSONObject.stableId(): String = text("id").ifEmpty { toString().hashCode().toString() }
private fun JSONObject.toDramaWork(sourceKey: String) = DramaItem(id = text("id"), name = text("name"), pic = text("cover"), remarks = text("remarks"), sourceKey = sourceKey)
internal fun dramaDetailCount(value: Int): String = when { value >= 100_000_000 -> "%.1f".format(value / 100_000_000.0).removeSuffix(".0") + "亿"; value >= 10_000 -> "%.1f".format(value / 10_000.0).removeSuffix(".0") + "万"; else -> value.toString() }
private tailrec fun dramaActivity(context: Context): Activity? = when (context) { is Activity -> context; is ContextWrapper -> dramaActivity(context.baseContext); else -> null }
