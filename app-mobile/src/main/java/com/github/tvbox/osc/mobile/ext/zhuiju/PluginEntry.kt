package com.github.tvbox.osc.mobile.ext.zhuiju

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Recommend
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuPlayRecord
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSourceSnapshot
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui.RecommendScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.review.ui.DoubanReviewDetailScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.review.ui.DoubanReviewTab
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.AdvancedConfigScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.RecommendSettingScreen
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.RecommendStore
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.ServiceConfig
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.TmdbZhuijuPanelContent
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuTab
import com.github.tvbox.osc.mobile.ext.zhuiju.ui.ZhuijuWeekScreen
import com.github.tvbox.osc.mobile.extension.DetailTab
import com.github.tvbox.osc.mobile.extension.ExtensionNavigator
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.LocalExtensionNavigator
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.NavTab
import com.github.tvbox.osc.mobile.extension.PlaySourcePreference
import com.github.tvbox.osc.mobile.extension.PlaybackListener
import com.github.tvbox.osc.mobile.extension.SettingsEntry
import com.github.tvbox.osc.mobile.extension.TmdbAction
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import java.util.concurrent.atomic.AtomicLong

/**
 * 追剧扩展：高级配置、追剧推荐设置、推荐页、追更周历、详情页追更/剧评页签、TMDB 页追更/剧评面板。
 * 没装这个插件，界面插件里一个入口都没有。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.settingsEntry(
            SettingsEntry(
                id = "zhuiju.recommend",
                group = "个性化",
                title = "追剧推荐",
                icon = Icons.Rounded.Recommend,
                iconColor = SettingsTint.Amber,
                value = { if (RecommendStore.enabled) "已启用" else "未启用" },
                onClick = { it.openPage(PAGE_RECOMMEND_SETTING) },
            ),
        )
        registry.settingsEntry(
            SettingsEntry(
                id = "zhuiju.advanced",
                group = "服务与存储",
                title = "高级配置",
                icon = Icons.Rounded.Tune,
                iconColor = SettingsTint.Slate,
                order = -10,
                value = {
                    val count = listOf(ServiceConfig.zhuijuAvailable, ServiceConfig.doubanReviewAvailable).count { it }
                    if (count == 0) "未配置" else "已配置 $count 项"
                },
                onClick = { it.openPage(PAGE_ADVANCED) },
            ),
        )
        registry.page(ExtensionPage(PAGE_RECOMMEND_SETTING) { onBack -> RecommendSettingScreen(onBack = onBack) })
        registry.page(ExtensionPage(PAGE_ADVANCED) { onBack -> AdvancedConfigScreen(onBack = onBack) })

        registry.navTab(
            NavTab(
                id = "zhuiju.recommend",
                label = "推荐",
                icon = Icons.Outlined.Recommend,
                activeIcon = Icons.Rounded.Recommend,
                order = 10,
                visible = { RecommendStore.enabled },
                openAtStartup = { RecommendStore.startupTab },
            ) { bottom ->
                val navigator = LocalExtensionNavigator.current
                RecommendScreen(
                    onOpenTmdbDetail = { tmdbId, isMovie -> navigator.openTmdbDetail(tmdbId, isMovie) },
                    onOpenSearch = navigator::openSearch,
                    bottomInset = PaddingValues(bottom = bottom),
                )
            },
        )
        registry.navTab(
            NavTab(
                id = "zhuiju.weekly",
                label = "周历",
                icon = Icons.Outlined.CalendarMonth,
                activeIcon = Icons.Rounded.CalendarMonth,
                order = 20,
                visible = { ServiceConfig.zhuijuAvailable },
            ) { bottom ->
                val navigator = LocalExtensionNavigator.current
                ZhuijuWeekScreen(
                    onResume = { resume(navigator, it) },
                    contentPadding = PaddingValues(bottom = bottom),
                )
            },
        )

        registry.detailTab(
            DetailTab(id = "zhuiju.follow", title = "追更", order = 10) { ctx ->
                ZhuijuTab(
                    title = ctx.title,
                    vodId = ctx.vodId,
                    year = ctx.year,
                    sourceKey = ctx.sourceKey,
                    isMovieHint = ctx.isMovieHint,
                    tmdbId = ctx.tmdbId,
                    dark = ctx.dark,
                    showKey = ctx.showKey,
                )
            },
        )
        registry.detailTab(
            DetailTab(id = "zhuiju.review", title = "剧评", order = 20) { ctx ->
                DoubanReviewTab(
                    title = ctx.title,
                    vodId = ctx.vodId,
                    year = ctx.year,
                    sourceKey = ctx.sourceKey,
                    isMovieHint = ctx.isMovieHint,
                    showKey = ctx.showKey,
                    onOpenReview = { review ->
                        ctx.showOverlay { dismiss ->
                            DoubanReviewDetailScreen(reviewId = review.id, preview = review, onBack = dismiss)
                        }
                    },
                )
            },
        )

        registry.tmdbAction(
            TmdbAction(id = "zhuiju.follow", label = "追更", icon = Icons.Rounded.EventAvailable, order = 10) { ctx ->
                TmdbZhuijuPanelContent(
                    title = ctx.title,
                    vodId = ctx.vodId.orEmpty(),
                    tmdbId = ctx.tmdbId.toString(),
                    sourceKey = ctx.sourceKey,
                    year = ctx.year,
                    isMovie = ctx.isMovie,
                    onDismiss = ctx.dismiss,
                )
            },
        )
        registry.tmdbAction(
            TmdbAction(id = "zhuiju.review", label = "剧评", icon = Icons.Rounded.RateReview, order = 20) { ctx ->
                ReviewPanel(ctx)
            },
        )

        // 追更进度同步（PeekPro _saveZhuijuFollowProgress）：已追更的剧把播放进度写进追更条目，周历里能接着看
        val lastSync = AtomicLong(0)
        registry.playbackListener(PlaybackListener { progress ->
            if (progress.position <= 0) return@PlaybackListener
            val now = System.currentTimeMillis()
            // 节流：10 秒最多写一次
            if (now - lastSync.get() < 10_000) return@PlaybackListener
            lastSync.set(now)
            val follow = ZhuijuFollowStore.find(
                tmdbId = progress.tmdbId,
                title = progress.title,
                sourceKey = progress.sourceKey,
                vodId = progress.vodId,
            ) ?: return@PlaybackListener
            ZhuijuFollowStore.recordPlay(
                follow.key,
                ZhuijuPlayRecord(
                    vodId = progress.vodId,
                    vodName = progress.title,
                    vodPic = progress.pic,
                    episodeName = progress.episodeName,
                    episodeIndex = progress.episodeIndex,
                    playPosition = progress.position,
                    totalDuration = progress.duration,
                    source = ZhuijuSourceSnapshot(sourceName = progress.sourceName, sourceKey = progress.sourceKey),
                    playedAt = now,
                ),
            )
        })

        // 追剧推荐绑定站源：TMDB 影片无关联站源时先在这个源里搜（PeekPro _searchWithBoundSourceOrFallback）
        registry.playSource {
            RecommendStore.boundSourceKey.takeIf { it.isNotEmpty() }
                ?.let { PlaySourcePreference(it, RecommendStore.boundSourceName) }
        }
    }

    /** 追更周历「继续看」（PeekPro zhuijuResume）：绑定的源还在就直接开详情，否则跳搜索自动搜 */
    private fun resume(navigator: ExtensionNavigator, follow: ZhuijuFollow) {
        val target = follow.lastPlay ?: follow.bindings.firstOrNull()?.let {
            ZhuijuPlayRecord(
                vodId = it.vodId,
                vodName = it.vodName,
                vodPic = follow.poster,
                episodeIndex = null,
                playedAt = it.lastSeenAt,
                source = it.source,
            )
        }
        val sourceKey = target?.source?.sourceKey
        val sourceMissing = target == null || sourceKey.isNullOrEmpty() || target.vodId.isEmpty() ||
            com.github.tvbox.osc.api.ApiConfig.get().getSource(sourceKey) == null
        if (sourceMissing) {
            navigator.openSearch(follow.title)
        } else {
            navigator.openVod(sourceKey!!, target!!.vodId, target.vodName.ifEmpty { follow.title }, follow.poster)
        }
    }

    private companion object {
        const val PAGE_RECOMMEND_SETTING = "zhuiju.recommend-setting"
        const val PAGE_ADVANCED = "zhuiju.advanced"
    }
}

