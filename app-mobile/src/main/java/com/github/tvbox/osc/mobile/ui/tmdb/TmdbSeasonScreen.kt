package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.tmdb.TmdbAggregateCredits
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbImages
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeasonUiState(
    val loading: Boolean = true,
    val error: String = "",
    val detail: TmdbSeasonDetail? = null,
    val credits: TmdbAggregateCredits? = null,
    val images: TmdbImages? = null,
)

class TmdbSeasonViewModel : ViewModel() {
    private val _state = MutableStateFlow(SeasonUiState())
    val state = _state.asStateFlow()
    private var loadedKey = ""

    fun start(tvId: Int, seasonNumber: Int) {
        val key = "$tvId-$seasonNumber"
        if (loadedKey == key) return
        loadedKey = key
        load(tvId, seasonNumber)
    }

    fun load(tvId: Int, seasonNumber: Int) {
        _state.update { SeasonUiState(loading = true) }
        viewModelScope.launch {
            try {
                val detail = TmdbApi.getTvSeasonDetail(tvId, seasonNumber)
                val credits = TmdbApi.getTvSeasonAggregateCredits(tvId, seasonNumber)
                val images = TmdbApi.getTvSeasonImages(tvId, seasonNumber)
                _state.update { it.copy(loading = false, detail = detail, credits = credits, images = images) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: e.toString()) }
            }
        }
    }
}

/**
 * TMDB 季详情页，一比一复刻 PeekPro TmdbSeasonView 移动端布局：
 * 0.65 屏高海报头图 + 渐变 + 剧名/季名/年份/集数；简介 / 主演阵容 / 海报集 / 分集剧情(手风琴)。
 */
