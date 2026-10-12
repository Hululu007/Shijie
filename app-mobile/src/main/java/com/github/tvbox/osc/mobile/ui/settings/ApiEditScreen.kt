package com.github.tvbox.osc.mobile.ui.settings

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiStatus
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.Line
import com.github.tvbox.osc.mobile.ui.theme.PagePadding
import com.github.tvbox.osc.mobile.ui.theme.RadiusMd
import com.github.tvbox.osc.mobile.ui.theme.SpaceLg
import com.github.tvbox.osc.mobile.ui.theme.SpaceMd
import com.github.tvbox.osc.mobile.ui.theme.Surface
import com.github.tvbox.osc.mobile.ui.theme.SurfaceAlt
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextSecondary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary

/** 添加接口表单 */
@Composable
fun ApiEditScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    vm: ApiConfigViewModel = viewModel(),
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val name by vm.name.collectAsStateWithLifecycle()
    val url by vm.url.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { vm.startNew() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = PagePadding, end = PagePadding, top = 52.dp, bottom = SpaceLg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Surface)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.ArrowBack, "返回", tint = TextPrimary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(SpaceMd))
            Text("添加接口", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        }

        Column(Modifier.padding(horizontal = PagePadding)) {
            Text(
                text = "名称",
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            OutlinedTextField(
                value = name,
                onValueChange = vm::onNameChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("给这个接口起个名字，可留空", color = TextTertiary) },
                shape = RoundedCornerShape(RadiusMd),
                colors = fieldColors(),
            )

            Spacer(Modifier.height(SpaceLg))

            Text(
                text = "接口地址",
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            OutlinedTextField(
                value = url,
                onValueChange = vm::onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("https://example.com/api.json", color = TextTertiary) },
                shape = RoundedCornerShape(RadiusMd),
                colors = fieldColors(),
            )

            Spacer(Modifier.height(SpaceMd))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(RadiusMd))
                        .clickable { clipboard.getText()?.text?.let { vm.onUrlChange(it.trim()) } }
                        .padding(horizontal = SpaceMd, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("粘贴", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
                Spacer(Modifier.weight(1f))
                val pair = when (val s = status) {
                    is ApiStatus.Idle -> null
                    is ApiStatus.Loading -> "加载中…" to TextTertiary
                    is ApiStatus.Ok -> s.message to Amber
                    is ApiStatus.Fail -> s.message to Color(0xFFD14343)
                }
                if (pair != null) {
                    Text(pair.first, style = MaterialTheme.typography.labelMedium, color = pair.second)
                }
            }

            Spacer(Modifier.height(SpaceLg))

            Button(
                onClick = { vm.add(context as Activity) { onSaved() } },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(RadiusMd),
                colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.White),
                enabled = status !is ApiStatus.Loading,
            ) {
                if (status is ApiStatus.Loading) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text(
                        text = "保存并加载",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Amber,
    unfocusedBorderColor = Line,
    focusedContainerColor = SurfaceAlt,
    unfocusedContainerColor = SurfaceAlt,
)