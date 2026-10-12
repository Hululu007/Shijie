package com.github.tvbox.osc.mobile.data

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.AbsSortXml
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.MovieSort
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface HomeState {
    data object Loading : HomeState
    data object NeedApi : HomeState
    data class Error(val message: String) : HomeState

    data class Ready(
        val sourceName: String,
        val categories: List<MovieSort.SortData>,
        val videos: List<Movie.Video>,
    ) : HomeState
}

class HomeViewModel : ViewModel() {

    private val source = SourceViewModel()

    private val _state = MutableStateFlow<HomeState>(HomeState.Loading)
    val state: StateFlow<HomeState> = _state.asStateFlow()

    private val _sites = MutableStateFlow<List<SourceBean>>(emptyList())
    val sites: StateFlow<List<SourceBean>> = _sites.asStateFlow()

    private val _activeKey = MutableStateFlow("")
    val activeKey: StateFlow<String> = _activeKey.asStateFlow()

    /** force 为真时重新拉取接口配置 */
    fun load(activity: Activity, force: Boolean = false) {
        viewModelScope.launch {
            _state.value = HomeState.Loading

            if (Hawk.get(HawkConfig.API_URL, "").isBlank()) {
                _state.value = HomeState.NeedApi
                return@launch
            }
            if (force || ApiConfig.get().sourceBeanList.isEmpty()) {
                if (!initConfig(activity, useCache = !force)) {
                    _state.value = HomeState.Error("接口加载失败，检查地址或网络")
                    return@launch
                }
            }
            refreshSites()
            val home = ApiConfig.get().homeSourceBean
            if (home == null) {
                _state.value = HomeState.Error("没有可用的首页源")
                return@launch
            }
            loadSort(home.key, home.name)
        }
    }

    /** 切换首页站源 */
    fun switchSite(bean: SourceBean) {
        viewModelScope.launch {
            _state.value = HomeState.Loading
            ApiConfig.get().setSourceBean(bean)
            _activeKey.value = bean.key
            loadSort(bean.key, bean.name)
        }
    }

    private suspend fun loadSort(key: String, name: String) {
        source.getSort(key)
        _state.value = source.sortResult.awaitValue().toReady(name)
    }

    private fun refreshSites() {
        _sites.value = ApiConfig.get().switchSourceBeanList
        _activeKey.value = ApiConfig.get().homeSourceBean?.key.orEmpty()
    }

    /** 对应 TV 端 initData：先 loadConfig，再 loadJar，都完成才能拉首页 */
    private suspend fun initConfig(activity: Activity, useCache: Boolean): Boolean {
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
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) = Unit
            }, activity)
        }

    /** jar 加载失败也继续，与 TV 端一致 */
    private suspend fun loadJar(useCache: Boolean, spider: String): Boolean =
        suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadJar(useCache, spider, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) = Unit
            })
        }
}

/** 首页视频可能在顶层 videoList 或 list.videoList，两边都取 */
private fun AbsSortXml.toReady(sourceName: String): HomeState.Ready {
    val merged = ArrayList<Movie.Video>()
    videoList?.let { merged.addAll(it) }
    list?.videoList?.let { merged.addAll(it) }
    return HomeState.Ready(
        sourceName = sourceName,
        categories = classes?.sortList.orEmpty(),
        videos = merged.distinctBy { it.id },
    )
}