package com.github.tvbox.osc.mobile.tmdb

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.orhanobut.hawk.Hawk

/**
 * TMDB 本地存储：配置项 + 匹配记录 + 站源匹配开关。
 */
object TmdbStore {

    private const val KEY_ACCESS_TOKEN = "tmdbAccessToken"
    private const val KEY_IMAGE_PROXY = "tmdbImageProxy"
    private const val KEY_API_PROXY = "tmdbApiProxy"
    private const val KEY_INTEGRATION = "tmdbIntegrationEnabled"
    private const val KEY_DISABLE_DETAIL_JUMP = "tmdbDisableDetailJump"
    private const val KEY_STYLE2 = "tmdbInlinePlaybackStyle2Enabled"
    private const val KEY_SELECTED_SEASONS = "tmdbDetailSelectedSeasons"
    private const val KEY_AUTO_SCRAPE = "tmdbAutoScrapeEnabled"
    private const val KEY_SILENT_SKIP = "tmdbSilentSkipEnabled"
    private const val KEY_SAVED_MATCHES = "tmdb_saved_matches"
    private const val KEY_SOURCE_MATCH = "t4_tmdb_match_config"
    private const val KEY_SOURCE_MATCH_PROMPT = "t4_tmdb_match_prompt_config"
    /** 用户点过「清除配置」的哨兵：阻止默认 Token 再次自动生效 */
    private const val KEY_TOKEN_CLEARED = "tmdbAccessTokenCleared"
    /** TMDB 页内选集面板样式：true=磨砂，false=透明 */
    private const val KEY_EPISODE_PANEL_FROSTED = "tmdbInlineEpisodePanelFrosted"
    private const val KEY_PLAYER_WATERMARK = "tmdbPlayerWatermark"
    private const val KEY_WATERMARK_CORNER = "tmdbPlayerWatermarkCorner"
    private const val KEY_WATERMARK_SIZE = "tmdbPlayerWatermarkSize"
    private const val KEY_WATERMARK_ALPHA = "tmdbPlayerWatermarkAlpha"

    /** 用户提供的默认 Token，首次启动预填，保存后以用户输入为准 */
    const val DEFAULT_ACCESS_TOKEN =
        ""

    /** 推荐 API 代理 */
    val recommendedApiProxies = listOf(
        "官方地址" to "https://api.themoviedb.org",
        "Proxy 1" to "https://api.tmdb.org",
        "Proxy 2" to "https://tmdb.nastool.org",
    )

    /** 推荐图片代理 */
    val recommendedImageProxies = listOf(
        "官方地址" to "https://image.tmdb.org/t/p",
        "Proxy 1" to "https://images.tmdb.org/t/p",
        "Proxy 2" to "https://img.nastool.org/t/p",
    )

    var accessToken: String
        get() {
            val stored = Hawk.get(KEY_ACCESS_TOKEN, "")
            if (stored.isNotEmpty()) return stored
            // 开箱即用：用户从未设置过时回退内置 Token；清除过配置则保持未配置
            return if (Hawk.get(KEY_TOKEN_CLEARED, false)) "" else DEFAULT_ACCESS_TOKEN
        }
        set(value) {
            Hawk.put(KEY_ACCESS_TOKEN, value)
            if (value.isNotEmpty()) Hawk.put(KEY_TOKEN_CLEARED, false)
        }

    var apiProxy: String
        get() = Hawk.get(KEY_API_PROXY, "")
        set(value) { Hawk.put(KEY_API_PROXY, value) }

    var imageProxy: String
        get() = Hawk.get(KEY_IMAGE_PROXY, "")
        set(value) { Hawk.put(KEY_IMAGE_PROXY, value) }

    var integrationEnabled: Boolean
        get() = Hawk.get(KEY_INTEGRATION, true)
        set(value) { Hawk.put(KEY_INTEGRATION, value) }

    /** TMDB 详情页内联播放 */
    var inlinePlaybackEnabled: Boolean
        get() = Hawk.get(KEY_DISABLE_DETAIL_JUMP, false)
        set(value) { Hawk.put(KEY_DISABLE_DETAIL_JUMP, value) }

    var style2Enabled: Boolean
        get() = Hawk.get(KEY_STYLE2, false)
        set(value) { Hawk.put(KEY_STYLE2, value) }

    var autoScrapeEnabled: Boolean
        get() = Hawk.get(KEY_AUTO_SCRAPE, false)
        set(value) { Hawk.put(KEY_AUTO_SCRAPE, value) }

    /** 匹配失败静默跳过：不弹「未找到匹配」，直接进 VOD 详情页 */
    var silentSkipEnabled: Boolean
        get() = Hawk.get(KEY_SILENT_SKIP, false)
        set(value) { Hawk.put(KEY_SILENT_SKIP, value) }

    /** TMDB 页内选集面板磨砂样式（false=透明） */
    var inlineEpisodePanelFrosted: Boolean
        get() = Hawk.get(KEY_EPISODE_PANEL_FROSTED, false)
        set(value) { Hawk.put(KEY_EPISODE_PANEL_FROSTED, value) }

    /** 全屏播放控件收起后的 logo 水印 */
    var playerWatermarkEnabled: Boolean
        get() = Hawk.get(KEY_PLAYER_WATERMARK, false)
        set(value) { Hawk.put(KEY_PLAYER_WATERMARK, value) }

    /** 水印位置：0 左下，1 左上，2 右下，3 右上 */
    var playerWatermarkCorner: Int
        get() = Hawk.get(KEY_WATERMARK_CORNER, 0).coerceIn(0, 3)
        set(value) { Hawk.put(KEY_WATERMARK_CORNER, value.coerceIn(0, 3)) }

