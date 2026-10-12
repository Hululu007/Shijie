package com.github.tvbox.osc.mobile.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.HomeViewModel
import com.github.tvbox.osc.mobile.ui.glass.LiquidGlass
import com.github.tvbox.osc.mobile.ui.home.HomeScreen
import com.github.tvbox.osc.mobile.ui.settings.ApiConfigScreen
import com.github.tvbox.osc.mobile.ui.settings.ApiEditScreen
import com.github.tvbox.osc.mobile.ui.settings.SettingsScreen
import com.github.tvbox.osc.mobile.ui.settings.SitePickerScreen
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.Canvas
import com.github.tvbox.osc.mobile.ui.theme.CanvasTop
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class Tab(val label: String) {
    Home("首页"),
    Channel("频道"),
    Settings("设置"),
}

private enum class Page { Tabs, ApiList, ApiEdit, SitePicker }

@Composable
fun MobileRoot() {
    val hazeState = rememberHazeState()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var page by remember { mutableStateOf(Page.Tabs) }
    var tab by remember { mutableStateOf(Tab.Home) }
    var showAbout by remember { mutableStateOf(false) }
    var apiUrl by remember { mutableStateOf(Hawk.get(HawkConfig.API_URL, "")) }

    val homeVm: HomeViewModel = viewModel()
    val homeState by homeVm.state.collectAsStateWithLifecycle()
    val sites by homeVm.sites.collectAsStateWithLifecycle()
    val activeSiteKey by homeVm.activeKey.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (activity != null) homeVm.load(activity)
    }

    val sourceName = remember(homeState) { ApiConfig.get().homeSourceBean?.name.orEmpty() }
    val siteCount = remember(homeState) { ApiConfig.get().sourceBeanList.size }

    AnimatedContent(
        targetState = page,
        transitionSpec = {
            // 层级越深越靠右，返回时反向滑出
            if (targetState.ordinal > initialState.ordinal) {
                slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 4 }
            } else {
                slideInHorizontally { -it / 4 } togetherWith slideOutHorizontally { it }
            }
        },
        label = "page",
    ) { current ->
        when (current) {
            Page.Tabs -> Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(CanvasTop, Canvas)))
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .hazeSource(hazeState)
                        .background(Brush.verticalGradient(listOf(CanvasTop, Canvas)))
                )

                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            Tab.Home -> HomeScreen(
                                state = homeState,
                                onRetry = { activity?.let { homeVm.load(it, force = true) } },
                                onGoSettings = { tab = Tab.Settings },
                                onPickSite = { page = Page.SitePicker },
                            )

                            Tab.Channel -> Placeholder("频道页待实现")

                            Tab.Settings -> SettingsScreen(
                                apiUrl = apiUrl,
                                sourceName = sourceName,
                                siteCount = siteCount,
                                onEditApi = { page = Page.ApiList },
                                onAbout = { showAbout = true },
                            )
                        }
                    }
                    Spacer(Modifier.height(104.dp))
                }

                LiquidGlassNavBar(
                    hazeState = hazeState,
                    current = tab,
                    onSelect = { tab = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                )
            }

            Page.ApiList -> Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(CanvasTop, Canvas)))
            ) {
                ApiConfigScreen(
                    onBack = { page = Page.Tabs },
                    onAdd = { page = Page.ApiEdit },
                    onApplied = {
                        apiUrl = Hawk.get(HawkConfig.API_URL, "")
                        page = Page.Tabs
                        activity?.let { homeVm.load(it, force = true) }
                    },
                )
            }

            Page.SitePicker -> Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(CanvasTop, Canvas)))
            ) {
                SitePickerScreen(
                    sites = sites,
                    activeKey = activeSiteKey,
                    onPick = { bean ->
                        page = Page.Tabs
                        homeVm.switchSite(bean)
                    },
                    onBack = { page = Page.Tabs },
                )
            }

            Page.ApiEdit -> Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(CanvasTop, Canvas)))
            ) {
                ApiEditScreen(
                    onBack = { page = Page.ApiList },
                    onSaved = {
                        apiUrl = Hawk.get(HawkConfig.API_URL, "")
                        page = Page.Tabs
                        activity?.let { homeVm.load(it, force = true) }
                    },
                )
            }
        }
    }

    if (showAbout) {
        AboutDialog(versionName(context)) { showAbout = false }
    }
}

@Composable
private fun Placeholder(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = TextTertiary)
    }
}

@Composable
private fun AboutDialog(version: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Koreplay", style = MaterialTheme.typography.titleLarge, color = TextPrimary) },
        text = {
            Text(
                text = "版本 $version\n影视聚合播放器",
                style = MaterialTheme.typography.bodyMedium,
                color = TextTertiary,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("好", color = Amber)
            }
        },
        containerColor = Color.White,
    )
}

@Composable
private fun LiquidGlassNavBar(
    hazeState: HazeState,
    current: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }

    LiquidGlass(
        hazeState = hazeState,
        shape = RoundedCornerShape(30.dp),
        modifier = modifier.fillMaxWidth(),
        interactionSource = interaction,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { entry ->
                val selected = entry == current
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) Amber.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) { onSelect(entry) }
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) Amber else TextTertiary,
                    )
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")