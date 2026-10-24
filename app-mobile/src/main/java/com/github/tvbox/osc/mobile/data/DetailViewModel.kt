package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.viewmodel.SourceViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** 详情页：详情走 core 的 getDetail，播放地址走 core 的 getPlay */
class DetailViewModel : ViewModel() {

    private var detailJob: Job? = null
    private var recommendJob: Job? = null
    private var searchJob: Job? = null
    private var playJob: Job? = null
    private var detailRequestId = 0

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private val _openingItem = MutableStateFlow<VodItem?>(null)
    val openingItem: StateFlow<VodItem?> = _openingItem.asStateFlow()

    /**
     * 没有 action 的配置入口也可能用 detailContent 弹窗并 finish 当前详情宿主。
     * 先在当前页请求，确认返回影片后才通知界面导航，避免创建空详情/播放器。
     */
    fun open(item: VodItem, sourceName: String, onReady: () -> Unit, onError: (String) -> Unit) {
        if (_openingItem.value != null) return
        pendingTmdbMeta = null
        fetch(item.sourceKey, item.id, sourceName, item, onReady, onError)
    }

    /** 从 TMDB 详情页播放进入：详情就绪后把 TMDB 元数据并入详情页 */
    fun openWithTmdb(
        item: VodItem,
        sourceName: String,
        meta: com.github.tvbox.osc.mobile.ui.TmdbPlayMeta,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (_openingItem.value != null) return
        pendingTmdbMeta = DetailTmdbInfo(
            tmdbId = meta.tmdbId,
            isMovie = meta.isMovie,
            title = meta.title,
            posterPath = meta.posterPath,
            logoPath = meta.logoPath,
            overview = meta.overview,
            rating = meta.rating,
            year = meta.year,
            genres = meta.genres,
        )
        fetch(item.sourceKey, item.id, sourceName, item, onReady, onError)
    }

    /** TMDB 元数据（从 TMDB 详情页带入），详情加载成功后并入 state */
    private var pendingTmdbMeta: DetailTmdbInfo? = null

    /** 演员头像缓存：movie:id / tv:id -> cast，避免重试重复请求 */
    private val tmdbCastCache = HashMap<String, List<DetailTmdbCast>>()

    private fun loadTmdbCast(info: DetailTmdbInfo) {
        val key = "${if (info.isMovie) "movie" else "tv"}:${info.tmdbId}"
        tmdbCastCache[key]?.let { cached ->
            _state.update { it.copy(tmdbCast = cached) }
            return
        }
        viewModelScope.launch {
            try {
                val credits = if (info.isMovie) {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getMovieCredits(info.tmdbId)
                } else {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getTvCredits(info.tmdbId)
                }
                val cast = credits.cast.take(12).map {
                    DetailTmdbCast(it.id, it.name, it.profilePath)
                }
                tmdbCastCache[key] = cast
                if (_state.value.tmdb?.tmdbId == info.tmdbId) {
                    _state.update { it.copy(tmdbCast = cast) }
                }
            } catch (_: Exception) {
                // 头像条拉不到就保持为空，左下角回退快照卡
            }
        }
    }

    /** 详情加载后按保存的匹配补全 TMDB 信息（决定「剧情」Tab 是否显示） */
    private fun tmdbInfoFor(sourceKey: String, vodId: String, vodName: String): DetailTmdbInfo? {
        pendingTmdbMeta?.let { return it }
        if (!com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured) return null
        if (!com.github.tvbox.osc.mobile.tmdb.TmdbStore.integrationEnabled) return null
        if (!com.github.tvbox.osc.mobile.tmdb.TmdbStore.isSourceMatchEnabled(sourceKey)) return null
        val saved = com.github.tvbox.osc.mobile.tmdb.TmdbStore.getSavedMatch(sourceKey, vodId) ?: return null
        return DetailTmdbInfo(
            tmdbId = saved.tmdbId,
            isMovie = saved.isMovie,
            title = saved.title,
            posterPath = saved.posterPath,
            logoPath = saved.logoPath,
        )
    }

