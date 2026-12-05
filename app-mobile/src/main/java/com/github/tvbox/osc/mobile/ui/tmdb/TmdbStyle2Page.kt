package com.github.tvbox.osc.mobile.ui.tmdb

import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import kotlin.math.roundToInt
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.extension.TmdbAction
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbArtwork
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbParentalGuide
import com.github.tvbox.osc.mobile.ui.trailer.ImdbTrailerPreview
import com.github.tvbox.osc.mobile.ui.trailer.rememberPreviewTrailer
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.data.AppDataManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

private const val ORIGIN = "https://tmdb-portrait.androidplatform.net"
private val imagePath = Regex("/[A-Za-z0-9_-]+\\.[A-Za-z0-9]+")
private val imdbImageHosts = setOf("m.media-amazon.com", "images-na.ssl-images-amazon.com", "ia.media-imdb.com")

private val imageSizes = setOf("original", "w185", "w300", "w342", "w500", "w780", "w1280")
private val assets = mapOf(
    "tmdb-portrait/index.html" to "text/html",
    "tmdb-portrait/portrait.js" to "application/javascript",
    "tmdb-portrait/portrait.css" to "text/css",
    "tmdb-portrait/portrait-layout.css" to "text/css",
    "tmdb-portrait/rating-marks.png" to "image/png",
    "tmdb-portrait/inter-latin.woff2" to "font/woff2",
    "tmdb-landscape/index.html" to "text/html",
    "tmdb-landscape/landscape.js" to "application/javascript",
    "tmdb-landscape/landscape-layout.css" to "text/css",
)

internal fun imdbThumbnailUrl(raw: String?): String? {
    if (raw == null) return null
    val uri = try {
        java.net.URI(raw)
    } catch (_: java.net.URISyntaxException) {
        return null
    }
    return raw.takeIf { uri.scheme == "https" && uri.rawAuthority in imdbImageHosts && uri.rawFragment == null }
}

private data class HeroSample(val path: String, val poster: Boolean, val fraction: Float)

