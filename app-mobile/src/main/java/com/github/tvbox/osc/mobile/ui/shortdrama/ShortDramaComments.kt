package com.github.tvbox.osc.mobile.ui.shortdrama

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.shortdrama.DramaDetail
import com.github.tvbox.osc.mobile.data.shortdrama.DramaEpisode
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Year

/** Episode-specific source comments. No write/like endpoint is implied by the read protocol. */
@Composable
fun ShortDramaCommentSheet(detail: DramaDetail, episode: DramaEpisode, onDismiss: () -> Unit) {
    key(detail.item.sourceKey, detail.item.id, episode.url) {
        DramaCommentsContent(detail, episode, onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DramaCommentsContent(detail: DramaDetail, episode: DramaEpisode, onDismiss: () -> Unit) {
    val sourceKey = detail.item.sourceKey
    val id = detail.item.id
    val ids = remember(id, episode.url) { listOf(id) + episode.url.trim().takeIf { it.isNotEmpty() }.let { if (it == null) emptyList() else listOf(it) } }
    var comments by remember { mutableStateOf(emptyList<JSONObject>()) }
    var page by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var image by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    val context = LocalContext.current
    val palette = dramaSheetPalette()
    val background = palette.background
    val foreground = palette.text
    val secondary = palette.secondary
    val divider = palette.divider
    fun load(first: Boolean) {
        if (!first && (loading || loadingMore || !hasMore)) return
        if (first) loading = true else loadingMore = true
        error = ""
        scope.launch {
            try {
                val requestedPage = if (first) 1 else page + 1
                val result = ShortDramaRepository.comments(sourceKey, ids, requestedPage)
                val incoming = when { result.optJSONArray("list") != null -> result.rows("list"); result.optJSONArray("comments") != null -> result.rows("comments"); else -> result.rows("items") }
                val known = if (first) mutableSetOf() else comments.map { it.stableId() }.toMutableSet()
                val fresh = incoming.filter { known.add(it.stableId()) }
                comments = if (first) fresh else comments + fresh
                page = maxOf(requestedPage, result.optInt("page", requestedPage))
                total = if (first) result.optInt("total", comments.size) else maxOf(total, result.optInt("total", comments.size))
                hasMore = when {
                    result.has("hasMore") -> result.optBoolean("hasMore")
                    result.has("has_more") -> result.optBoolean("has_more")
                    result.has("pageCount") -> page < result.optInt("pageCount")
                    result.has("pagecount") -> page < result.optInt("pagecount")
                    else -> false
                } && incoming.isNotEmpty() && fresh.isNotEmpty()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = e.message?.removePrefix("Exception:")?.trim().orEmpty().ifEmpty { "评论加载失败" }
            } finally { loading = false; loadingMore = false }
        }
    }
    LaunchedEffect(Unit) { load(true) }
    LaunchedEffect(comments.size, loading, loadingMore, hasMore, error) {
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.distinctUntilChanged().collect { last ->
            if (last >= comments.size - 3 && error.isEmpty()) load(false)
        }
    }
    BaseThemeOverlay {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = background,
        contentColor = foreground,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(Modifier.fillMaxWidth().height(com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(.72f))) {
            Box(Modifier.fillMaxWidth().height(50.dp), contentAlignment = Alignment.Center) {
                Text(if (total > 0) "${dramaDetailCount(total)} 条评论" else "评论", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
                    IconButton(onClick = { ShortDramaRepository.invalidateComments(sourceKey, id); load(true) }, enabled = !loading && !loadingMore) {
                        Icon(Icons.Rounded.Refresh, "刷新评论", Modifier.size(20.dp), tint = secondary)
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭评论", Modifier.size(22.dp), tint = foreground) }
                }
            }
            HorizontalDivider(thickness = .5.dp, color = divider)
            if (loading) Column(Modifier.fillMaxSize().padding(16.dp).dramaPulse(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                repeat(5) {
                    Row {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(palette.fill))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.fillMaxWidth(.3f).height(11.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                            Box(Modifier.fillMaxWidth(.9f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                            Box(Modifier.fillMaxWidth(.6f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(palette.fill))
                        }
                    }
                }
            }
            else if (comments.isEmpty()) Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.ChatBubbleOutline, null, Modifier.size(40.dp), tint = palette.tertiary)
                Spacer(Modifier.height(12.dp))
                Text(error.ifEmpty { "还没有评论，暂时安静" }, color = secondary, fontSize = 14.sp)
                if (error.isNotEmpty()) { Spacer(Modifier.height(14.dp)); DramaOutlineButton("重试", palette.accent, { load(true) }) }
            }
            else LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(16.dp, 14.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                itemsIndexed(comments, key = { index, comment -> "${comment.stableId()}_$index" }) { _, comment ->
                    DramaCommentRow(comment, secondary, divider, 0, { image = it }) {
                        Toast.makeText(context, "该源暂不支持发表评论", Toast.LENGTH_SHORT).show()
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            loadingMore -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = palette.accent, trackColor = palette.fill)
                            error.isNotEmpty() -> { Text(error, fontSize = 12.sp, color = secondary); Spacer(Modifier.height(10.dp)); DramaOutlineButton("重试", palette.accent, { load(false) }) }
                            !hasMore -> Text("没有更多评论了", fontSize = 12.sp, color = palette.tertiary)
                        }
                    }
                }
            }
        }
    }
    }
    image?.let { url -> Dialog(onDismissRequest = { image = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AsyncImage(rememberPicModel(url), "评论图片", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            IconButton(onClick = { image = null }, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding()) { Icon(Icons.Rounded.Close, "关闭图片", tint = Color.White) }
        }
    } }
}

@Composable
private fun DramaCommentRow(comment: JSONObject, secondary: Color, divider: Color, depth: Int, onImage: (String) -> Unit, onReply: () -> Unit) {
    var expanded by remember(comment.stableId()) { mutableStateOf(false) }
    val author = comment.optJSONObject("author") ?: JSONObject()
    val replies = comment.rows("replies")
    val name = author.text("name").ifEmpty { comment.text("authorName") }.ifEmpty { "匿名用户" }
    val avatar = author.text("avatar").ifEmpty { comment.text("authorAvatar") }
    val replyTo = comment.optJSONObject("replyTo")?.text("name").orEmpty()
    val body = comment.text("content")
    Row(verticalAlignment = Alignment.Top) {
        CommentAvatar(avatar, if (depth == 0) 36.dp else 26.dp, secondary)
        Spacer(Modifier.width(if (depth == 0) 10.dp else 8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = secondary, fontSize = if (depth == 0) 13.sp else 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(if (depth == 0) 4.dp else 2.dp))
            SelectionContainer {
                Text(if (replyTo.isNotEmpty()) "回复 @$replyTo：$body" else body,
                    fontSize = if (depth == 0) 15.sp else 14.sp, lineHeight = if (depth == 0) 21.sp else 19.sp)
            }
            // Some comment implementations additionally declare images; text-only sources retain the original layout.
            val images = comment.optJSONArray("images")?.let { array -> (0 until array.length()).mapNotNull { i ->
                when (val value = array.opt(i)) { is String -> value.takeIf { it.isNotEmpty() }; is JSONObject -> value.text("url").takeIf { it.isNotEmpty() }; else -> null }
            } }.orEmpty()
            if (images.isNotEmpty()) LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(images) { _, url -> AsyncImage(rememberPicModel(url), "评论图片", modifier = Modifier.size(88.dp).clip(RoundedCornerShape(6.dp)).clickable { onImage(url) }, contentScale = ContentScale.Crop) }
            }
            Spacer(Modifier.height(if (depth == 0) 6.dp else 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(commentDate(comment.text("timeText")), fontSize = if (depth == 0) 12.sp else 11.5.sp, color = secondary)
                if (depth == 0) Text("回复", Modifier.padding(start = 16.dp).clickable(onClick = onReply), fontSize = 12.sp, color = secondary, fontWeight = FontWeight.Medium)
            }
            if (replies.isNotEmpty() && depth < 5) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.clickable { expanded = !expanded }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(18.dp).height(1.dp).background(divider))
                    Spacer(Modifier.width(8.dp))
                    Text(if (expanded) "收起" else "展开${maxOf(comment.optInt("replyCount"), replies.size)}条回复", fontSize = 12.5.sp, color = secondary)
                    Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = secondary)
                }
                if (expanded) {
                    Spacer(Modifier.height(4.dp))
                    replies.forEachIndexed { index, reply -> key("${reply.stableId()}_$index") {
                        DramaCommentRow(reply, secondary, divider, depth + 1, onImage, onReply)
                        Spacer(Modifier.height(12.dp))
                    } }
                }
            }
        }
        if (depth == 0) {
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.FavoriteBorder, null, Modifier.size(18.dp), tint = secondary)
                val likes = comment.optInt("likeCount")
                if (likes > 0) { Spacer(Modifier.height(3.dp)); Text(dramaDetailCount(likes), fontSize = 11.sp, color = secondary) }
            }
        }
    }
}

@Composable
private fun CommentAvatar(url: String, size: Dp, tint: Color) {
    Box(Modifier.size(size).clip(CircleShape).background(tint.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Person, null, Modifier.size(size * .6f), tint = tint)
        if (url.isNotEmpty()) AsyncImage(rememberPicModel(url), null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

private fun commentDate(value: String): String {
    val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(value.trim()) ?: return value
    val (year, month, day) = match.destructured
    return if (year == Year.now().value.toString()) "$month-$day" else "$year-$month-$day"
}