/** TMDB 页剧评面板：内容复用详情页剧评 tab，深色透明配色配玻璃面板 */
@Composable
private fun ReviewPanel(ctx: com.github.tvbox.osc.mobile.extension.TmdbPanelContext) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 10.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("剧评", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xEBFFFFFF))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = ctx.dismiss) {
                Icon(Icons.Rounded.Close, "关闭", tint = Color(0x8AFFFFFF), modifier = Modifier.size(20.dp))
            }
        }
        MaterialTheme(
            colorScheme = darkColorScheme(
                background = Color.Transparent,
                surface = Color.Transparent,
                surfaceContainer = Color.Black.copy(alpha = 0.18f),
                surfaceContainerHighest = Color.Black.copy(alpha = 0.24f),
                surfaceContainerLow = Color.Black.copy(alpha = 0.12f),
                onSurface = Color.White,
                onSurfaceVariant = Color.White.copy(alpha = 0.66f),
                outlineVariant = Color.White.copy(alpha = 0.18f),
                primary = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current.dark,
            ),
        ) {
            DoubanReviewTab(
                title = ctx.title,
                vodId = ctx.vodId ?: "tmdb_${ctx.tmdbId}",
                year = ctx.year,
                sourceKey = ctx.sourceKey,
                isMovieHint = ctx.isMovie,
                showKey = "tmdb_panel_${ctx.tmdbId}",
                onOpenReview = { review ->
                    ctx.showOverlay { dismiss ->
                        DoubanReviewDetailScreen(reviewId = review.id, preview = review, onBack = dismiss)
                    }
                },
            )
        }
    }
}
