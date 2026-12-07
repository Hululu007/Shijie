package com.github.tvbox.osc.mobile.ui.tmdb

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.mobile.R
import com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap
import java.io.IOException
import java.io.InputStream

@Composable
internal fun rememberRatingMarks(): ImageBitmap? {
    val application = LocalContext.current.applicationContext
    val resources = application.resources
    val applicationAssets = application.assets
    // Standard Android resources stay in the host APK and do not depend on
    // device-specific support for dynamically mounted plugin assets.
    val mountedAssets = CapabilityBootstrap.assets()
    return remember(resources, mountedAssets, applicationAssets) {
        loadRatingMarks { resources.openRawResource(R.drawable.tmdb_rating_marks) }
            ?: mountedAssets?.let { assets -> loadRatingMarks { assets.open("tmdb-rating-marks.png") } }
            ?: if (applicationAssets !== mountedAssets) {
                loadRatingMarks { applicationAssets.open("tmdb-rating-marks.png") }
            } else null
    }
}

/** Rating artwork is optional; missing or invalid assets must not interrupt composition. */
internal fun loadRatingMarks(open: () -> InputStream): ImageBitmap? = try {
    open().use { input ->
        BitmapFactory.decodeStream(input)?.let { bitmap ->
            if (bitmap.height > 0 && bitmap.width.toLong() >= bitmap.height.toLong() * 6) {
                bitmap.asImageBitmap()
            } else {
                bitmap.recycle()
                null
            }
        }
    }
} catch (_: IOException) {
    null
} catch (_: RuntimeException) {
    null
}
