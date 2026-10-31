package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

/** 一个站源的搜索结果（TVBox 逻辑：先返回的先显示） */
data class SourceSearchEntry(
    val key: String,
    val name: String,
    val loading: Boolean = true,
    val items: List<VodItem> = emptyList(),
) {
    val hasResults: Boolean get() = items.isNotEmpty()
}

/** 热榜条目（PeekPro T4TrendingItem 的 UI 字段） */
data class TrendingItem(
    val title: String,
    val cover: String,
    val pv: String,
    val comment: String,
    val upinfo: String,
)

data class TrendingGroup(val key: String, val label: String, val items: List<TrendingItem>)

/** 热榜分类：1 电影 / 2 剧集 / 3 综艺 / 4 少儿（PeekPro trendingCategories） */
data class TrendingState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val groups: List<TrendingGroup> = emptyList(),
)

/** 搜索页状态：未搜索时展示热搜，搜索后按站源分栏 */
data class SearchUiState(
    val input: String = "",
    val keyword: String = "",
    val searching: Boolean = false,
    /** 左栏站源页签：第一位是「全部」聚合（TVBox 逻辑） */
    val tabs: List<Pair<String, String>> = emptyList(),
    val selectedTab: Int = 0,
    val results: Map<String, SourceSearchEntry> = emptyMap(),
    val aggregated: List<VodItem> = emptyList(),
    /** 搜索历史（TV 端 Hawk SEARCH_HISTORY，HistoryHelper 维护） */
    val history: List<String> = emptyList(),
    /** 0 网格 / 1 列表（PeekPro searchResultViewMode） */
    val resultViewMode: Int = Hawk.get("mobile_search_view_mode", 0),
    /** 热榜显示样式：0 网格 / 1 列表 / 2 紧凑 / 3 仅标题（PeekPro trendingViewMode） */
    val trendingViewMode: Int = Hawk.get("mobile_trending_view_mode", 0),
    val trendingCat: Int = 1,
    val trendingGroupKey: String = "",
    val trendingSwitching: Boolean = false,
    val trending: TrendingState = TrendingState(),
    val suggestions: List<String> = emptyList(),
    val suggestionsLoading: Boolean = false,
    val showSuggestions: Boolean = false,
    /** 指定搜索源：被屏蔽的源 key（Hawk），以及只搜默认源开关 */
    val blockedSources: Set<String> = emptySet(),
    val onlyDefaultSource: Boolean = false,
) {
    val hasKeyword: Boolean get() = keyword.isNotEmpty()

    fun entryOf(key: String): SourceSearchEntry? = results[key]
}

