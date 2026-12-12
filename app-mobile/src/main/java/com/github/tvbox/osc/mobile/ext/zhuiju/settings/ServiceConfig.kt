package com.github.tvbox.osc.mobile.ext.zhuiju.settings

import com.orhanobut.hawk.Hawk

/**
 * 追剧扩展已不再依赖任何自建服务：豆瓣剧评由 DoubanLocal 本机直连，追更走 Trakt + TMDB。
 * 这里只负责清掉旧版本留下的配置（原豆瓣剧评服务地址），启动时调用一次即可。
 */
object ServiceConfig {

    /** 旧版「豆瓣剧评服务地址」，已废弃 */
    private const val LEGACY_KEY_DOUBAN_REVIEW_BASE = "douban_review_service_base"

    /** 删除废弃的配置项；键不存在时无副作用，可重复调用 */
    fun purgeLegacy() {
        runCatching {
            if (Hawk.contains(LEGACY_KEY_DOUBAN_REVIEW_BASE)) Hawk.delete(LEGACY_KEY_DOUBAN_REVIEW_BASE)
        }
    }
}
