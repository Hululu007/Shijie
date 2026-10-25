package com.github.tvbox.osc.mobile

import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.github.tvbox.osc.base.App
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android

class MobileApp : App() {

    override fun onClientCreate() {
        // 用 Ktor 引擎：Coil 的 okhttp 集成要 4.x，core 的 OkGo 要 3.x，同包名冲突
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context)
                .components {
                    add(KtorNetworkFetcherFactory(httpClient = { HttpClient(Android) }))
                    // assets 里的 SVG（TMDB logo）直接按原文件渲染
                    add(coil3.svg.SvgDecoder.Factory())
                }
                .build()
        }
    }
}
