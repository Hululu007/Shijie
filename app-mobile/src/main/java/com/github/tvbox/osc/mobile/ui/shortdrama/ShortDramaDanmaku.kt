package com.github.tvbox.osc.mobile.ui.shortdrama

import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.api.DanmakuApi
import com.github.tvbox.osc.player.danmu.DanmuStyle
import com.github.tvbox.osc.player.danmu.DanmuPlaybackClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import kotlin.math.roundToLong

internal fun parseShortDramaDanmaku(xml: String): List<DramaDanmakuItem> =
    Regex("<d\\s+p=[\"']([^\"']*)[\"'][^>]*>([\\s\\S]*?)</d>").findAll(xml).mapNotNull { match ->
        val fields = match.groupValues[1].split(',')
        val seconds = fields.firstOrNull()?.trim()?.toDoubleOrNull() ?: 0.0
        val text = match.groupValues[2].replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").trim()
        if (!seconds.isFinite() || seconds <= 0 || text.isBlank() || text.length > 80) null
        else DramaDanmakuItem(
            (seconds * 1000).roundToLong(), text,
            fields.getOrNull(3)?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { (0xff000000L or it).toInt() } ?: Color.WHITE,
        )
    }.sortedBy { it.timeMs }.toList()

internal object ShortDramaDanmakuCache {
    private val cache = object : LinkedHashMap<String, List<DramaDanmakuItem>>(24, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<DramaDanmakuItem>>?) = size > 24
    }

    suspend fun load(url: String): List<DramaDanmakuItem> {
        if (url.isBlank()) return emptyList()
        synchronized(cache) { cache[url]?.let { return it } }
        val items = withContext(Dispatchers.IO) {
            parseShortDramaDanmaku(if (url.trimStart().startsWith("<")) url else DanmakuApi.httpGetString(url))
        }
        synchronized(cache) { cache[url] = items }
        return items
    }
}

@Composable
internal fun ShortDramaDanmaku(
    items: List<DramaDanmakuItem>,
    options: DramaDanmakuOptions,
    position: () -> Long,
    playing: () -> Boolean,
    modifier: Modifier = Modifier,
    speed: () -> Float = { 1f },
    seekGeneration: () -> Int = { 0 },
) {
    val context = LocalContext.current
    val renderer = remember(context) { ShortDramaDanmakuRenderer(context) }
    DisposableEffect(renderer) { onDispose { renderer.release() } }
    val running = playing()
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(running, options.enabled) {
        if (running && options.enabled) while (isActive) withFrameNanos { frame = it }
    }
    // A drawing-only Compose node preserves the player's gestures underneath.
    Canvas(modifier) {
        renderer.update(items, options, position, playing, speed, seekGeneration)
        renderer.draw(drawContext.canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), frame)
    }
}

