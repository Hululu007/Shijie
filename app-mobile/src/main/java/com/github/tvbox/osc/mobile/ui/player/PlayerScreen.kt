package com.github.tvbox.osc.mobile.ui.player

import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.util.PlayerHelper
import org.json.JSONObject
import com.github.tvbox.osc.player.MyVideoView

/** 最小播放页：doikki VideoView + core 的播放器配置，解析过的直链直接播 */
@Composable
fun PlayerScreen(request: PlayRequest, onBack: () -> Unit) {
    val context = LocalContext.current
    val videoView = remember(request.url) {
        MyVideoView(context).apply {
            PlayerHelper.updateCfg(this, JSONObject())
            keepScreenOn = true
            setUrl(request.url, request.headers)
            start()
        }
    }

    BackHandler { onBack() }

    DisposableEffect(request.url) {
        onDispose { videoView.release() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(factory = { videoView }, modifier = Modifier.fillMaxSize())
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.35f)),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = Color.White,
            )
        }
    }
}