// Coordinates are fractions of the CSS viewport width, measured from the document origin.
private data class PreviewSlide(val path: String, val left: Double, val top: Double, val right: Double, val bottom: Double, val visible: Boolean)
private const val PREVIEW_COORDINATE_EPSILON = .001

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TmdbStyle2Page(
    tmdbId: Int, isMovie: Boolean, vm: TmdbDetailViewModel, vodRef: TmdbVodRef?, canShowEpisodes: Boolean,
    preview: TmdbPreviewPlayback?, actions: List<TmdbAction>, onPlay: () -> Unit, onBack: () -> Unit,
    onOpenItem: (Int, Boolean) -> Unit, onEditMatch: () -> Unit, onEpisodes: () -> Unit,
    trailers: List<ImdbTrailer>, onTrailer: (ImdbTrailer) -> Unit, previewEnabled: Boolean,
    onSkip: (() -> Unit)?, onAction: (TmdbAction) -> Unit, onArtwork: (PortraitSheetArtwork) -> Unit,
    landscape: Boolean,
) {
    val context = LocalContext.current
    val pageUrl = "$ORIGIN/${if (landscape) "tmdb-landscape" else "tmdb-portrait"}/index.html"
    if (landscape) TmdbImmersiveSystemBars()
    val hasVod = vodRef != null
    val favoriteRef = vodRef?.takeIf { TmdbStore.inlinePlaybackActive && !it.sourceKey.isNullOrBlank() && it.vodId.isNotBlank() }
    var port by remember { mutableStateOf<WebMessagePort?>(null) }
    var ready by remember { mutableStateOf(false) }
    var overlayOpen by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf<HeroSample?>(null) }
    var webScrollY by remember { mutableIntStateOf(0) }
    var previewSlide by remember { mutableStateOf<PreviewSlide?>(null) }
    var previewMuted by remember(tmdbId, isMovie) { mutableStateOf(true) }
    var previewHasFrame by remember(previewSlide?.path) { mutableStateOf(false) }
    val previewTrailer = rememberPreviewTrailer(trailers, previewEnabled)
    val covers by rememberUpdatedState(remember(trailers) {
        trailers.mapNotNull { t -> imdbThumbnailUrl(t.thumbnailUrl)?.let { t.videoId to it } }.toMap()
    })
    val tints by vm.tints.collectAsStateWithLifecycle()
    val bottoms by vm.bottomColors.collectAsStateWithLifecycle()
    val url = sample?.let { TmdbApi.getImageUrl(it.path, if (it.poster) "w780" else "w1280") }.orEmpty()
    val fraction = sample?.fraction ?: .98f
    val bucket = (fraction.coerceIn(.15f, 1f) * 20).toInt() / 20f
    val accent = tints[url]?.firstOrNull()
    val base = bottoms["$url|$bucket"] ?: accent?.let(::fallbackSeam)
    LaunchedEffect(url, base) { onArtwork(PortraitSheetArtwork(url, base ?: Color(0xFF38434E))) }
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val safeTop = safe.getTop(density) / density.density
    val safeBottom = safe.getBottom(density) / density.density
    val direction = LocalLayoutDirection.current
    val safeLeft = safe.getLeft(density, direction) / density.density
    val safeRight = safe.getRight(density, direction) / density.density
    val lockedLogo = TmdbStore.lockedLogo(tmdbId, isMovie)
    LaunchedEffect(url, bucket) {
        if (url.isNotEmpty()) {
            vm.artworkTint(url, context)
            vm.artworkBottomColor(url, fraction, context)
        }
    }
    fun send(message: JSONObject) { port?.postMessage(WebMessage(message.toString())) }
    LaunchedEffect(ready, favoriteRef) {
        if (!ready) return@LaunchedEffect
        if (favoriteRef == null) send(JSONObject().put("action", "favorite").put("enabled", false))
        else AppDataManager.get().vodCollectDao.observeSaved(favoriteRef.sourceKey, favoriteRef.vodId).asFlow().collect { saved ->
            send(JSONObject().put("action", "favorite").put("enabled", true).put("saved", saved))
        }
    }
    LaunchedEffect(ready, hasVod, canShowEpisodes, actions, onSkip != null, landscape) {
        if (!ready) return@LaunchedEffect
        val buttons = JSONArray()
        fun add(id: String, label: String) { buttons.put(JSONObject().put("id", id).put("label", label)) }
        add("play", if (landscape && !hasVod) "搜索播放" else "播放")
        if (hasVod) add("match", "编辑匹配")
        if (canShowEpisodes) {
            add("episodes", "选集")
        }
        if (canShowEpisodes || landscape) actions.forEach { add(it.id, it.label) }
        add("refresh", if (landscape) "切换剧照" else "切换海报")
        send(JSONObject().put("action", "config").put("id", tmdbId).put("type", if (isMovie) "movie" else "tv")
            .put("canSkip", onSkip != null).put("buttons", buttons)
            .put("initialSeason", if (landscape) TmdbStore.selectedSeasonFor(tmdbId) else null))
    }
    LaunchedEffect(ready, trailers) {
        if (!ready) return@LaunchedEffect
        val items = JSONArray()
        trailers.forEach { trailer ->
            items.put(JSONObject().put("videoId", trailer.videoId).put("title", trailer.title)
                .put("duration", trailer.durationSeconds).put("hasCover", trailer.videoId in covers))
        }
        send(JSONObject().put("action", "trailers").put("items", items))
    }
    val mdbKey = TmdbStore.mdbListKey
    LaunchedEffect(ready, tmdbId, isMovie, mdbKey) {
        if (!ready) return@LaunchedEffect
        val scores = MdbListRatings.load(tmdbId, isMovie, mdbKey)
        send(JSONObject().put("action", "ratings").put("id", tmdbId)
            .put("type", if (isMovie) "movie" else "tv").put("items", scores))
    }
    LaunchedEffect(ready, tmdbId, isMovie) {
        if (!ready) return@LaunchedEffect
        val guide = try {
            val ids = if (isMovie) TmdbApi.getMovieExternalIds(tmdbId) else TmdbApi.getTvExternalIds(tmdbId)
            ImdbParentalGuide.load(ids.imdbId.orEmpty())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            JSONArray()
        }
        send(JSONObject().put("action", "parentalGuide").put("id", tmdbId)
            .put("type", if (isMovie) "movie" else "tv").put("items", guide))
    }
    LaunchedEffect(ready, preview?.sources, preview?.sourceIndex, preview?.targets, preview?.seasonNumber, preview?.playingIndex) {
        if (!ready) return@LaunchedEffect
        val labels = preview?.sources.orEmpty().mapIndexed { index, source -> source.flag.ifBlank { "线路${index + 1}" } }
        val playing = preview?.playingIndex?.let { index -> preview.targets?.entries?.find { it.value == index }?.key }
        send(JSONObject().put("action", "playback").put("sources", JSONArray(labels))
            .put("sourceIndex", preview?.sourceIndex).put("season", preview?.seasonNumber).put("playing", playing))
    }
    LaunchedEffect(ready, safeTop, safeBottom, safeLeft, safeRight) {
        if (ready) send(JSONObject().put("action", "insets").put("top", safeTop.toDouble()).put("bottom", safeBottom.toDouble())
            .put("left", safeLeft.toDouble()).put("right", safeRight.toDouble()))
    }
    LaunchedEffect(ready, lockedLogo) {
        if (ready) send(JSONObject().put("action", "logoLock").put("path", lockedLogo.orEmpty()))
    }
    LaunchedEffect(ready, sample, base) {
        val selected = sample ?: return@LaunchedEffect
        if (!ready || base == null) return@LaunchedEffect
        send(JSONObject().put("action", "palette").put("path", selected.path).put("palette", cssPalette(base)))
    }
    val handle by rememberUpdatedState<(JSONObject) -> Unit> { message ->
        when (message.optString("action")) {
            "ready" -> ready = true
            "overlay" -> overlayOpen = message.optBoolean("open")
            "previewSlide" -> {
                val path = message.optString("path")
                val rect = message.optJSONArray("rect")
                val measured = if (imagePath.matches(path) && rect?.length() == 4) {
                    PreviewSlide(path, rect.optDouble(0), rect.optDouble(1), rect.optDouble(2), rect.optDouble(3), message.optBoolean("visible")).takeIf {
                        it.left in -PREVIEW_COORDINATE_EPSILON..1.0 && it.right in it.left..1.001 && it.right > 0.0 && it.right > it.left &&
                            it.top in -PREVIEW_COORDINATE_EPSILON..4.0 && it.bottom in it.top..8.0 && it.bottom > 0.0 && it.bottom > it.top
                    }?.let { it.copy(left = it.left.coerceAtLeast(0.0), top = it.top.coerceAtLeast(0.0)) }
                } else null
                // Fractional scroll offsets can report a document top just below zero.
                // A temporary layout measurement must never discard this poster's decoder.
                previewSlide = measured ?: previewSlide?.takeIf { it.path == path }?.copy(visible = false)
            }
            "togglePreviewMute" -> if (previewEnabled && previewHasFrame && previewSlide?.path == message.optString("path")) {
                previewMuted = !previewMuted
            }
            "trailer" -> trailers.find { it.videoId == message.optString("videoId") }?.let(onTrailer)
            "back" -> onBack()
            "skip" -> onSkip?.invoke()
            "open" -> message.optInt("id").takeIf { it > 0 }?.let { onOpenItem(it, message.optString("type") == "movie") }
            "palette" -> {
                val path = message.optString("path")
                if (imagePath.matches(path)) sample = HeroSample(path, message.optBoolean("poster"),
                    message.optDouble("fraction", .98).toFloat().coerceIn(.15f, .98f))
            }
            "setFavorite" -> if (favoriteRef != null && TmdbStore.inlinePlaybackActive) {
                val saved = message.optBoolean("saved")
                val info = VodInfo().apply {
                    id = favoriteRef.vodId
                    sourceKey = favoriteRef.sourceKey
                    name = favoriteRef.vodName?.takeIf { it.isNotBlank() } ?: message.optString("title")
                    val poster = message.optString("poster").takeIf(imagePath::matches)
                    pic = favoriteRef.pic?.takeIf { it.isNotBlank() } ?: TmdbApi.getImageUrl(poster)
                }
                vm.viewModelScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        (!saved || info.name.isNotBlank()) && runCatching { RoomDataManger.setVodCollect(favoriteRef.sourceKey, info, saved) }.isSuccess
                    }
                    send(JSONObject().put("action", "favoriteResult").put("ok", ok).put("saved", saved))
                }
            }
            "lockLogo" -> {
                val path = message.optString("path")
                if (imagePath.matches(path)) {
                    val lock = message.optBoolean("locked")
                    val saved = if (lock || TmdbStore.lockedLogo(tmdbId, isMovie) == path) {
                        TmdbStore.setLockedLogo(tmdbId, isMovie, path.takeIf { lock })
                    } else true
                    if (!saved) Toast.makeText(context, "Logo 保存失败，请重试", Toast.LENGTH_SHORT).show()
                }
            }
            "season" -> message.optInt("number", -1).takeIf { !isMovie && it >= 0 }?.let(vm::selectSeason)
            "source" -> if (preview != null) {
                message.optInt("index", -1).takeIf { it in preview.sources.indices }?.let(preview.selectSource)
            }
            "episode" -> if (preview != null && preview.seasonNumber == message.optInt("season")) {
                val number = message.optInt("number")
                if (preview.targets?.containsKey(number) == true) preview.play(number)
            }
            "button" -> when (val id = message.optString("id")) {
                "play" -> onPlay()
                "match" -> if (hasVod) onEditMatch()
                "episodes" -> if (canShowEpisodes) onEpisodes()
                "refresh" -> {
                    val old = vm.state.value
                    val result = vm.refreshArtwork(!landscape, !landscape)
                    val new = vm.state.value
                    val poster = !landscape && new.posterPath != old.posterPath
                    val path = if (landscape) new.landscapeBackdropPath ?: new.backdropPath ?: new.posterPath
                        else if (poster) new.posterPath else new.backdropPath
                    if (result != null && path != null) send(JSONObject().put("action", "artwork").put("path", path).put("poster", poster))
                    Toast.makeText(context, result ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
                }
                else -> if (canShowEpisodes || landscape) actions.find { it.id == id }?.let(onAction)
            }
        }
    }
    BackHandler(enabled = overlayOpen) { send(JSONObject().put("action", "dismiss")) }
    Box(Modifier.fillMaxSize().background(base ?: Color(0xFF11161B))) {
        val slide = previewSlide
        val active = slide != null && previewEnabled && !overlayOpen
        key(slide?.path) {
            if (slide != null) {
                Layout(modifier = Modifier.fillMaxSize(), content = {
                    Box(Modifier.fillMaxSize()) {
                        ImdbTrailerPreview(previewTrailer, active, Modifier.matchParentSize(), muted = previewMuted,
                            paused = !slide.visible, onFrameVisible = { previewHasFrame = it })
                    }
                }) { children, constraints ->
                    val w = constraints.maxWidth
                    val x = (slide.left * w).roundToInt()
                    val y = (slide.top * w).roundToInt()
                    val size = Constraints.fixed(((slide.right * w).roundToInt() - x).coerceAtLeast(1),
                        ((slide.bottom * w).roundToInt() - y).coerceAtLeast(1))
                    val surface = children.single().measure(size)
                    layout(w, constraints.maxHeight) { surface.place(x, y - webScrollY) }
                }
            }
            LaunchedEffect(ready, active, previewHasFrame, previewMuted) {
                if (ready) send(JSONObject().put("action", "previewPlaying").put("path", slide?.path.orEmpty())
                    .put("playing", active && previewHasFrame).put("muted", previewMuted))
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.textZoom = 100
                isVerticalScrollBarEnabled = false
                setOnScrollChangeListener { _, _, y, _, _ -> webScrollY = y }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = portraitResource(ctx, request, covers)

                    override fun onPageFinished(view: WebView, url: String) {
                        if (url != pageUrl || port != null) return
                        val (native, page) = view.createWebMessageChannel()
                        port = native
                        native.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                                runCatching { JSONObject(message.data.orEmpty()) }.getOrNull()?.let(handle)
                            }
                        })
                        view.postWebMessage(WebMessage("tmdb-portrait", arrayOf(page)), Uri.parse(ORIGIN))
                    }
                }
                loadUrl(pageUrl)
            } },
            onRelease = { view -> port?.close(); port = null; view.stopLoading(); view.destroy() },
        )
    }
}