    /** 对应 TV 关闭临时 DetailActivity；原页面及其播放状态保持在原位。 */
    fun cancelOpening(): Boolean {
        val item = _openingItem.value ?: return false
        android.util.Log.i("MobileVodClick", "detail-request=cancelled source=${item.sourceKey} id=${item.id}")
        ++detailRequestId
        _openingItem.value = null
        detailJob?.cancel()
        detailJob = null
        return true
    }

    fun close() {
        ++detailRequestId
        _openingItem.value = null
        detailJob?.cancel()
        recommendJob?.cancel()
        searchJob?.cancel()
        playJob?.cancel()
    }

    fun retry() {
        val info = _state.value.info ?: return
        _state.update { it.copy(detailLoading = true, message = "") }
        fetch(info.sourceKey, info.id, info.sourceName)
    }

    private fun fetch(
        sourceKey: String,
        vodId: String,
        sourceName: String,
        openingItem: VodItem? = null,
        onReady: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
    ) {
        val requestId = ++detailRequestId
        detailJob?.cancel()
        _openingItem.value = openingItem
        detailJob = viewModelScope.launch {
            try {
                android.util.Log.i("MobileVodClick", "detail-request=start source=$sourceKey id=$vodId")
                val source = SourceViewModel()
                val xml = source.detailResult.request { withContext(Dispatchers.IO) { source.getDetail(sourceKey, vodId) } }
                if (requestId != detailRequestId) return@launch
                val video = xml?.movie?.videoList?.firstOrNull()
                android.util.Log.i("MobileVodClick", "detail-request=result source=$sourceKey id=$vodId hasVideo=${video != null}")
                if (video == null) {
                    val message = "详情加载失败，检查接口或网络"
                    if (openingItem != null) onError?.invoke(message)
                    else _state.update { it.copy(detailLoading = false, message = message) }
                    return@launch
                }
                val playSources = video.urlBean?.infoList.orEmpty()
                    .map { urlInfo ->
                        PlaySource(
                            flag = urlInfo.flag.orEmpty(),
                            episodes = urlInfo.beanList.orEmpty().map { bean ->
                                Episode(bean.name.orEmpty(), bean.url.orEmpty())
                            },
                        )
                    }
                    .filter { it.episodes.isNotEmpty() }

                if (openingItem != null) {
                    recommendJob?.cancel()
                    searchJob?.cancel()
                    playJob?.cancel()
                    _state.value = DetailUiState(phase = LoadPhase.Ready)
                }
                _state.update {
                    it.copy(
                        detailLoading = false,
                        info = DetailInfo(
                            id = video.id.orEmpty().ifEmpty { vodId },
                            tid = video.tid.takeIf { it > 0 }?.toString().orEmpty(),
                            name = video.name.orEmpty().ifEmpty { openingItem?.name.orEmpty() },
                            pic = video.pic.orEmpty().ifEmpty { openingItem?.pic.orEmpty() },
                            year = video.year,
                            area = video.area.orEmpty(),
                            type = video.type.orEmpty(),
                            remarks = video.note.orEmpty(),
                            actor = video.actor.orEmpty(),
                            director = video.director.orEmpty(),
                            content = video.des.orEmpty(),
                            sourceKey = sourceKey,
                            sourceName = sourceName,
                        ),
                        sources = playSources,
                        sourceIndex = 0,
                        episodeIndex = if (playSources.firstOrNull()?.episodes.orEmpty().isNotEmpty()) 0 else -1,
                        tmdb = tmdbInfoFor(
                            sourceKey,
                            video.id.orEmpty().ifEmpty { vodId },
                            video.name.orEmpty().ifEmpty { openingItem?.name.orEmpty() },
                        ),
                    )
                }
                // 有匹配时拉演员头像（播放器左下角头像条，PeekPro 取前 12 个）
                _state.value.tmdb?.let { loadTmdbCast(it) }
                _openingItem.value = null
                onReady?.invoke()
                // 进页面直接放第一集
                play(_state.value.episodeIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId != detailRequestId) return@launch
                android.util.Log.e("MobileVodClick", "detail-request=failed source=$sourceKey id=$vodId", e)
                val message = "详情加载失败，检查接口或网络"
                if (openingItem != null) onError?.invoke(message)
                else _state.update { it.copy(detailLoading = false, message = message) }
            } finally {
                if (requestId == detailRequestId) _openingItem.value = null
            }
        }
    }

