package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.github.tvbox.osc.mobile.tmdb.TmdbCredits
import com.github.tvbox.osc.mobile.tmdb.TmdbMovieDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbTvDetail
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlotUiState(
    val loading: Boolean = true,
    val error: String = "",
    val tv: TmdbTvDetail? = null,
    val season: TmdbSeasonDetail? = null,
    val seasonLoading: Boolean = false,
    val credits: TmdbAggregateCredits? = null,
    val selectedSeason: Int = 1,
    val movie: TmdbMovieDetail? = null,
    val movieCredits: TmdbCredits? = null,
)

class TmdbPlotViewModel : ViewModel() {
    private val _state = MutableStateFlow(PlotUiState())
    val state = _state.asStateFlow()
    private var started = false
    var tmdbId = 0
        private set
    var isMovie = true
        private set

    fun start(tmdbId: Int, isMovie: Boolean) {
        if (started && this.tmdbId == tmdbId && this.isMovie == isMovie) return
        started = true
        this.tmdbId = tmdbId
        this.isMovie = isMovie
        load()
    }

    fun load() {
        _state.update { PlotUiState(loading = true) }
        viewModelScope.launch {
            try {
                if (isMovie) {
                    val movie = TmdbApi.getMovieDetail(tmdbId)
                    val credits = TmdbApi.getMovieCredits(tmdbId)
                    _state.update { it.copy(loading = false, movie = movie, movieCredits = credits) }
                } else {
                    val tv = TmdbApi.getTvDetail(tmdbId)
                    val seasonNumber = tv.seasons.firstOrNull { it.seasonNumber == 1 }?.seasonNumber
                        ?: tv.seasons.firstOrNull()?.seasonNumber ?: 1
                    _state.update { it.copy(loading = false, tv = tv, selectedSeason = seasonNumber) }
                    loadSeason(seasonNumber)
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: e.toString()) }
            }
        }
    }

    fun loadSeason(seasonNumber: Int) {
        _state.update { it.copy(seasonLoading = true, selectedSeason = seasonNumber) }
        viewModelScope.launch {
            try {
                val detail = TmdbApi.getTvSeasonDetail(tmdbId, seasonNumber)
                val credits = TmdbApi.getTvSeasonAggregateCredits(tmdbId, seasonNumber)
                _state.update { it.copy(seasonLoading = false, season = detail, credits = credits) }
            } catch (_: Exception) {
                _state.update { it.copy(seasonLoading = false) }
            }
        }
    }
}

// 剧情档案可读配色（PeekPro readableTheme）：黑玻璃容器 + 白字。
// 详情 tab（沉浸海报背景）和播放器侧板（不透明深底）共用同一套，
// 不吃外层主题——外层是浅色模式时白字贴浅底会整页看不见
private val PlotReadableScheme = androidx.compose.material3.darkColorScheme(
    background = Color.Transparent,
    surface = Color.Transparent,
    surfaceContainer = Color.Black.copy(alpha = 0.30f),
    surfaceContainerHighest = Color.Black.copy(alpha = 0.36f),
    surfaceContainerLow = Color.Black.copy(alpha = 0.24f),
    onSurface = Color.White,
    onSurfaceVariant = Color.White.copy(alpha = 0.72f),
    outline = Color.White.copy(alpha = 0.45f),
    outlineVariant = Color.White.copy(alpha = 0.16f),
    primaryContainer = Color.White.copy(alpha = 0.12f),
    onPrimaryContainer = Color.White,
    primary = Color.White.copy(alpha = 0.92f),
    secondaryContainer = Color.White.copy(alpha = 0.12f),
    onSecondaryContainer = Color.White,
)

// 裸 Text/Icon 读 LocalContentColor（默认黑）不吃 colorScheme，必须显式给白色默认值
private val PlotReadableContentColor = Color.White.copy(alpha = 0.94f)

/**
 * VOD 详情页「剧情」Tab，一比一复刻 PeekPro 的
 * T4TmdbMovieContent / T4TmdbSeasonContent（Tab 内嵌模式，无标题栏）。
 */
