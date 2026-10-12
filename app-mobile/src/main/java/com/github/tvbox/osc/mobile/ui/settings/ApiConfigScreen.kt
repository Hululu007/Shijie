package com.github.tvbox.osc.mobile.ui.settings

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.ApiStatus
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.Line
import com.github.tvbox.osc.mobile.ui.theme.PagePadding
import com.github.tvbox.osc.mobile.ui.theme.RadiusLg
import com.github.tvbox.osc.mobile.ui.theme.SpaceLg
import com.github.tvbox.osc.mobile.ui.theme.SpaceMd
import com.github.tvbox.osc.mobile.ui.theme.SpaceSm
import com.github.tvbox.osc.mobile.ui.theme.Surface
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary

/** 接口列表：可添加多个、点按切换、右侧删除 */
@Composable
fun ApiConfigScreen(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onApplied: () -> Unit,
    vm: ApiConfigViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lines by vm.lines.collectAsStateWithLifecycle()
    val activeUrl by vm.activeUrl.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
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
            Text("接口配置", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Amber)
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "添加接口", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }

        if (status is ApiStatus.Loading) {
            Row(
                Modifier.padding(horizontal = PagePadding, vertical = SpaceSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Amber, strokeWidth = 2.dp)
                Spacer(Modifier.width(SpaceSm))
                Text("正在加载…", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
            }
        } else if (status is ApiStatus.Fail) {
            Text(
                text = (status as ApiStatus.Fail).message,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFD14343),
                modifier = Modifier.padding(horizontal = PagePadding, vertical = SpaceSm),
            )
        }

        if (lines.isEmpty()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 60.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("还没有添加接口", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(SpaceSm))
                Text(
                    "点右上角 + 添加，可保存多个接口随时切换",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextTertiary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(SpaceSm + 2.dp),
            ) {
                items(lines, key = { it.raw }) { line ->
                    LineCard(
                        line = line,
                        active = line.url == activeUrl,
                        onPick = { vm.apply(line, context as Activity) { onApplied() } },
                        onRemove = { vm.removeLine(line) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LineCard(
    line: ApiLine,
    active: Boolean,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RadiusLg))
            .background(Surface)
            .clickable(onClick = onPick)
            .padding(start = SpaceMd + 2.dp, end = 6.dp, top = SpaceMd, bottom = SpaceMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = line.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (active) {
                    Spacer(Modifier.width(SpaceSm))
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Amber.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Check, null, tint = Amber, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("使用中", style = MaterialTheme.typography.labelMedium, color = Amber)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = line.url,
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, "删除", tint = TextTertiary, modifier = Modifier.size(17.dp))
        }
    }
}