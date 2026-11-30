package com.github.tvbox.osc.mobile.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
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
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import xyz.doikki.videoplayer.exo.ExoMediaSourceHelper

/** 详情页：详情走 core 的 getDetail，播放地址走 core 的 getPlay */
class DetailViewModel : ViewModel() {

    private var detailJob: Job? = null
    private var recommendJob: Job? = null
    private var searchJob: Job? = null
    private var quickJob: Job? = null
    private var playJob: Job? = null
    private var linkedDetailJob: Job? = null
    private var detailRequestId = 0
    private var playRequestId = 0
    private var resolvingTarget: Triple<String, String, String>? = null
    private val pushRedirects = LinkedHashSet<String>()
    private var quickSession = 0

    /** 快搜/搜索页共用的多站源并发上限为 10 */
    private val searchSemaphore = kotlinx.coroutines.sync.Semaphore(10)

    /** 快搜「搜索中」最多亮这么久，没回完的源在后台继续补结果 */
    private val quickHintMillis = 8_000L

    /** 单站源快搜等回包的时长 */
    private val quickSourceTimeoutMillis = 15_000L

    // 选集布局记忆：切剧不重置
    private val episodeGridPref = com.orhanobut.hawk.Hawk.get("detailEpisodeGrid", true)

    private val _state = MutableStateFlow(DetailUiState(episodeGrid = episodeGridPref))
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private val _openingItem = MutableStateFlow<VodItem?>(null)
    val openingItem: StateFlow<VodItem?> = _openingItem.asStateFlow()

    /**
     * 界面立刻进详情页（秒进，页面自身显示加载态），数据到了再填。
     * resumeFlag/resumeIndex：从播放历史进来时定位到上次的线路和集。
     */
    fun open(
        item: VodItem,
        sourceName: String,
        onReady: () -> Unit,
        onError: (String) -> Unit,
        resumeFlag: String? = null,
        resumeIndex: Int = -1,
        requestedAutoplay: Boolean? = null,
    ) {
        pushRedirects.clear()
        pendingTmdbMeta = null
        linkedDetailCache.clear()
        linkedDetailJob?.cancel()
        endQuickSearch()
        pendingResumePosition = 0L
        pendingResumeEpisode = -1
        _state.value = DetailUiState(phase = LoadPhase.Loading, episodeGrid = episodeGridPref)
        fetch(item.sourceKey, item.id, sourceName, item, onReady, onError, resumeFlag, resumeIndex, requestedAutoplay)
    }

    /** 从 TMDB 详情页播放进入：详情就绪后把 TMDB 元数据并入详情页 */
    fun openWithTmdb(
        item: VodItem,
        sourceName: String,
        meta: com.github.tvbox.osc.mobile.ui.TmdbPlayMeta,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        pushRedirects.clear()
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
        linkedDetailCache.clear()
        linkedDetailJob?.cancel()
        endQuickSearch()
        pendingResumePosition = 0L
        pendingResumeEpisode = -1
        _state.value = DetailUiState(phase = LoadPhase.Loading, episodeGrid = episodeGridPref)
        fetch(item.sourceKey, item.id, sourceName, item, onReady, onError)
    }

    /** TMDB 元数据（从 TMDB 详情页带入），详情加载成功后并入 state */
    private var pendingTmdbMeta: DetailTmdbInfo? = null

    /** 详情加载出的完整 VodInfo，收藏/历史记录都以它为载体 */
    private var lastVodInfo: VodInfo? = null

    /** 进详情时从 Room 记录恢复的续播进度（毫秒）与对应集号；play() 起播这一集时消费 */
    private var pendingResumePosition = 0L
    private var pendingResumeEpisode = -1

    /** 演员头像缓存：movie:id / tv:id -> cast，避免重试重复请求 */
    private val tmdbCastCache = HashMap<String, List<DetailTmdbCast>>()

    /** 沉浸背景缓存：movie:id / tv:id -> 剧照 url 列表 */
    private val tmdbAmbientCache = HashMap<String, Pair<List<String>, List<String>>>()
    private val linkedDetailCache = HashMap<String, DetailInfo>()

