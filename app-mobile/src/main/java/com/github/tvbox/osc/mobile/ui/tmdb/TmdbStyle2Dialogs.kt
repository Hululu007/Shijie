package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonCreditEntry
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonCredits
import com.github.tvbox.osc.mobile.tmdb.TmdbPersonDetail
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.time.LocalDate

private val Style2DialogBg = Color(0xF5182026)
private val Style2DialogText = Color.White.copy(alpha = 0.95f)
private val Style2DialogMuted = Color.White.copy(alpha = 0.55f)
private val Style2DialogLine = Color.White.copy(alpha = 0.12f)
private val Style2DialogTile = Color.White.copy(alpha = 0.05f)

@Composable
internal fun TmdbStyle2SynopsisDialog(
    state: TmdbDetailUiState,
    isMovie: Boolean,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    mediaData: JSONObject? = null,
) {
    Style2DialogFrame(isLandscape, onDismiss) { modifier ->
        SynopsisPanel(modifier, state, isMovie, onDismiss, mediaData)
    }
}

@Composable
private fun Style2DialogFrame(
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val config = LocalConfiguration.current
    val metrics = tmdbStyle2LayoutMetrics(config.screenWidthDp.dp, config.screenHeightDp.dp, isLandscape)
    val centered = isLandscape || config.screenWidthDp >= 600
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .75f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                .padding(if (centered) 16.dp else 0.dp),
            contentAlignment = if (centered) Alignment.Center else Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = metrics.dialogMaxWidth).fillMaxWidth()
                    .heightIn(max = maxHeight * if (isLandscape) .94f else .82f)
                    .pointerInput(Unit) { detectTapGestures {} },
                shape = if (centered) RoundedCornerShape(28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = Style2DialogBg,
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .15f)),
            ) { content(Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun Style2DialogClose(onDismiss: () -> Unit) {
    Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = .10f)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White.copy(alpha = .80f), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SynopsisPanel(
    modifier: Modifier,
    state: TmdbDetailUiState,
    isMovie: Boolean,
    onDismiss: () -> Unit,
    mediaData: JSONObject?,
) {
    val title = state.title
    fun rawString(key: String): String? = mediaData?.takeIf { it.has(key) && !it.isNull(key) }
        ?.optString(key)?.takeIf { it.isNotBlank() }
    val originalName = rawString(if (isMovie) "original_title" else "original_name")
    val date = rawString(if (isMovie) "release_date" else "first_air_date")
        ?: if (isMovie) state.movie?.releaseDate else state.tv?.firstAirDate
    val runtime = mediaData?.takeIf { it.has("runtime") && !it.isNull("runtime") }?.optInt("runtime")
        ?: if (isMovie) state.movie?.runtime else state.tv?.episodeRunTime?.firstOrNull()
    val seasons = mediaData?.takeIf { it.has("number_of_seasons") && !it.isNull("number_of_seasons") }
        ?.optInt("number_of_seasons") ?: state.tv?.numberOfSeasons
    val episodes = mediaData?.takeIf { it.has("number_of_episodes") && !it.isNull("number_of_episodes") }
        ?.optInt("number_of_episodes") ?: state.tv?.numberOfEpisodes
    val specification = if (isMovie) runtime?.toString()?.plus(" 分钟") ?: "- 分钟" else
        (seasons ?: 1).toString() + " 季 / " + (episodes?.toString() ?: "-") + " 集"
    val network = mediaData?.optJSONArray("networks")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
    val company = if (isMovie) {
        mediaData?.optJSONArray("production_companies")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
            ?: state.movie?.productionCompanies?.firstOrNull()?.name
    } else {
        network ?: mediaData?.optJSONArray("production_companies")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
            ?: state.tv?.productionCompanies?.firstOrNull()?.name
    }
    val rawStatus = rawString("status")
    val status = when (rawStatus) {
        "Returning Series" -> "连载中"
        "Ended" -> "已完结"
        "Canceled" -> "已取消"
        "Released" -> "已上映"
        "In Production" -> "制作中"
        "Post Production" -> "后期制作"
        "Planned" -> "筹备中"
        else -> rawStatus ?: statusLabel(date, isMovie)
    }

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
    ) {
        if (LocalConfiguration.current.screenWidthDp < 640) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = .25f)))
            Spacer(Modifier.height(20.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Style2DialogText, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(originalName ?: "原名暂无资料", color = Style2DialogMuted, fontSize = 12.5.sp,
                    modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Style2DialogClose(onDismiss)
        }
        Spacer(Modifier.height(16.dp))
        Text(rawString("overview") ?: state.overview?.takeIf { it.isNotBlank() } ?: "暂无简介。", color = Style2DialogText.copy(alpha = 0.86f),
            fontSize = 14.sp, lineHeight = 24.5.sp)
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Style2DialogLine))
        Spacer(Modifier.height(16.dp))
        val cells = listOf(
            "首播 / 上映" to (date?.takeIf { it.isNotBlank() } ?: "未知"),
            "状态" to status,
            "规格" to specification,
            "出品 / 平台" to (company?.takeIf { it.isNotBlank() } ?: "未知"),
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cells.chunked(2).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowItems.forEach { (label, value) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Style2DialogTile).padding(12.dp)) {
                            Text(label, color = Style2DialogMuted, fontSize = 11.sp)
                            Text(value, color = Style2DialogText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private fun statusLabel(date: String?, isMovie: Boolean): String {
    if (date.isNullOrBlank()) return "未知"
    val released = runCatching { !LocalDate.parse(date).isAfter(LocalDate.now()) }.getOrDefault(false)
    return if (isMovie) if (released) "已上映" else "未上映" else "未知"
}

private data class Style2PersonData(
    val detail: TmdbPersonDetail? = null,
    val works: List<TmdbPersonCreditEntry> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

@Composable
internal fun TmdbStyle2PersonDialog(
    personId: Int,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
) {
    var data by remember(personId) { mutableStateOf(Style2PersonData()) }
    LaunchedEffect(personId) {
        data = Style2PersonData()
        try {
            val (detail, credits) = coroutineScope {
                val detailRequest = async { TmdbApi.getPersonDetail(personId) }
                val creditsRequest = async { TmdbApi.getPersonCombinedCredits(personId) }
                detailRequest.await() to creditsRequest.await()
            }
            data = Style2PersonData(detail = detail, works = popularWorks(credits), loading = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            data = Style2PersonData(loading = false, error = error.message ?: "加载失败")
        }
    }

    Style2DialogFrame(isLandscape, onDismiss) { modifier ->
        PersonPanel(
            modifier, data, onDismiss,
            onOpenItem = { item ->
                onDismiss()
                onOpenItem(item.id, item.mediaType == "movie")
            },
        )
    }
}

private fun popularWorks(credits: TmdbPersonCredits): List<TmdbPersonCreditEntry> {
    val seen = HashSet<Int>()
    return credits.cast.asSequence()
        .filter { it.posterPath != null && (it.mediaType == "movie" || it.mediaType == "tv") }
        .sortedByDescending { it.popularity ?: 0.0 }
        .filter { seen.add(it.id) }
        .take(6)
        .toList()
}

@Composable
private fun PersonPanel(
    modifier: Modifier,
    data: Style2PersonData,
    onDismiss: () -> Unit,
    onOpenItem: (TmdbPersonCreditEntry) -> Unit,
) {
    val person = data.detail
    val error = data.error
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp)) {
        if (LocalConfiguration.current.screenWidthDp < 640) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = .25f)))
            Spacer(Modifier.height(16.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            when {
                person?.profilePath != null -> AsyncImage(
                    model = rememberPicModel(TmdbApi.getImageUrl(person.profilePath, "w185")),
                    contentDescription = person.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 80.dp, height = 112.dp).clip(RoundedCornerShape(12.dp)).background(Style2DialogTile),
                )
                data.loading -> Box(Modifier.size(width = 80.dp, height = 112.dp).clip(RoundedCornerShape(12.dp)).background(Style2DialogTile),
                    contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Style2DialogMuted)
                }
                else -> Box(Modifier.size(width = 80.dp, height = 112.dp).clip(RoundedCornerShape(12.dp)).background(Style2DialogTile),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = Style2DialogMuted, modifier = Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
                Text(person?.name ?: if (data.loading) "正在加载演员资料…" else "演员资料", color = Style2DialogText,
                    fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                person?.let { person ->
                    Text(person.knownForDepartment?.takeIf(String::isNotBlank) ?: "演艺人员", color = Style2DialogMuted,
                        fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    person.birthday?.let { Text("生日：$it", color = Style2DialogMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
                    person.placeOfBirth?.let { Text(it, color = Style2DialogMuted, fontSize = 11.5.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                }
            }
            Style2DialogClose(onDismiss)
        }
        when {
            data.loading -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Style2DialogText)
            }
            error != null -> Text(error, color = Style2DialogMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 20.dp))
            else -> {
                person?.biography?.takeIf(String::isNotBlank)?.let { biography ->
                    Spacer(Modifier.height(16.dp))
                    Text(biography, color = Style2DialogText.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 19.5.sp,
                        modifier = Modifier.heightIn(max = 144.dp).verticalScroll(rememberScrollState()))
                }
                if (data.works.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text("代表作品", color = Style2DialogText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(data.works, key = { it.id }) { item -> PersonWorkCard(item) { onOpenItem(item) } }
                    }
                } else {
                    Spacer(Modifier.height(14.dp))
                    Text("暂无代表作品", color = Style2DialogMuted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun PersonWorkCard(item: TmdbPersonCreditEntry, onClick: () -> Unit) {
    Column(Modifier.width(82.dp).clickable(onClick = onClick)) {
        Box(Modifier.size(width = 82.dp, height = 120.dp).clip(RoundedCornerShape(12.dp)).background(Style2DialogTile),
            contentAlignment = Alignment.Center) {
            val url = TmdbApi.getImageUrl(item.posterPath, "w185")
            if (url.isNotEmpty()) AsyncImage(model = rememberPicModel(url), contentDescription = item.displayTitle,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Person, contentDescription = null, tint = Style2DialogMuted)
        }
        Text(item.displayTitle, color = Style2DialogText.copy(alpha = 0.88f), fontSize = 11.5.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}