private fun cssPalette(base: Color): JSONObject {
    fun rgb(color: Color): String {
        val argb = color.toArgb()
        return "${android.graphics.Color.red(argb)},${android.graphics.Color.green(argb)},${android.graphics.Color.blue(argb)}"
    }
    val bg = rgb(base)
    val outer = rgb(Color(base.red * .5f, base.green * .5f, base.blue * .5f))
    return JSONObject().put("bg", "rgb($bg)").put("bgRgb", bg).put("bg82", "rgba($bg,.82)")
        .put("bg95", "rgba($bg,.95)").put("outer", "rgb($outer)")
}

// WebView calls this off the UI thread. Only the packaged document gets a message port.
private fun portraitResource(context: Context, request: WebResourceRequest, covers: Map<String, String>): WebResourceResponse? {
    val uri = request.url
    if (uri.scheme != "https" || uri.authority != Uri.parse(ORIGIN).authority) return null
    fun error(code: Int) = WebResourceResponse("text/plain", "utf-8", code, "Unavailable", emptyMap(), null)
    if (request.method != "GET") return error(405)
    val segments = uri.pathSegments
    return try {
        val file = segments.joinToString("/")
        when {
            file in assets -> WebResourceResponse(assets.getValue(file), if (file.endsWith("woff2") || file.endsWith(".png")) null else "utf-8",
                context.applicationContext.assets.open(file))
            segments.firstOrNull() == "api" && request.requestHeaders.any { (key, value) -> key.equals("X-Detail-Page", ignoreCase = true) && value == "1" } -> {
                val query = uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() }
                val json = runBlocking { TmdbApi.portraitData("/" + segments.drop(1).joinToString("/"), query) }
                WebResourceResponse("application/json", "utf-8", json.toString().byteInputStream())
            }
            segments.size == 2 && segments[0] == "imdb-cover" ->
                covers[segments[1]]?.let { cachedImageResponse(context, it) } ?: error(404)
            segments.size == 3 && segments[0] == "images" && segments[1] in imageSizes && imagePath.matches("/" + segments[2]) ->
                cachedImageResponse(context, TmdbApi.getImageUrl("/" + segments[2], segments[1]))
            else -> error(404)
        }
    } catch (_: Exception) { error(502) }
}

private fun cachedImageResponse(context: Context, url: String): WebResourceResponse {
    val image = runBlocking { TmdbArtwork.open(context, url) }
    return WebResourceResponse(image.mimeType, null, 200, "OK", mapOf(
        "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff",
        "Content-Security-Policy" to "sandbox; default-src 'none'; style-src 'unsafe-inline'",
    ), TmdbArtwork.stream(image))
}