    /** 优先同分类；分类缺失或空时，按 T4 用首页推荐、首页分类兜底。 */
    fun loadRecommend() {
        val info = _state.value.info ?: return
        if (_state.value.detailLoading || _state.value.recommendLoading || _state.value.recommend.isNotEmpty()) return
        _state.update { it.copy(recommendLoading = true, recommendMessage = "") }
        recommendJob = viewModelScope.launch {
            try {
                val category = info.tid.takeIf { it.isNotBlank() && it != "0" }
                val result = category?.let { categoryResult(info.sourceKey, it) }
                var received = result != null
                fun eligible(videos: List<Movie.Video>) = videos.filter {
                    !it.id.isNullOrBlank() && it.id != info.id && it.tag != "folder"
                }.distinctBy { it.id }
                var videos = eligible(result?.movie?.videoList.orEmpty())
                if (videos.isEmpty()) {
                    val source = SourceViewModel()
                    val home = source.sortResult.request { withContext(Dispatchers.IO) { source.getSort(info.sourceKey) } }
                    received = received || home != null
                    videos = eligible(home?.videoList.orEmpty() + home?.list?.videoList.orEmpty())
                    if (videos.isEmpty()) {
                        val fallback = home?.classes?.sortList.orEmpty()
                            .filter { !it.id.isNullOrBlank() && it.id != "0" && it.id != category }
                            .let { classes -> classes.firstOrNull { it.name == info.type } ?: classes.firstOrNull() }
                        if (fallback != null) {
                            val fallbackResult = categoryResult(info.sourceKey, fallback.id)
                            received = received || fallbackResult != null
                            videos = eligible(fallbackResult?.movie?.videoList.orEmpty())
                        }
                    }
                }
                _state.update {
                    it.copy(recommend = videos.map { video -> video.toVodItem(info.sourceKey) }, recommendLoading = false,
                        recommendMessage = if (received) "" else "推荐加载失败，请重试")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(recommendLoading = false, recommendMessage = "推荐加载失败，请重试") }
            }
        }
    }

    /** 快搜页签：按片名在当前站源里搜 */
    fun quickSearch(keyword: String) {
        val info = _state.value.info ?: return
        val word = keyword.trim().ifEmpty { info.name }
        if (word.isEmpty()) return
        if (_state.value.searchKeyword == word && _state.value.searchLoading) return
        searchJob?.cancel()
        _state.update { it.copy(searchKeyword = word, searchLoading = true, searchResults = emptyList(), searchMessage = "") }
        searchJob = viewModelScope.launch {
            try {
                val source = SourceViewModel()
                var xml = source.quickSearchResult.request {
                    withContext(Dispatchers.IO) { source.getQuickSearch(info.sourceKey, word) }
                }
                if (xml?.movie?.videoList.isNullOrEmpty()) {
                    // 部分站源不实现 quick=true，使用 core 的完整搜索回退。
                    val full = source.detailFallbackSearchResult.request {
                        withContext(Dispatchers.IO) { source.getDetailFallbackSearch(info.sourceKey, word, "") }
                    }
                    xml = full ?: xml
                }
                val items = xml?.movie?.videoList.orEmpty()
                    .filter { !it.id.isNullOrBlank() && it.tag != "folder" }
                    .distinctBy { it.id }.map { video -> video.toVodItem(info.sourceKey) }
                _state.update {
                    it.copy(searchResults = items, searchLoading = false,
                        searchMessage = if (xml == null) "搜索加载失败，请重试" else "")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(searchLoading = false, searchMessage = "搜索加载失败，请重试") }
            }
        }
    }

    private suspend fun categoryResult(sourceKey: String, categoryId: String): AbsXml? {
        val source = SourceViewModel()
        return source.listResult.request { withContext(Dispatchers.IO) { source.getList(sourceKey, categoryId) } }
    }