    /** 水印高度，dp */
    var playerWatermarkSize: Int
        get() = Hawk.get(KEY_WATERMARK_SIZE, 46).coerceIn(16, 120)
        set(value) { Hawk.put(KEY_WATERMARK_SIZE, value.coerceIn(16, 120)) }

    /** 水印不透明度，百分比 */
    var playerWatermarkAlpha: Int
        get() = Hawk.get(KEY_WATERMARK_ALPHA, 55).coerceIn(5, 100)
        set(value) { Hawk.put(KEY_WATERMARK_ALPHA, value.coerceIn(5, 100)) }

    /** 用户上次选中的季：tvId -> seasonNumber */
    private fun selectedSeasons(): MutableMap<String, Int> =
        readTypedMap(KEY_SELECTED_SEASONS, Int::class.javaObjectType)

    fun selectedSeasonFor(tvId: Int): Int? = selectedSeasons()[tvId.toString()]

    fun saveSelectedSeason(tvId: Int, seasonNumber: Int) {
        val map = selectedSeasons()
        map[tvId.toString()] = seasonNumber
        Hawk.put(KEY_SELECTED_SEASONS, gson.toJson(map))
    }

    val inlinePlaybackActive: Boolean get() = integrationEnabled && inlinePlaybackEnabled

    // ---------- 匹配记录 ----------

    data class SavedMatch(
        val tmdbId: Int,
        val isMovie: Boolean,
        val title: String,
        val posterPath: String?,
        val logoPath: String?,
        val savedAt: Long = System.currentTimeMillis(),
    )

    private val gson = Gson()

    private fun savedMatches(): MutableMap<String, SavedMatch> {
        val raw = Hawk.get<String>(KEY_SAVED_MATCHES) ?: return mutableMapOf()
        return runCatching {
            gson.fromJson<Map<String, SavedMatch>>(raw, object : TypeToken<Map<String, SavedMatch>>() {}.type)
                .toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    fun savedMatchKey(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}:$vodId"

    fun getSavedMatch(sourceKey: String?, vodId: String): SavedMatch? =
        savedMatches()[savedMatchKey(sourceKey, vodId)]

    fun allSavedMatches(): Map<String, SavedMatch> = savedMatches()

    fun saveMatch(sourceKey: String?, vodId: String, match: SavedMatch) {
        val map = savedMatches()
        map[savedMatchKey(sourceKey, vodId)] = match
        Hawk.put(KEY_SAVED_MATCHES, gson.toJson(map))
    }

    fun deleteSavedMatch(sourceKey: String?, vodId: String) {
        val map = savedMatches()
        map.remove(savedMatchKey(sourceKey, vodId))
        Hawk.put(KEY_SAVED_MATCHES, gson.toJson(map))
    }

    fun clearSavedMatches() = Hawk.put(KEY_SAVED_MATCHES, "{}")

    // ---------- 站源匹配开关（默认启用） ----------

    private fun readMap(key: String): MutableMap<String, Boolean> =
        readTypedMap(key, Boolean::class.javaObjectType)

    /** Gson 反序列化的 Map，坏数据时回退空表 */
    private fun <V> readTypedMap(key: String, valueClass: Class<V>): MutableMap<String, V> {
        val raw = Hawk.get<String>(key) ?: return mutableMapOf()
        return runCatching {
            val type = TypeToken.getParameterized(Map::class.java, String::class.java, valueClass).type
            gson.fromJson<MutableMap<String, V>>(raw, type)
        }.getOrDefault(mutableMapOf())
    }

    private fun writeMap(key: String, map: Map<String, Boolean>) { Hawk.put(key, gson.toJson(map)) }

    fun isSourceMatchEnabled(sourceKey: String?): Boolean {
        if (sourceKey == null) return true
        return readMap(KEY_SOURCE_MATCH)[sourceKey] ?: true
    }

    fun setSourceMatch(sourceKey: String, enabled: Boolean) {
        val map = readMap(KEY_SOURCE_MATCH)
        map[sourceKey] = enabled
        writeMap(KEY_SOURCE_MATCH, map)
    }

    fun sourceMatchMap(): Map<String, Boolean> = readMap(KEY_SOURCE_MATCH)

    fun resetAllSourceMatch() = writeMap(KEY_SOURCE_MATCH, emptyMap())

    fun isSourceMatchPromptEnabled(sourceKey: String?): Boolean {
        if (sourceKey == null) return true
        return readMap(KEY_SOURCE_MATCH_PROMPT)[sourceKey] ?: true
    }

    fun setSourceMatchPrompt(sourceKey: String, enabled: Boolean) {
        val map = readMap(KEY_SOURCE_MATCH_PROMPT)
        map[sourceKey] = enabled
        writeMap(KEY_SOURCE_MATCH_PROMPT, map)
    }

    fun sourceMatchPromptMap(): Map<String, Boolean> = readMap(KEY_SOURCE_MATCH_PROMPT)

    fun resetAllSourceMatchPrompt() = writeMap(KEY_SOURCE_MATCH_PROMPT, emptyMap())

    fun sourceMatchEnabledCount(sourceKeys: List<String>): Int =
        sourceKeys.count { isSourceMatchEnabled(it) }

    /** 清除全部 TMDB 配置，保留匹配记录 */
    fun clearConfig() {
        Hawk.delete(KEY_ACCESS_TOKEN)
        Hawk.delete(KEY_API_PROXY)
        Hawk.delete(KEY_IMAGE_PROXY)
        Hawk.put(KEY_TOKEN_CLEARED, true)
    }
}