@Composable
fun TmdbPlotTab(
    tmdbId: Int,
    isMovie: Boolean,
    onOpenPerson: (Int, String?) -> Unit,
) {
    val vm: TmdbPlotViewModel = viewModel(key = "tmdb_plot_${if (isMovie) "m" else "t"}$tmdbId")
    LaunchedEffect(tmdbId, isMovie) { vm.start(tmdbId, isMovie) }
    val state by vm.state.collectAsStateWithLifecycle()

    androidx.compose.material3.MaterialTheme(colorScheme = PlotReadableScheme) {
        CompositionLocalProvider(LocalContentColor provides PlotReadableContentColor) {
            PlotTabContent(vm, state, isMovie, onOpenPerson)
        }
    }
}

@Composable
private fun PlotTabContent(
    vm: TmdbPlotViewModel,
    state: PlotUiState,
    isMovie: Boolean,
    onOpenPerson: (Int, String?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme

    if (state.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.primary)
        }
        return
    }
    if (state.error.isNotEmpty() || (isMovie && state.movie == null)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (isMovie) "无法获取电影信息" else "无法获取剧集信息",
                    color = scheme.onSurfaceVariant,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = scheme.secondaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { vm.load() },
                ) {
                    Text("重试", color = scheme.onSecondaryContainer, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 40.dp),
    ) {
        if (isMovie) {
            MoviePlotContent(state, onOpenPerson)
        } else {
            SeasonPlotContent(vm, state, onOpenPerson)
        }
    }
}

// ---------- 电影档案 ----------

