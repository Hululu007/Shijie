package com.github.tvbox.osc.mobile.ui.library

// 取自上游 b04609c7 的 LibraryPosterStyle.kt（本仓没有该文件的其余成员，只保留展示名清洗这一段，
// 供 FavoriteRenameDialog 预填与重命名后的显示使用）。

private val HtmlTag = Regex("""<[^>]*>""")
private val SizePrefix = Regex("""^\s*[\[【(（]\s*\d+(?:\.\d+)?\s*(?:KB|MB|GB|TB)\s*[\]】)）]\s*""", RegexOption.IGNORE_CASE)
private val MediaExtension = Regex("""\.(?:mp4|mkv|avi|mov|m2ts|ts|wmv|flv|rmvb|webm|iso)\s*$""", RegexOption.IGNORE_CASE)
private val FileTechnical = Regex(
    """(?<![A-Za-z0-9])(?:4K|8K|1080P?|2160P?|720P?|480P?|HDR10?\+?|DV|DoVi|WEB[.\- ]?DL|WEBRip|Blu[.\- ]?Ray|BDRip|HDRip|HDTV|DVDRip|REMUX|H\.?264|H\.?265|x264|x265|HEVC|AVC|10\s?bit|AAC(?:2\.0)?|DTS(?:HD)?|DDP?(?:5\.1)?|Atmos)(?![A-Za-z0-9])""",
    RegexOption.IGNORE_CASE,
)
private val BracketGroup = Regex("""[\[【][^\]】]*[\]】]""")
private val Spaces = Regex("""\s+""")

/**
 * 展示用的片名清洗：先还原 HTML，再处理网盘文件名。
 * 「[26.68GB] Spider-Man.No.Way.Home.2.2021.1080p.WEB-DL.mp4」→「Spider-Man No Way Home 2 2021」。
 * 普通片名保持原样。
 */
internal fun libraryDisplayTitle(raw: String?): String {
    val cleaned = raw.orEmpty()
        .replace(HtmlTag, "")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .trim()
    if (cleaned.isEmpty()) return ""

    var text = cleaned.replace(SizePrefix, "")
    val fileLike = MediaExtension.containsMatchIn(text) ||
        FileTechnical.containsMatchIn(text) ||
        text.count { it == '.' } >= 3 ||
        text.count { it == '_' } >= 2
    if (!fileLike) return cleaned

    text = text.replace(MediaExtension, "")
    FileTechnical.find(text)?.let { if (it.range.first >= 2) text = text.substring(0, it.range.first) }
    text = text.replace(BracketGroup, " ").replace('.', ' ').replace('_', ' ')
    text = text.replace(Spaces, " ").trim()
    text = text.trim(' ', '.', '…', '·', '-', '—', '_')
    return text.ifBlank { cleaned }
}
