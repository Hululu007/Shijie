package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Facebook
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import androidx.compose.ui.platform.LocalContext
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
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbExternalIds
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonCreditEntry
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonCredits
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonImages
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.isDarkTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PersonUiState(
    val loading: Boolean = true,
    val error: String = "",
    val detail: TmdbPersonDetail? = null,
    val credits: TmdbPersonCredits? = null,
    val images: TmdbPersonImages? = null,
    val externalIds: TmdbExternalIds? = null,
)

class TmdbPersonViewModel : ViewModel() {
    private val _state = MutableStateFlow(PersonUiState())
    val state = _state.asStateFlow()
    private var loadedId = -1

    fun start(personId: Int) {
        if (loadedId == personId) return
        loadedId = personId
        load(personId)
    }

    fun load(personId: Int) {
        _state.update { PersonUiState(loading = true) }
        viewModelScope.launch {
            try {
                val detail = TmdbApi.getPersonDetail(personId)
                val credits = TmdbApi.getPersonCombinedCredits(personId)
                val images = TmdbApi.getPersonImages(personId)
                val ids = TmdbApi.getPersonExternalIds(personId)
                _state.update { it.copy(loading = false, detail = detail, credits = credits, images = images, externalIds = ids) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: e.toString()) }
            }
        }
    }
}

/**
 * TMDB 人物详情页，一比一复刻 PeekPro TmdbPersonView 移动端布局：
 * 0.6 屏高头像头图 + 五段渐变遮罩 + 底部姓名；基础信息 / 简介(可展开) /
 * 外部链接 / 相册 / 影视作品（出演/制作 + 全部/电影/剧集筛选）。
 */