@Composable
private fun MoviePlotContent(state: PlotUiState, onOpenPerson: (Int, String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val movie = state.movie ?: return

    movie.overview?.takeIf { it.isNotEmpty() }?.let {
        Text(
            it,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = scheme.onSurface.copy(alpha = 0.8f),
        )
        Spacer(Modifier.height(20.dp))
    }

    // 信息 chips
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        InfoChipList(movie)
    }
    Spacer(Modifier.height(20.dp))

    // 演员阵容
    val cast = state.movieCredits?.cast.orEmpty().take(10)
    if (cast.isNotEmpty()) {
        Text("演员阵容", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        LazyRow(Modifier.height(100.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cast) { actor ->
                Column(
                    Modifier
                        .width(65.dp)
                        .clickable { onOpenPerson(actor.id, actor.name) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlotAvatar(
                        url = TmdbApi.getImageUrl(actor.profilePath, "w185"),
                        size = 55,
                        name = actor.name,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(actor.name, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    actor.character?.takeIf { it.isNotEmpty() }?.let {
                        Text(it, fontSize = 9.sp, color = scheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    // 幕后团队
    val crew = state.movieCredits?.crew.orEmpty()
    val directors = crew.filter { it.job == "Director" }
    val writers = crew.filter { it.job == "Screenplay" || it.job == "Writer" }.take(3)
    val displayCrew = directors + writers
    if (displayCrew.isNotEmpty()) {
        Text("幕后团队", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            displayCrew.forEach { member ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
                        .clickable { onOpenPerson(member.id, member.name) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlotAvatarSmall(
                        url = TmdbApi.getImageUrl(member.profilePath, "w185"),
                        name = member.name,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(member.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (member.job == "Director") "导演" else "编剧",
                            fontSize = 10.sp,
                            color = scheme.outline,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoChipList(movie: TmdbMovieDetail) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        movie.releaseDate?.takeIf { it.isNotEmpty() }?.let {
            PlotChip(icon = Icons.Rounded.CalendarToday, text = it.substringBefore("-"), tint = scheme.primary, bg = scheme.surfaceContainerHighest.copy(alpha = 0.5f), textColor = scheme.onSurface, bold = false)
        }
        movie.runtime?.takeIf { it > 0 }?.let { runtime ->
            val hours = runtime / 60
            val minutes = runtime % 60
            val text = if (hours > 0) "${hours}小时${minutes}分钟" else "${minutes}分钟"
            PlotChip(icon = Icons.Rounded.AccessTime, text = text, tint = scheme.primary, bg = scheme.surfaceContainerHighest.copy(alpha = 0.5f), textColor = scheme.onSurface, bold = false)
        }
        movie.voteAverage?.takeIf { it > 0 }?.let {
            PlotChip(icon = Icons.Rounded.Star, text = "%.1f".format(it), tint = Color(0xFFFFA000), bg = Color(0xFFFFA000).copy(alpha = 0.15f), textColor = Color(0xFFFFA000), bold = true)
        }
        if (movie.genres.isNotEmpty()) {
            PlotChip(icon = Icons.Rounded.Category, text = movie.genres.take(3).joinToString(" / ") { it.name }, tint = scheme.primary, bg = scheme.surfaceContainerHighest.copy(alpha = 0.5f), textColor = scheme.onSurface, bold = false)
        }
    }
}

@Composable
private fun PlotChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, tint: Color, bg: Color, textColor: Color, bold: Boolean) {
    Surface(color = bg, shape = RoundedCornerShape(16.dp)) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text,
                fontSize = 12.sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------- 剧集档案 ----------

@Composable
private fun SeasonPlotContent(vm: TmdbPlotViewModel, state: PlotUiState, onOpenPerson: (Int, String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tv = state.tv ?: return

    // 季选择器
    LazyRow(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(tv.seasons) { season ->
            val selected = season.seasonNumber == state.selectedSeason
            Surface(
                color = if (selected) scheme.primary else scheme.surfaceContainerHighest.copy(alpha = 0.3f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { vm.loadSeason(season.seasonNumber) },
            ) {
                Text(
                    season.name ?: "第 ${season.seasonNumber} 季",
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) scheme.onPrimary else scheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.outlineVariant.copy(alpha = 0.1f)))

    if (state.seasonLoading) {
        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.primary)
        }
        return
    }
    val season = state.season ?: return

    season.overview?.takeIf { it.isNotEmpty() }?.let {
        Spacer(Modifier.height(12.dp))
        Text(
            it,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = scheme.onSurface.copy(alpha = 0.8f),
        )
        Spacer(Modifier.height(20.dp))
    }

    // 主演阵容
    val cast = state.credits?.cast.orEmpty().take(10)
    if (cast.isNotEmpty()) {
        Text("主演阵容", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        LazyRow(Modifier.height(90.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cast) { actor ->
                Column(
                    Modifier
                        .width(60.dp)
                        .clickable { onOpenPerson(actor.id, actor.name) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlotAvatar(
                        url = TmdbApi.getImageUrl(actor.profilePath, "w185"),
                        size = 52,
                        name = actor.name,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(actor.name, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    // 分集剧情
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("分集剧情", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Surface(
            color = scheme.primaryContainer.copy(alpha = 0.5f),
            shape = RoundedCornerShape(4.dp),
        ) {
            Text(
                "共 ${season.episodes.size} 集",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
    Spacer(Modifier.height(10.dp))

    var expanded by remember(season.seasonNumber) { mutableStateOf(-1) }
    season.episodes.forEachIndexed { index, ep ->
        PlotEpisodeCard(
            episode = ep,
            expanded = expanded == index,
            onClick = { expanded = if (expanded == index) -1 else index },
            onOpenPerson = onOpenPerson,
        )
        Spacer(Modifier.height(10.dp))
    }
}

/** 分集卡片：100x56 剧照 + EP 徽标 + 评分 + 集名 + 时长/日期；展开后简介 + 本集演员 */
@Composable
private fun PlotEpisodeCard(
    episode: com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail,
    expanded: Boolean,
    onClick: () -> Unit,
    onOpenPerson: (Int, String?) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(width = 120.dp, height = 68.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val still = TmdbApi.getImageUrl(episode.stillPath, "w300")
                if (still.isNotEmpty()) {
                    AsyncImage(model = rememberPicModel(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = scheme.primaryContainer,
                        shape = RoundedCornerShape(3.dp),
                    ) {
                        Text(
                            "EP${episode.episodeNumber}",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    episode.voteAverage?.takeIf { it > 0 }?.let {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFA000), modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("%.1f".format(it), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    episode.name ?: "Episode ${episode.episodeNumber}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episode.runtime != null || episode.airDate != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        listOfNotNull(
                            episode.runtime?.let { "${it}分钟" },
                            episode.airDate,
                        ).joinToString(" • "),
                        fontSize = 10.sp,
                        color = scheme.outline,
                    )
                }
            }
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.outlineVariant.copy(alpha = 0.2f)))
            Spacer(Modifier.height(10.dp))
            Text(
                episode.overview?.takeIf { it.isNotEmpty() } ?: "暂无剧情简介",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = if (episode.overview.isNullOrEmpty()) scheme.outline else scheme.onSurface,
                fontStyle = if (episode.overview.isNullOrEmpty()) androidx.compose.ui.text.font.FontStyle.Italic else null,
            )
            val guests = episode.guestStars.orEmpty()
            if (guests.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("本集演员", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                Spacer(Modifier.height(8.dp))
                LazyRow(Modifier.height(80.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(guests.take(6)) { actor ->
                        Column(
                            Modifier
                                .width(50.dp)
                                .clickable { onOpenPerson(actor.id, actor.name) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PlotAvatar(
                                url = TmdbApi.getImageUrl(actor.profilePath, "w185"),
                                size = 44,
                                name = actor.name,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(actor.name, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            actor.character?.takeIf { it.isNotEmpty() }?.let {
                                Text(it, fontSize = 8.sp, color = scheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlotAvatar(url: String, size: Int, name: String) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size.dp)
            .shadow(2.dp, CircleShape)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(model = rememberPicModel(url), contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Rounded.Person, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(size.dp / 2.5f))
        }
    }
}

@Composable
private fun PlotAvatarSmall(url: String, name: String) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(model = rememberPicModel(url), contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Rounded.Person, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        }
    }
}

/**
 * 全屏播放器的 TMDB 剧情侧边面板，一比一复刻 PeekPro T4TmdbSidePanel：
 * 右侧滑入（宽 40% 屏宽、300~450），95% 不透明底、左圆角 16、
 * 头部（电影/剧集图标 + 标题 + TMDB 档案副题 + 关闭），内容是电影/季档案。
 */
@Composable
fun TmdbPlotSidePanel(
    tmdbId: Int,
    isMovie: Boolean,
    title: String,
    visible: Boolean,
    onDismiss: () -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
) {
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    val panelWidth = (screenW * 0.4f).coerceIn(300.dp, 450.dp)
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        // 遮罩：black54，淡入淡出，点击关闭
        AnimatedVisibility(
            visible = visible,
            enter = com.github.tvbox.osc.mobile.ui.anim.AppMotion.scrimEnter(),
            exit = com.github.tvbox.osc.mobile.ui.anim.AppMotion.scrimExit(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.54f))
                    .clickable { onDismiss() },
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = com.github.tvbox.osc.mobile.ui.anim.AppMotion.panelEnter(),
            exit = com.github.tvbox.osc.mobile.ui.anim.AppMotion.panelExit(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            // 面板底色固定深色不透明：盖在播放画面上（半透明会把画面弹幕透进来），
            // 且不能用外层主题 background——浅色模式下会是浅底白字，整页看不清。
            // 0xFF16181D = PeekPro readableTheme 底色，同 TmdbPersonSheet.SheetBg
            Box(
                Modifier
                    .width(panelWidth)
                    .fillMaxHeight()
                    .background(Color(0xFF16181D)),
            ) {
                androidx.compose.material3.MaterialTheme(colorScheme = PlotReadableScheme) {
                    CompositionLocalProvider(LocalContentColor provides PlotReadableContentColor) {
                        val scheme = MaterialTheme.colorScheme
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(top = statusTop, bottom = navBottom),
                        ) {
                    // 头部
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (isMovie) Icons.Rounded.Movie else Icons.Rounded.Tv,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (isMovie) "TMDB 电影档案" else "TMDB 剧情档案",
                                fontSize = 10.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                                .clickable { onDismiss() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "关闭",
                                tint = scheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(scheme.outlineVariant.copy(alpha = 0.1f)),
                    )
                    Box(Modifier.fillMaxSize()) {
                        TmdbPlotTab(
                            tmdbId = tmdbId,
                            isMovie = isMovie,
                            onOpenPerson = onOpenPersonSheet,
                        )
                    }
                        }
                    }
                }
            }
        }
    }
}
