package com.github.tvbox.osc.mobile.ui.shortdrama

import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.api.DanmakuApi
import com.github.tvbox.osc.player.danmu.DanmuStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import kotlin.math.max
import kotlin.math.roundToLong

/** Short-drama sources provide their own episode XML. Never auto-match it against other shows. */
internal data class DramaDanmakuItem(val timeMs: Long, val text: String, val color: Int = Color.WHITE)

internal data class DramaDanmakuOptions(
    val enabled: Boolean = true,
    val opacity: Float = 1f,
    val fontScale: Float = 1f,
    val durationSeconds: Float = 8f,
    val area: Float = .5f,
    val stroke: Float = 1.5f,
)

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
) {
    val context = LocalContext.current
    val renderer = remember(context) { ShortDramaDanmakuRenderer(context) }
    val running = playing()
    var frame by remember { mutableLongStateOf(0L) }
    SideEffect { renderer.update(items, options, position, playing) }
    LaunchedEffect(running, options.enabled) {
        if (running && options.enabled) while (isActive) withFrameNanos { frame = it }
    }
    // A drawing-only Compose node has no pointer interop layer, so the vertical
    // pager and the tap/long-press recognizers underneath receive every gesture.
    Canvas(modifier) {
        @Suppress("UNUSED_VARIABLE") val frameTime = frame
        renderer.draw(drawContext.canvas.nativeCanvas, size.width.toInt(), size.height.toInt())
    }
}

/** The same 100 ms timeline, 600 ms catch-up window and 12-item cap as PeekPro. */
private class ShortDramaDanmakuRenderer(context: Context) {
    private data class Flying(val item: DramaDanmakuItem, var x: Float, val y: Float, val width: Float, val velocity: Float, val seed: Int)
    private var items: List<DramaDanmakuItem> = emptyList()
    private var options = DramaDanmakuOptions()
    private var position: () -> Long = { 0 }
    private var playing: () -> Boolean = { false }
    private val flying = mutableListOf<Flying>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private var styleVersion = -1
    private var serial = 0
    private var next = 0
    private var lastPosition = 0L
    private var lastFrame = 0L
    private var lastPoll = 0L
    private val metrics = context.resources.displayMetrics
    private var width = 0
    private var height = 0

    fun update(data: List<DramaDanmakuItem>, settings: DramaDanmakuOptions, positionProvider: () -> Long, playingProvider: () -> Boolean) {
        if (items !== data) {
            items = data
            reset()
        }
        options = settings
        position = positionProvider
        playing = playingProvider
    }

    private fun reset() {
        flying.clear()
        next = 0
        lastPosition = 0
        lastFrame = 0
        lastPoll = 0
    }

    fun draw(canvas: AndroidCanvas, width: Int, height: Int) {
        this.width = width
        this.height = height
        val now = SystemClock.uptimeMillis()
        val elapsed = if (lastFrame == 0L) 0f else (now - lastFrame).coerceAtMost(80L) / 1000f
        lastFrame = now
        if (!options.enabled) return
        val running = playing()
        if (now - lastPoll >= 100) {
            val time = position()
            if (time + 600 < lastPosition) reset()
            if (time > lastPosition) emit(time)
            lastPosition = time
            lastPoll = now
        }
        val style = applyStyle()
        paint.textSize = 15f * metrics.scaledDensity * options.fontScale
        val alpha = (255 * options.opacity).toInt()
        val iterator = flying.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (running) entry.x -= entry.velocity * elapsed
            if (entry.x + entry.width < 0) { iterator.remove(); continue }
            // 配色与主播放器同一套规则（DanmuStyle），种子固定所以每条弹幕颜色不跳
            val recolor = style.recolors(entry.item.color)
            val gradient = if (recolor && style.colorMode == DanmuStyle.COLOR_GRADIENT) style.pickGradient(entry.seed) else null
            val fill = when {
                gradient != null -> gradient.mixColor()
                recolor -> style.boxedColor(entry.seed)
                else -> entry.item.color
            }
            if (options.stroke > 0) {
                paint.shader = null
                paint.color = if (DanmuStyle.isLight(fill)) Color.BLACK else Color.WHITE
                paint.alpha = alpha
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = options.stroke * metrics.density
                canvas.drawText(entry.item.text, entry.x, entry.y, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = if (gradient != null) Color.WHITE else fill
            paint.alpha = alpha
            paint.shader = gradient?.let {
                style.gradientShader(it, entry.x, entry.y + paint.ascent(), entry.x + entry.width, entry.y + paint.descent())
            }
            canvas.drawText(entry.item.text, entry.x, entry.y, paint)
            paint.shader = null
        }
    }

    /** 字体跟随弹幕外观设置；默认字体时保持短剧原来的粗体 */
    private fun applyStyle(): DanmuStyle {
        val style = DanmuStyle.current()
        if (style.version != styleVersion) {
            styleVersion = style.version
            paint.typeface = style.typeface() ?: android.graphics.Typeface.DEFAULT_BOLD
        }
        return style
    }

    private fun IntArray.mixColor(): Int {
        var r = 0; var g = 0; var b = 0
        forEach { r += Color.red(it); g += Color.green(it); b += Color.blue(it) }
        val n = size.coerceAtLeast(1)
        return Color.rgb(r / n, g / n, b / n)
    }

    private fun emit(time: Long) {
        while (next < items.size && items[next].timeMs <= time - 600) next++
        var emitted = 0
        applyStyle()
        paint.textSize = 15f * metrics.scaledDensity * options.fontScale
        val lineHeight = paint.textSize * 1.6f
        val tracks = max(1, (height * options.area / lineHeight).toInt())
        while (next < items.size && items[next].timeMs <= time && emitted < 12) {
            val item = items[next++]
            emitted++
            val textWidth = paint.measureText(item.text)
            val velocity = (width + textWidth) / options.durationSeconds.coerceAtLeast(1f)
            val lane = (0 until tracks).firstOrNull { row ->
                val y = (row + 1) * lineHeight
                flying.filter { it.y == y }.all { old ->
                    val gap = width - old.x - old.width
                    gap >= paint.textSize && (velocity <= old.velocity || gap / (velocity - old.velocity) > (old.x + old.width) / old.velocity)
                }
            } ?: continue
            flying.add(Flying(item, width.toFloat(), (lane + 1) * lineHeight, textWidth, velocity, DanmuStyle.seedOf(serial++, item.text)))
        }
    }
}
