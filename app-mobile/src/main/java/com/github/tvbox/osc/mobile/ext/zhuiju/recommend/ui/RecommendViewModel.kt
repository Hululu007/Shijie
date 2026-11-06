package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.DoubanHotApi
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.DoubanHotMapper
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 推荐页状态（PeekPro AutomaticKeepAliveClientMixin 的等价物）：
 * 数据放在 ViewModel 里，切 Tab / 进详情回来不重新加载渲染。
 */
class RecommendViewModel : ViewModel() {

    var bannerItems by mutableStateOf<List<RecommendItem>>(emptyList())
        private set
    var bannerLoading by mutableStateOf(true)
        private set
    var bannerIndex by mutableIntStateOf(0)
    var hotError by mutableStateOf("")
        private set
    var sectionItems by mutableStateOf<Map<String, List<RecommendItem>>>(emptyMap())
        private set

    private var loadJob: Job? = null

    /** 8s 自动轮换 + 手动切换（PeekPro _bannerTimer/_setBannerIndex）：在 VM 里读自己的最新 index，避免闭包捕获旧值 */
    fun nextBanner() {
        val size = bannerItems.size
        if (size > 1) bannerIndex = (bannerIndex + 1) % size
    }

    fun prevBanner() {
        val size = bannerItems.size
        if (size > 1) bannerIndex = (bannerIndex - 1 + size) % size
    }

    fun loadAll(force: Boolean = false) {
        // 已有数据且非强制刷新：切回页面不重拉（对应 KeepAlive）
        if (!force && (loadJob?.isActive == true || bannerItems.isNotEmpty())) return
        loadJob = viewModelScope.launch {
            bannerLoading = true
            hotError = ""
            if (!DoubanHotApi.available) {
                bannerItems = emptyList()
                sectionItems = emptyMap()
                hotError = "高级配置里还没填豆瓣剧评服务地址"
                bannerLoading = false
                return@launch
            }
            // 轮播先拿，第一屏先出来
            val tvHot = DoubanHotApi.fetch(DoubanHotApi.tvHot, count = 6, logoCount = 6)
            bannerItems = DoubanHotMapper.mapAll(tvHot?.items.orEmpty(), withLogo = true)
            bannerLoading = false
            // 分区分批取，一批到了就填一批，避免几十个上游请求同时打过去
            val bannerKeys = bannerItems.flatMap { listOf(it.id, "${it.title}|${it.year.orEmpty()}") }.toSet()
            var loadedCount = if (tvHot != null) 1 else 0
            DoubanHotApi.sectionDefs.chunked(3).forEach { batch ->
                val pages = batch.map { DoubanHotApi.fetch(it.collection, count = 12) }
                batch.forEachIndexed { index, def ->
                    val page = pages.getOrNull(index) ?: return@forEachIndexed
                    loadedCount++
                    val mapped = DoubanHotMapper.mapAll(page.items).filter { item ->
                        !bannerKeys.contains(item.id) && !bannerKeys.contains("${item.title}|${item.year.orEmpty()}")
                    }
                    sectionItems = sectionItems + (def.collection to mapped)
                }
            }
            if (loadedCount == 0) {
                hotError = "豆瓣服务连不上，或服务端还没更新（热播榜要 /hot 接口）"
            }
        }
    }
}
