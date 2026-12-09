package com.github.tvbox.osc.mobile.plugins

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.text.NumberFormat
import java.util.Locale

private val StarAmber = Color(0xFFF59E0B)
private val StarAmberDeep = Color(0xFFD97706)

private fun formatStarInt(value: Int?): String =
    value?.let { NumberFormat.getIntegerInstance(Locale.US).format(it) } ?: "—"

private fun formatStarPct(progress: Float): String {
    val pct = progress * 100f
    return when {
        pct >= 100f -> "100%"
        pct >= 10f -> String.format(Locale.US, "%.1f%%", pct)
        pct > 0f -> String.format(Locale.US, "%.2f%%", pct)
        else -> "0%"
    }
}

@Composable
private fun StarProgressTrack(
    progress: Float,
    unlocked: Boolean,
    height: Dp = 6.dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    val animated by animateFloatAsState(
        targetValue = if (progress > 0f) progress.coerceAtLeast(0.02f) else 0f,
        animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        label = "star-progress",
    )
    val fillBrush = if (unlocked) {
        val green = toneColor(PluginTone.Success)
        Brush.horizontalGradient(listOf(green, green.copy(alpha = 0.85f)))
    } else {
        Brush.horizontalGradient(listOf(colors.primary, StarAmber))
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = if (dark) 0.12f else 0.08f)),
    ) {
        if (animated > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(fillBrush),
            )
        }
    }
}

/**
 * 1) App startup prompt dialog — native Koreplay surfaceContainer + ambient glow + soft controls.
 * Dismissible for this session or permanently ("不再提醒").
 */
