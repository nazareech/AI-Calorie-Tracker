package com.nazareech.nutrikey.shared.core.media

interface ImageCompressor {
    suspend fun compressToJpeg(
        rawImageBytes: ByteArray,
        maxLongSidePx: Int = DEFAULT_MAX_LONG_SIDE_PX,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY,
    ): Result<ByteArray>

    companion object {
        const val DEFAULT_MAX_LONG_SIDE_PX = 1024
        const val DEFAULT_JPEG_QUALITY = 80
    }
}