/** 搜索页：多站源并发搜索走 core 的 SourceViewModel.getSearch（TV 端搜索能力） */
class SearchViewModel : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var suggestJob: Job? = null
    private var trendingJob: Job? = null
    private var session = 0
    private val resultOrder = HashMap<String, Int>()
    private val orderCounter = AtomicInteger(0)
    private val trendingCache = HashMap<Int, List<TrendingGroup>>()
    /** PeekPro limits the search fan-out to twenty sources and lets the
     * source implementation decide how much work it can do concurrently. */
    private val searchSemaphore = Semaphore(20)

    init {
        _state.update {
            it.copy(
                history = searchHistory(),
                blockedSources = blockedSources(),
                onlyDefaultSource = Hawk.get(ONLY_DEFAULT_KEY, false),
            )
        }
        loadTrending()
    }

    // ---- 输入与建议 ----

    fun onInput(text: String) {
        _state.update { it.copy(input = text) }
        if (text.isBlank()) {
            suggestJob?.cancel()
            _state.update { it.copy(suggestions = emptyList(), showSuggestions = false, suggestionsLoading = false) }
            return
        }
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(300)
            fetchSuggestions(text.trim())
        }
    }

    /** 搜索建议：爱奇艺 + 腾讯视频联想词（PeekPro 同款两个公开接口） */
    private suspend fun fetchSuggestions(keyword: String) {
        _state.update { it.copy(suggestionsLoading = true, showSuggestions = true) }
        val merged = LinkedHashSet<String>()
        coroutineScope {
            val iqiyi = async { runCatching { fetchIqiyiSuggestions(keyword) }.getOrDefault(emptyList()) }
            val tencent = async { runCatching { fetchTencentSuggestions(keyword) }.getOrDefault(emptyList()) }
            merged.addAll(iqiyi.await())
            merged.addAll(tencent.await())
        }
        _state.update {
            it.copy(suggestions = merged.take(15), suggestionsLoading = false)
        }
    }

    private suspend fun fetchIqiyiSuggestions(keyword: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://suggest.video.iqiyi.com/?if=mobile&key=${urlEncode(keyword)}"
        val json = httpGetJson(url, ua = DESKTOP_UA) ?: return@withContext emptyList()
        if (json.optString("code") != "A00000") return@withContext emptyList()
        val data = json.optJSONArray("data") ?: return@withContext emptyList()
        (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("name")?.takeIf { s -> s.isNotEmpty() } }
    }

    private suspend fun fetchTencentSuggestions(keyword: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://tv.aiseet.atianqi.com/i-tvbin/qtv_video/search/get_search_smart_box" +
            "?format=json&page_num=0&page_size=20&key=${urlEncode(keyword)}"
        val json = httpGetJson(url, ua = DESKTOP_UA) ?: return@withContext emptyList()
        if (json.optJSONObject("result")?.optInt("ret", -1) != 0) return@withContext emptyList()
        val groupData = json.optJSONObject("data")
            ?.optJSONObject("search_data")
            ?.optJSONArray("vecGroupData")
            ?.optJSONObject(0)
            ?.optJSONArray("group_data")
            ?: return@withContext emptyList()
        (0 until groupData.length()).mapNotNull { i ->
            groupData.optJSONObject(i)
                ?.optJSONObject("cell_info")
                ?.optString("title")
                ?.replace(Regex("</?hl>"), "")
                ?.takeIf { s -> s.isNotEmpty() }
        }
    }

    fun onSuggestionSelected(text: String) {
        _state.update { it.copy(input = text, showSuggestions = false, suggestions = emptyList()) }
        search(text)
    }

    fun hideSuggestions() {
        _state.update { it.copy(showSuggestions = false) }
    }

    fun clearInput() {
        suggestJob?.cancel()
        _state.update {
            it.copy(
                input = "", keyword = "", searching = false,
                tabs = emptyList(), selectedTab = 0, results = emptyMap(), aggregated = emptyList(),
                suggestions = emptyList(), showSuggestions = false,
            )
        }
    }

    // ---- 搜索 ----

    fun search(keywordRaw: String? = null, restrictSourceKey: String? = null) {
        val word = (keywordRaw ?: _state.value.input).trim()
        if (word.isEmpty()) return
        val mySession = ++session
        searchJob?.cancel()
        suggestJob?.cancel()
        HistoryHelper.setSearchHistory(word)
        resultOrder.clear()
        orderCounter.set(0)
        _state.update {
            it.copy(
                input = word, keyword = word, searching = true,
                tabs = listOf(ALL_SOURCE to "全部"), selectedTab = 0,
                results = emptyMap(), aggregated = emptyList(),
                history = searchHistory(),
                showSuggestions = false, suggestions = emptyList(),
            )
        }
        searchJob = viewModelScope.launch {
            val beans = runCatching { ApiConfig.get().sourceBeanList.visibleSources() }.getOrDefault(emptyList())
                .filter { it.isSearchable() }
            val current = _state.value
            val toSearch = if (restrictSourceKey != null) {
                // 追剧推荐绑定站源：只在绑定的源里搜（PeekPro _searchWithBoundSourceOrFallback）
                beans.filter { it.key == restrictSourceKey }
            } else if (current.onlyDefaultSource) {
                val home = ApiConfig.get().homeSourceBean
                beans.filter { home != null && it.key == home.key }
            } else {
                val homeKey = ApiConfig.get().homeSourceBean?.key
                val enabled = beans.filter { it.key !in current.blockedSources }
                // 首页选中的源优先（PeekPro 首页源优先逻辑）
                enabled.sortedByDescending { bean -> bean.key == homeKey }
            }
            if (toSearch.isEmpty()) {
                _state.update { it.copy(searching = false) }
                return@launch
            }
            _state.update {
                it.copy(results = toSearch.associate { bean -> bean.key to SourceSearchEntry(bean.key, bean.name) })
            }
            val jobs = toSearch.map { bean ->
                launch {
                    // PeekPro uses one shared 20-source limiter. Every source
                    // starts independently, and results are committed as they
                    // return rather than following source list order.
                    searchSemaphore.withPermit {
                        searchSingle(bean.key, bean.name, word, mySession)
                    }
                }
            }
            jobs.forEach { it.join() }
            if (session == mySession) {
                _state.update { it.copy(searching = false) }
            }
        }
    }

    /**
     * 追剧推荐绑定站源快搜（PeekPro T4Api.search quick:true 的等价物）：
     * 只搜指定源，不走搜索页状态，结果交给调用方（1个直接开详情/多个弹窗选）。
     */
    suspend fun quickSearch(word: String, sourceKey: String): List<VodItem> {
        if (word.isBlank() || sourceKey.isBlank()) return emptyList()
        return try {
            val source = SourceViewModel()
            val xml = source.detailFallbackSearchResult.request {
                withContext(Dispatchers.IO) { source.getDetailFallbackSearch(sourceKey, word, "q${System.currentTimeMillis()}") }
            }
            xml?.movie?.videoList.orEmpty()
                .filter { !it.id.isNullOrBlank() }
                .distinctBy { it.id }
                .map { video ->
                    VodItem(
                        id = video.id.orEmpty(),
                        name = video.name.orEmpty(),
                        pic = video.pic.orEmpty(),
                        note = video.note.orEmpty(),
                        year = video.year,
                        type = video.type.orEmpty(),
                        area = video.area.orEmpty(),
                        sourceKey = sourceKey,
                        tag = video.tag.orEmpty(),
                        action = video.action,
                    )
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 单站源搜索：core 的 getSearch（TV 端搜索），失败静默按空结果处理（PeekPro 同款） */
    private suspend fun searchSingle(sourceKey: String, sourceName: String, word: String, mySession: Int) {
        val items = try {
            val source = SourceViewModel()
            // searchResult 的回包只走 EventBus（TV 端订阅事件拿结果），LiveData 上没有值；
            // detailFallbackSearchResult 是同一条搜索链路里正经 postValue 的通道
            val xml = source.detailFallbackSearchResult.request {
                withContext(Dispatchers.IO) { source.getDetailFallbackSearch(sourceKey, word, "m$mySession") }
            }
            xml?.movie?.videoList.orEmpty()
                .filter { !it.id.isNullOrBlank() }
                .distinctBy { it.id }
                .map { video ->
                    VodItem(
                        id = video.id.orEmpty(),
                        name = video.name.orEmpty(),
                        pic = video.pic.orEmpty(),
                        note = video.note.orEmpty(),
                        year = video.year,
                        type = video.type.orEmpty(),
                        area = video.area.orEmpty(),
                        sourceKey = sourceKey,
                        tag = video.tag.orEmpty(),
                        action = video.action,
                    )
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (session != mySession) return
        synchronized(resultOrder) {
            resultOrder[sourceKey] = orderCounter.getAndIncrement()
        }
        _state.update { st ->
            val results = st.results.toMutableMap()
            results[sourceKey] = SourceSearchEntry(sourceKey, sourceName, loading = false, items = items)
            val tabs = st.tabs.toMutableList()
            // TVBox 逻辑：先返回且有结果的站源先追加，「全部」始终第一位
            if (items.isNotEmpty() && tabs.none { it.first == sourceKey }) {
                tabs.add(sourceKey to sourceName)
            }
            val aggregated = results.entries
                .filter { it.value.items.isNotEmpty() }
                .sortedBy { entry -> synchronized(resultOrder) { resultOrder[entry.key] ?: Int.MAX_VALUE } }
                .flatMap { it.value.items }
            st.copy(results = results, tabs = tabs, aggregated = aggregated)
        }
    }

    fun selectTab(index: Int) {
        if (index in _state.value.tabs.indices) {
            _state.update { it.copy(selectedTab = index) }
        }
    }

    fun toggleResultViewMode() {
        val mode = if (_state.value.resultViewMode == 0) 1 else 0
        Hawk.put("mobile_search_view_mode", mode)
        _state.update { it.copy(resultViewMode = mode) }
    }

    fun cycleTrendingViewMode() {
        setTrendingViewMode((_state.value.trendingViewMode + 1) % 4)
    }

    fun setTrendingViewMode(mode: Int) {
        Hawk.put("mobile_trending_view_mode", mode)
        _state.update { it.copy(trendingViewMode = mode) }
    }

    // ---- 搜索历史（TV 端 Hawk SEARCH_HISTORY） ----

    private fun searchHistory(): List<String> =
        Hawk.get<ArrayList<String>>(HawkConfig.SEARCH_HISTORY, ArrayList()) ?: emptyList()

    fun deleteHistoryItem(word: String) {
        val list = ArrayList(searchHistory())
        list.remove(word)
        Hawk.put(HawkConfig.SEARCH_HISTORY, list)
        _state.update { it.copy(history = list) }
    }

    fun clearHistory() {
        HistoryHelper.clearSearchHistory()
        _state.update { it.copy(history = emptyList()) }
    }

    // ---- 热榜（PeekPro 公开源：komect/豆瓣/夸克 → 榜单A/B/C） ----

    fun selectTrendingCat(cat: Int) {
        if (_state.value.trendingCat == cat) return
        _state.update { it.copy(trendingCat = cat, trendingGroupKey = "") }
        loadTrending()
    }

    fun selectTrendingGroup(key: String) {
        if (_state.value.trendingGroupKey == key) return
        _state.update { it.copy(trendingGroupKey = key) }
    }

    fun loadTrending(forceRefresh: Boolean = false) {
        val cat = _state.value.trendingCat
        trendingJob?.cancel()
        val hasData = _state.value.trending.groups.any { it.items.isNotEmpty() }
        trendingJob = viewModelScope.launch {
            _state.update { it.copy(trending = it.trending.copy(loading = !hasData, error = false), trendingSwitching = hasData) }
            val groups = withContext(Dispatchers.IO) {
                trendingCache[cat]?.takeIf { !forceRefresh } ?: run {
                    val fetched = fetchTrending(cat)
                    trendingCache[cat] = fetched
                    fetched
                }
            }
            val visible = groups.filter { it.items.isNotEmpty() }
            _state.update {
                val keepGroup = visible.any { g -> g.key == it.trendingGroupKey }
                it.copy(
                    trending = TrendingState(loading = false, error = visible.isEmpty(), groups = visible),
                    trendingGroupKey = when {
                        keepGroup -> it.trendingGroupKey
                        visible.isNotEmpty() -> visible.first().key
                        else -> ""
                    },
                    trendingSwitching = false,
                )
            }
        }
    }

    private fun fetchTrending(cat: Int): List<TrendingGroup> = runCatching {
        val tasks = listOf(
            "alpha" to { fetchKomectTrending(cat) },
            "beta" to { fetchDoubanTrending(cat) },
            "gamma" to { fetchQuarkTrending(cat) },
        )
        val labels = mapOf("alpha" to "榜单A", "beta" to "榜单B", "gamma" to "榜单C")
        tasks.mapNotNull { (key, fetch) ->
            val items = runCatching(fetch).getOrDefault(emptyList())
            if (items.isEmpty()) null else TrendingGroup(key, labels[key] ?: key, items.take(60))
        }
    }.getOrDefault(emptyList())

    private fun fetchKomectTrending(cat: Int): List<TrendingItem> {
        val contentType = when (cat) {
            1 -> "电影"; 2 -> "电视剧"; 3 -> "综艺"; 4 -> "少儿"; else -> return emptyList()
        }
        val body = JSONObject().apply {
            put("openId", "111")
            put("provCode", "42")
            put("licensedParty", "未来电视")
            put("deviceType", "502090")
            put("contentTypeIndexs", JSONArray().put(JSONObject().apply {
                put("contentType", contentType)
                put("pageNum", 1)
                put("pageSize", 20)
            }))
        }
        val json = httpPostJson(
            "https://msi.nsoap.komect.com/msi/cbiz/dp/contentInfo/homePage/list",
            body.toString(),
            headers = mapOf(
                "auth" to "3637df52d98ce8815fe47bbe49fe6459",
                "Origin" to "https://msi.nsoap.komect.com",
                "Referer" to "https://msi.nsoap.komect.com/minitvH5/index.html",
                "channelId" to "H5",
            ),
        ) ?: return emptyList()
        if (json.optInt("recode", 0) != 1) return emptyList()
        val items = json.optJSONObject("data")
            ?.optJSONArray("items")
            ?.optJSONObject(0)
            ?.optJSONArray("contentInfoList")
            ?: return emptyList()
        val catLabel = trendingCategoryLabel(cat)
        return (0 until items.length()).mapNotNull { i ->
            val raw = items.optJSONObject(i) ?: return@mapNotNull null
            val title = raw.optString("dpContentName")
            if (title.isEmpty()) return@mapNotNull null
            TrendingItem(
                title = title,
                cover = raw.optString("dpContentPicUrl"),
                pv = formatStat("播放", raw.optDouble("dpPlayCount", 0.0)),
                comment = raw.optString("dpContentShortDesc"),
                upinfo = "${catLabel}热榜",
            )
        }
    }

    private fun fetchDoubanTrending(cat: Int): List<TrendingItem> {
        val type = when (cat) {
            1 -> "movie_showing"; 2 -> "tv_hot"; 3 -> "tv_variety_show"; else -> return emptyList()
        }
        val json = httpGetJson(
            "https://m.douban.com/rexxar/api/v2/subject_collection/$type/items?start=0&count=20",
            headers = mapOf("Referer" to "https://movie.douban.com"),
            ua = DESKTOP_UA,
        ) ?: return emptyList()
        val items = json.optJSONArray("subject_collection_items") ?: return emptyList()
        val catLabel = trendingCategoryLabel(cat)
        return (0 until items.length()).mapNotNull { i ->
            val raw = items.optJSONObject(i) ?: return@mapNotNull null
            val title = raw.optString("title")
            if (title.isEmpty()) return@mapNotNull null
            val rating = raw.optJSONObject("rating")
            val value = rating?.optDouble("value", 0.0) ?: 0.0
            val count = rating?.optDouble("count", 0.0) ?: 0.0
            val score = trimZeros(value)
            TrendingItem(
                title = title,
                cover = raw.optJSONObject("cover")?.optString("url").orEmpty()
                    .ifEmpty { raw.optJSONObject("pic")?.optString("large").orEmpty() }
                    .ifEmpty { raw.optJSONObject("pic")?.optString("normal").orEmpty() },
                pv = if (value > 0) "豆瓣 $score" else formatStat("热度", count),
                comment = raw.optString("card_subtitle"),
                upinfo = "${catLabel}热榜",
            )
        }
    }

    private fun fetchQuarkTrending(cat: Int): List<TrendingItem> {
        val channel = when (cat) {
            1 -> "电影"; 2 -> "电视剧"; 3 -> "综艺"; else -> return emptyList()
        }
        val query = linkedMapOf(
            "method" to "yingshi_list.getData",
            "q" to "default",
            "hit" to "20",
            "fi_channel" to channel,
            "vendor" to "100002",
            "belong" to "other",
            "start" to "1",
            "fi_rank_type" to "最新",
            "fi_cate" to "全部",
            "fi_area" to "全部",
            "fi_year" to "全部",
            "second_tag" to "true",
            "_" to System.currentTimeMillis().toString(),
        ).entries.joinToString("&") { (k, v) -> "$k=${urlEncode(v)}" }
        val json = httpGetJson("https://quark.sm.cn/api/rest?$query") ?: return emptyList()
        val items = json.optJSONArray("item") ?: return emptyList()
        val catLabel = trendingCategoryLabel(cat)
        return (0 until items.length()).mapNotNull { i ->
            val raw = items.optJSONObject(i) ?: return@mapNotNull null
            val title = raw.optString("title")
            if (title.isEmpty()) return@mapNotNull null
            TrendingItem(
                title = title,
                cover = raw.optString("src"),
                pv = formatStat("热度", raw.optDouble("hot_score", 0.0)),
                comment = raw.optString("episode_count"),
                upinfo = "${catLabel}热榜",
            )
        }
    }

    // ---- 指定搜索源（PeekPro _SourceFilterBottomSheet） ----

    fun toggleSourceBlocked(key: String) {
        val blocked = blockedSources().toMutableSet()
        if (!blocked.add(key)) blocked.remove(key)
        Hawk.put(BLOCKED_SOURCES_KEY, ArrayList(blocked))
        _state.update { it.copy(blockedSources = blocked) }
    }

    fun setAllSourcesBlocked(blocked: Boolean) {
        val keys = runCatching { ApiConfig.get().sourceBeanList.visibleSources().map { it.key } }
            .getOrDefault(emptyList())
        val value = if (blocked) keys else emptyList()
        Hawk.put(BLOCKED_SOURCES_KEY, ArrayList(value))
        _state.update { it.copy(blockedSources = value.toSet()) }
    }

    fun setOnlyDefaultSource(enabled: Boolean) {
        Hawk.put(ONLY_DEFAULT_KEY, enabled)
        _state.update { it.copy(onlyDefaultSource = enabled) }
    }

    fun reset() {
        session++
        searchJob?.cancel()
        suggestJob?.cancel()
        _state.update { it.copy(searching = false, showSuggestions = false) }
    }

    // ---- 工具 ----

    private fun blockedSources(): Set<String> =
        Hawk.get<ArrayList<String>>(BLOCKED_SOURCES_KEY, ArrayList())?.toSet() ?: emptySet()

    private fun trendingCategoryLabel(cat: Int) = when (cat) {
        1 -> "电影"; 2 -> "剧集"; 3 -> "综艺"; 4 -> "少儿"; else -> ""
    }

    /** 「播放/热度 1.2万」（PeekPro _formatTrendingStat） */
    private fun formatStat(prefix: String, value: Double): String {
        if (value <= 0.0) return ""
        val text = when {
            value >= 1e8 -> trimZeros(value / 1e8) + "亿"
            value >= 1e4 -> trimZeros(value / 1e4) + "万"
            else -> trimZeros(value)
        }
        return "$prefix $text"
    }

    private fun trimZeros(value: Double): String {
        val rounded = kotlin.math.round(value * 10) / 10
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    /** 先注册观察者再发请求（core 的 LiveData 同步回包模式，DetailViewModel 同款） */
    private suspend fun <T> LiveData<T>.request(start: suspend () -> Unit): T? =
        withTimeoutOrNull(25_000L) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    companion object {
        const val ALL_SOURCE = "__all__"
        private const val BLOCKED_SOURCES_KEY = "mobile_search_blocked_sources"
        private const val ONLY_DEFAULT_KEY = "mobile_search_only_default"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
    }
}

// ---- 轻量 HTTP + JSON 工具（热搜/联想词用，主网络栈仍走 core） ----

internal fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

internal fun httpGetJson(
    url: String,
    headers: Map<String, String> = emptyMap(),
    ua: String = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
): JSONObject? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 5000
    conn.readTimeout = 5000
    conn.requestMethod = "GET"
    conn.setRequestProperty("User-Agent", ua)
    headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
    if (conn.responseCode !in 200..299) return null
    conn.inputStream.bufferedReader().use { it.readText() }.let { JSONObject(it) }
}.getOrNull()

internal fun httpPostJson(
    url: String,
    body: String,
    headers: Map<String, String> = emptyMap(),
    ua: String = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
): JSONObject? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 5000
    conn.readTimeout = 5000
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("User-Agent", ua)
    conn.setRequestProperty("Content-Type", "application/json")
    headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
    OutputStreamWriter(conn.outputStream).use { it.write(body) }
    if (conn.responseCode !in 200..299) return null
    conn.inputStream.bufferedReader().use { it.readText() }.let { JSONObject(it) }
}.getOrNull()