@Composable
fun TmdbSeasonScreen(
    tvId: Int,
    seasonNumber: Int,
    tvName: String?,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
) {
    val vm: TmdbSeasonViewModel = viewModel(key = "tmdb_season_${tvId}_$seasonNumber")
    LaunchedEffect(tvId, seasonNumber) { vm.start(tvId, seasonNumber) }
    val state by vm.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    // 实底主题页，可能从沉浸海报详情页推入：声明主题基调图标防止底页浅色声明踩踏
    SystemBarIconClaim(lightIcons = scheme.background.isDarkTone())
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val scroll = rememberScrollState()
    var expandedIndex by remember { mutableStateOf(-1) }

    // 横屏屏高矮：头图占屏高 72%，下面的集列表露得出来
    val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
    val expandedHeight = screenH * if (landscape) 0.72f else 0.65f
    // 收起阈值与原逻辑一致：头图比阈值高出 5% 屏高
    val threshold = with(LocalDensity.current) { (expandedHeight - screenH * 0.05f - 56.dp - 32.dp).toPx() }
    val isPinned = scroll.value >= threshold

    if (state.loading) {
        Box(Modifier.fillMaxSize().background(scheme.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.primary)
        }
        return
    }
    val season = state.detail
    if (season == null) {
        Box(Modifier.fillMaxSize().background(scheme.background), contentAlignment = Alignment.Center) {
            Text("未找到季信息", color = scheme.onSurfaceVariant)
        }
        return
    }

    val heroUrl = TmdbApi.getImageUrl(
        season.posterPath ?: state.images?.posters?.firstOrNull()?.filePath,
        "original",
    )

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            Box(Modifier.fillMaxWidth().height(expandedHeight)) {
                if (heroUrl.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(heroUrl),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(Color(0xFF121212)))
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.4f to Color.Transparent,
                                0.6f to Color.Black.copy(alpha = 0.3f),
                                0.8f to Color.Black.copy(alpha = 0.7f),
                                1.0f to Color.Black.copy(alpha = 0.9f),
                            ),
                        ),
                    ),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                ) {
                    tvName?.takeIf { it.isNotEmpty() }?.let {
                        Text(it, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.7f))
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        season.name ?: "第 $seasonNumber 季",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 34.sp,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        season.airDate?.take(4)?.takeIf { it.isNotEmpty() }?.let {
                            Text(it, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White)
                            Spacer(Modifier.width(12.dp))
                        }
                        Text("共 ${season.episodes.size} 集", fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f))
                    }
                }
            }

            Column(
                Modifier
                    .horizontalSafePadding()
                    .then(if (landscape) Modifier.readableWidth(960.dp) else Modifier.fillMaxWidth())
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(20.dp))
                season.overview?.takeIf { it.isNotEmpty() }?.let {
                    Text(
                        it,
                        fontSize = 16.sp,
                        lineHeight = 26.sp,
                        color = scheme.onSurface.copy(alpha = 0.8f),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(24.dp))
                }

                // 主演阵容
                val cast = state.credits?.cast.orEmpty()
                if (cast.isNotEmpty()) {
                    Text("主演阵容", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    Spacer(Modifier.height(16.dp))
                    LazyRow(Modifier.height(160.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(cast) { actor ->
                            Column(
                                Modifier
                                    .width(100.dp)
                                    .clickable { onOpenPerson(actor.id) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                AvatarImage(
                                    url = TmdbApi.getImageUrl(actor.profilePath, "w185"),
                                    size = 90,
                                    name = actor.name,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(actor.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                actor.roles.firstOrNull()?.character?.let { role ->
                                    Text(role, fontSize = 12.sp, color = scheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }

                // 海报集
                val posters = state.images?.posters.orEmpty().take(10)
                if (posters.isNotEmpty()) {
                    Text("海报集", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    Spacer(Modifier.height(16.dp))
                    LazyRow(Modifier.height(180.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(posters) { img ->
                            PosterImage(
                                url = TmdbApi.getImageUrl(img.filePath, "w500"),
                                width = 120,
                                height = 180,
                            )
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }

                // 分集剧情
                Text("分集剧情", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                Spacer(Modifier.height(16.dp))
                season.episodes.forEachIndexed { index, ep ->
                    EpisodeAccordionCard(
                        episode = ep,
                        expanded = expandedIndex == index,
                        onClick = { expandedIndex = if (expandedIndex == index) -1 else index },
                        onOpenPerson = onOpenPerson,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(40.dp))
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = if (isPinned) scheme.onSurface else Color.White,
                )
            }
        }
    }
}

/** 分集手风琴卡片（140x80 剧照 + EP 徽标 + 集名 + 评分/时长；展开后简介 + 客串嘉宾） */
@Composable
fun EpisodeAccordionCard(
    episode: TmdbEpisodeDetail,
    expanded: Boolean,
    onClick: () -> Unit,
    onOpenPerson: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(width = 140.dp, height = 80.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val still = TmdbApi.getImageUrl(episode.stillPath, "w300")
                if (still.isNotEmpty()) {
                    AsyncImage(model = rememberPicModel(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface2(
                        color = scheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Text(
                            "EP ${episode.episodeNumber ?: 0}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    episode.airDate?.let {
                        Text(it, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    episode.name ?: "Episode ${episode.episodeNumber}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    episode.voteAverage?.takeIf { it > 0 }?.let {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFA000), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("%.1f".format(it), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                        Spacer(Modifier.width(12.dp))
                    }
                    episode.runtime?.let {
                        Text("$it min", fontSize = 12.sp, color = scheme.outline)
                    }
                }
            }
        }

        if (expanded) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.outlineVariant.copy(alpha = 0.3f)))
            Spacer(Modifier.height(16.dp))
            Text(
                episode.overview?.takeIf { it.isNotEmpty() } ?: "暂无剧情简介",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = if (episode.overview.isNullOrEmpty()) scheme.outline else scheme.onSurface.copy(alpha = 0.85f),
                fontStyle = if (episode.overview.isNullOrEmpty()) androidx.compose.ui.text.font.FontStyle.Italic else null,
            )
            val guests = episode.guestStars.orEmpty()
            if (guests.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("客串嘉宾", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                Spacer(Modifier.height(12.dp))
                LazyRow(Modifier.height(100.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(guests) { guest ->
                        Column(
                            Modifier
                                .width(70.dp)
                                .clickable { onOpenPerson(guest.id) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AvatarImage(
                                url = TmdbApi.getImageUrl(guest.profilePath, "w185"),
                                size = 50,
                                name = guest.name,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(guest.name, fontSize = 11.sp, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Surface2(color: Color, shape: RoundedCornerShape, content: @Composable () -> Unit) {
    Box(Modifier.clip(shape).background(color)) { content() }
}
