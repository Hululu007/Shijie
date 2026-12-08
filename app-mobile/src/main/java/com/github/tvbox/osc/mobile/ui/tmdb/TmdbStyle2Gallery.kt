package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel

private enum class GalleryTab(val label: String) {
    Backdrops("背景"), Posters("海报"), Logos("Logo"),
}

private data class GalleryLightbox(
    val tab: GalleryTab,
    val paths: List<String>,
    val index: Int,
)

/** 样式二相册：背景、海报和 Logo 三类图片，以及原生灯箱预览。 */
@Composable
internal fun TmdbStyle2Gallery(
    state: TmdbDetailUiState,
    isLandscape: Boolean,
    lockedLogo: String?,
    onSetArtwork: (path: String, poster: Boolean) -> Unit,
    onToggleLogoLock: (path: String, locked: Boolean) -> Unit,
    onOverlayChange: (Boolean) -> Unit = {},
    logoPreviewRequest: Pair<Int, String>? = null,
    onLogoPreviewConsumed: () -> Unit = {},
) {
    val config = LocalConfiguration.current
    val screenWidth = config.screenWidthDp.dp
    val screenHeight = config.screenHeightDp.dp
    val side = tmdbStyle2LayoutMetrics(screenWidth, screenHeight, isLandscape).bodySidePadding
    val images = remember(state.images) {
        val source = state.images
        val logos = source?.logos.orEmpty()
            .filter { !it.filePath.isNullOrBlank() }
            .sortedWith(
                compareByDescending<TmdbImage> { logoLanguageScore(it.iso639_1) }
                    .thenByDescending { it.voteAverage ?: 0.0 },
            )
        GalleryTab.entries.associateWith { tab ->
            val list = when (tab) {
                GalleryTab.Backdrops -> source?.backdrops.orEmpty()
                GalleryTab.Posters -> source?.posters.orEmpty()
                GalleryTab.Logos -> logos
            }
            list.asSequence()
                .filter { !it.filePath.isNullOrBlank() }
                .take(if (tab == GalleryTab.Logos) 18 else 24)
                .toList()
        }
    }
    val mediaId = state.movie?.id ?: state.tv?.id
    var selectedTab by remember(mediaId) { mutableStateOf(GalleryTab.Backdrops) }
    var lightbox by remember(mediaId) { mutableStateOf<GalleryLightbox?>(null) }
    val currentItems = images[selectedTab].orEmpty()

    LaunchedEffect(lightbox != null) { onOverlayChange(lightbox != null) }
    DisposableEffect(Unit) { onDispose { onOverlayChange(false) } }
    LaunchedEffect(logoPreviewRequest) {
        val request = logoPreviewRequest ?: return@LaunchedEffect
        val path = request.second
        if (path.isNotBlank()) {
            val paths = images[GalleryTab.Logos].orEmpty().mapNotNull { it.filePath }.toMutableList()
            if (path !in paths) paths.add(0, path)
            selectedTab = GalleryTab.Logos
            lightbox = GalleryLightbox(GalleryTab.Logos, paths, paths.indexOf(path).coerceAtLeast(0))
        }
        onLogoPreviewConsumed()
    }
    BackHandler(enabled = lightbox != null) { lightbox = null }

    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = side),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text("相册", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(currentItems.size.toString(), color = Color.White.copy(alpha = .45f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = .07f))
                    .border(1.dp, Color.White.copy(alpha = .06f), CircleShape)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GalleryTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    Text(
                        tab.label,
                        color = if (selected) Color.White else Color.White.copy(alpha = .55f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) Color.White.copy(alpha = .18f) else Color.Transparent)
                            .clickable { selectedTab = tab }
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                }
            }
        }

        if (currentItems.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().height(104.dp).padding(horizontal = side),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("暂无此类相册资源", color = Color.White.copy(alpha = .45f), fontSize = 13.sp)
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = side, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(
                    items = currentItems,
                    key = { index, item -> item.filePath ?: "$index" },
                ) { index, item ->
                    val path = item.filePath ?: return@itemsIndexed
                    GalleryCard(
                        tab = selectedTab,
                        path = path,
                        onClick = {
                            val paths = currentItems.mapNotNull { it.filePath }
                            val selectedIndex = paths.indexOf(path).takeIf { it >= 0 } ?: index
                            lightbox = GalleryLightbox(selectedTab, paths, selectedIndex)
                        },
                    )
                }
            }
        }
    }

    lightbox?.let { opened ->
        TmdbStyle2GalleryLightbox(
            lightbox = opened,
            isLandscape = isLandscape,
            lockedLogo = lockedLogo,
            onDismiss = { lightbox = null },
            onPrevious = {
                lightbox = opened.copy(index = (opened.index - 1 + opened.paths.size) % opened.paths.size)
            },
            onNext = {
                lightbox = opened.copy(index = (opened.index + 1) % opened.paths.size)
            },
            onSetArtwork = onSetArtwork,
            onToggleLogoLock = onToggleLogoLock,
        )
    }
}

