package com.github.tvbox.osc.mobile.data

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.LiveData
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsSortXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.MovieSort
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.google.gson.JsonParser
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** 首页数据与交互状态 */
class HomeViewModel : ViewModel() {

    private var source = SourceViewModel()
    private var homeLoadJob: Job? = null
    private var homeRequestSourceKey: String? = null
    private var loadedApiUrl = ""

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    private val _configurationReady = MutableStateFlow(false)
    /** 推送仅等接口/爬虫初始化，不必等首页分类和推荐接口返回。 */
    val configurationReady: StateFlow<Boolean> = _configurationReady.asStateFlow()

    /** spider 扩展动作 actionResult 的 msg 提示，界面负责 Toast 后清掉 */
    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private var sortDataList: List<MovieSort.SortData> = emptyList()
    /** 接口配置里给站源声明的样式；没有时用首页条目自带的 style 兜底 */
    private var declaredStyle: VodStyle? = null
    private var recommend: List<Movie.Video> = emptyList()

    /** 换源或换分类时自增，用来丢掉过期响应 */
    private var homeRequestId = 0
    private var listRequestId = 0
    /** 当前列表上下文的代次；旧分类的补页收尾不能清掉新分类的状态。 */
    private var listGeneration = 0

    private var loadingMore = false

    /** 每次列表请求使用独立的 SourceViewModel，避免共享 listResult 被下一页/后台刷新抢走。 */
    private val activeListSources = LinkedHashSet<SourceViewModel>()

    /** 最近一次接口初始化的失败原因（node 启动错误直接显示在首页错误态） */
    private var initError: String? = null

    /** 下钻前的整层快照，返回时直接还原（TV GridFragment 的 mGrids） */
    private val levelStack = ArrayDeque<LevelSnapshot>()
    /** 当前在这层文件夹上；非空时列表请求按文件夹自己的站源发 */
    private var folderId: String? = null
    private var folderSourceKey = ""

    private data class LevelSnapshot(
        val typeId: String,
        val folderId: String?,
        val folderSourceKey: String,
        val items: List<VodItem>,
        val page: Int,
        val pageCount: Int,
        val sourceStyle: VodStyle?,
    )
    
    /** 分类列表缓存，无筛选时先出缓存 */
    private val categoryCache = HashMap<String, Feed>()

    /** 分区预览的加载任务；换源时取消，避免旧源的结果写进新源 */
    private var sectionsJob: Job? = null
    private var sectionsSourceKey = ""

    /** listResult 是共用的，同一时刻只允许一个分类请求在飞 */
    private val listMutex = Mutex()
    /** UI 末尾监听和首屏自动补页可能同时回调，补页入口必须不可重入。 */
    private val loadMoreMutex = Mutex()

    private class Feed(
        val page: Int,
        val pageCount: Int,
        val limit: Int,
        val videos: List<Movie.Video>,
        val lastPageSize: Int = videos.size,
    )

    /** force 为真时重新拉取接口配置 */
    fun load(activity: Activity, force: Boolean = false) {
        _configurationReady.value = false
        startHomeLoad load@{
            _state.update { it.copy(phase = LoadPhase.Loading, message = "") }

            if (Hawk.get(HawkConfig.API_URL, "").isBlank()) {
                _state.update { it.copy(phase = LoadPhase.NeedApi, sites = emptyList()) }
                _configurationReady.value = true
                return@load
            }
            if (force || ApiConfig.get().sourceBeanList.isEmpty()) {
                if (!initConfig(activity, useCache = !force)) {
                    _state.update {
                        it.copy(phase = LoadPhase.Error, message = initError ?: "接口加载失败，检查地址或网络")
                    }
                    _configurationReady.value = true
                    return@load
                }
                // 接口自带 lives 时自动登记成直播源
                LiveConfigStore.syncFromApiConfig()
            }
            loadHome()
        }
    }

    /** 选中分类，筛选项归零后重拉第一页；重复点当前分类等于刷新 */
    fun selectCategory(typeId: String) {
        val selected = sortDataList.firstOrNull { it.id == typeId }
        // Route URL type_name values before changing category state.
        if (selected?.name?.startsWith("http") == true) {
            com.github.tvbox.osc.mobile.node.NodeUiEvents.emitWebview(selected.name)
            return
        }
        invalidateListRequests()
        levelStack.clear()
        folderId = null
        folderSourceKey = ""
        sortDataList.firstOrNull { it.id == typeId }?.filterSelect = HashMap()
        _state.update {
            it.copy(
                selectedTypeId = typeId,
                canGoBack = false,
                sourceStyle = declaredStyle ?: categoryStyle(typeId),
            )
        }
        applyFilters(typeId)
        viewModelScope.launch { loadList(refresh = true) }
    }