    /** 先注册观察者再发请求，避免同步结果/缓存回调丢失；每个请求实例隔离旧回包。 */
    private suspend fun <T> LiveData<T>.request(start: suspend () -> Unit): T? =
        withTimeoutOrNull(30_000L) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    fun selectSource(index: Int) {
        if (index !in _state.value.sources.indices) return
        _state.update {
            it.copy(
                sourceIndex = index,
                episodeIndex = if (it.sources[index].episodes.isNotEmpty()) 0 else -1,
            )
        }
    }

    fun selectEpisode(index: Int) {
        if (index < 0) return
        _state.update { it.copy(episodeIndex = index) }
    }

    fun toggleReversed() {
        _state.update { it.copy(reversed = !it.reversed) }
    }

    fun toggleEpisodeLayout() {
        _state.update { it.copy(episodeGrid = !it.episodeGrid) }
    }

    fun toggleSummary() {
        _state.update { it.copy(summaryExpanded = !it.summaryExpanded) }
    }



    /** 解析某一集的播放地址；parse=1 需要网页解析，这里先不接 */
    fun play(episodeIndex: Int) {
        val current = _state.value
        val sourceInfo = current.info ?: return
        val playSource = current.currentSource ?: return
        val episode = playSource.episodes.getOrNull(episodeIndex) ?: return
        if (current.resolving) return

        _state.update { it.copy(episodeIndex = episodeIndex, resolving = true) }
        playJob = viewModelScope.launch {
            val source = SourceViewModel()
            val result = source.playResult.request {
                withContext(Dispatchers.IO) { source.getPlay(sourceInfo.sourceKey, playSource.flag, "", episode.url, "") }
            }
            _state.update { it.copy(resolving = false) }
            if (result == null) {
                _state.update { it.copy(message = "解析播放地址失败") }
                return@launch
            }
            if (result.optInt("parse", 0) == 1) {
                _state.update { it.copy(message = "这一集需要网页解析，暂未接入") }
                return@launch
            }
            val url = result.optString("url", "")
            if (url.isEmpty()) {
                _state.update { it.copy(message = "没有拿到播放地址") }
                return@launch
            }
            _state.update {
                it.copy(
                    inlinePlay = PlayRequest(
                        title = "${sourceInfo.name} · ${episode.name}",
                        url = url,
                        headers = parseHeaders(result),
                        danmaku = result.optString("danmaku"),
                        subtitle = subtitleUrl(result),
                    ),
                )
            }
        }
    }

    /** 解析结果里的外挂字幕地址，字段在不同源里叫法不一 */
    private fun subtitleUrl(json: JSONObject): String {
        json.optString("subtitle").takeIf { it.isNotBlank() }?.let { return it }
        val list = json.optJSONArray("subtitles") ?: return ""
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val url = item.optString("url")
            if (url.isNotBlank()) return url
        }
        return ""
    }

    private fun parseHeaders(json: JSONObject): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        fun append(raw: Any?) {
            when (raw) {
                is JSONObject -> raw.keys().forEach { key -> headers[key] = raw.optString(key, "") }
                is JSONArray -> {
                    for (i in 0 until raw.length()) {
                        val item = raw.opt(i)
                        if (item is JSONObject) {
                            item.keys().forEach { key -> headers[key] = item.optString(key, "") }
                        }
                    }
                }
            }
        }
        append(json.opt("header"))
        append(json.opt("headers"))
        return headers
    }

    /** 站源名，详情页头部标签用 */
    fun sourceNameOf(key: String): String = ApiConfig.get().getSource(key)?.name.orEmpty()

    private fun com.github.tvbox.osc.bean.Movie.Video.toVodItem(sourceKey: String) = VodItem(
        id = id.orEmpty(),
        name = name.orEmpty(),
        pic = pic.orEmpty(),
        note = note.orEmpty(),
        year = year,
        type = type.orEmpty(),
        area = area.orEmpty(),
        sourceKey = sourceKey,
        tag = tag.orEmpty(),
        action = action,
    )
}
