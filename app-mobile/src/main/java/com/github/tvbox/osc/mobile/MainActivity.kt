package com.github.tvbox.osc.mobile

import android.graphics.Color
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.base.MediaInfoProvider
import com.github.tvbox.osc.mobile.ui.KoreplayApp
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.util.AppManager
import com.google.gson.JsonObject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * spider 的弹幕自动匹配（wexautodanmu）通过本地代理的 /media 接口反向查询
 * 壳子当前播放的片名/集数（TV 端 DetailActivity 同款实现）。
 * 不实现 MediaInfoProvider、不注册 AppManager，接口的弹幕匹配就拿不到
 * 上下文、永远返回空。
 */
class MainActivity : ComponentActivity(), MediaInfoProvider, me.jessyan.autosize.internal.CancelAdapt {

    companion object {
        private val _externalScriptUris = MutableSharedFlow<List<Uri>>(
            replay = 1,
            extraBufferCapacity = 8,
        )
        val externalScriptUris = _externalScriptUris.asSharedFlow()
    }

    /** Compose 的虚拟详情页承接 TV 独立 DetailActivity 的 finish 语义。 */
    internal var onSpiderFinish: (() -> Boolean)? = null

    /**
     * 主题字号倍率写进资源配置，弹窗/底部面板等独立窗口也能吃到。
     *
     * 密度：core 带进来的 AutoSize（TV 端屏幕适配用）会把「当前屏宽」硬换算成 360dp，横屏启动或
     * 转屏后回到前台时整屏只剩 360dp 宽、控件放大好几倍。移动端实现
     * [me.jessyan.autosize.internal.CancelAdapt] 退出 AutoSize，密度改由 Compose 根节点按短边计算
     * （见 KoreplayTheme 的 adaptiveDensity），转屏、折叠屏展开都实时跟随。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val factor = ThemeState.config.value.fontScale.factor
        ThemeState.appliedFontFactor = factor
        if (factor != 1f) {
            applyOverrideConfiguration(
                Configuration().apply { fontScale = newBase.resources.configuration.fontScale * factor },
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        publishExternalScriptIntent(intent)
        // Compose installs its own callbacks after this one. This callback is the
        // fallback for a back press at the root screen, where finishing is valid.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishFromUserBack()
            }
        })
        // /media 等本地代理回调靠 AppManager.currentActivity() 找到宿主 Activity
        AppManager.getInstance().addActivity(this)
        com.github.tvbox.osc.mobile.ui.player.PipController.attach(this)
        setContent {
            KoreplayApp(onDecline = { finishFromUserBack() })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        publishExternalScriptIntent(intent)
    }

    private fun publishExternalScriptIntent(intent: Intent) {
        val uris = ArrayList<Uri>()
        val scriptMime = intent.type?.lowercase()?.let {
            it == "text/x-python" || it == "text/javascript" ||
                it == "application/javascript" || it == "application/x-javascript"
        } == true
        intent.data?.let { if (scriptMime || isScriptUri(it)) uris += it }
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (stream != null && (scriptMime || isScriptUri(stream))) uris += stream
        val clipData: ClipData? = intent.clipData
        if (clipData != null) {
            for (index in 0 until clipData.itemCount) {
                clipData.getItemAt(index).uri?.let { if (scriptMime || isScriptUri(it)) uris += it }
            }
        }
        if (uris.isNotEmpty()) _externalScriptUris.tryEmit(uris.distinct())
    }

    private fun isScriptUri(uri: Uri): Boolean {
        val path = uri.path.orEmpty().lowercase()
        return path.endsWith(".py") || path.endsWith(".js")
    }

    /** 自动画中画（Android 12 以下）：回桌面、切应用时进入小窗 */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        com.github.tvbox.osc.mobile.ui.player.PipController.onUserLeaveHint(this)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        com.github.tvbox.osc.mobile.ui.player.PipController.onModeChanged(isInPictureInPictureMode)
    }

    override fun onDestroy() {
        onSpiderFinish = null
        com.github.tvbox.osc.mobile.ui.player.PipController.detach(this)
        AppManager.getInstance().finishActivity(this)
        super.onDestroy()
    }

    /** 配置类 spider 会先关闭详情宿主，再在首页显示弹窗。 */
    override fun finish() {
        runOnUiThread {
            if (onSpiderFinish?.invoke() == true) {
                android.util.Log.i("MobileVodClick", "finish=consumed-by-virtual-detail")
            } else {
                // 唯一 Activity 不能像 TV 的独立 DetailActivity 那样直接销毁。
                android.util.Log.w("MainActivity", "Blocked unexpected finish() call without virtual detail")
            }
        }
    }

    internal fun finishFromUserBack() {
        super.finish()
    }

    override fun getMediaInfo(): JsonObject = runCatching {
        val info = JsonObject()
        val vodInfo = App.getInstance().vodInfo
        info.addProperty("state", 3)
        info.addProperty("title", vodInfo?.name.orEmpty())
        val series = vodInfo?.seriesMap?.get(vodInfo.playFlag)
            ?.firstOrNull { it.selected }
            ?: vodInfo?.seriesMap?.values?.firstOrNull()?.firstOrNull()
        info.addProperty("artist", series?.name.orEmpty())
        info.addProperty("artwork", vodInfo?.pic.orEmpty())
        info
    }.getOrDefault(JsonObject())
}
