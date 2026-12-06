package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.R

private val Style2FontFamily = FontFamily(
    Font(R.font.style2_inter_400, FontWeight.Normal),
    Font(R.font.style2_inter_500, FontWeight.Medium),
    Font(R.font.style2_inter_600, FontWeight.SemiBold),
    Font(R.font.style2_inter_700, FontWeight.Bold),
    Font(R.font.style2_inter_800, FontWeight.ExtraBold),
)

/** Keep the original Latin lettering while Android supplies the user's CJK fallback. */
@Composable
internal fun Style2Typography(content: @Composable () -> Unit) {
    ProvideTextStyle(LocalTextStyle.current.copy(
        fontFamily = Style2FontFamily,
        lineHeight = 1.5.em,
        letterSpacing = 0.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    ), content)
}
