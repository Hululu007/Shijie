package com.github.tvbox.osc.mobile.extension

import org.json.JSONObject

/** Optional Douban metadata supplied by an installed extension. */
interface DoubanDataSource {
    val userAgent: String
    suspend fun search(keyword: String, year: String?, isMovie: Boolean?, limit: Int): JSONObject
    suspend fun subject(id: String, type: String?): JSONObject
    suspend fun trailers(id: String, type: String?): JSONObject
}
