package com.github.tvbox.osc.mobile.tmdb

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Color fixtures describe visible artwork, independently of the sampling implementation. */
class TmdbArtworkColorsTest {
    private val width = 80
    private val height = 100
    private val blue = 0xff285ac8.toInt()
    private val red = 0xffd82228.toInt()
    private val green = 0xff259b4b.toInt()

    @Test fun redDecorationAboveBlueArtworkDoesNotTintItsBottomEdgeRed() {
        val pixels = picture { y -> if (y < 10) red else blue }
        val colors = sampleArtworkColors(width, height, pixels)

        assertTrue("A visible image should produce an artwork palette", colors.palette.isNotEmpty())
        val seam = checkNotNull(colors.seams[.95f])
        assertTrue("A red title at the top must not determine the blue bottom edge", seam.blue > seam.red * 2f && seam.blue > seam.green * 1.5f)
    }

    @Test fun neutralArtworkStaysMutedInsteadOfBecomingWineRed() {
        val colors = sampleArtworkColors(width, height, picture { 0xff808080.toInt() })
        val seam = checkNotNull(colors.seams[.95f])
        val channels = listOf(seam.red, seam.green, seam.blue)

        assertTrue("Neutral artwork must stay low saturation", channels.max() - channels.min() < .055f)
        assertTrue("The background should be darkened without turning black", channels.all { it in .15f.. .30f })
    }

    @Test fun genuinelyRedArtworkKeepsItsRedBackground() {
        val colors = sampleArtworkColors(width, height, picture { red })
        val seam = checkNotNull(colors.seams[.95f])

        assertTrue("Fixing the fallback flash must not remove real red artwork colors", seam.red > seam.green * 3f && seam.red > seam.blue * 3f)
        assertTrue("A red seam should remain a dark background color", seam.red in .30f.. .50f)
    }

    @Test fun fullyTransparentPixelsNeitherDarkenNorColorTheVisibleArtwork() {
        val opaque = sampleArtworkColors(width, height, picture { blue })
        val pixels = IntArray(width * height) { index ->
            when (index % 4) {
                0 -> 0x00ff0000 // Invisible red data must not enter the palette.
                1 -> 0x00000000 // Invisible black must not darken the seam.
                else -> blue
            }
        }
        val transparent = sampleArtworkColors(width, height, pixels)

        assertEquals("Visibility gaps must not remove supported edge buckets", opaque.seams.keys, transparent.seams.keys)
        opaque.seams.forEach { (bucket, expected) ->
            assertColorClose("Transparent pixels changed edge bucket $bucket", expected, checkNotNull(transparent.seams[bucket]))
        }
        assertTrue("Only visible blue artwork should contribute to the palette", transparent.palette.isNotEmpty() && transparent.palette.all { it.blue > it.red && it.blue > it.green })
    }

    @Test fun partlyTransparentRedContributesLessThanOpaqueRed() {
        fun mixed(redPixel: Int) = IntArray(width * height) { index -> if (index % 2 == 0) redPixel else blue }
        val opaque = checkNotNull(sampleArtworkColors(width, height, mixed(red)).seams[.95f])
        val translucent = checkNotNull(sampleArtworkColors(width, height, mixed(0x40d82228)).seams[.95f])

        assertTrue("Translucent red must have less influence than opaque red", translucent.red < opaque.red)
        assertTrue("The visible blue should retain more influence through translucent red", translucent.blue > opaque.blue)
    }

    @Test fun cropBucketsFollowTheirOwnVisibleEdgeRatherThanTheWholeImage() {
        val yellow = 0xffd6c73b.toInt()
        val colors = sampleArtworkColors(width, height, picture { y ->
            when {
                y < 30 -> yellow
                y < 60 -> blue
                else -> green
            }
        })
        val upperEdge = checkNotNull(colors.seams[.30f])
        val middleEdge = checkNotNull(colors.seams[.60f])
        val lowerEdge = checkNotNull(colors.seams[1f])

        assertTrue("The upper crop ends in yellow artwork", upperEdge.red > upperEdge.blue * 2f && upperEdge.green > upperEdge.blue * 2f)
        assertTrue("The middle crop ends in blue artwork", middleEdge.blue > middleEdge.red * 2f && middleEdge.blue > middleEdge.green * 1.5f)
        assertTrue("The full image ends in green artwork", lowerEdge.green > lowerEdge.red * 2f && lowerEdge.green > lowerEdge.blue * 1.5f)
    }

    private fun picture(colorAtRow: (Int) -> Int) = IntArray(width * height) { colorAtRow(it / width) }

    private fun assertColorClose(message: String, expected: Color, actual: Color) {
        val tolerance = 1.1f / 255f
        assertTrue(message, abs(expected.red - actual.red) < tolerance &&
            abs(expected.green - actual.green) < tolerance && abs(expected.blue - actual.blue) < tolerance)
    }
}
