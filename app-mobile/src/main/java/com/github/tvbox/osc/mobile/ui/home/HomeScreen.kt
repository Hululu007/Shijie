package com.github.tvbox.osc.mobile.ui.home

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.MovieSort
import com.github.tvbox.osc.mobile.data.HomeState
import com.github.tvbox.osc.mobile.ui.component.StateHint
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.PagePadding
import com.github.tvbox.osc.mobile.ui.theme.SpaceLg
import com.github.tvbox.osc.mobile.ui.theme.SpaceMd
import com.github.tvbox.osc.mobile.ui.theme.SpaceSm
import com.github.tvbox.osc.mobile.ui.theme.Surface
import com.github.tvbox.osc.mobile.ui.theme.SurfaceAlt
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary

@Composable
fun HomeScreen(
    state: HomeState,
    onRetry: () -> Unit,
    onGoSettings: () -> Unit,
    onPickSite: () -> Unit,
) {
    when (state) {
        is HomeState.Loading -> Centered { CircularProgressIndicator(color = Amber, strokeWidth = 3.dp) }

        is HomeState.NeedApi -> Centered {
            StateHint(
                title = "还没有配置接口",
                detail = "去设置里填入一个 TVBox 接口地址就能开始",
                action = { FilledPill("去设置", onGoSettings) },
            )
        }

        is HomeState.Error -> Centered {
            StateHint(
                title = state.message,
                action = { FilledPill("重试", onRetry) },
            )
        }

        is HomeState.Ready -> HomeContent(state, onPickSite)
    }
}

@Composable
private fun HomeContent(data: HomeState.Ready, onPickSite: () -> Unit) {
    val hero = data.videos.firstOrNull { !it.pic.isNullOrBlank() } ?: data.videos.firstOrNull()

    LazyColumn(Modifier.fillMaxSize()) {
        item { HomeHeader(data.sourceName, onPickSite) }

        if (hero != null) item { HeroCard(hero) }

        if (data.categories.isNotEmpty()) {
            item { SectionLabel("分类") }
            item { CategoryRow(data.categories) }
        }

        if (data.videos.isNotEmpty()) {
            item { SectionLabel("最近更新", trailing = "${data.videos.size} 部") }
            item { PosterRail(data.videos) }
        }

        item { Spacer(Modifier.height(130.dp)) }
    }
}

@Composable
private fun HomeHeader(sourceName: String, onPickSite: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = PagePadding, end = PagePadding, top = 52.dp, bottom = SpaceLg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Koreplay", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Surface)
                    .clickable(onClick = onPickSite)
                    .padding(start = 11.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sourceName.ifBlank { "选择站源" },
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 230.dp),
                )
                Spacer(Modifier.width(3.dp))
                Icon(Icons.Rounded.ExpandMore, "切换站源", tint = TextTertiary, modifier = Modifier.size(16.dp))
            }
        }
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = TextPrimary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun HeroCard(video: Movie.Video) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding)
            .height(212.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(SurfaceAlt, Surface)))
    ) {
        AsyncImage(
            model = rememberPicModel(video.pic),
            contentDescription = video.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color(0x33000000),
                        1f to Color(0xD908080E),
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 76.dp, bottom = 16.dp)
        ) {
            Text(
                text = video.name,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = metaLine(video)
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .size(46.dp)
                .clip(CircleShape)
                .background(Amber),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "播放", tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun CategoryRow(categories: List<MovieSort.SortData>) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(SpaceSm),
        modifier = Modifier.padding(bottom = SpaceSm),
    ) {
        items(categories) { c ->
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Surface)
                    .padding(horizontal = 15.dp, vertical = 8.dp),
            ) {
                Text(c.name, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }
    }
}

@Composable
private fun PosterRail(videos: List<Movie.Video>) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(SpaceMd),
    ) {
        items(videos) { v -> PosterCard(v) }
    }
}

@Composable
private fun PosterCard(video: Movie.Video) {
    Column(Modifier.width(104.dp)) {
        Box(
            Modifier
                .width(104.dp)
                .height(156.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(SurfaceAlt, Surface)))
        ) {
            AsyncImage(
                model = rememberPicModel(video.pic),
                contentDescription = video.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            badgeOf(video)?.let { badge ->
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = video.name,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!video.type.isNullOrBlank()) {
            Text(
                text = video.type,
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, trailing: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = PagePadding, end = PagePadding, top = SpaceLg, bottom = SpaceMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = TextPrimary, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = TextTertiary)
        }
    }
}

@Composable
private fun FilledPill(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Amber)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = Color.White)
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

/** 豆瓣源的 note 是「评分：0」，没意义的就不显示 */
private fun badgeOf(v: Movie.Video): String? =
    v.note?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "评分：0" }

private fun metaLine(v: Movie.Video): String {
    val parts = ArrayList<String>(4)
    badgeOf(v)?.let { parts.add(it) }
    if (v.year > 0) parts.add(v.year.toString())
    if (!v.type.isNullOrBlank()) parts.add(v.type)
    if (!v.area.isNullOrBlank()) parts.add(v.area)
    return parts.joinToString(" · ")
}