@Composable
private fun GalleryCard(tab: GalleryTab, path: String, onClick: () -> Unit) {
    when (tab) {
        GalleryTab.Backdrops -> AsyncImage(
            model = rememberPicModel(TmdbApi.getImageUrl(path, "w780")),
            contentDescription = "背景图",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(264.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = .07f))
                .clickable(onClick = onClick),
        )

        GalleryTab.Posters -> AsyncImage(
            model = rememberPicModel(TmdbApi.getImageUrl(path, "w342")),
            contentDescription = "海报",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(126.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = .07f))
                .clickable(onClick = onClick),
        )

        GalleryTab.Logos -> Box(
            Modifier
                .size(width = 156.dp, height = 88.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = .07f))
                .border(1.dp, Color.White.copy(alpha = .07f), RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = rememberPicModel(TmdbApi.getImageUrl(path, "w500")),
                contentDescription = "Logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun TmdbStyle2GalleryLightbox(
    lightbox: GalleryLightbox,
    isLandscape: Boolean,
    lockedLogo: String?,
    onDismiss: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSetArtwork: (path: String, poster: Boolean) -> Unit,
    onToggleLogoLock: (path: String, locked: Boolean) -> Unit,
) {
    if (lightbox.paths.isEmpty()) return
    val index = lightbox.index.coerceIn(lightbox.paths.indices)
    val path = lightbox.paths[index]
    val isLogo = lightbox.tab == GalleryTab.Logos
    val logoLocked = isLogo && lockedLogo == path
    val compactLandscape = isLandscape && LocalConfiguration.current.screenHeightDp < 420
    val thumbSize = when (lightbox.tab) {
        GalleryTab.Backdrops -> "w780"
        GalleryTab.Posters -> "w342"
        GalleryTab.Logos -> "w500"
    }
    val previewSize = when (lightbox.tab) {
        GalleryTab.Backdrops -> "w1280"
        GalleryTab.Posters -> "w780"
        GalleryTab.Logos -> "w500"
    }
    val previewUrl = TmdbApi.getImageUrl(path, previewSize).ifEmpty { TmdbApi.getImageUrl(path, thumbSize) }
    val imageFrameFraction = when {
        isLogo && compactLandscape -> .48f
        isLogo -> .42f
        compactLandscape -> .62f
        else -> .70f
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = .92f))
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val maxFrameHeight = maxHeight * imageFrameFraction
            val contentMaxWidth = tmdbStyle2LayoutMetrics(maxWidth, maxHeight, isLandscape).lightboxMaxWidth
            Column(
                Modifier
                    .align(Alignment.Center)
                    .widthIn(max = contentMaxWidth)
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures {} }
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (isLandscape) 8.dp else 16.dp, vertical = if (compactLandscape) 8.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(maxFrameHeight)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isLogo) Color(0xFF707579) else Color.Transparent)
                        .padding(if (isLogo) 16.dp else 0.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val thumbUrl = TmdbApi.getImageUrl(path, thumbSize)
                    SubcomposeAsyncImage(
                        model = rememberPicModel(thumbUrl),
                        contentDescription = "相册预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                        loading = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White.copy(alpha = .72f))
                                Spacer(Modifier.height(10.dp))
                                Text("图片加载中…", color = Color.White.copy(alpha = .65f), fontSize = 12.sp)
                            }
                        },
                        error = { Text("图片加载失败", color = Color.White.copy(alpha = .65f), fontSize = 12.sp) },
                    )
                    if (previewUrl.isNotEmpty() && previewUrl != thumbUrl) {
                        SubcomposeAsyncImage(
                            model = rememberPicModel(previewUrl),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            loading = {},
                            error = {},
                        )
                    }
                }
                Spacer(Modifier.height(if (isLandscape) 12.dp else 20.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GalleryLightboxButton("上一张", onPrevious)
                    Text(
                        "${index + 1} / ${lightbox.paths.size}",
                        color = Color.White.copy(alpha = .60f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(min = 54.dp),
                    )
                    GalleryLightboxButton("下一张", onNext)
                }
                Spacer(Modifier.height(if (compactLandscape) 10.dp else 14.dp))
                Text(
                    text = when {
                        !isLogo -> "设为头图"
                        logoLocked -> "解除 Logo 锁定"
                        else -> "锁定此 Logo"
                    },
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .15f))
                        .border(BorderStroke(1.dp, Color.White.copy(alpha = .20f)), CircleShape)
                        .clickable {
                            if (isLogo) {
                                onToggleLogoLock(path, !logoLocked)
                            } else {
                                onSetArtwork(path, lightbox.tab == GalleryTab.Posters)
                                onDismiss()
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }

            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(20.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = .15f))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun GalleryLightboxButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White.copy(alpha = .90f),
        fontSize = 13.sp,
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = .10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private fun logoLanguageScore(language: String?): Int = when (language?.lowercase()) {
    "zh" -> 3
    "en" -> 2
    "ja" -> 1
    else -> 0
}