    /** 点文件夹条目：整层压栈，按条目自己的站源再拉一层（TV GridFragment 的 createView） */
    fun openFolder(item: VodItem) {
        val id = item.id
        if (id.isEmpty() || id == folderId) return
        val snapshot = _state.value
        levelStack.addLast(
            LevelSnapshot(
                typeId = snapshot.selectedTypeId,
                folderId = folderId,
                folderSourceKey = folderSourceKey,
                items = snapshot.items,
                page = snapshot.page,
                pageCount = snapshot.pageCount,
                sourceStyle = snapshot.sourceStyle,
            )
        )
        invalidateListRequests()
        folderId = id
        folderSourceKey = item.sourceKey.ifEmpty { snapshot.sourceKey }
        // 文件夹这一层的样式按它自己返回的条目算，不吃被点条目的样式
        _state.update {
            it.copy(
                selectedTypeId = id,
                canGoBack = true,
                filters = emptyList(),
                selectedFilters = emptyMap(),
            )
        }
        viewModelScope.launch { loadList(refresh = true) }
    }

    /** 文件夹里返回上一层：还原进入前的列表，不重新请求（TV GridFragment 的 restoreView） */
    fun closeFolder() {
        val snapshot = levelStack.removeLastOrNull() ?: return
        invalidateListRequests()
        folderId = snapshot.folderId
        folderSourceKey = snapshot.folderSourceKey
        _state.update {
            it.copy(
                selectedTypeId = snapshot.typeId,
                canGoBack = levelStack.isNotEmpty(),
                items = snapshot.items,
                page = snapshot.page,
                pageCount = snapshot.pageCount,
                listPhase = if (snapshot.items.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                listMessage = "",
                loadingMore = false,
                sourceStyle = snapshot.sourceStyle,
            )
        }
        applyFilters(snapshot.typeId)
        resumeSections()
    }

    /** value 为空表示取消这个筛选组 */
    fun selectFilter(groupKey: String, value: String) {
        val typeId = _state.value.selectedTypeId
        val sortData = sortDataList.firstOrNull { it.id == typeId } ?: return
        val next = HashMap(selectedFiltersOf(sortData))
        if (value == next[groupKey].orEmpty()) return
        if (value.isEmpty()) next.remove(groupKey) else next[groupKey] = value
        sortData.filterSelect = next
        invalidateListRequests()
        _state.update { it.copy(selectedFilters = next) }
        viewModelScope.launch { loadList(refresh = true) }
    }

    fun toggleFilters() {
        val next = !_state.value.showFilters
        _state.update { it.copy(showFilters = next) }
        val key = _state.value.sourceKey
        if (key.isNotEmpty()) Hawk.put(showFiltersKey(key), next)
    }

    /** 点样式按钮：按枚举顺序切到下一个 */
    fun cycleDisplayStyle() {
        val styles = ListDisplayStyle.entries
        val next = styles[(styles.indexOf(_state.value.displayStyle) + 1) % styles.size]
        setDisplayStyle(next)
    }

    /** 手动切样式只记到当前站源身上，换源回各自上次的选择 */
    fun setDisplayStyle(style: ListDisplayStyle) {
        _state.update { it.copy(displayStyle = style, manualStyle = true) }
        val key = _state.value.sourceKey
        Hawk.put(displayStyleKey(key), style.key)
    }

    /** 下拉刷新：丢掉当前分类的缓存再拉第一页 */
    fun refresh() {
        val typeId = _state.value.selectedTypeId
        if (typeId.isEmpty()) return
        invalidateListRequests()
        _state.update { it.copy(refreshing = true) }
        // 精选没有分页，走自己的重拉
        if (folderId == null && typeId == RECOMMEND_TYPE_ID) {
            viewModelScope.launch { reloadRecommend() }
            return
        }
        if (folderId == null) {
            val filters = selectedFiltersOf(sortDataList.firstOrNull { it.id == typeId })
            categoryCache.remove(cacheKeyOf(typeId, filters))
        }
        viewModelScope.launch { loadList(refresh = true) }
    }

    /** 按 key 换首页站源 */
    fun switchSiteByKey(key: String) {
        if (key == _state.value.sourceKey) return
        val bean = ApiConfig.get().getSource(key) ?: return
        ApiConfig.get().setSourceBean(bean)
        startHomeLoad { loadHome() }
    }

    /** Refresh a running source list after editing its web configuration.
     * Initial loading and interface activation already own loadHome(); starting
     * it again here duplicates the first source's home request.
     */
    fun onNodeSitesMerged() {
        val active = com.github.tvbox.osc.mobile.node.NodeJsApiStore.activeUrl()
        if (active.isEmpty()) return
        val sites = sitesOf()
        if (loadedApiUrl != active || _state.value.phase == LoadPhase.Loading) {
            _state.update { it.copy(sites = sites) }
            return
        }
        val currentKey = _state.value.sourceKey
        val current = ApiConfig.get().getSource(currentKey)
        if (current != null && ApiConfig.isNodeJsSource(current) && loadedApiUrl == active) {
            ApiConfig.get().setSourceBean(current)
            _state.update { it.copy(sites = sites) }
            return
        }
        val nodeSite = com.github.tvbox.osc.mobile.node.NodeJsApiStore.preferredSource() ?: return
        ApiConfig.get().setSourceBean(nodeSite)
        _state.update { it.copy(sites = sites) }
        startHomeLoad { loadHome() }
    }

    /** Match the TV home behavior: consume Back while loading and stop the active source request. */
    fun cancelHomeLoading(): Boolean {
        if (_state.value.phase != LoadPhase.Loading && homeLoadJob?.isActive != true) return false
        invalidateHomeLoad()
        _configurationReady.value = true
        _state.update {
            it.copy(
                phase = LoadPhase.Error,
                message = "首页加载已取消",
                listPhase = LoadPhase.Empty,
                listMessage = "",
                loadingMore = false,
                refreshing = false,
            )
        }
        return true
    }

    private fun startHomeLoad(block: suspend () -> Unit) {
        invalidateHomeLoad()
        homeLoadJob = viewModelScope.launch { block() }
    }

    private fun invalidateHomeLoad() {
        ++homeRequestId
        invalidateListRequests()
        homeRequestSourceKey?.let { source.cancelHomeRequests(it) }
        homeRequestSourceKey = null
        homeLoadJob?.cancel()
        homeLoadJob = null
    }

    /** 让旧列表请求失效，并释放属于旧列表的补页占用。 */
    private fun invalidateListRequests() {
        // 分区预览和分类列表共用一条请求通道（listMutex），先让用户这次请求插队
        pauseSections()
        ++listRequestId
        ++listGeneration
        loadingMore = false
        _state.value.sourceKey.takeIf { it.isNotEmpty() }?.let { source.cancelHomeRequests(it) }
        // 独立请求源也要中断；否则旧分类可能一直占着 listMutex 到超时，
        // 新分类看起来就像“切过去不能翻页”。
        val keys = LinkedHashSet<String>()
        _state.value.sourceKey.takeIf { it.isNotEmpty() }?.let(keys::add)
        folderSourceKey.takeIf { it.isNotEmpty() }?.let(keys::add)
        activeListSources.toList().forEach { requestSource ->
            keys.forEach(requestSource::cancelHomeRequests)
        }
        _state.update { if (it.loadingMore) it.copy(loadingMore = false) else it }
    }

    fun clearActionMessage() {
        _actionMessage.value = null
    }

    fun loadMore() {
        val snapshot = _state.value
        if (snapshot.phase != LoadPhase.Ready) return
        if (snapshot.selectedTypeId.isEmpty()) return
        if (folderId == null && snapshot.selectedTypeId == RECOMMEND_TYPE_ID) return
        if (snapshot.page >= snapshot.pageCount) return
        if (snapshot.loadingMore || loadingMore) return
        viewModelScope.launch { loadMoreInternal() }
    }

    private suspend fun loadHome() {
        _configurationReady.value = true
        val requestId = ++homeRequestId
        invalidateListRequests()
        val requestApiUrl = Hawk.get(HawkConfig.API_URL, "")
        loadedApiUrl = requestApiUrl
        // Results from the previous interface cannot enter this request's LiveData.
        val requestSource = SourceViewModel()
        source = requestSource

        val bean = ApiConfig.get().homeSourceBean
        homeRequestSourceKey = bean.key
        val sites = sitesOf()
        if (bean.key.isBlank()) {
            _state.update { it.copy(phase = LoadPhase.Error, message = "没有可用的首页源", sites = sites) }
            return
        }

        sortDataList = emptyList()
        declaredStyle = parseSourceStyle(bean.style)
        levelStack.clear()
        folderId = null
        folderSourceKey = ""
        recommend = emptyList()
        categoryCache.clear()
        sectionsJob?.cancel()
        sectionsJob = null
        sectionsSourceKey = ""
        _state.update {
            it.copy(
                phase = LoadPhase.Loading,
                message = "",
                sites = sites,
                sourceKey = bean.key,
                sourceName = bean.name,
                apiLogo = ApiConfig.get().logo.orEmpty(),
                sourceStyle = parseSourceStyle(bean.style),
                displayStyle = styleOf(bean.key),
                manualStyle = manualStyleOf(bean.key),
                classes = emptyList(),
                selectedTypeId = "",
                canGoBack = false,
                filters = emptyList(),
                selectedFilters = emptyMap(),
                showFilters = showFiltersOf(bean.key),
                items = emptyList(),
                recommend = emptyList(),
                sections = emptyMap(),
                listPhase = LoadPhase.Loading,
                listMessage = "",
                page = 1,
                pageCount = 1,
                loadingMore = false,
            )
        }

        requestSource.getSort(bean.key)
        val xml = requestSource.sortResult.awaitNext()
        if (requestId != homeRequestId || requestApiUrl != Hawk.get(HawkConfig.API_URL, "")) return

        if (xml == null) {
            _state.update { it.copy(phase = LoadPhase.Error, message = "首页接口没有返回数据") }
            return
        }

        sortDataList = DefaultConfig.adjustSort(bean.key, xml.classes?.sortList.orEmpty(), false)
        recommend = homeVideosOf(xml)

        // 有推荐数据但源没给推荐分类时补一个「精选」
        val classes = ArrayList<CategoryItem>(sortDataList.size + 1)
        if (recommend.isNotEmpty() && sortDataList.none { it.name == "推荐" || it.name == "精选" }) {
            classes.add(CategoryItem(RECOMMEND_TYPE_ID, "精选"))
        }
        sortDataList.forEach { classes.add(CategoryItem(it.id, it.name)) }

        if (classes.isEmpty()) {
            _state.update {
                it.copy(phase = LoadPhase.Empty, message = "这个源没有返回分类", listPhase = LoadPhase.Empty)
            }
            return
        }

        val first = classes.first().id
        val recommendItems = recommend.map(::toVodItem)
        _state.update { it.copy(phase = LoadPhase.Ready, classes = classes, selectedTypeId = first, recommend = recommendItems) }
        applyFilters(first)
        loadList(refresh = true)
    }

    /**
     * 分区首页：按分类顺序把每个分类的第一页拉下来做预览（主题用到 data.home.sections 时才调）。
     * 和分类列表共用缓存：拉过的分区再点进去秒开，点进去过的分类分区也直接用。
     * 一次一个请求（和分类列表共用互斥锁），拉到一个刷新一个，不用等全部完成。
     */
    fun ensureSections() {
        val snapshot = _state.value
        if (snapshot.phase != LoadPhase.Ready || snapshot.sourceKey.isEmpty()) return
        if (sectionsSourceKey == snapshot.sourceKey && sectionsJob?.isActive == true) return
        val pending = sortDataList.filter { sort ->
            !sort.name.orEmpty().startsWith("http") &&
                snapshot.sections[sort.id]?.phase.let { it == null || it == LoadPhase.Loading || it == LoadPhase.Error }
        }
        if (pending.isEmpty()) return
        sectionsSourceKey = snapshot.sourceKey
        val sourceKey = snapshot.sourceKey
        // 已经有内容的分区在重拉期间保持原样，没内容的显示加载中
        _state.update { s ->
            s.copy(sections = s.sections + pending.associate { sort ->
                val old = s.sections[sort.id]
                sort.id to if (old != null && old.items.isNotEmpty()) old else (old?.copy(phase = LoadPhase.Loading) ?: HomeSection(sort.id))
            })
        }
        sectionsJob = viewModelScope.launch {
            for (sort in pending) {
                if (_state.value.sourceKey != sourceKey) return@launch
                val cacheKey = cacheKeyOf(sort.id, emptyMap())
                val feed = categoryCache[cacheKey] ?: run {
                    val movie = try {
                        fetchList(sort, 1)
                    } catch (e: Throwable) {
                        android.util.Log.w("HomeVM", "section request failed", e)
                        null
                    }
                    if (_state.value.sourceKey != sourceKey) return@launch
                    movie?.let {
                        val page = loadedPageOf(if (it.page > 0) it.page else 0, 1)
                        val videos = it.videoList.orEmpty()
                        Feed(page, pageCountOf(it.pagecount, page, videos.isEmpty()), it.pagesize, videos, videos.size)
                            .also { f -> categoryCache[cacheKey] = f }
                    }
                }
                val items = feed?.videos.orEmpty().map(::toVodItem)
                val phase = when {
                    feed == null -> LoadPhase.Error
                    items.isEmpty() -> LoadPhase.Empty
                    else -> LoadPhase.Ready
                }
                _state.update { s ->
                    val old = s.sections[sort.id]
                    // 刷新失败时保留原来的内容
                    val next = if (feed == null && old != null && old.items.isNotEmpty()) old.copy(phase = LoadPhase.Ready)
                    else HomeSection(sort.id, items, phase)
                    s.copy(sections = s.sections + (sort.id to next))
                }
            }
        }
    }

    /** 拉当前层第一页或下一页；分类走 sortData，文件夹走条目自己的源 + id */
    private suspend fun loadList(refresh: Boolean, requestedPage: Int? = null) {
        val requestId = ++listRequestId
        try {
            loadListRequest(refresh, requestId, requestedPage)
        } finally {
            // 被后面的一次请求顶掉时交给那次收尾，别提前关掉新一代的转圈
            if (requestId == listRequestId) {
                _state.update { it.copy(refreshing = false) }
                resumeSections()
            }
        }
    }

    /** 用户的分类 / 筛选 / 刷新请求优先：分区预览先让路，用户请求结束后接着拉 */
    private fun pauseSections() {
        sectionsJob?.cancel()
        sectionsJob = null
    }

    private fun resumeSections() {
        if (_state.value.sections.isNotEmpty()) ensureSections()
    }

    private suspend fun loadListRequest(refresh: Boolean, requestId: Int, requestedPage: Int?) {
        // 旧请求不能在新分类已经开始加载后清空新分类的 state。
        if (requestId != listRequestId) return
        val currentFolder = folderId
        val typeId = _state.value.selectedTypeId

        // 下拉刷新：旧内容留在屏幕上转圈，新的一页到了再整体替换，不闪成空白
        val keepWhileRefreshing = refresh && _state.value.refreshing && _state.value.items.isNotEmpty() &&
            _state.value.listPhase == LoadPhase.Ready
        if (refresh && !keepWhileRefreshing) {
            _state.update {
                it.copy(
                    page = 1,
                    pageCount = 1,
                    listPhase = LoadPhase.Loading,
                    listMessage = "",
                    items = emptyList(),
                    // 条目样式只属于当前分类，切换分类时不能沿用上一分类的圆形状态。
                    sourceStyle = listStyle(emptyList()),
                )
            }
        }

        // 精选直接用首页带的推荐，没有分页
        if (currentFolder == null && typeId == RECOMMEND_TYPE_ID) {
            if (requestId != listRequestId) return
            val mapped = recommend.map(::toVodItem)
            _state.update {
                it.copy(
                    listPhase = if (mapped.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = mapped,
                    sourceStyle = listStyle(mapped),
                    page = 1,
                    pageCount = 1,
                )
            }
            return
        }

        val sortData = if (currentFolder == null) sortDataList.firstOrNull { it.id == typeId } else null
        if (currentFolder == null && sortData == null) {
            _state.update { it.copy(listPhase = LoadPhase.Error, listMessage = "这个分类已经不存在了") }
            return
        }

        val filters = selectedFiltersOf(sortData)
        val cacheKey = cacheKeyOf(typeId, filters)

        if (sortData != null && refresh && filters.isEmpty()) {
            val cached = categoryCache[cacheKey]
            if (cached != null) {
                if (requestId != listRequestId) return
                val mapped = cached.videos.map(::toVodItem)
                android.util.Log.i(
                    "HomeVM/list",
                    "cache hit type=$typeId page=${cached.page}/${cached.pageCount} videos=${mapped.size}",
                )
                _state.update {
                    it.copy(
                        listPhase = if (mapped.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                        items = mapped,
                        sourceStyle = listStyle(mapped),
                        page = cached.page,
                        pageCount = maxOf(cached.pageCount, 1),
                    )
                }
                // 缓存第一页本身不足一页时，直接补下一页，避免切回分类后要等滚动监听重新触发。
                val shouldFillCachedPage = cached.page == 1 &&
                    cached.limit in 1..MaxTrustedPageSize &&
                    cached.lastPageSize < cached.limit &&
                    cached.page < cached.pageCount
                if (shouldFillCachedPage) {
                    loadMoreInternal()
                }
                return
            }
        }

        // 补页使用调用方锁定的页码；不要先把 page 写进 state，再等请求回来。
        // 请求被取消/失败时，state 仍保持最后一页，下一次会重试正确的页码。
        val page = if (refresh) 1 else (requestedPage ?: _state.value.page)
        // 源里抛异常也算这一次请求失败，别把 listPhase 留在 Loading
        val movie = try {
            when {
                currentFolder != null -> fetchFolderList(folderSourceKey, currentFolder, page)
                sortData != null -> fetchList(sortData, page)
                else -> null
            }
        } catch (e: Throwable) {
            android.util.Log.w("HomeVM", "list request failed", e)
            null
        }
        if (requestId != listRequestId) return

        if (movie == null) {
            if (refresh && keepWhileRefreshing) {
                _actionMessage.value = "刷新失败，已保留原来的内容"
            } else if (refresh) {
                _state.update { it.copy(listPhase = LoadPhase.Error, listMessage = "分类内容加载失败") }
            } else {
                // 补页失败按到底处理，已经出来的条目留着
                _state.update {
                    it.copy(
                        listPhase = if (it.items.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                        pageCount = it.page,
                    )
                }
            }
            return
        }

        val loadedPage = loadedPageOf(if (movie.page > 0) movie.page else 0, page)
        val videos = movie.videoList.orEmpty()
        val feed = Feed(
            page = loadedPage,
            pageCount = pageCountOf(movie.pagecount, loadedPage, videos.isEmpty()),
            limit = movie.pagesize,
            videos = videos,
            lastPageSize = videos.size,
        )
        if (sortData != null && refresh && filters.isEmpty()) {
            categoryCache[cacheKey] = feed
            // 首页分区里有这个分类的话一起换成新的
            if (_state.value.sections.containsKey(typeId)) {
                val preview = feed.videos.map(::toVodItem)
                _state.update { s ->
                    s.copy(sections = s.sections + (typeId to HomeSection(typeId, preview, if (preview.isEmpty()) LoadPhase.Empty else LoadPhase.Ready)))
                }
            }
        }

        if (refresh) {
            val mapped = feed.videos.map(::toVodItem)
            _state.update {
                it.copy(
                    listPhase = if (feed.videos.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = mapped,
                    sourceStyle = listStyle(mapped),
                    page = feed.page,
                    pageCount = maxOf(feed.pageCount, 1),
                )
            }
            // 不满一屏又还有下一页时列表滚不动，主动补一页；limit 是假值时不补
            if (requestId == listRequestId && mapped.isNotEmpty() && feed.limit in 1..MaxTrustedPageSize &&
                feed.videos.size < feed.limit && feed.page < feed.pageCount
            ) {
                loadMoreInternal()
            }
        } else {
            val previous = _state.value.items
            val merged = mergeItems(previous, feed.videos.map(::toVodItem))
            android.util.Log.i(
                "HomeVM/list",
                "page merged type=$typeId page=${feed.page}/${feed.pageCount} previous=${previous.size} incoming=${feed.videos.size} total=${merged.size}",
            )
            if (sortData != null && filters.isEmpty()) {
                val cached = categoryCache[cacheKey]
                val cachedVideos = mergeVideos(cached?.videos.orEmpty(), feed.videos)
                categoryCache[cacheKey] = Feed(
                    page = feed.page,
                    pageCount = feed.pageCount,
                    limit = feed.limit.takeIf { it > 0 } ?: cached?.limit ?: 0,
                    videos = cachedVideos,
                    lastPageSize = feed.lastPageSize,
                )
            }
            _state.update {
                it.copy(
                    listPhase = if (merged.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = merged,
                    page = feed.page,
                    // 这一页没带新条目（源忽略 pg）也算到底，别一直翻
                    pageCount = if (merged.size == previous.size) feed.page else maxOf(feed.pageCount, 1),
                )
            }
        }
    }

    /** 精选没有分页：下拉时按当前站源重拉一次首页推荐 */
    private suspend fun reloadRecommend() {
        val requestId = ++listRequestId
        val bean = ApiConfig.get().homeSourceBean
        if (bean.key.isBlank()) {
            _state.update { it.copy(refreshing = false) }
            return
        }
        try {
            val requestSource = SourceViewModel()
            // 首页内容按站源缓存，不清掉就一直拿到上次那份
            SourceViewModel.clearSortCache(bean.key)
            requestSource.getSort(bean.key)
            val xml = withTimeoutOrNull(RequestTimeoutMs) { requestSource.sortResult.awaitNext() }
            if (requestId != listRequestId) return
            if (xml == null) {
                _actionMessage.value = "精选刷新失败"
                return
            }
            recommend = homeVideosOf(xml)
            val mapped = recommend.map(::toVodItem)
            _state.update {
                it.copy(
                    listPhase = if (mapped.isEmpty()) LoadPhase.Empty else LoadPhase.Ready,
                    items = mapped,
                    recommend = mapped,
                    sourceStyle = listStyle(mapped),
                    page = 1,
                    pageCount = 1,
                )
            }
        } finally {
            if (requestId == listRequestId) {
                _state.update { it.copy(refreshing = false) }
                resumeSections()
            }
        }
    }

    private suspend fun loadMoreInternal() {
        if (!loadMoreMutex.tryLock()) return
        try {
            if (loadingMore) return
            val generation = listGeneration
            val snapshot = _state.value
            if (snapshot.loadingMore || snapshot.page >= snapshot.pageCount) return
            val nextPage = snapshot.page + 1
            loadingMore = true
            _state.update { it.copy(loadingMore = true) }
            try {
                loadList(refresh = false, requestedPage = nextPage)
            } finally {
                if (generation == listGeneration) {
                    loadingMore = false
                    _state.update { it.copy(loadingMore = false) }
                }
            }
        } finally {
            loadMoreMutex.unlock()
        }
    }

    private suspend fun fetchList(sortData: MovieSort.SortData, page: Int): Movie? = listMutex.withLock {
        val requestSource = SourceViewModel()
        activeListSources += requestSource
        try {
            requestSource.listResult.request {
                withContext(Dispatchers.IO) { requestSource.getList(sortData, page) }
            }?.movie
        } finally {
            activeListSources -= requestSource
        }
    }

    /** 文件夹按条目自己的站源和 id 拉，不能拿首页分类的 sortData 去问 */
    private suspend fun fetchFolderList(sourceKey: String, id: String, page: Int): Movie? = listMutex.withLock {
        val requestSource = SourceViewModel()
        activeListSources += requestSource
        try {
            requestSource.listResult.request {
                withContext(Dispatchers.IO) { requestSource.getList(sourceKey, id, page, emptyMap()) }
            }?.movie
        } finally {
            activeListSources -= requestSource
        }
    }

    /** 先注册观察者再发请求，避免同步回调在 awaitNext 注册前丢失。 */
    private suspend fun <T> LiveData<T>.request(start: suspend () -> Unit): T? =
        withTimeoutOrNull(RequestTimeoutMs) {
            coroutineScope {
                val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                start()
                result.await()
            }
        }

    private fun applyFilters(typeId: String) {
        val sortData = sortDataList.firstOrNull { it.id == typeId }
        _state.update {
            it.copy(filters = filterGroupsOf(sortData), selectedFilters = selectedFiltersOf(sortData))
        }
    }

    /** 接口里给源配了 hide:1 的不进首页源列表；正在用的那个例外，不然弹窗里选不中当前源 */
    private fun sitesOf(): List<SiteItem> {
        val activeKey = ApiConfig.get().homeSourceBean.key
        return ApiConfig.get().getSwitchSourceBeanList()
            .filter { it.hide != 1 || it.key == activeKey }
            .map { SiteItem(it.key, it.name, it.isSearchable()) }
    }

    /** 空 id 不参与跨页去重 */
    private fun mergeItems(previous: List<VodItem>, incoming: List<VodItem>): List<VodItem> {
        val merged = ArrayList<VodItem>(previous.size + incoming.size)
        val seen = HashSet<String>(previous.size + incoming.size)
        for (item in previous) if (item.id.isEmpty() || seen.add(item.id)) merged.add(item)
        for (item in incoming) if (item.id.isEmpty() || seen.add(item.id)) merged.add(item)
        return merged
    }

    private fun mergeVideos(previous: List<Movie.Video>, incoming: List<Movie.Video>): List<Movie.Video> {
        val merged = ArrayList<Movie.Video>(previous.size + incoming.size)
        val seen = HashSet<String>(previous.size + incoming.size)
        for (video in previous) {
            val id = video.id.orEmpty()
            if (id.isEmpty() || seen.add(id)) merged.add(video)
        }
        for (video in incoming) {
            val id = video.id.orEmpty()
            if (id.isEmpty() || seen.add(id)) merged.add(video)
        }
        return merged
    }

    private fun selectedFiltersOf(sortData: MovieSort.SortData?): Map<String, String> {
        val raw = sortData?.filterSelect ?: return emptyMap()
        val out = HashMap<String, String>()
        raw.forEach { (key, value) -> if (!value.isNullOrEmpty()) out[key] = value }
        return out
    }

    private fun filterGroupsOf(sortData: MovieSort.SortData?): List<FilterGroup> {
        // 部分源会给出重复的筛选 key（如 cate_id），Compose 的 key 会崩；同 key 合并选项
        val merged = LinkedHashMap<String, FilterGroup>()
        sortData?.filters.orEmpty().forEach { filter ->
            val key = filter.key.orEmpty()
            if (key.isEmpty()) return@forEach
            val options = filter.values.orEmpty()
                .map { (name, value) -> FilterOption(name, value) }
                .distinctBy { it.value }
            val existing = merged[key]
            merged[key] = if (existing == null) {
                FilterGroup(key, filter.name.orEmpty(), options)
            } else {
                existing.copy(
                    name = existing.name.ifEmpty { filter.name.orEmpty() },
                    options = (existing.options + options).distinctBy { it.value },
                )
            }
        }
        return merged.values.toList()
    }

    private fun cacheKeyOf(typeId: String, filters: Map<String, String>): String =
        if (filters.isEmpty()) typeId else "$typeId:${filters.toSortedMap()}"

    private fun homeVideosOf(xml: AbsSortXml): List<Movie.Video> {
        val merged = ArrayList<Movie.Video>()
        xml.videoList?.let(merged::addAll)
        xml.list?.videoList?.let(merged::addAll)
        return merged.distinctBy { it.id }
    }

    private fun toVodItem(video: Movie.Video): VodItem {
        val id = video.id.orEmpty()
        return VodItem(
            id = id,
            name = video.name.orEmpty(),
            pic = video.pic.orEmpty(),
            note = video.note.orEmpty(),
            year = video.year,
            type = video.type.orEmpty(),
            area = video.area.orEmpty(),
            sourceKey = video.sourceKey.orEmpty().ifEmpty { _state.value.sourceKey },
            tag = video.tag.orEmpty(),
            yearText = video.yearText.orEmpty(),
            action = video.action,
            style = parseSourceStyle(video.style),
        )
    }

    /** 按当前分类读取 class.style；条目 style 只作为该分类的兜底。 */
    private fun categoryStyle(typeId: String, items: List<VodItem> = emptyList()): VodStyle? {
        val raw = sortDataList.firstOrNull { it.id == typeId }?.style
        return parseSourceStyle(raw) ?: items.firstOrNull { it.style != null }?.style
    }

    /** 当前层的样式按三级取：首条目 style → 站源 style → 分类 style；不吃上一层文件夹的样式 */
    private fun listStyle(items: List<VodItem>): VodStyle? =
        items.firstOrNull()?.style
            ?: declaredStyle
            ?: categoryStyle(_state.value.selectedTypeId, items)

    private fun showFiltersKey(sourceKey: String) = "t4ProShowFilters_$sourceKey"

    private fun displayStyleKey(sourceKey: String) = "t4ProDisplayStyle_" + sourceKey
    private fun styleOf(sourceKey: String): ListDisplayStyle =
        ListDisplayStyle.of(Hawk.get(displayStyleKey(sourceKey), "grid"))
    /** 该站源有没有手动切过样式（没切过就让源声明的 style 生效） */
    private fun manualStyleOf(sourceKey: String): Boolean = Hawk.contains(displayStyleKey(sourceKey))

    /** 站源声明可能是 {"type":"rect","ratio":1.33} 也可能直接是 "list"。圆形默认正方形。 */
    private fun parseSourceStyle(raw: String?): VodStyle? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (!text.startsWith("{")) {
            val type = if (text.equals("circle", true)) "oval" else text.lowercase()
            return VodStyle(type, if (type == "oval") 1f else 0f)
        }
        return runCatching {
            val obj = JsonParser.parseString(text).asJsonObject
            var type = obj.get("type")?.asString?.lowercase().orEmpty()
            val circle = obj.get("circle")?.asInt == 1
            val land = obj.get("land")?.asInt == 1
            if (type.equals("circle", true)) type = "oval"
            if (type.isEmpty() && circle) type = "oval"
            if (type.isEmpty()) type = "rect"
            val ratio = obj.get("ratio")?.asFloat?.takeIf { it > 0f }
                ?: when {
                    type == "oval" -> 1f
                    land -> 1.33f
                    else -> 0f
                }
            VodStyle(type, ratio)
        }.getOrNull()
    }

    /** 筛选默认展开，展开状态按站源记住 */
    private fun showFiltersOf(sourceKey: String): Boolean =
        Hawk.get<Boolean>(showFiltersKey(sourceKey), true) ?: true

    /** 先 loadConfig，再 loadJar，都完成才能拉首页 */
    private suspend fun initConfig(activity: Activity, useCache: Boolean): Boolean {
        // NodeJS 接口（index.js.md5）：站点由 node 服务 /config 提供，不走 TVBox 配置解析
        val apiUrl = Hawk.get(HawkConfig.API_URL, "")
        if (com.github.tvbox.osc.mobile.node.NodeJsApiStore.isNodeUrl(apiUrl)) {
            com.github.tvbox.osc.mobile.node.NodeJsApiStore.setActive(apiUrl)
            // 上次成功的站点先铺出来，node 启动期间首页不空白
            val cached = com.github.tvbox.osc.mobile.node.NodeJsSpiderService.applyCachedSites(activity)
            return try {
                initError = null
                val count = if (useCache) {
                    com.github.tvbox.osc.mobile.node.NodeJsSpiderService.fetchAndMergeSites(activity)
                } else {
                    com.github.tvbox.osc.mobile.node.NodeJsSpiderService.refreshConfig(activity)
                }
                if (count > 0) {
                    com.github.tvbox.osc.mobile.node.NodeJsApiStore.preferredSource()
                        ?.let { ApiConfig.get().setSourceBean(it) }
                }
                count > 0
            } catch (e: Throwable) {
                android.util.Log.w("HomeVM", "node init failed", e)
                initError = e.message
                if (cached > 0) {
                    _actionMessage.value = "Node 服务未就绪，已显示缓存站点"
                    true
                } else {
                    false
                }
            }
        }
        if (!loadConfig(activity, useCache)) return false
        val spider = ApiConfig.get().spider.orEmpty()
        if (spider.isEmpty()) return true
        loadJar(useCache, spider)
        return true
    }

    private suspend fun loadConfig(activity: Activity, useCache: Boolean): Boolean =
        suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadConfig(useCache, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    initError = msg
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) = Unit
            }, activity)
        }

    /** jar 加载失败也继续 */
    private suspend fun loadJar(useCache: Boolean, spider: String): Boolean =
        suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadJar(useCache, spider, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) {
                    if (msg.isNotBlank()) _actionMessage.value = msg
                }
            })
        }

    private companion object {
        /** 分类请求的最长等待：源不回包时放掉互斥锁，别把后面所有分类一起卡住 */
        const val RequestTimeoutMs = 30_000L
    }
}
