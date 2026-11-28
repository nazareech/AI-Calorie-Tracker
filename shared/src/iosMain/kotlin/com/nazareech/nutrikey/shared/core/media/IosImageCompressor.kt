package com.nazareech.nutrikey.shared.core.media

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy
import kotlin.math.roundToInt

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosImageCompressor(
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ImageCompressor {

    override suspend fun compressToJpeg(
        rawImageBytes: ByteArray,
        maxLongSidePx: Int,
        jpegQuality: Int,
    ): Result<ByteArray> = withContext(computeDispatcher) {
        if (rawImageBytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Image bytes must not be empty"))
        }
        if (maxLongSidePx <= 0) {
            return@withContext Result.failure(IllegalArgumentException("maxLongSidePx must be positive"))
        }
        if (jpegQuality !in 1..100) {
            return@withContext Result.failure(IllegalArgumentException("jpegQuality must be within 1..100"))
        }

        try {
            val inputData = rawImageBytes.toNSData()
            val originalImage = UIImage.imageWithData(inputData)
                ?: return@withContext Result.failure(IllegalArgumentException("Unable to decode UIImage from bytes"))

            val scale = originalImage.scale.takeIf { it > 0.0 } ?: 1.0
            val (pixelWidth, pixelHeight) = originalImage.size.useContents {
                (width * scale).roundToInt() to (height * scale).roundToInt()
            }
            if (pixelWidth <= 0 || pixelHeight <= 0) {
                return@withContext Result.failure(IllegalArgumentException("Decoded UIImage has invalid dimensions"))
            }

            val target = ImageResizeCalculator.calculateTargetDimensions(
                originalWidth = pixelWidth,
                originalHeight = pixelHeight,
                maxLongSidePx = maxLongSidePx,
            )

            // Render with explicit scale = 1.0 so output dimensions match exact pixels
            // and UIImage.drawInRect automatically normalizes EXIF orientation.
            val format = UIGraphicsImageRendererFormat.defaultFormat().apply {
                this.scale = 1.0
                this.opaque = true
            }
            val targetSize = CGSizeMake(target.width.toDouble(), target.height.toDouble())
            val renderer = UIGraphicsImageRenderer(size = targetSize, format = format)
            val normalizedImage = renderer.imageWithActions { _ ->
                originalImage.drawInRect(
                    CGRectMake(0.0, 0.0, target.width.toDouble(), target.height.toDouble()),
                )
            }

            val jpegData = UIImageJPEGRepresentation(normalizedImage, jpegQuality / 100.0)
                ?: return@withContext Result.failure(IllegalStateException("UIImageJPEGRepresentation returned null"))

            Result.success(jpegData.toByteArray())
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    private fun ByteArray.toNSData(): NSData {
        if (isEmpty()) return NSData()
        return usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
        }
    }

    private fun NSData.toByteArray(): ByteArray {
        val length = this.length.toInt()
        if (length == 0) return ByteArray(0)
        val sourceBytes = this.bytes ?: return ByteArray(0)
        return ByteArray(length).apply {
            usePinned { pinned ->
                memcpy(pinned.addressOf(0), sourceBytes, length.toULong())
            }
        }
    }
}