@Composable
internal fun OpenSourceStarStartupDialog(
    state: OpenSourceStarState,
    onStar: () -> Unit,
    onDismissOnce: () -> Unit,
    onNeverRemind: () -> Unit,
) {
    if (!state.showStartupPrompt) return
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    val accent = if (state.unlocked) toneColor(PluginTone.Success) else StarAmber

    Dialog(
        onDismissRequest = onDismissOnce,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth(),
                shape = themedShape(24.dp),
                color = colors.surfaceContainer,
                shadowElevation = 18.dp,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .pluginAmbientGlow(accent, strength = if (dark) 0.16f else 0.12f)
                        .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Header row: PluginGlyph + title + status chip + refresh + close
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PluginGlyph(Icons.Rounded.Star, accent, size = 44.dp, radius = 14.dp)
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(start = 12.dp, end = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (state.unlocked) "千星开源已达成" else "Star 满 1,000 全部开源",
                                    fontSize = 16.sp,
                                    lineHeight = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                PluginChip(
                                    text = if (state.unlocked) "已解锁" else "开源计划",
                                    tone = if (state.unlocked) PluginTone.Success else PluginTone.Warning,
                                )
                            }
                            Text(
                                text = "前往 GitHub 为 Koreplay-site 点亮 Star 助力",
                                fontSize = 12.5.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { OpenSourceStarRepository.refreshIfStale(force = true) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, "刷新 Star 数", Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = onDismissOnce,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.Close, "关闭提示", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        }
                    }

                    // Soft tinted stats card
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp)
                            .clip(themedShape(16.dp))
                            .background(colors.onSurface.copy(alpha = if (dark) 0.06f else 0.04f))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    formatStarInt(state.count),
                                    fontSize = 26.sp,
                                    lineHeight = 28.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = colors.onSurface,
                                )
                                Text(
                                    " / 1,000 ★",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PluginChip(
                                    text = when {
                                        state.unlocked -> "目标达成"
                                        state.remaining != null -> "还差 ${formatStarInt(state.remaining)} ★"
                                        else -> "实时同步中"
                                    },
                                    tone = if (state.unlocked) PluginTone.Success else PluginTone.Accent,
                                )
                                if (state.count != null) {
                                    Text(
                                        formatStarPct(state.progress),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        StarProgressTrack(state.progress, state.unlocked, height = 7.dp)
                    }

                    // Action buttons matching PluginUiKit
                    Column(
                        Modifier.fillMaxWidth().padding(end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PluginButton(
                            text = "前往 GitHub 点亮 Star",
                            onClick = onStar,
                            modifier = Modifier.fillMaxWidth(),
                            style = PluginButtonStyle.Primary,
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            height = 44.dp,
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PluginButton(
                                text = "不再提醒",
                                onClick = onNeverRemind,
                                modifier = Modifier.weight(1f),
                                style = PluginButtonStyle.Soft,
                                height = 38.dp,
                            )
                            PluginButton(
                                text = "稍后再说",
                                onClick = onDismissOnce,
                                modifier = Modifier.weight(1f),
                                style = PluginButtonStyle.Soft,
                                height = 38.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2) Native PluginCard banner for the top of Plugin Market.
 * Adapts between a wide single-row banner and a spacious portrait layout so text never clips.
 */
@Composable
internal fun OpenSourceStarMarketBanner(
    state: OpenSourceStarState,
    onStar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    val accent = if (state.unlocked) toneColor(PluginTone.Success) else StarAmber
    val ctaAccent = if (state.unlocked) toneColor(PluginTone.Success) else if (dark) StarAmber else StarAmberDeep
    val shape = themedShape(18.dp)

    Surface(
        onClick = onStar,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surfaceContainer,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .pluginAmbientGlow(accent, strength = if (dark) 0.14f else 0.10f),
        ) {
            val wide = maxWidth >= 460.dp
            if (wide) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PluginGlyph(Icons.Rounded.Star, accent, size = 36.dp, radius = 11.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (state.unlocked) "1,000 Star 已达成 · 全部开源" else "Star 满 1,000，代码全部开源",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (state.remaining != null && !state.unlocked) {
                                    PluginChip("还差 ${formatStarInt(state.remaining)} ★", tone = PluginTone.Warning)
                                } else if (state.unlocked) {
                                    PluginChip("已解锁", tone = PluginTone.Success)
                                }
                            }
                            val detail = when {
                                state.unlocked -> "当前 ${formatStarInt(state.count)} / 1,000 ★ · 感谢支持 Koreplay-site"
                                state.count != null -> "当前 ${formatStarInt(state.count)} / 1,000 ★ (${formatStarPct(state.progress)}) · Koreplay-site"
                                else -> "前往 GitHub 为 Koreplay-site 点亮 Star"
                            }
                            Text(
                                detail,
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        PluginButton(
                            text = "去点亮",
                            onClick = onStar,
                            style = PluginButtonStyle.Tonal,
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            height = 34.dp,
                        )
                    }
                    StarProgressTrack(state.progress, state.unlocked, height = 5.dp)
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PluginGlyph(Icons.Rounded.Star, accent, size = 28.dp, radius = 8.dp)
                        Text(
                            text = if (state.unlocked) "1,000 Star 已达成 · 全部开源" else "Star 满 1,000，代码全部开源",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(ctaAccent.copy(alpha = if (dark) 0.22f else 0.13f))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = ctaAccent,
                            )
                            Text(
                                "去点亮",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ctaAccent,
                                maxLines = 1,
                            )
                        }
                    }
                    StarProgressTrack(state.progress, state.unlocked, height = 6.dp)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.count != null) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    "${formatStarInt(state.count)} / 1,000 ★",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                )
                                Text(
                                    "· ${formatStarPct(state.progress)}",
                                    fontSize = 12.sp,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        } else {
                            Text(
                                "前往 GitHub 为 Koreplay-site 点亮 Star",
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        when {
                            state.unlocked -> PluginChip("已解锁", tone = PluginTone.Success)
                            state.remaining != null -> PluginChip("还差 ${formatStarInt(state.remaining)} ★", tone = PluginTone.Warning)
                            else -> PluginChip("开源计划", tone = PluginTone.Warning)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 3) Native soft-tinted embedded strip inside PluginUpdateNotice.
 */
@Composable
internal fun OpenSourceStarUpdateStrip(
    state: OpenSourceStarState,
    onStar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    val accent = if (state.unlocked) toneColor(PluginTone.Success) else if (dark) StarAmber else StarAmberDeep
    val shape = themedShape(14.dp)

    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.onSurface.copy(alpha = if (dark) 0.07f else 0.045f))
            .clickable(onClick = onStar)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PluginGlyph(Icons.Rounded.Star, StarAmber, size = 24.dp, radius = 7.dp)
            Text(
                text = if (state.unlocked) "1,000 Star 已达成 · 全部开源" else "Star 满 1,000，代码全部开源",
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(accent.copy(alpha = if (dark) 0.2f else 0.12f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    "去点亮",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                )
            }
        }
        StarProgressTrack(state.progress, state.unlocked, height = 4.dp)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = when {
                    state.count != null -> "当前 ${formatStarInt(state.count)} / 1,000 ★ (${formatStarPct(state.progress)})"
                    else -> "前往 GitHub 为 Koreplay-site 点亮 Star"
                },
                fontSize = 11.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (state.unlocked) {
                Text("目标达成", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = toneColor(PluginTone.Success))
            } else if (state.remaining != null) {
                Text("还差 ${formatStarInt(state.remaining)} ★", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = accent)
            }
        }
    }
}

@Composable
internal fun rememberOpenSourceStarState(): OpenSourceStarState {
    val context = LocalContext.current
    LaunchedEffect(context) {
        OpenSourceStarRepository.init(context)
    }
    return OpenSourceStarRepository.state.collectAsState().value
}