internal class ShortDramaDanmakuRenderer(context: Context) {
    private var items: List<DramaDanmakuItem> = emptyList()
    private var options = DramaDanmakuOptions()
    private var position: () -> Long = { 0 }
    private var playing: () -> Boolean = { false }
    private var speed: () -> Float = { 1f }
    private var seekGeneration: () -> Int = { 0 }
    private val clock = DanmuPlaybackClock()
    private val layout = ShortDramaDanmakuLayout()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val bounds = Rect()
    private val fontMetrics = Paint.FontMetrics()
    private val textCache = ShortDramaTextCache()
    private val measureText: (String) -> Float = { textWidth(it) }
    private var rasterPadding = 2f
    private var rasterHeight = 1f
    private var rasterTextSize = Float.NaN
    private var cachedRasterPadding = Float.NaN
    private val metrics = context.resources.displayMetrics
    private var styleVersion = -1
    private var geometryVersion = 0
    private var lastSampleNs = Long.MIN_VALUE
    private var lastPlaying = false
    private var lastSpeed = 1f
    private var lastSeekGeneration = 0
    private var clockGeneration = -1
    private val shaders = object : LinkedHashMap<Int, Shader>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Shader>?) = size > 256
    }

    init { layout.measureHeight = { textHeight(it) } }

    fun update(data: List<DramaDanmakuItem>, settings: DramaDanmakuOptions,
               positionProvider: () -> Long, playingProvider: () -> Boolean,
               speedProvider: () -> Float, seekProvider: () -> Int) {
        if (items !== data) {
            items = data
            layout.setItems(data)
            clock.reset()
            lastSampleNs = Long.MIN_VALUE
            shaders.clear()
            textCache.clear()
        }
        if (options.enabled != settings.enabled) layout.invalidate()
        if (options.fontScale != settings.fontScale || options.stroke != settings.stroke) {
            geometryVersion++
            shaders.clear()
            textCache.clear()
        }
        options = settings
        position = positionProvider
        playing = playingProvider
        speed = speedProvider
        seekGeneration = seekProvider
    }

    fun draw(canvas: AndroidCanvas, width: Int, height: Int, frameNs: Long) {
        val now = System.nanoTime()
        val ns = if (frameNs > 0 && now - frameNs in 0..100_000_000L) frameNs else now
        val running = playing()
        val rate = speed()
        val seek = seekGeneration()
        if (lastSampleNs == Long.MIN_VALUE || running != lastPlaying || seek != lastSeekGeneration ||
            rate != lastSpeed || ns - lastSampleNs >= 100_000_000L || !running) {
            val positionMs = position()
            if (seek != lastSeekGeneration) {
                lastSeekGeneration = seek
                clock.seek(positionMs, now)
            }
            clock.sample(positionMs, running, rate, now)
            lastSampleNs = now
            lastPlaying = running
            lastSpeed = rate
        }
        if (!options.enabled) return
        val style = DanmuStyle.current()
        if (style.version != styleVersion) {
            styleVersion = style.version
            paint.typeface = style.typeface() ?: android.graphics.Typeface.DEFAULT_BOLD
            geometryVersion++
            shaders.clear()
            textCache.clear()
        }
        val fontScale = options.fontScale.takeIf { it.isFinite() }?.coerceIn(.3f, 3f) ?: 1f
        val duration = options.durationSeconds.takeIf { it.isFinite() }?.coerceIn(1f, 30f) ?: 8f
        val stroke = options.stroke.takeIf { it.isFinite() }?.coerceIn(0f, 8f) ?: 1.5f
        val area = options.area.takeIf { it.isFinite() }?.coerceIn(.05f, 1f) ?: .5f
        paint.textSize = 15f * metrics.scaledDensity * fontScale
        paint.getFontMetrics(fontMetrics)
        rasterPadding = kotlin.math.ceil(stroke * metrics.density + 2f)
        if (rasterTextSize != paint.textSize || cachedRasterPadding != rasterPadding) {
            rasterTextSize = paint.textSize
            cachedRasterPadding = rasterPadding
            geometryVersion++
            textCache.clear()
            shaders.clear()
        }
        rasterHeight = kotlin.math.ceil(fontMetrics.bottom - fontMetrics.top + rasterPadding * 2f)
        val lineHeight = maxOf(paint.textSize * 1.6f, rasterHeight)
        layout.configure(width, (height * area).toInt(), lineHeight, paint.textSize, duration * 1000.0, geometryVersion)
        val generation = clock.generation()
        if (generation != clockGeneration) { clockGeneration = generation; layout.invalidate() }
        val time = clock.frameTime(ns)
        layout.advance(time, measureText)
        val opacity = options.opacity.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        val alpha = (255 * opacity).toInt()
        bitmapPaint.alpha = alpha
        var recorded = 0
        val entries = layout.entries
        textCache.beginFrame(entries)
        for (i in entries.indices) {
            val entry = entries[i]
            var image = textCache[entry.index]
            if (image == null && recorded < 4) {
                recorded++
                image = textCache.allocate(entry.width, entry.height)
                if (image != null) {
                    val raster = AndroidCanvas(image.bitmap)
                    raster.scale(image.scale, image.scale)
                    drawText(raster, entry, style, stroke, 255)
                    textCache.put(entry.index, image)
                }
            }
            val save = canvas.save()
            canvas.translate(entry.xAt(time, width), entry.lane * lineHeight)
            if (image != null) {
                canvas.scale(1f / image.scale, 1f / image.scale)
                canvas.drawBitmap(image.bitmap, 0f, 0f, bitmapPaint)
            } else {
                drawText(canvas, entry, style, stroke, alpha)
            }
            canvas.restoreToCount(save)
        }
    }

    private fun textWidth(text: String): Float {
        paint.getTextBounds(text, 0, text.length, bounds)
        return kotlin.math.ceil(maxOf(paint.measureText(text), bounds.right.toFloat()) - minOf(0f, bounds.left.toFloat()) + rasterPadding * 2f)
    }

    private fun textHeight(text: String): Float {
        paint.getTextBounds(text, 0, text.length, bounds)
        return kotlin.math.ceil(maxOf(fontMetrics.bottom, bounds.bottom.toFloat()) -
                minOf(fontMetrics.top, bounds.top.toFloat()) + rasterPadding * 2f)
    }

    private fun drawText(canvas: AndroidCanvas, entry: ShortDramaDanmakuLayout.Entry,
                         style: DanmuStyle, stroke: Float, alpha: Int) {
            paint.getTextBounds(entry.item.text, 0, entry.item.text.length, bounds)
            val textLeft = rasterPadding - minOf(0f, bounds.left.toFloat())
            val baseline = rasterPadding - minOf(fontMetrics.top, bounds.top.toFloat())
            val seed = DanmuStyle.seedOf(entry.index, entry.item.text)
            val recolor = style.recolors(entry.item.color)
            val gradient = if (recolor && style.colorMode == DanmuStyle.COLOR_GRADIENT) style.pickGradient(seed) else null
            val fill = when { gradient != null -> gradient.mixColor(); recolor -> style.boxedColor(seed); else -> entry.item.color }
            val save = canvas.save()
            canvas.translate(textLeft, baseline)
            if (stroke > 0) {
                paint.shader = null
                paint.color = if (DanmuStyle.isLight(fill)) Color.BLACK else Color.WHITE
                paint.alpha = alpha
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = stroke * metrics.density
                canvas.drawText(entry.item.text, 0f, 0f, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = if (gradient != null) Color.WHITE else fill
            paint.alpha = alpha
            paint.shader = if (gradient == null) null else shaders[entry.index] ?:
                style.gradientShader(gradient, 0f, paint.ascent(), entry.width, paint.descent()).also { shaders[entry.index] = it }
            canvas.drawText(entry.item.text, 0f, 0f, paint)
            paint.shader = null
            canvas.restoreToCount(save)
    }

    fun release() { textCache.clear(); shaders.clear() }

    private fun IntArray.mixColor(): Int {
        var r = 0; var g = 0; var b = 0
        forEach { r += Color.red(it); g += Color.green(it); b += Color.blue(it) }
        val n = size.coerceAtLeast(1)
        return Color.rgb(r / n, g / n, b / n)
    }
}
