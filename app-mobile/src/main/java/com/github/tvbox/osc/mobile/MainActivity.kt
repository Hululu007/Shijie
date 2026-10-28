package com.github.tvbox.osc.mobile

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.base.MediaInfoProvider
import com.github.tvbox.osc.mobile.ui.KoreplayApp
import com.github.tvbox.osc.util.AppManager
import com.google.gson.JsonObject

/**
 * spider 的弹幕自动匹配（wexautodanmu）通过本地代理的 /media 接口反向查询
 * 壳子当前播放的片名/集数（TV 端 DetailActivity 同款实现）。
 * 不实现 MediaInfoProvider、不注册 AppManager，接口的弹幕匹配就拿不到
 * 上下文、永远返回空。
 */
class MainActivity : ComponentActivity(), MediaInfoProvider {

    /** Compose 的虚拟详情页承接 TV 独立 DetailActivity 的 finish 语义。 */
    internal var onSpiderFinish: (() -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Compose installs its own callbacks after this one. This callback is the
        // fallback for a back press at the root screen, where finishing is valid.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishFromUserBack()
            }
        })
        // /media 等本地代理回调靠 AppManager.currentActivity() 找到宿主 Activity
        AppManager.getInstance().addActivity(this)
        setContent {
            KoreplayApp(onDecline = { finishFromUserBack() })
        }
    }

    override fun onDestroy() {
        onSpiderFinish = null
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
