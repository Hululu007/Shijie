package com.github.tvbox.osc.mobile.ui.shortdrama

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import xyz.doikki.videoplayer.player.VideoView
import java.util.Locale
import kotlin.coroutines.coroutineContext

private val PlayerDramaOrange = Color(0xFFFF6D3A)

/** Dedicated portrait short-drama player; the feed supplies its outer vertical pager. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortDramaPlayer(
    detail: DramaDetail,
    initialEpisode: Int = 0,
    initialSource: Int = 0,
    active: Boolean = true,
    prepare: Boolean = active,
    preloadOnly: Boolean = false,
    bottomInset: Dp = 0.dp,
    feedMode: Boolean = false,
    onBack: () -> Unit,
    onDetails: (DramaDetail) -> Unit,
    onComments: (DramaDetail, DramaEpisode) -> Unit,
    onOpenPlayer: (DramaDetail, Int) -> Unit = { _, _ -> },
    onPlaybackError: () -> Unit = {},
    onPlaybackStarted: () -> Unit = {},
    onReadyForPreload: (Boolean) -> Unit = {},
    resolvePlay: suspend (String, String, String) -> DramaPlay = ShortDramaRepository::play,
) {
    val context = LocalContext.current
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val haptics = LocalHapticFeedback.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val inheritedPool = LocalDramaPlaybackPool.current
    val ownPool = remember { DramaPlaybackPool() }
    val pool = inheritedPool ?: ownPool
    val owner = remember(detail) { Any() }
    val sourceKey = detail.item.sourceKey
    var sourceIndex by remember(detail) { mutableIntStateOf(initialSource.coerceIn(0, (detail.sources.size - 1).coerceAtLeast(0))) }
    val episodes = detail.sources.getOrNull(sourceIndex)?.episodes.orEmpty()
    val pager = rememberPagerState(initialPage = initialEpisode.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))) { episodes.size }
    var currentIndex by remember(detail) { mutableIntStateOf(if (feedMode) 0 else pager.currentPage) }
    var controls by remember(detail) { mutableStateOf(true) }
    var normalSpeed by remember(detail) { mutableFloatStateOf(1f) }
    var boost by remember { mutableStateOf(false) }
    var longPressSpeed by remember { mutableFloatStateOf(Hawk.get<Number>("short_drama_long_press_speed", 2f).toFloat()) }
    var options by remember { mutableStateOf(loadDramaDanmakuOptions()) }
    var panel by remember { mutableStateOf("") }
    var infoTab by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var qualityGeneration by remember(detail) { mutableIntStateOf(0) }
    var error by remember(detail) { mutableStateOf<String?>(null) }
    var loading by remember(detail) { mutableStateOf(true) }
    var activeDecoder by remember(detail) { mutableStateOf<DramaDecoder?>(null) }
    val decoders = remember(detail) { mutableStateMapOf<Int, DramaDecoder>() }
    val resumePositions = remember(detail) { mutableMapOf<Int, Long>() }
    var travelDirection by remember(detail) { mutableIntStateOf(1) }
    var danmaku by remember(detail) { mutableStateOf<List<DramaDanmakuItem>>(emptyList()) }
    var qualities by remember(detail) { mutableStateOf<List<DramaQuality>>(emptyList()) }
    var qualityName by remember(detail) { mutableStateOf("") }
    var favorite by remember(detail) { mutableStateOf(ShortDramaRepository.isFavorite(sourceKey, detail.item.id)) }
    var commentAvailable by remember(detail) { mutableStateOf(false) }
    var commentTotal by remember(detail) { mutableIntStateOf(0) }
    var lifecycleResumed by remember { mutableStateOf(lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val prepareNow = prepare && lifecycleResumed
    val preparationIntent by rememberUpdatedState(prepareNow)
    val speculativeIntent by rememberUpdatedState(preloadOnly)
    val activeNow by rememberUpdatedState(active && prepareNow)
    val latestError by rememberUpdatedState(onPlaybackError)
    val latestStarted by rememberUpdatedState(onPlaybackStarted)
    val latestReadiness by rememberUpdatedState(onReadyForPreload)
    val latestComplete by rememberUpdatedState<() -> Unit> {
        if (!feedMode && currentIndex + 1 < episodes.size) scope.launch { pager.animateScrollToPage(currentIndex + 1) }
        else if (!feedMode) Toast.makeText(context, "已经是最后一集了", Toast.LENGTH_SHORT).show()
    }

    fun saveProgress() {
        if (!feedMode && activeDecoder != null) ShortDramaRepository.saveProgress(detail, sourceIndex, currentIndex, activeDecoder!!.position, activeDecoder!!.duration)
    }
    fun releaseDecoder(index: Int) {
        decoders.remove(index)?.let { decoder ->
            decoder.activate(false)
            resumePositions[index] = decoder.position
            pool.release(decoder)
        }
    }
    fun toggleFavorite() {
        favorite = ShortDramaRepository.toggleFavorite(detail, sourceIndex, currentIndex)
        Toast.makeText(context, if (favorite) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
    }
    fun selectEpisode(index: Int) {
        panel = ""
        if (feedMode) onOpenPlayer(detail, index) else scope.launch { pager.scrollToPage(index) }
    }
    fun changeSource(index: Int) {
        if (sourceIndex == index) return
        saveProgress()
        qualityGeneration++
        decoders.keys.toList().forEach(::releaseDecoder)
        resumePositions.clear()
        activeDecoder = null
        sourceIndex = index
        currentIndex = currentIndex.coerceAtMost((detail.sources[index].episodes.size - 1).coerceAtLeast(0))
        qualities = emptyList()
        qualityName = ""
        panel = ""
        scope.launch { pager.scrollToPage(currentIndex) }
    }

    if (active) SystemBarIconClaim(true)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) lifecycleResumed = true
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                lifecycleResumed = false
                activeDecoder?.activate(false)
                saveProgress()
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(detail) {
        onDispose {
            saveProgress()
            decoders.values.toSet().forEach(pool::release)
            activeDecoder?.let(pool::release)
            decoders.clear()
        }
    }
    DisposableEffect(ownPool) { onDispose { ownPool.clear() } }
    if (!feedMode) {
        val activity = remember(context) { context.findDramaActivity() }
        DisposableEffect(activity) {
            val orientation = activity?.requestedOrientation
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            onDispose {
                if (orientation != null) activity.requestedOrientation = orientation
                activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) }
            }
        }
        LaunchedEffect(controls, active, panel) {
            activity?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (!active) controller.show(WindowInsetsCompat.Type.systemBars())
                else if (controls || panel.isNotEmpty()) {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                    controller.hide(WindowInsetsCompat.Type.navigationBars())
                } else controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        BackHandler(enabled = active) { if (panel.isNotEmpty()) panel = "" else onBack() }
        LaunchedEffect(detail) { delay(3000); controls = false }
    }
    LaunchedEffect(active, lifecycleResumed, prepare, pager.isScrollInProgress, panel) {
        activeDecoder?.activate(activeNow && !pager.isScrollInProgress &&
            (feedMode || pager.settledPage == currentIndex) && activeDecoder === decoders[currentIndex] &&
            (!feedMode || panel.isEmpty()), normalSpeed)
        if (!activeNow) saveProgress()
    }
    LaunchedEffect(pager.settledPage, pager.isScrollInProgress, sourceIndex) {
        if (!feedMode && !pager.isScrollInProgress && pager.settledPage != currentIndex) {
            saveProgress()
            travelDirection = if (pager.settledPage > currentIndex) 1 else -1
            currentIndex = pager.settledPage
        }
    }
    val foregroundEvicted = prepareNow && !preloadOnly && activeDecoder?.released == true
    LaunchedEffect(detail, sourceIndex, currentIndex, refresh, prepareNow, preloadOnly, foregroundEvicted) {
        val requestGeneration = ++qualityGeneration
        val requestSource = sourceIndex
        val requestEpisode = currentIndex
        val requestFlag = detail.sources.getOrNull(requestSource)?.flag.orEmpty()
        fun stillCurrent() = requestGeneration == qualityGeneration && requestSource == sourceIndex &&
            requestEpisode == currentIndex && preparationIntent && speculativeIntent == preloadOnly
        if (!prepareNow) {
            activeDecoder?.activate(false)
            saveProgress()
            decoders.keys.toList().forEach(::releaseDecoder)
            activeDecoder = null
            loading = false
            return@LaunchedEffect
        }
        val episode = episodes.getOrNull(requestEpisode)
        if (episode == null) { loading = false; error = "暂无可播放的剧集"; return@LaunchedEffect }
        val old = activeDecoder
        old?.activate(false)
        loading = true
        error = null
        danmaku = emptyList()
        commentTotal = 0
        try {
            decoders[requestEpisode]?.takeIf { it.released }?.let { resumePositions[requestEpisode] = it.position }
            val reusable = decoders[requestEpisode]?.takeUnless { it.released }
            val play = reusable?.play ?: resolvePlay(sourceKey, requestFlag, episode.url)
            coroutineContext.ensureActive()
            if (!stillCurrent()) return@LaunchedEffect
            if (play.url.isBlank()) throw IllegalStateException("无法获取播放地址")
            val decoder = pool.acquire(DramaDecoderKey(owner, requestSource, requestEpisode), foreground = !preloadOnly) {
                DramaDecoder(context, play, feedMode, resumePositions[requestEpisode] ?: if (refresh == 0 && requestEpisode == initialEpisode && !feedMode)
                    ShortDramaRepository.progress(sourceKey, detail.item.id)?.takeIf { it.sourceIndex == requestSource && it.episodeIndex == requestEpisode }?.positionMs ?: 0 else 0,
                    resolutionId = episode.url)
            } ?: return@LaunchedEffect
            decoders[requestEpisode] = decoder
            activeDecoder = decoder
            decoder.onComplete = { latestComplete() }
            decoder.activate(activeNow && !pager.isScrollInProgress && (feedMode || pager.settledPage == requestEpisode) &&
                (!feedMode || panel.isEmpty()), normalSpeed)
            qualities = play.qualities
            qualityName = play.quality.ifBlank { play.qualities.firstOrNull()?.name.orEmpty() }
            loading = false
            // Keep the previous prepared frame until the new one renders. The global
            // pool still enforces the two-decoder ceiling when another item is acquired.
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (!stillCurrent()) return@LaunchedEffect
            loading = false
            error = failure.message ?: "播放失败"
        }
    }
    LaunchedEffect(activeDecoder) {
        danmaku = emptyList()
        val url = activeDecoder?.play?.danmaku.orEmpty()
        if (url.isNotBlank() && !feedMode) {
            try { danmaku = ShortDramaDanmakuCache.load(url) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { danmaku = emptyList() }
        }
    }
    LaunchedEffect(error, activeDecoder?.error, active) {
        if (activeDecoder?.error != null) episodes.getOrNull(currentIndex)?.let {
            ShortDramaRepository.invalidatePlay(sourceKey, detail.sources[sourceIndex].flag, activeDecoder?.resolutionId?.ifBlank { it.url } ?: it.url)
        }
        if (feedMode && active && (error != null || activeDecoder?.error != null)) latestError()
    }
    val readyForPreload = prepareNow && !preloadOnly && activeDecoder?.released == false &&
        activeDecoder?.renderReady == true && activeDecoder?.error == null && error == null
    LaunchedEffect(activeDecoder, readyForPreload, active) {
        if (active && readyForPreload) latestStarted()
    }
    DisposableEffect(readyForPreload) {
        latestReadiness(readyForPreload)
        onDispose { latestReadiness(false) }
    }
    val predictedIndex = when {
        pager.targetPage != currentIndex -> pager.targetPage
        pager.isScrollInProgress && pager.currentPageOffsetFraction < -.05f -> currentIndex - 1
        pager.isScrollInProgress && pager.currentPageOffsetFraction > .05f -> currentIndex + 1
        else -> currentIndex + travelDirection
    }.takeIf { it in episodes.indices && it != currentIndex }
    val latestPredictedIndex by rememberUpdatedState(predictedIndex)
    LaunchedEffect(currentIndex, sourceIndex, activeDecoder, activeDecoder?.renderReady, predictedIndex, activeNow) {
        if (feedMode) return@LaunchedEffect
        if (!activeNow) {
            decoders.keys.filter { it != currentIndex }.toList().forEach(::releaseDecoder)
            return@LaunchedEffect
        }
        if (activeDecoder?.renderReady != true) return@LaunchedEffect
        val next = predictedIndex ?: return@LaunchedEffect
        val requestSource = sourceIndex
        val requestCurrent = currentIndex
        val requestDecoder = activeDecoder
        val requestFlag = detail.sources[requestSource].flag
        val episode = episodes.getOrNull(next) ?: return@LaunchedEffect
        decoders.keys.filter { it != currentIndex && it != next }.toList().forEach(::releaseDecoder)
        try {
            if (decoders[next]?.released == false) return@LaunchedEffect
            decoders[next]?.takeIf { it.released }?.let { resumePositions[next] = it.position }
            val play = resolvePlay(sourceKey, requestFlag, episode.url)
            coroutineContext.ensureActive()
            if (!activeNow || !preparationIntent || requestSource != sourceIndex || requestCurrent != currentIndex ||
                requestDecoder !== activeDecoder || requestDecoder?.released != false || latestPredictedIndex != next) return@LaunchedEffect
            pool.acquire(DramaDecoderKey(owner, requestSource, next), foreground = false) {
                DramaDecoder(context, play, false, resumePositions[next] ?: 0, resolutionId = episode.url)
            }?.let { decoders[next] = it }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Current episode remains usable if its successor cannot preload. */ }
    }
    LaunchedEffect(currentIndex, sourceIndex, active) {
        if (!active || feedMode) return@LaunchedEffect
        delay(500)
        episodes.getOrNull(currentIndex)?.let { episode ->
            ShortDramaRepository.commentPreview(detail, episode)?.let {
                commentAvailable = true
                commentTotal = it.optInt("total")
            }
        }
        delay(1000)
        if (commentAvailable) episodes.getOrNull(currentIndex + 1)?.let { ShortDramaRepository.commentPreview(detail, it) }
    }

    val decoder = activeDecoder?.takeUnless { it.released }
    val displayedError = error ?: decoder?.error
    val connecting = loading || decoder == null || !decoder.renderReady || decoder.state == VideoView.STATE_PREPARING || decoder.state == VideoView.STATE_BUFFERING
    val gestures = Modifier.pointerInput(feedMode, decoder, normalSpeed, longPressSpeed) {
        detectTapGestures(
            onTap = { if (feedMode) decoder?.toggle() else controls = !controls },
            onDoubleTap = { if (feedMode) toggleFavorite() else decoder?.toggle() },
            onLongPress = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                boost = true
                decoder?.changeSpeed(longPressSpeed)
            },
            onPress = {
                try { tryAwaitRelease() } finally { boost = false; decoder?.changeSpeed(normalSpeed) }
            },
        )
    }
    Box(Modifier.fillMaxSize().background(Color.Black).then(gestures)) {
        if (feedMode) DramaVideoSurface(detail.item.pic, decoder, Modifier.fillMaxSize())
        else if (episodes.isNotEmpty()) VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                snapAnimationSpec = androidx.compose.animation.core.spring(dampingRatio = 1.03f, stiffness = 375f),
            ),
        ) { index ->
            DramaVideoSurface(detail.item.pic, decoders[index], Modifier.fillMaxSize())
        }
        if (!feedMode && decoder != null) ShortDramaDanmaku(
            items = danmaku, options = options,
            position = { decoder.position }, playing = { decoder.playing && activeNow },
            modifier = Modifier.fillMaxSize(),
        )
        if (connecting && displayedError == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Color.White.copy(.55f), strokeWidth = 2.dp)
        if (!connecting && !decoder?.playing.orFalse() && displayedError == null && (controls || feedMode)) {
            Icon(Icons.Rounded.PlayArrow, "播放", Modifier.align(Alignment.Center).size(64.dp).clickable { decoder?.toggle() }, tint = Color.White.copy(.4f))
        }
        displayedError?.let { message ->
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(42.dp), tint = Color.White.copy(.65f))
                Text(message, color = Color.White.copy(.65f), modifier = Modifier.padding(vertical = 12.dp))
                Button(onClick = {
                    releaseDecoder(currentIndex)
                    activeDecoder = null
                    episodes.getOrNull(currentIndex)?.let {
                        ShortDramaRepository.invalidatePlay(sourceKey, detail.sources[sourceIndex].flag, it.url)
                    }
                    refresh++
                }, colors = ButtonDefaults.buttonColors(containerColor = PlayerDramaOrange)) { Text("重试") }
            }
        }
        if (!feedMode) AnimatedVisibility(controls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(.6f), Color.Transparent))).statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White) }
                    Text("第${currentIndex + 1}集", Modifier.weight(1f), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = {
                        val speeds = listOf(1f, 1.25f, 1.5f, 2f, .75f)
                        normalSpeed = speeds[(speeds.indexOf(normalSpeed) + 1) % speeds.size]
                        decoder?.changeSpeed(normalSpeed)
                    }) { Text("${normalSpeed}x 倍速", color = Color.White) }
                    IconButton(onClick = { panel = "settings" }) { Icon(Icons.Rounded.MoreVert, "播放设置", tint = Color.White) }
                }
                Text("${currentIndex + 1}/${episodes.size}", color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.End).padding(end = 16.dp).background(Color.Black.copy(.45f), RoundedCornerShape(16.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        AnimatedVisibility(controls || feedMode, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = if (feedMode) bottomInset + 80.dp else screenHeight * .25f), enter = fadeIn(), exit = fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                DramaSideAction(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "收藏", if (favorite) Color(0xFFFFC107) else Color.White) { toggleFavorite() }
                if (!feedMode && commentAvailable) DramaSideAction(Icons.Rounded.ChatBubbleOutline, if (commentTotal > 0) dramaPlayerCount(commentTotal) else "评论") { episodes.getOrNull(currentIndex)?.let { onComments(detail, it) } }
                if (feedMode) DramaSideAction(Icons.Rounded.Info, "详情") { onOpenPlayer(detail, 0) }
                if (!feedMode || episodes.size > 1) DramaSideAction(Icons.AutoMirrored.Rounded.List, "选集") { panel = "episodes" }
                if (!feedMode && detail.info != null && detail.info.length() > 0) DramaSideAction(Icons.Rounded.Info, "详情") { onDetails(detail) }
                if (!feedMode && qualities.size > 1) DramaSideAction(Icons.Rounded.HighQuality, qualityName.ifBlank { "画质" }) { panel = "quality" }
                if (!feedMode && detail.sources.size > 1) DramaSideAction(Icons.Rounded.Layers, detail.sources[sourceIndex].name.take(5)) { panel = "sources" }
            }
        }
        if (feedMode) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 80.dp, bottom = bottomInset + 14.dp)) {
                Text(detail.item.name + " ›", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { onOpenPlayer(detail, 0) })
                Text("第1集 | 共${episodes.size}集" + detail.item.remarks.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(), color = Color.White.copy(.6f), fontSize = 13.sp, maxLines = 1)
                if (detail.item.content.isNotBlank()) Text(detail.item.content.replace(Regex("<[^>]*>"), ""), color = Color.White.copy(.54f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            LinearProgressIndicator(progress = { if ((decoder?.duration ?: 0) > 0) decoder!!.position.toFloat() / decoder.duration else 0f }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 4.dp).fillMaxWidth().height(2.dp), color = PlayerDramaOrange, trackColor = Color.White.copy(.12f))
        } else {
            AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.9f)))).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 76.dp + bottomInset)) {
                    Text(detail.item.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { panel = "episodes" })
                    Text("${episodes.getOrNull(currentIndex)?.name.orEmpty()} · 共${episodes.size}集", color = Color.White.copy(.6f), fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dramaTime(decoder?.position ?: 0), color = Color.White.copy(.6f), fontSize = 11.sp)
                        Slider(value = if ((decoder?.duration ?: 0) > 0) (decoder!!.position.toFloat() / decoder.duration).coerceIn(0f, 1f) else 0f, onValueChange = { decoder?.seek((it * decoder.duration).toLong()) }, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = PlayerDramaOrange, activeTrackColor = PlayerDramaOrange, inactiveTrackColor = Color.White.copy(.24f)))
                        Text(dramaTime(decoder?.duration ?: 0), color = Color.White.copy(.6f), fontSize = 11.sp)
                    }
                }
            }
            val remarks = detail.item.remarks
            val label = "选集 · " + if (remarks.isBlank()) "全${episodes.size}集" else if (remarks.contains("集")) remarks else "$remarks · 全${episodes.size}集"
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp + bottomInset).height(40.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(.08f)).clickable { panel = "episodes" }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ExpandLess, null, tint = Color.White.copy(.6f), modifier = Modifier.size(20.dp))
            }
        }
        if (boost) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 80.dp).background(Color.Black.copy(.6f), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Text("${longPressSpeed}x 倍速快进中", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
    if (panel.isNotEmpty()) ModalBottomSheet(
        onDismissRequest = { panel = "" },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF1A1A1A),
        contentColor = Color.White,
    ) {
        when (panel) {
            "episodes" -> Column(Modifier.fillMaxWidth().height(screenHeight * if (feedMode) .55f else .6f)) {
                if (feedMode) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(detail.item.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("共${episodes.size}集", color = Color.White.copy(.54f), fontSize = 13.sp)
                } else Row(Modifier.fillMaxWidth()) {
                    listOf("选集 (${episodes.size})", "简介").forEachIndexed { index, label ->
                        Column(Modifier.weight(1f).clickable { infoTab = index }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, color = if (infoTab == index) Color.White else Color.White.copy(.54f), modifier = Modifier.padding(vertical = 14.dp))
                            Box(Modifier.width(64.dp).height(2.dp).background(if (infoTab == index) PlayerDramaOrange else Color.Transparent))
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(.12f), thickness = .5.dp)
                if (infoTab == 0 || feedMode) LazyVerticalGrid(columns = GridCells.Fixed(6), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(episodes) { index, episode ->
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(if (!feedMode && index == currentIndex) PlayerDramaOrange else Color.White.copy(.12f)).clickable { selectEpisode(index) }, contentAlignment = Alignment.Center) {
                            if (!feedMode && index == currentIndex) Icon(Icons.Rounded.PlayArrow, episode.name, Modifier.size(20.dp), tint = Color.White)
                            else Text("${index + 1}", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        }
                    }
                } else Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
                    Text(detail.item.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 12.dp))
                    listOf("状态" to detail.item.remarks.takeUnless { it.contains("集") }.orEmpty(), "集数" to "共${episodes.size}集", "年份" to detail.item.year, "演员" to detail.item.actor, "导演" to detail.item.director, "简介" to detail.item.content.replace(Regex("<[^>]*>"), "")).filter { it.second.isNotBlank() }.forEach { (name, value) ->
                        Text(name, color = Color.White.copy(.55f), fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                        Text(value, color = Color.White.copy(.9f), fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
            "sources" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("播放线路", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                detail.sources.forEachIndexed { index, source ->
                    Text(source.name, color = if (index == sourceIndex) PlayerDramaOrange else Color.White, modifier = Modifier.fillMaxWidth().clickable { changeSource(index) }.padding(vertical = 16.dp))
                }
            }
            "quality" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("画质", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                qualities.forEach { quality ->
                    Text(quality.name, color = if (quality.name == qualityName) PlayerDramaOrange else Color.White, modifier = Modifier.fillMaxWidth().clickable {
                        panel = ""
                        val seek = decoder?.position ?: 0
                        val requestSource = sourceIndex
                        val requestEpisode = currentIndex
                        val generation = ++qualityGeneration
                        scope.launch {
                            try {
                                val play = resolvePlay(sourceKey, detail.sources[requestSource].flag, quality.url)
                                if (generation != qualityGeneration || requestSource != sourceIndex || requestEpisode != currentIndex) return@launch
                                decoder?.let(pool::release)
                                val next = pool.acquire(DramaDecoderKey(owner, requestSource, requestEpisode), foreground = true) {
                                    DramaDecoder(context, play.copy(headers = play.headers + quality.headers), false, seek, resolutionId = quality.url)
                                } ?: return@launch
                                decoders[currentIndex] = next
                                activeDecoder = next
                                next.onComplete = { latestComplete() }
                                next.activate(activeNow && !pager.isScrollInProgress && pager.settledPage == requestEpisode, normalSpeed)
                                qualityName = quality.name
                                error = null
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) {
                                ShortDramaRepository.invalidatePlay(sourceKey, detail.sources[requestSource].flag, quality.url)
                                if (generation == qualityGeneration) error = failure.message ?: "切换画质失败"
                            }
                        }
                    }.padding(vertical = 16.dp))
                }
            }
            "settings" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Text("播放设置", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("长按倍速", fontSize = 14.sp, color = Color.White.copy(.7f), modifier = Modifier.padding(top = 20.dp, bottom = 10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1.5f, 2f, 2.5f, 3f, 4f, 5f).forEach { value ->
                        Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp)).background(if (value == longPressSpeed) PlayerDramaOrange.copy(.2f) else Color.White.copy(.08f)).clickable { longPressSpeed = value; Hawk.put("short_drama_long_press_speed", value) }, contentAlignment = Alignment.Center) { Text("${value}x", color = if (value == longPressSpeed) PlayerDramaOrange else Color.White, fontSize = 13.sp) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("弹幕", Modifier.weight(1f), color = Color.White)
                    Switch(checked = options.enabled, onCheckedChange = { options = options.copy(enabled = it); saveDramaDanmakuOptions(options) })
                }
                if (options.enabled) {
                    DramaSettingSlider("透明度", "${(options.opacity * 100).toInt()}%", options.opacity, .2f..1f) { options = options.copy(opacity = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("字号", String.format(Locale.ROOT, "%.1fx", options.fontScale), options.fontScale, .7f..1.6f) { options = options.copy(fontScale = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("滚动时长", String.format(Locale.ROOT, "%.1fs", options.durationSeconds), options.durationSeconds, 4f..14f) { options = options.copy(durationSeconds = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("显示区域", "${(options.area * 100).toInt()}%", options.area, .25f..1f) { options = options.copy(area = it); saveDramaDanmakuOptions(options) }
                    DramaSettingSlider("描边", String.format(Locale.ROOT, "%.1f", options.stroke), options.stroke, 0f..3f) { options = options.copy(stroke = it); saveDramaDanmakuOptions(options) }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun DramaVideoSurface(cover: String, decoder: DramaDecoder?, modifier: Modifier) {
    val prepared = decoder?.takeUnless { it.released }
    Box(modifier.background(Color.Black)) {
        if (prepared != null) key(prepared) {
            AndroidView(factory = { (prepared.view.parent as? ViewGroup)?.removeView(prepared.view); prepared.view }, modifier = Modifier.fillMaxSize())
        }
        // Decoder allocation and STATE_READY are not proof that a frame reached the surface.
        if (prepared?.firstFrame != true) AsyncImage(
            model = rememberPicModel(cover), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun DramaSideAction(icon: ImageVector, label: String, color: Color = Color.White, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 44.dp, max = 64.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, label, Modifier.size(30.dp), tint = color)
        Text(label, color = Color.White.copy(.7f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DramaSettingSlider(title: String, display: String, value: Float, range: ClosedFloatingPointRange<Float>, changed: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White.copy(.7f), fontSize = 13.sp, modifier = Modifier.width(65.dp))
        Slider(value = value.coerceIn(range), onValueChange = changed, valueRange = range, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = PlayerDramaOrange, activeTrackColor = PlayerDramaOrange))
        Text(display, color = Color.White.copy(.55f), fontSize = 12.sp, modifier = Modifier.width(44.dp))
    }
}

private fun loadDramaDanmakuOptions() = DramaDanmakuOptions(
    enabled = Hawk.get("shortDramaDanmakuEnabled", true),
    opacity = Hawk.get<Number>("shortDramaDanmakuOpacity", 1f).toFloat(),
    fontScale = Hawk.get<Number>("shortDramaDanmakuFontScale", 1f).toFloat(),
    durationSeconds = Hawk.get<Number>("shortDramaDanmakuDuration", 8f).toFloat(),
    area = Hawk.get<Number>("shortDramaDanmakuArea", .5f).toFloat(),
    stroke = Hawk.get<Number>("shortDramaDanmakuStroke", 1.5f).toFloat(),
)

private fun saveDramaDanmakuOptions(options: DramaDanmakuOptions) {
    Hawk.put("shortDramaDanmakuEnabled", options.enabled)
    Hawk.put("shortDramaDanmakuOpacity", options.opacity)
    Hawk.put("shortDramaDanmakuFontScale", options.fontScale)
    Hawk.put("shortDramaDanmakuDuration", options.durationSeconds)
    Hawk.put("shortDramaDanmakuArea", options.area)
    Hawk.put("shortDramaDanmakuStroke", options.stroke)
}

private fun Boolean?.orFalse() = this == true
private fun dramaTime(ms: Long) = String.format(Locale.ROOT, "%02d:%02d", ms / 60000, ms / 1000 % 60)
private fun dramaPlayerCount(value: Int): String = when {
    value >= 100000000 -> String.format(Locale.ROOT, "%.1f亿", value / 100000000f).replace(".0亿", "亿")
    value >= 10000 -> String.format(Locale.ROOT, "%.1f万", value / 10000f).replace(".0万", "万")
    else -> value.toString()
}
private tailrec fun Context.findDramaActivity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.findDramaActivity(); else -> null }
