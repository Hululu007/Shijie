package com.github.tvbox.osc.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.tvbox.osc.mobile.ui.MobileRoot
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            KoreplayTheme {
                MobileRoot()
            }
        }
    }
}
