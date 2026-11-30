package com.github.tvbox.osc.mobile.tmdb

import kotlinx.coroutines.withTimeoutOrNull

/**
 * 点击影片时的 TMDB 匹配导航。
 * UI 层根据 [TmdbNavAction] 渲染加载态/弹窗/页面跳转。
 */
sealed interface TmdbNavAction {
    /** 直接进 VOD 详情页 */
    data object OpenVod : TmdbNavAction
    /** 进 TMDB 详情页 */
    data class OpenTmdb(val tmdbId: Int, val isMovie: Boolean) : TmdbNavAction
    /** 自动匹配无结果：按站源设置弹「未找到匹配」或直接跳过 */
    data class MatchFailed(val title: String, val sourceKey: String?) : TmdbNavAction
    /** 网络错误：弹网络错误对话框（重试/进入详情页） */
    data class NetworkError(val title: String) : TmdbNavAction
}

object TmdbNavigator {

    /** 匹配超时为 8 秒 */
    private const val MATCH_TIMEOUT_MS = 8_000L

    /**
     * @param title 影片标题
     * @param sourceKey 当前站源 key
     * @param vodId 影片 id
     */
    suspend fun resolve(title: String, sourceKey: String?, vodId: String): TmdbNavAction {
        // 未配置 TMDB 或关闭集成：直接 VOD 详情
        if (!TmdbApi.isConfigured) return TmdbNavAction.OpenVod
        if (!TmdbStore.integrationEnabled) return TmdbNavAction.OpenVod
        // 站源关闭了 TMDB 匹配：直接 VOD 详情
        if (!TmdbStore.isSourceMatchEnabled(sourceKey)) return TmdbNavAction.OpenVod

        // 1. 已保存的匹配直接用
        val saved = TmdbStore.getSavedMatch(sourceKey, vodId)
        if (saved != null) return TmdbNavAction.OpenTmdb(saved.tmdbId, saved.isMovie)

        // 2. 自动刮削已判定未匹配：不重复请求
        if (TmdbAutoScraper.enabled && TmdbAutoScraper.isConfirmedUnmatched(sourceKey, vodId)) {
            return if (TmdbStore.silentSkipEnabled || !TmdbStore.isSourceMatchPromptEnabled(sourceKey)) {
                TmdbNavAction.OpenVod
            } else {
                TmdbNavAction.MatchFailed(title, sourceKey)
            }
        }

        // 3. 自动匹配（8 秒超时）
        val match = try {
            withTimeoutOrNull(MATCH_TIMEOUT_MS) { TmdbMatcher.match(title) }
        } catch (e: Exception) {
            return TmdbNavAction.NetworkError(title)
        }
        return if (match == null) {
            if (TmdbStore.silentSkipEnabled || !TmdbStore.isSourceMatchPromptEnabled(sourceKey)) {
                TmdbNavAction.OpenVod
            } else {
                TmdbNavAction.MatchFailed(title, sourceKey)
            }
        } else {
            TmdbStore.saveMatch(sourceKey, vodId, TmdbStore.SavedMatch(match.id, match.isMovie, match.title, match.posterPath, null))
            TmdbNavAction.OpenTmdb(match.id, match.isMovie)
        }
    }
}
