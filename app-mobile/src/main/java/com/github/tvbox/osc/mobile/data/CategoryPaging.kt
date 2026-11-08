package com.github.tvbox.osc.mobile.data

/** 单源总页数上限，超过的按未知处理 */
private const val MaxTrustedPageCount = 9_999

/** 单页条数上限，源常把 limit 报成 2147483647 */
internal const val MaxTrustedPageSize = 1_000

/** 源常把不确定的总页数报成 2147483647，翻页只认已拿到的页和合理上限；空页就是到底 */
internal fun pageCountOf(raw: Int, page: Int, pageEmpty: Boolean): Int {
    if (pageEmpty) return page
    return raw.coerceIn(page, maxOf(page, MaxTrustedPageCount))
}

/** 有的源不管请求第几页，回显的 page 永远是 1；页码以请求为准，取两者较大值 */
internal fun loadedPageOf(echoed: Int, requested: Int): Int = maxOf(echoed, requested)
