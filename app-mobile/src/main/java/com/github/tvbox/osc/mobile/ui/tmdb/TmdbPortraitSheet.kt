package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Keep the portrait panel geometry independent from the landscape sheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PortraitTmdbSheet(
    title: String,
    artwork: PortraitSheetArtwork,
    onDismiss: () -> Unit,
    frosted: Boolean = true,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    val scheme = tmdbGlassColors(artwork.tint)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
        shape = shape,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = .38f),
    ) {
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(.66f)
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                .clip(shape).testTag("tmdbPortraitPanel"),
        ) {
            TmdbFrostedBackdrop(artwork, shape, frosted)
            MaterialTheme(colorScheme = scheme) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
                        .size(32.dp, 3.dp).background(scheme.outlineVariant, CircleShape))
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.testTag("tmdbPortraitPanelTitle"), color = scheme.onSurface,
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = onDismiss) {
                            Box(Modifier.size(30.dp).background(scheme.surfaceContainer, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Close, "关闭", Modifier.size(18.dp), tint = scheme.onSurface)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), color = scheme.outlineVariant, thickness = .5.dp)
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
    }
}
