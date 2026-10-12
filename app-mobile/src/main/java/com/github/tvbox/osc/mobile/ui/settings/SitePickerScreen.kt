package com.github.tvbox.osc.mobile.ui.settings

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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.Line
import com.github.tvbox.osc.mobile.ui.theme.PagePadding
import com.github.tvbox.osc.mobile.ui.theme.RadiusMd
import com.github.tvbox.osc.mobile.ui.theme.SpaceLg
import com.github.tvbox.osc.mobile.ui.theme.SpaceMd
import com.github.tvbox.osc.mobile.ui.theme.SpaceSm
import com.github.tvbox.osc.mobile.ui.theme.Surface
import com.github.tvbox.osc.mobile.ui.theme.SurfaceAlt
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary

/** 站源选择：接口里的站点多，带搜索 */
@Composable
fun SitePickerScreen(
    sites: List<SourceBean>,
    activeKey: String,
    onPick: (SourceBean) -> Unit,
    onBack: () -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    val filtered = remember(keyword, sites) {
        if (keyword.isBlank()) sites
        else sites.filter { it.name?.contains(keyword, ignoreCase = true) == true }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = PagePadding, end = PagePadding, top = 52.dp, bottom = SpaceMd),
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
            Text("选择站源", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
            Spacer(Modifier.weight(1f))
            Text("${sites.size} 个", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
        }

        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PagePadding),
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextTertiary, modifier = Modifier.size(18.dp)) },
            placeholder = { Text("搜索站源", color = TextTertiary) },
            shape = RoundedCornerShape(RadiusMd),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Amber,
                unfocusedBorderColor = Line,
                focusedContainerColor = SurfaceAlt,
                unfocusedContainerColor = SurfaceAlt,
            ),
        )

        Spacer(Modifier.height(SpaceMd))

        if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("没有匹配的站源", style = MaterialTheme.typography.titleMedium, color = TextTertiary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(filtered, key = { it.key }) { bean ->
                    val active = bean.key == activeKey
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(RadiusMd))
                            .background(if (active) Amber.copy(alpha = 0.10f) else Surface)
                            .clickable { onPick(bean) }
                            .padding(horizontal = SpaceMd + 2.dp, vertical = SpaceMd),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = bean.name.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (active) Amber else TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (active) {
                            Spacer(Modifier.width(SpaceSm))
                            Icon(Icons.Rounded.Check, "使用中", tint = Amber, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}