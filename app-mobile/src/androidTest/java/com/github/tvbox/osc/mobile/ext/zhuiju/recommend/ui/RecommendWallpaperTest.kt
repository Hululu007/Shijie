package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.github.tvbox.osc.mobile.ui.wallpaper.LocalWallpaperBaseScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RecommendWallpaperTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun wallpaperTextSwitchesAndRemovingWallpaperRestoresTheme() {
        val base = lightColorScheme()
        val ink = mutableStateOf<Color?>(null)
        lateinit var colors: PrismColors
        compose.setContent {
            val text = ink.value
            val scheme = if (text == null) base else base.copy(
                background = Color.Transparent, surface = Color.Transparent, onSurface = text,
            )
            CompositionLocalProvider(LocalWallpaperBaseScheme provides base.takeIf { text != null }) {
                MaterialTheme(colorScheme = scheme) {
                    PrismThemeScope { colors = Prism.colors }
                }
            }
        }
        val original = compose.runOnIdle { colors }
        for (text in listOf(Color.White, Color.Black)) {
            compose.runOnIdle { ink.value = text }
            compose.runOnIdle {
                assertEquals(text, colors.textPrimary)
                assertEquals(text == Color.White, colors.isDark)
                assertTrue(colors.canvas.alpha in 0.01f..0.99f)
                assertTrue(colors.surface.alpha > colors.canvas.alpha)
            }
        }
        compose.runOnIdle { ink.value = null }
        compose.runOnIdle { assertEquals(original, colors) }
    }
}
