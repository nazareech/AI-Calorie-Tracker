package com.nazareech.nutrikey.shared.core.media

import kotlin.math.max
import kotlin.math.roundToInt

data class ImageDimensions(
    val width: Int,
    val height: Int,
)

object ImageResizeCalculator {

    fun calculateTargetDimensions(
        originalWidth: Int,
        originalHeight: Int,
        maxLongSidePx: Int = ImageCompressor.DEFAULT_MAX_LONG_SIDE_PX,
    ): ImageDimensions {
        require(originalWidth > 0) { "Original width must be positive, was $originalWidth" }
        require(originalHeight > 0) { "Original height must be positive, was $originalHeight" }
        require(maxLongSidePx > 0) { "maxLongSidePx must be positive, was $maxLongSidePx" }

        val longestSide = max(originalWidth, originalHeight)
        if (longestSide <= maxLongSidePx) {
            return ImageDimensions(width = originalWidth, height = originalHeight)
        }

        return if (originalWidth >= originalHeight) {
            val scaledHeight = max(
                1,
                (originalHeight.toDouble() * maxLongSidePx / originalWidth.toDouble()).roundToInt(),
            )
            ImageDimensions(width = maxLongSidePx, height = scaledHeight)
        } else {
            val scaledWidth = max(
                1,
                (originalWidth.toDouble() * maxLongSidePx / originalHeight.toDouble()).roundToInt(),
            )
            ImageDimensions(width = scaledWidth, height = maxLongSidePx)
        }
    }

    /**
     * Computes a power-of-2 [inSampleSize] suitable for Android BitmapFactory pre-downsampling
     * while keeping decoded dimensions at or above [maxLongSidePx] before final precise scaling.
     */
    fun calculateInSampleSize(
        originalWidth: Int,
        originalHeight: Int,
        maxLongSidePx: Int = ImageCompressor.DEFAULT_MAX_LONG_SIDE_PX,
    ): Int {
        require(originalWidth > 0 && originalHeight > 0 && maxLongSidePx > 0) {
            "Dimensions and maxLongSidePx must be positive"
        }
        var sampleSize = 1
        var longest = max(originalWidth, originalHeight)
        while (longest / 2 >= maxLongSidePx) {
            sampleSize *= 2
            longest /= 2
        }
        return sampleSize
    }
}