@Composable
fun TmdbPersonScreen(
    personId: Int,
    onBack: () -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
) {
    val vm: TmdbPersonViewModel = viewModel(key = "tmdb_person_$personId")
    LaunchedEffect(personId) { vm.start(personId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    // 实底主题页，可能从沉浸海报详情页推入：声明主题基调图标防止底页浅色声明踩踏
    SystemBarIconClaim(lightIcons = scheme.background.isDarkTone())
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val context = LocalContext.current
    val scroll = rememberScrollState()

    // 横屏屏高矮：头图占屏高 78%，竖版人物照放左侧原比例显示
    val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
    val heroFraction = if (landscape) 0.78f else 0.6f
    val expandedHeight = screenH * heroFraction
    val threshold = with(LocalDensity.current) { (screenH * heroFraction - 56.dp - 32.dp).toPx() }
    val isPinned = scroll.value >= threshold

    var creditType by remember { mutableStateOf("cast") }   // cast | crew
    var creditFilter by remember { mutableStateOf("all") }  // all | movie | tv
    var bioExpanded by remember { mutableStateOf(false) }

    if (state.loading) {
        Box(Modifier.fillMaxSize().background(scheme.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.primary)
        }
        return
    }
    if (state.error.isNotEmpty() || state.detail == null) {
        Box(Modifier.fillMaxSize().background(scheme.background), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("未找到人物信息", color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = scheme.secondaryContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { vm.load(personId) },
                ) {
                    Text("重试", color = scheme.onSecondaryContainer, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
        return
    }
    val person = state.detail ?: return

    val castCredits = state.credits?.cast.orEmpty()
        .filter { creditFilter == "all" || it.mediaType == creditFilter }
        .sortedByDescending { it.date ?: "" }
    val crewCredits = state.credits?.crew.orEmpty()
        .filter { creditFilter == "all" || it.mediaType == creditFilter }
        .sortedByDescending { it.date ?: "" }

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            // ---------- 头图 ----------
            Box(Modifier.fillMaxWidth().height(expandedHeight)) {
                val profileUrl = TmdbApi.getImageUrl(person.profilePath, "h632")
                if (profileUrl.isNotEmpty() && landscape) {
                    // 横屏：模糊放大的同图铺底，人物照按 2:3 放在左侧（标题在照片右边）
                    AsyncImage(
                        model = rememberPicModel(profileUrl),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur(28.dp).graphicsLayer { alpha = 0.55f },
                    )
                    AsyncImage(
                        model = rememberPicModel(profileUrl),
                        contentDescription = person.name,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier
                            .horizontalSafePadding()
                            .padding(start = 20.dp, top = 56.dp, bottom = 20.dp)
                            .fillMaxHeight()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(14.dp)),
                    )
                } else if (profileUrl.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(profileUrl),
                        contentDescription = person.name,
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
                        .horizontalSafePadding()
                        // 横屏时名字排在左侧人物照的右边
                        .padding(start = if (landscape && profileUrl.isNotEmpty()) 20.dp + (expandedHeight - 76.dp) * 2f / 3f else 0.dp)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                ) {
                    Text(
                        person.name,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 34.sp,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    person.knownForDepartment?.takeIf { it.isNotEmpty() }?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f))
                    }
                }
            }

            // ---------- 内容 ----------
            Column(
                Modifier
                    .horizontalSafePadding()
                    .then(if (landscape) Modifier.readableWidth(960.dp) else Modifier.fillMaxWidth())
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(20.dp))
                InfoRow("领域", person.knownForDepartment)
                if ((person.gender ?: 0) > 0) InfoRow("性别", person.genderText)
                InfoRow("出生日期", person.birthday)
                InfoRow("去世日期", person.deathday)
                InfoRow("出生地", person.placeOfBirth, maxLines = 2)
                person.alsoKnownAs?.takeIf { it.isNotEmpty() }?.let { names ->
                    Spacer(Modifier.height(12.dp))
                    Text("别名", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        names.forEach { n ->
                            Surface(
                                color = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    n,
                                    fontSize = 12.sp,
                                    color = scheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))

                // 简介
                val bio = person.biography.orEmpty()
                if (bio.isNotEmpty()) {
                    Text("简介", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        bio,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = scheme.onSurface.copy(alpha = 0.8f),
                        maxLines = if (bioExpanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.clickable { bioExpanded = !bioExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (bioExpanded) "收起" else "展开",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.primary,
                        )
                        Icon(
                            if (bioExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.height(32.dp))
                }

                // 外部链接
                val imdb = state.externalIds?.imdbId ?: person.imdbId
                SocialLinks(
                    imdbId = imdb,
                    facebookId = state.externalIds?.facebookId,
                    instagramId = state.externalIds?.instagramId,
                    twitterId = state.externalIds?.twitterId,
                )
                Spacer(Modifier.height(32.dp))

                // 相册
                val profiles = state.images?.profiles.orEmpty()
                if (profiles.isNotEmpty()) {
                    Text("相册", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    Spacer(Modifier.height(16.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(end = 20.dp)) {
                        items(profiles) { img ->
                            Box(
                                Modifier
                                    .size(width = 133.dp, height = 200.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(scheme.surfaceContainerHighest),
                            ) {
                                AsyncImage(
                                    model = rememberPicModel(TmdbApi.getImageUrl(img.filePath, "w300")),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }

                // 影视作品
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("影视作品", fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, modifier = Modifier.weight(1f))
                    Surface(
                        color = scheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(Modifier.padding(4.dp)) {
                            listOf("all" to "全部", "movie" to "电影", "tv" to "剧集").forEach { (key, label) ->
                                val selected = creditFilter == key
                                Surface(
                                    color = if (selected) scheme.primary else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { creditFilter = key },
                                ) {
                                    Text(
                                        label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row {
                    CreditTypeChip(
                        label = "出演 (${state.credits?.cast?.size ?: 0})",
                        selected = creditType == "cast",
                        onClick = { creditType = "cast" },
                    )
                    Spacer(Modifier.width(12.dp))
                    CreditTypeChip(
                        label = "制作 (${state.credits?.crew?.size ?: 0})",
                        selected = creditType == "crew",
                        onClick = { creditType = "crew" },
                    )
                }
                Spacer(Modifier.height(24.dp))

                val list = if (creditType == "cast") castCredits else crewCredits
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("暂无作品", color = scheme.onSurfaceVariant)
                    }
                } else {
                    list.forEach { entry ->
                        CreditEntryCard(entry = entry, onOpen = {
                            val isMovieEntry = entry.mediaType == "movie"
                            onOpenItem(entry.id, isMovieEntry)
                        })
                        Spacer(Modifier.height(12.dp))
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }

        // 返回按钮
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

@Composable
private fun InfoRow(label: String, value: String?, maxLines: Int = 1) {
    if (value.isNullOrEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(label, fontSize = 14.sp, color = scheme.onSurfaceVariant, modifier = Modifier.width(80.dp))
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CreditTypeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest.copy(alpha = 0.5f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/** 作品条目：48x72 海报 + 标题 + 副题 + 年份徽标/集数/评分 */
@Composable
fun CreditEntryCard(entry: TmdbPersonCreditEntry, onOpen: () -> Unit, compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.3f))
            .clickable(onClick = onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = if (compact) 40.dp else 48.dp, height = if (compact) 60.dp else 72.dp)
                .clip(RoundedCornerShape(if (compact) 6.dp else 8.dp))
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            val poster = TmdbApi.getImageUrl(entry.posterPath, "w92")
            if (poster.isNotEmpty()) {
                AsyncImage(model = rememberPicModel(poster), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(
                    Icons.Rounded.MovieCreation,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.width(if (compact) 12.dp else 16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.displayTitle,
                fontSize = if (compact) 14.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = if (entry.character != null) entry.character
            else listOfNotNull(entry.department, entry.job).joinToString(" / ")
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = if (compact) 12.sp else 14.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                entry.date?.let {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(4.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outline.copy(alpha = 0.3f),),
                    ) {
                        Text(
                            it.substringBefore("-"),
                            fontSize = if (compact) 9.sp else 11.sp,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = if (compact) 5.dp else 6.dp, vertical = if (compact) 1.dp else 2.dp),
                        )
                    }
                }
                entry.episodeCount?.let { n ->
                    Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
                    Text(
                        "$n 集",
                        fontSize = if (compact) 10.sp else 12.sp,
                        color = scheme.tertiary,
                    )
                }
                Spacer(Modifier.weight(1f))
                entry.voteAverage?.takeIf { it > 0 }?.let {
                    Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFA000), modifier = Modifier.size(if (compact) 12.dp else 16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "%.1f".format(it),
                        fontSize = if (compact) 11.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                    )
                }
            }
        }
    }
}

/** 社交链接按钮组 */
@Composable
fun SocialLinks(
    imdbId: String?,
    facebookId: String?,
    instagramId: String?,
    twitterId: String?,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    data class Link(val icon: ImageVector, val label: String, val url: String)
    val links = buildList {
        imdbId?.let { add(Link(Icons.Rounded.MovieCreation, "IMDb", "https://www.imdb.com/name/$it")) }
        facebookId?.let { add(Link(Icons.Rounded.Facebook, "Facebook", "https://www.facebook.com/$it")) }
        instagramId?.let { add(Link(Icons.Rounded.CameraAlt, "Instagram", "https://www.instagram.com/$it")) }
        twitterId?.let { add(Link(Icons.Rounded.AlternateEmail, "Twitter", "https://twitter.com/$it")) }
    }
    if (links.isEmpty()) return
    if (compact) {
        Text("社交媒体", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        Spacer(Modifier.height(10.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp)) {
        links.forEach { link ->
            Surface(
                color = scheme.surfaceContainerHighest.copy(alpha = if (compact) 0.5f else 1f),
                shape = RoundedCornerShape(if (compact) 10.dp else 12.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(if (compact) 10.dp else 12.dp))
                    .clickable {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                        }
                    },
            ) {
                Icon(
                    link.icon,
                    contentDescription = "Open ${link.label}",
                    tint = scheme.primary,
                    modifier = Modifier
                        .padding(if (compact) 10.dp else 12.dp)
                        .size(if (compact) 20.dp else 24.dp),
                )
            }
        }
    }
}
