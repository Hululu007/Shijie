package com.github.tvbox.osc.mobile

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.tvbox.osc.mobile.ui.MobileRoot
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // 浅色主题：状态栏/导航栏用深色图标，否则白底上看不见
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            KoreplayTheme {
                MobileRoot()
            }
        }
    }
}