    /** 拉详情页沉浸背景：backdrops w1280，取 8 张轮换 */
    private fun loadTmdbAmbient(info: DetailTmdbInfo) {
        val key = "${if (info.isMovie) "movie" else "tv"}:${info.tmdbId}"
        tmdbAmbientCache[key]?.let { (portrait, landscape) ->
            _state.update { it.copy(tmdbAmbient = portrait, tmdbAmbientLandscape = landscape) }
            return
        }
        viewModelScope.launch {
            try {
                val images = if (info.isMovie) {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getMovieImages(info.tmdbId, allLanguages = true)
                } else {
                    com.github.tvbox.osc.mobile.tmdb.TmdbApi.getTvImages(info.tmdbId, allLanguages = true)
                }
                // 竖屏优先海报轮换：
                // 海报（匹配海报 + posters 前 4）不足 2 张再退回背景图
                val paths = LinkedHashSet<String>()
                fun add(path: String?) {
                    if (!path.isNullOrEmpty()) paths.add(path)
                }
                add(info.posterPath)
                images.posters.forEach { img ->
                    if (paths.size >= 4) return@forEach
                    add(img.filePath)
                }
                if (paths.size < 2) {
                    images.backdrops.forEach { img ->
                        if (paths.size >= 4) return@forEach
                        add(img.filePath)
                    }
                }
                val urls = paths.map { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w1280") }
                    .filter { it.isNotEmpty() }
                // 横屏：横版剧照铺满（backdrops 前 6 张），没有横图再用竖版海报兜底
                val landscape = images.backdrops.asSequence()
                    .mapNotNull { it.filePath?.takeIf { p -> p.isNotEmpty() } }
                    .distinct().take(6)
                    .map { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w1280") }
                    .filter { it.isNotEmpty() }
                    .toList()
                    .ifEmpty { urls }
                tmdbAmbientCache[key] = urls to landscape
                if (_state.value.tmdb?.tmdbId == info.tmdbId) {
                    _state.update { it.copy(tmdbAmbient = urls, tmdbAmbientLandscape = landscape) }
                }
            } catch (_: Exception) {
                // 背景拉不到就保持普通底色
            }
        }
    }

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
        ++playRequestId
        resolvingTarget = null
        pushRedirects.clear()
        endQuickSearch()
        _openingItem.value = null
        detailJob?.cancel()
        recommendJob?.cancel()
        searchJob?.cancel()
        playJob?.cancel()
        linkedDetailJob?.cancel()
    }

    /** 结束快搜会话：还在跑的源回包直接丢弃 */
    private fun endQuickSearch() {
        ++quickSession
        quickJob?.cancel()
    }

    fun retry() {
        // 秒进流程下失败时 info 还是空，用最近一次请求参数重试
        val last = lastRequest
        if (_state.value.info == null && last != null) {
            _state.update { it.copy(phase = LoadPhase.Loading, message = "", detailLoading = true) }
            fetch(last.first, last.second, last.third)
            return
        }
        val info = _state.value.info ?: return
        _state.update { it.copy(detailLoading = true, message = "") }
        fetch(info.sourceKey, info.id, info.sourceName)
    }

    /** 最近一次详情请求参数（sourceKey, vodId, sourceName），失败重试用 */
    private var lastRequest: Triple<String, String, String>? = null

    private fun fetch(
        sourceKey: String,
        vodId: String,
        sourceName: String,
        openingItem: VodItem? = null,
        onReady: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null,
        resumeFlag: String? = null,
        resumeIndex: Int = -1,
        requestedAutoplay: Boolean? = null,
    ) {
        val historyApi = RoomDataManger.currentHistoryApi()
        val requestId = ++detailRequestId
        detailJob?.cancel()
        ++playRequestId
        playJob?.cancel()
        resolvingTarget = null
        _openingItem.value = openingItem
        if (openingItem != null) {
            lastRequest = Triple(sourceKey, vodId, sourceName)
        }
        detailJob = viewModelScope.launch {
            try {
                android.util.Log.i("MobileVodClick", "detail-request=start source=$sourceKey id=$vodId")
                val source = SourceViewModel().apply { setResolvePushDetails(false) }
                val xml = source.detailResult.request { withContext(Dispatchers.IO) { source.getDetail(sourceKey, vodId) } }
                if (requestId != detailRequestId) return@launch
                val video = xml?.movie?.videoList?.firstOrNull()
                android.util.Log.i("MobileVodClick", "detail-request=result source=$sourceKey id=$vodId hasVideo=${video != null}")
                // 壳层提示：node/HTTP 源在详情里用 msg 带回错误或通知（TV DetailActivity 同判据）
                val detailNotice = xml?.msg?.trim().orEmpty()
                    .takeIf { it.isNotEmpty() && it != "数据列表" }
                if (video == null) {
                    val message = detailNotice ?: "详情加载失败，检查接口或网络"
                    _state.update { it.copy(phase = LoadPhase.Error, detailLoading = false, message = message) }
                    if (openingItem != null && detailNotice == null) onError?.invoke(message)
                    return@launch
                }
                // push:// 和直链兜底可能已改用另一站点，播放器、历史必须跟随实际解析源。
                val resolvedSourceKey = video.sourceKey?.takeIf { it.isNotBlank() }
                    ?: xml?.sourceKey?.takeIf { it.isNotBlank() } ?: sourceKey
                val resolvedSourceName = if (resolvedSourceKey == sourceKey) sourceName
                    else sourceNameOf(resolvedSourceKey).ifBlank { sourceName }
                if (openingItem != null) {
                    recommendJob?.cancel()
                    searchJob?.cancel()
                    playJob?.cancel()
                    _state.value = DetailUiState(phase = LoadPhase.Ready, episodeGrid = episodeGridPref)
                }
                if (detailNotice != null) {
                    _state.update { it.copy(message = detailNotice) }
                }
                val sourceEpisodeMeta = parseEpisodeVisualMetadata(video.episodeMetaJson)
                val playSources = video.urlBean?.infoList.orEmpty()
                    .mapIndexed { sourceIndex, urlInfo ->
                        PlaySource(
                            flag = urlInfo.flag.orEmpty(),
                            linkedDetailId = urlInfo.linkedDetailId.orEmpty(),
                            episodes = urlInfo.beanList.orEmpty().mapIndexed { episodeIndex, bean ->
                                val visual = sourceEpisodeMeta
                                    .getOrNull(sourceIndex)
                                    ?.getOrNull(episodeIndex)
                                Episode(
                                    name = bean.name.orEmpty(),
                                    url = bean.url.orEmpty(),
                                    subtitle = bean.subtitle.orEmpty().ifBlank { visual?.subtitle.orEmpty() },
                                    desc = bean.desc.orEmpty().ifBlank { visual?.desc.orEmpty() },
                                    pic = bean.pic.orEmpty().ifBlank { visual?.pic.orEmpty() },
                                    cover = bean.cover.orEmpty().ifBlank { visual?.cover.orEmpty() },
                                )
                            },
                        )
                    }
                    .filter { it.episodes.isNotEmpty() }

                // 收藏/历史记录用的完整 VodInfo，通过 setVideo 建立剧集表
                lastVodInfo = playbackHistoryInfo(
                    video, resolvedSourceKey, vodId,
                    openingItem?.name.orEmpty(), openingItem?.pic.orEmpty(),
                )
                // 续播定位：优先用调用方传入的
                // flag/index（历史页），否则读 Room 里的播放记录兜底（收藏页/其它入口进来，
                // 与 TV 收藏/历史都靠 RoomDataManger.getVodInfo 恢复线路+集完全一致）。
                val vId = video.id.orEmpty().ifEmpty { vodId }
                val record = runCatching { RoomDataManger.getVodInfo(historyApi, resolvedSourceKey, vId) }.getOrNull()
                val targetFlag = resumeFlag ?: record?.playFlag
                val rawResumeIndex = when {
                    resumeIndex >= 0 -> resumeIndex
                    record != null && record.playIndex >= 0 -> record.playIndex
                    else -> -1
                }
                var resumeSource = targetFlag
                    ?.let { flag -> playSources.indexOfFirst { it.flag == flag } }
                    ?.takeIf { it >= 0 } ?: 0
                // 反向排序时 Room 里存的是倒序下标（TV DetailActivity:941 reverse + :395 反算），
                // 先还原成原始顺序的集数，越界钳到合法范围。
                val sourceEpisodes = playSources.getOrNull(resumeSource)?.episodes.orEmpty()
                val finalResumeIndex = if (rawResumeIndex >= 0 && sourceEpisodes.indices.contains(rawResumeIndex)) {
                    if (record?.reverseSort == true) {
                        (sourceEpisodes.size - 1 - rawResumeIndex).coerceIn(0, sourceEpisodes.size - 1)
                    } else {
                        rawResumeIndex
                    }
                } else {
                    -1
                }
                val startEpisode = when {
                    finalResumeIndex >= 0 -> finalResumeIndex
                    sourceEpisodes.isNotEmpty() -> 0
                    playSources.firstOrNull()?.episodes.orEmpty().isNotEmpty() -> { resumeSource = 0; 0 }
                    else -> -1
                }
                // 进度（毫秒）从 Room 记录的 playPosition 带过来；只有"要起的这一集"确实是记录里的
                // 那一集时才用来 seek，换集（如上面线路匹配失败退回第 0 集）时不误 seek。
                pendingResumePosition = if (record != null && finalResumeIndex >= 0 && startEpisode == finalResumeIndex) {
                    record.playPosition.coerceAtLeast(0L)
                } else {
                    0L
                }
                pendingResumeEpisode = if (pendingResumePosition > 0) startEpisode else -1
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
                            sourceKey = resolvedSourceKey,
                            historyApi = historyApi,
                            sourceName = resolvedSourceName,
                            article = DetailArticle.parse(video.contentJson),
                        ),
                        sources = playSources,
                        sourceIndex = resumeSource,
                        // 选中态只代表已经实际交给播放器的线路/集；自动播放成功后由 play() 写入。
                        episodeIndex = -1,
                        tmdb = tmdbInfoFor(
                            resolvedSourceKey,
                            video.id.orEmpty().ifEmpty { vodId },
                            video.name.orEmpty().ifEmpty { openingItem?.name.orEmpty() },
                        ),
                    )
                }
                // 有匹配时拉演员头像（播放器左下角头像条，取前 12 个）+ 沉浸背景剧照
                _state.value.tmdb?.let {
                    loadTmdbCast(it)
                    loadTmdbAmbient(it)
                }
                loadLinkedDisplayDetail(resumeSource)
                // 每集 TMDB 元数据按线路匹配
                ensureEpisodeMeta()
                checkFavorite()
                _openingItem.value = null
                onReady?.invoke()
                // 进页面直接放第一集（关掉「自动播放」就只选中这一集、铺封面等用户点）；
                // 图文详情不自动起播，正文视频由文章页预置首帧
                if (_state.value.info?.article == null && startEpisode >= 0) {
                    if (requestedAutoplay != null || PlaybackPrefs.autoPlay) {
                        play(startEpisode, requestedAutoplay ?: true)
                    } else {
                        _state.update { it.copy(episodeIndex = startEpisode) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId != detailRequestId) return@launch
                android.util.Log.e("MobileVodClick", "detail-request=failed source=$sourceKey id=$vodId", e)
                val message = "详情加载失败，检查接口或网络"
                _state.update { it.copy(phase = LoadPhase.Error, detailLoading = false, message = message) }
                if (openingItem != null) onError?.invoke(message)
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

    /**
     * 快搜：所有可搜索源并发搜索、按源分组，首页当前源排最前；
     * 结果按返回顺序追加，源 chips 切换查看。
     */
    fun quickSearchMulti(keywordRaw: String?) {
        val info = _state.value.info ?: return
        val word = (keywordRaw ?: info.name).trim()
        if (word.isEmpty()) return
        // 同关键词且已在搜/已有结果时不重复发
        val current = _state.value
        if (word == current.quickKeyword && (current.quickSearching || current.quickResults.isNotEmpty())) return
        val mySession = ++quickSession
        quickJob?.cancel()
        _state.update {
            it.copy(
                quickKeyword = word, quickSearching = true,
                quickResults = emptyList(), quickSelected = 0,
            )
        }
        quickJob = viewModelScope.launch {
            val beans = runCatching {
                ApiConfig.get().sourceBeanList.orEmpty().filter { it.isSearchable() }
            }.getOrDefault(emptyList())
            val ordered = beans.sortedByDescending { it.key == info.sourceKey }
            val jobs = ordered.map { bean ->
                launch {
                    searchSemaphore.withPermit {
                        quickSearchSource(bean.key, bean.name, word, info.sourceKey, mySession)
                    }
                }
            }
            // 慢源不拖指示器：到点先收起，晚到的分组照常补进来
            withTimeoutOrNull(quickHintMillis) { jobs.forEach { it.join() } }
            if (mySession == quickSession) {
                _state.update { it.copy(quickSearching = false) }
            }
        }
    }

    /** 单站源快搜：先返回的先回填（当前站源的分组始终排最前） */
    private suspend fun quickSearchSource(
        sourceKey: String,
        sourceName: String,
        word: String,
        currentKey: String,
        mySession: Int,
    ) {
        val items = try {
            val source = SourceViewModel()
            val xml = source.detailFallbackSearchResult.request(quickSourceTimeoutMillis) {
                withContext(Dispatchers.IO) {
                    source.getDetailFallbackSearch(sourceKey, word, "q$mySession")
                }
            }
            xml?.movie?.videoList.orEmpty()
                .filter { !it.id.isNullOrBlank() && it.tag != "folder" }
                .distinctBy { it.id }
                .map { video -> video.toVodItem(sourceKey) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (items.isEmpty() || mySession != quickSession) return
        _state.update { st ->
            val entry = QuickSourceResult(sourceKey, sourceName, items)
            val list = st.quickResults.toMutableList()
            if (sourceKey == currentKey) list.add(0, entry) else list.add(entry)
            st.copy(quickResults = list)
        }
    }

    fun selectQuickSource(index: Int) {
        if (index in _state.value.quickResults.indices) {
            _state.update { it.copy(quickSelected = index) }
        }
    }

    private suspend fun categoryResult(sourceKey: String, categoryId: String): AbsXml? {
        val source = SourceViewModel()
        return source.listResult.request { withContext(Dispatchers.IO) { source.getList(sourceKey, categoryId) } }
    }

    /** 先注册观察者再发请求，避免同步结果/缓存回调丢失；每个请求实例隔离旧回包。 */
    private suspend fun <T> LiveData<T>.request(timeoutMillis: Long = 30_000L, start: suspend () -> Unit): T? =
        withTimeoutOrNull(timeoutMillis) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    fun selectSource(index: Int) {
        if (index !in _state.value.sources.indices) return
        if (index == _state.value.sourceIndex) return
        val previous = _state.value
        ++playRequestId
        playJob?.cancel()
        resolvingTarget = null
        _state.update {
            val selectedEpisode = if (index == it.playingSourceIndex) {
                it.playingEpisodeIndex
            } else {
                -1
            }
            it.copy(
                sourceIndex = index,
                resolving = false,
                episodeIndex = selectedEpisode.takeIf { episode ->
                    episode >= 0 && episode < it.sources[index].episodes.size
                } ?: -1,
                episodeMeta = emptyList(),
                qualities = emptyList(),
                qualityIndex = 0,
                displayInfo = null,
            )
        }
        loadLinkedDisplayDetail(index)
        // 换线路重新对齐每集元数据，缓存 key 包含线路名
        ensureEpisodeMeta()
        // 内置推送的两条线路只是同一地址的播放方式，切换时直接重试当前集。
        if (previous.info?.sourceKey == "push_fallback" && previous.episodeIndex >= 0 &&
            (previous.inlinePlay != null || previous.resolving)) {
            play(previous.episodeIndex, previous.inlinePlay?.autoplay ?: true)
        }
    }

    /** vod_play_detail 为每条线路关联另一条详情时，简介区动态切换。 */
    private fun loadLinkedDisplayDetail(sourceIndex: Int) {
        val snapshot = _state.value
        val base = snapshot.info ?: return
        val source = snapshot.sources.getOrNull(sourceIndex)
        val linkedId = source?.linkedDetailId?.trim().orEmpty()
        if (linkedId.isEmpty() || linkedId == base.id) {
            _state.update { it.copy(displayInfo = null) }
            return
        }
        linkedDetailCache[linkedId]?.let { cached ->
            if (_state.value.sourceIndex == sourceIndex &&
                _state.value.sources.getOrNull(sourceIndex)?.linkedDetailId?.trim() == linkedId
            ) {
                _state.update { it.copy(displayInfo = cached) }
            }
            return
        }
        linkedDetailJob?.cancel()
        linkedDetailJob = viewModelScope.launch {
            val sourceVm = SourceViewModel().apply { setResolvePushDetails(false) }
            val xml = sourceVm.detailResult.request {
                withContext(Dispatchers.IO) { sourceVm.getDetail(base.sourceKey, linkedId) }
            }
            val video = xml?.movie?.videoList?.firstOrNull() ?: return@launch
            val linked = detailInfoFromVideo(video, base.sourceKey, base.sourceName, linkedId, base.name)
            linkedDetailCache[linkedId] = linked
            val current = _state.value
            if (current.sourceIndex == sourceIndex &&
                current.sources.getOrNull(sourceIndex)?.linkedDetailId?.trim() == linkedId
            ) {
                _state.update { it.copy(displayInfo = linked) }
            }
        }
    }

    private fun detailInfoFromVideo(
        video: Movie.Video,
        sourceKey: String,
        sourceName: String,
        fallbackId: String,
        fallbackName: String,
    ): DetailInfo = DetailInfo(
        id = video.id.orEmpty().ifBlank { fallbackId },
        tid = video.tid.takeIf { it > 0 }?.toString().orEmpty(),
        name = video.name.orEmpty().ifBlank { fallbackName },
        pic = video.pic.orEmpty(),
        year = video.year,
        area = video.area.orEmpty(),
        type = video.type.orEmpty(),
        remarks = video.note.orEmpty(),
        actor = video.actor.orEmpty(),
        director = video.director.orEmpty(),
        content = video.des.orEmpty(),
        sourceKey = sourceKey,
        sourceName = sourceName,
        article = DetailArticle.parse(video.contentJson),
    )

    fun selectEpisode(index: Int) {
        if (index < 0) return
        _state.update { it.copy(episodeIndex = index) }
    }

    fun toggleReversed() {
        _state.update { it.copy(reversed = !it.reversed) }
    }

    fun toggleEpisodeLayout() {
        _state.update {
            com.orhanobut.hawk.Hawk.put("detailEpisodeGrid", !it.episodeGrid)
            it.copy(episodeGrid = !it.episodeGrid)
        }
    }

    fun toggleSummary() {
        _state.update { it.copy(summaryExpanded = !it.summaryExpanded) }
    }



    /** 解析当前集；推送重定向和网页嗅探都完成后才交给播放器。 */
    fun play(episodeIndex: Int, autoplay: Boolean = true) {
        resolveEpisode(episodeIndex, autoplay)
    }

    /** Refresh signed live URLs while retaining the selected quality in the new response. */
    fun refreshLivePlayback(active: PlayRequest): Boolean {
        if (!active.isLive) return false
        val current = _state.value
        // A user may switch engines again while this or another episode is resolving.
        // Its result will use the latest engine; do not reopen the previous signed URL.
        if (current.resolving) return true
        val playing = current.inlinePlay ?: return false
        if (playing.requestId != active.requestId || playing.url != active.url ||
            current.sourceIndex != current.playingSourceIndex || current.info == null ||
            current.currentSource?.episodes?.getOrNull(current.playingEpisodeIndex) == null
        ) return false
        resolveEpisode(
            current.playingEpisodeIndex,
            active.autoplay,
            current.qualities.getOrNull(current.qualityIndex)?.name,
            current.qualityIndex,
        )
        return true
    }

    private fun resolveEpisode(
        episodeIndex: Int,
        autoplay: Boolean,
        preferredQualityName: String? = null,
        preferredQualityIndex: Int = 0,
    ) {
        val current = _state.value
        val sourceInfo = current.info ?: return
        val playSource = current.currentSource ?: return
        val episode = playSource.episodes.getOrNull(episodeIndex) ?: return
        val target = Triple(sourceInfo.sourceKey, playSource.flag, episode.url)
        if (current.resolving && resolvingTarget == target) return

        val requestId = ++playRequestId
        playJob?.cancel()
        resolvingTarget = target
        _state.update { it.copy(episodeIndex = episodeIndex, resolving = true) }
        saveHistory()
        playJob = viewModelScope.launch {
            try {
                val source = SourceViewModel().apply { setResolvePushDetails(false) }
                val result = source.playResult.request {
                    withContext(Dispatchers.IO) { source.getPlay(sourceInfo.sourceKey, playSource.flag, "", episode.url, "") }
                }
                if (requestId != playRequestId) return@launch
                if (result == null) {
                    _state.update { it.copy(message = "解析播放地址失败") }
                    return@launch
                }

                val rawUrl = result.optString("url", "")
                if (rawUrl.isEmpty()) {
                    _state.update { it.copy(message = "没有拿到播放地址") }
                    return@launch
                }
                // 多画质：
                // url 是 ["画质名","url",...] 成对数组时拆成画质列表，默认播第一个
                var (playUrl, qualities) = parsePlayUrlAndQualities(rawUrl)
                val qualityIndex = refreshedQualityIndex(
                    qualities.map { it.name }, preferredQualityName, preferredQualityIndex,
                )
                playUrl = qualities.getOrNull(qualityIndex)?.url ?: playUrl
                if (playUrl.startsWith("push://")) {
                    val target = playUrl.removePrefix("push://").trim()
                    if (target.isEmpty() || target == sourceInfo.id || pushRedirects.size >= 8 || !pushRedirects.add(playUrl)) {
                        _state.update { it.copy(message = "推送地址为空或出现循环跳转") }
                        return@launch
                    }
                    val pushSource = ApiConfig.get().getSource(sourceInfo.sourceKey)?.takeIf { it.isPush }
                        ?: ApiConfig.get().pushSourceBean
                    pendingTmdbMeta = null
                    _state.value = DetailUiState(phase = LoadPhase.Loading, episodeGrid = episodeGridPref)
                    fetch(pushSource.key, playUrl, pushSource.name, openingItem = VodItem(
                        id = playUrl, name = sourceInfo.name, pic = sourceInfo.pic, note = "",
                        year = 0, type = "推送", area = "", sourceKey = pushSource.key, tag = "",
                    ), requestedAutoplay = autoplay)
                    return@launch
                }
                val resolved = com.github.tvbox.osc.mobile.data.push.MobilePlayResolver.resolve(
                    result, sourceInfo.sourceKey, playSource.flag, playUrl, parseHeaders(result),
                )
                if (requestId != playRequestId) return@launch
                // 解析前的页面地址，换解析时回这里重跑
                val pageUrl = playUrl
                playUrl = resolved.url
                val headers = resolved.headers
                qualities = if (resolved.parsed) emptyList() else qualities.map {
                    it.copy(url = result.optString("playUrl") + it.url)
                }
                val extra = result.optJSONObject("extra")
                val responseLrc = result.optString("lrc").ifBlank {
                    result.optString("lyric").ifBlank { extra?.optString("lrc").orEmpty() }
                }
                // 续播：只有要起的这一集正好是进页面时从 Room 恢复的那一集，才带起播定位，
                // 用一次即清，手动切集不会带着旧进度。
                val resumeAt = if (pendingResumePosition > 0 && pendingResumeEpisode == episodeIndex) {
                    pendingResumePosition
                } else {
                    0L
                }
                if (resumeAt > 0) {
                    pendingResumePosition = 0L
                    pendingResumeEpisode = -1
                }
                _state.update {
                    it.copy(
                        qualities = qualities,
                        qualityIndex = if (qualities.isEmpty()) 0 else qualityIndex,
                        playingSourceIndex = current.sourceIndex,
                        playingEpisodeIndex = episodeIndex,
                        episodeIndex = episodeIndex,
                        inlinePlay = PlayRequest(
                            historyApi = sourceInfo.historyApi,
                            title = "${sourceInfo.name} · ${episode.name}",
                            url = playUrl,
                            headers = headers,
                            // 弹幕优先顶层 danmaku，其次 extra.danmaku
                            danmaku = result.optString("danmaku").ifBlank {
                                result.optJSONObject("extra")?.optString("danmaku").orEmpty()
                            },
                            subtitle = subtitleUrl(result),
                            poster = result.optString("pic").ifBlank {
                                result.optString("cover").ifBlank { extra?.optString("pic").orEmpty() }
                            },
                            lrc = responseLrc,
                            singer = result.optString("singer").ifBlank {
                                extra?.optString("singer").orEmpty()
                            },
                            audioOnly = isAudioPlayback(result, playUrl) || responseLrc.isNotBlank(),
                            isLive = result.optBoolean("isLive") || result.optBoolean("live") ||
                                LivePlaybackPolicy.isLiveUrl(playUrl),
                            autoplay = autoplay,
                            startPositionMs = resumeAt,
                            requestId = requestId,
                            parseFrom = resolved.from,
                            // 接口按解析列表要的解析才给换，直连/网页嗅探这类不给
                            origin = if (resolved.switchable) PlayOrigin(
                                sourceKey = sourceInfo.sourceKey,
                                flag = playSource.flag,
                                pageUrl = pageUrl,
                                click = result.optString("click"),
                            ) else null,
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == playRequestId) _state.update {
                    it.copy(message = error.message?.takeIf(String::isNotBlank) ?: "解析播放地址失败")
                }
            } finally {
                if (requestId == playRequestId) {
                    resolvingTarget = null
                    _state.update { it.copy(resolving = false) }
                }
            }
        }
    }
    /**
     * 切画质：不重新请求 spider，直接换当前集的播放地址重新起播；
     * 换线路/换集时列表会重置。
     */
    fun selectQuality(index: Int) {
        val current = _state.value
        val quality = current.qualities.getOrNull(index) ?: return
        val request = current.inlinePlay ?: return
        if (index == current.qualityIndex && request.url == quality.url) return
        _state.update { it.copy(qualityIndex = index) }
        // 同集同弹幕同字幕，只换地址；PlayerSession 切址会自动带进度
        _state.update {
            it.copy(inlinePlay = request.copy(url = quality.url))
        }
    }

    /**
     * playerContent 的 url 数组解析：偶数长度 ≥4 的 ["画质名","url",...] 成对数组为多画质，返回画质列表并播第一个；
     * 其余数组形态（含不成对/单项）取第一个含 http 的项直接播。
     */
    private fun parsePlayUrlAndQualities(rawUrl: String): Pair<String, List<QualityItem>> {
        if (!rawUrl.startsWith("[") || !rawUrl.endsWith("]")) return rawUrl to emptyList()
        return try {
            val array = JSONArray(rawUrl)
            val items = ArrayList<QualityItem>()
            var i = 0
            while (i + 1 < array.length()) {
                val name = array.optString(i).trim()
                val url = array.optString(i + 1).trim()
                if (name.isNotEmpty() && url.isNotEmpty()) items.add(QualityItem(name, url))
                i += 2
            }
            if (array.length() >= 4 && array.length() % 2 == 0 && items.size > 1) {
                items.first().url to items
            } else {
                // 不成对的单数组：找第一个像播放地址的项（TV firstUrlByArray 找含 http 的）
                val fallback = (0 until array.length())
                    .map { array.optString(it).trim() }
                    .firstOrNull { it.contains("http") }
                    ?: array.optString(0).trim()
                fallback to emptyList()
            }
        } catch (_: Throwable) {
            rawUrl to emptyList()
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

    private data class EpisodeVisualMeta(
        val subtitle: String = "",
        val desc: String = "",
        val pic: String = "",
        val cover: String = "",
    )

    /** vodFlags/vod_flags：每条线路的 episodes 保留源自带的副标题和分级图片。 */
    private fun parseEpisodeVisualMetadata(raw: String?): List<List<EpisodeVisualMeta>> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            val sources = when (root) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("sources")
                    ?: root.optJSONArray("playSources")
                    ?: root.optJSONArray("vodFlags")
                    ?: root.optJSONArray("vod_flags")
                    ?: JSONArray().put(root)
                else -> JSONArray()
            }
            List(sources.length()) { sourceIndex ->
                val source = sources.optJSONObject(sourceIndex)
                val episodes = source?.optJSONArray("episodes")
                    ?: source?.optJSONArray("items")
                    ?: JSONArray()
                List(episodes.length()) { episodeIndex ->
                    val item = episodes.optJSONObject(episodeIndex)
                    EpisodeVisualMeta(
                        subtitle = item?.optString("subtitle").orEmpty(),
                        desc = item?.optString("desc").orEmpty(),
                        pic = item?.optString("pic").orEmpty(),
                        cover = item?.optString("cover").orEmpty(),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun isAudioPlayback(result: JSONObject, url: String): Boolean {
        val format = result.optString("format").lowercase()
        if (format.startsWith("audio/") || format.contains("audio") || format.contains("mp3")) return true
        val extra = result.optJSONObject("extra")
        if (extra?.optBoolean("audioOnly", false) == true || extra?.optBoolean("audio_only", false) == true) return true
        val path = url.substringBefore('?').lowercase()
        return listOf(".mp3", ".flac", ".m4a", ".aac", ".wav", ".ogg", ".opus")
            .any(path::endsWith) || path.startsWith("mp3://")
    }

    private fun parseHeaders(json: JSONObject): Map<String, String> {
        val headers = playHeaders(json).toMutableMap()
        // ExoMediaSourceHelper 靠这个内部头识别 HLS/DASH，spider 的 format 转过来
        val format = json.optString("format").trim()
        if (format.isNotEmpty()) headers[ExoMediaSourceHelper.HEADER_FORMAT] = format
        return headers
    }

    /** 站源名，详情页头部标签用 */
    fun sourceNameOf(key: String): String = ApiConfig.get().getSource(key)?.name.orEmpty()

    // ---- 收藏 / 播放历史（RoomDataManger） ----

    private fun checkFavorite() {
        val info = _state.value.info ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val favorited = RoomDataManger.isVodCollect(info.sourceKey, info.id)
            if (_state.value.info?.id == info.id) {
                _state.update { it.copy(isFavorite = favorited) }
            }
        }
    }

    fun toggleFavorite() {
        val info = _state.value.info ?: return
        val vodInfo = lastVodInfo ?: VodInfo().apply {
            id = info.id
            name = info.name
            pic = info.pic
            sourceKey = info.sourceKey
        }
        val wasFavorite = _state.value.isFavorite
        // 先切状态再落库，Room 偶发慢时按钮也不卡
        _state.update { it.copy(isFavorite = !wasFavorite) }
        viewModelScope.launch(Dispatchers.IO) {
            if (wasFavorite) {
                RoomDataManger.deleteVodCollect(info.sourceKey, vodInfo)
            } else {
                RoomDataManger.insertVodCollect(info.sourceKey, vodInfo)
            }
            if (_state.value.info?.id == info.id) {
                _state.update { it.copy(isFavorite = RoomDataManger.isVodCollect(info.sourceKey, info.id)) }
            }
        }
    }

    /** 起播就通过 insertVodRecord 写一条历史 */
    private fun saveHistory() {
        val info = _state.value.info ?: return
        val current = _state.value.currentSource ?: return
        val vodInfo = lastVodInfo ?: return
        // 详情不带 vod_id 的源，id 在 fetch 时已用请求参数兜底；这里再兜一层防漏
        val infoId = info.id.ifBlank { vodInfo.id.orEmpty() }
        if (infoId.isBlank()) return
        val newIndex = _state.value.episodeIndex.coerceAtLeast(0)
        viewModelScope.launch(Dispatchers.IO) {
            val newFlag = current.flag
            // 同一集的再次起播（含从历史/收藏续播这一集）不能把已存进度冲成 0：
            // 只有切到"另一集/另一线路"才重置进度，否则沿用旧记录，避免"点进去马上退出来进度就丢了"。
            val existing = runCatching { RoomDataManger.getVodInfo(info.historyApi, info.sourceKey, infoId) }.getOrNull()
            if (existing != null && existing.playFlag == newFlag && existing.playIndex == newIndex) {
                vodInfo.playPosition = existing.playPosition.coerceAtLeast(0L)
                vodInfo.totalDuration = existing.totalDuration.coerceAtLeast(0L)
            } else {
                vodInfo.playPosition = 0L
                vodInfo.totalDuration = 0L
            }
            vodInfo.playFlag = newFlag
            vodInfo.playIndex = newIndex
            // seriesMap 不落库，观看集名和集数必须单独快照，否则历史页只能误显示片源备注。
            vodInfo.watchedEpisodeName = current.episodes.getOrNull(vodInfo.playIndex)?.name.orEmpty()
            vodInfo.watchedEpisodeIndex = vodInfo.playIndex
            vodInfo.watchedEpisodeCount = current.episodes.size
            vodInfo.playNote = vodInfo.watchedEpisodeName
            RoomDataManger.insertVodRecord(info.historyApi, info.sourceKey, vodInfo)
        }
    }

    /** 播放器进度回调：把进度回写进历史记录 */
    fun updateHistoryProgress(position: Long, duration: Long) {
        val info = _state.value.info ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val vodInfo = RoomDataManger.getVodInfo(info.historyApi, info.sourceKey, info.id) ?: return@launch
            vodInfo.playPosition = position.coerceAtLeast(0L)
            if (duration > 0) vodInfo.totalDuration = duration
            RoomDataManger.insertVodRecord(info.historyApi, info.sourceKey, vodInfo)
        }
    }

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
        yearText = yearText.orEmpty(),
        action = action,
    )

    // ==================== 每集 TMDB 元数据匹配 ====================

/** 季分集缓存：tmdbId_season -> episodes */
private val seasonEpisodeCache = HashMap<String, List<com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail>>()

/** tv 详情缓存：tmdbId -> seasons */
private val tvSeasonCache = HashMap<Int, List<com.github.tvbox.osc.mobile.tmdb.TmdbSeasonSummary>>()

private var episodeMetaKey: String? = null
private var episodeMetaLoading = false

/** 每源匹配：换线路后重新对齐（key = tmdbId#线路#集数） */
fun ensureEpisodeMeta() {
    if (episodeMetaLoading) return
    val tmdb = _state.value.tmdb ?: return
    if (tmdb.isMovie) return
    val source = _state.value.currentSource ?: return
    if (source.episodes.isEmpty()) return
    val key = "${tmdb.tmdbId}#${source.flag}#${source.episodes.size}"
    if (episodeMetaKey == key) return
    episodeMetaKey = key
    episodeMetaLoading = true
    viewModelScope.launch {
        try {
            val episodes = fetchSeasonEpisodes(tmdb.tmdbId, source.episodes.size)
            if (episodes.isEmpty()) return@launch
            val aligned = alignEpisodes(episodes, source.episodes)
            if (episodeMetaKey == key) {
                _state.update { it.copy(episodeMeta = aligned) }
            }
        } catch (_: Exception) {
        } finally {
            episodeMetaLoading = false
        }
    }
}

/** 集数与某一季正好对得上就只取那季，否则各季拼起来按顺序对齐 */
private suspend fun fetchSeasonEpisodes(tmdbId: Int, sourceCount: Int): List<com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail> {
    val seasons = tvSeasonCache[tmdbId] ?: run {
        val tv = com.github.tvbox.osc.mobile.tmdb.TmdbApi.getTvDetail(tmdbId)
        val list = tv.seasons.filter { (it.episodeCount ?: 0) > 0 }
        tvSeasonCache[tmdbId] = list
        list
    }
    if (seasons.isEmpty()) return emptyList()
    val exact = seasons.filter { it.episodeCount == sourceCount }
    val targets = if (exact.isNotEmpty()) listOf(exact.first()) else seasons.take(8)
    val batches = targets.map { season ->
        val cacheKey = "${tmdbId}_${season.seasonNumber}"
        seasonEpisodeCache[cacheKey] ?: com.github.tvbox.osc.mobile.tmdb.TmdbApi
            .getTvSeasonDetail(tmdbId, season.seasonNumber)
            .episodes
            .also { seasonEpisodeCache[cacheKey] = it }
    }
    return batches.flatten()
}

/** 按集号对齐，解析不出集号的退回按顺序对齐 */
private fun alignEpisodes(
    episodes: List<com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail>,
    sourceEpisodes: List<Episode>,
): List<EpisodeMeta?> {
    val byNumber = HashMap<Int, com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail>()
    episodes.forEach { ep ->
        val n = ep.episodeNumber
        if (n != null && n > 0) byNumber[n] = ep
    }
    return sourceEpisodes.mapIndexed { index, source ->
        val parsed = parseEpisodeNumber(source.name)
        val matched = (parsed?.let { byNumber[it] }) ?: episodes.getOrNull(index)
        if (matched == null) {
            if (parsed == null) null else EpisodeMeta(name = "第 $parsed 集")
        } else {
            EpisodeMeta(
                seasonNumber = matched.seasonNumber,
                episodeNumber = matched.episodeNumber,
                name = matched.name?.trim()?.ifEmpty { null } ?: parsed?.let { "第 $it 集" },
                overview = matched.overview,
                stillPath = matched.stillPath,
                runtime = matched.runtime,
                voteAverage = matched.voteAverage,
                airDate = matched.airDate,
            )
        }
    }
}

/** 源集名解析集号（规则在 EpisodeNumber 里，别在这儿另写一套） */
private fun parseEpisodeNumber(name: String): Int? = EpisodeNumber.parse(name)
}
