package com.nazareech.nutrikey.shared.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class AndroidImageCompressor(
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

        val orientation = readExifOrientation(rawImageBytes)
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size, boundsOptions)
        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            return@withContext Result.failure(IllegalArgumentException("Unable to decode image dimensions"))
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = ImageResizeCalculator.calculateInSampleSize(
                originalWidth = boundsOptions.outWidth,
                originalHeight = boundsOptions.outHeight,
                maxLongSidePx = maxLongSidePx,
            )
        }
        val decoded = BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size, decodeOptions)
            ?: return@withContext Result.failure(IllegalArgumentException("Unable to decode image bitmap"))

        var oriented: Bitmap = decoded
        var scaled: Bitmap = decoded
        try {
            oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) {
                decoded.recycle()
            }

            val target = ImageResizeCalculator.calculateTargetDimensions(
                originalWidth = oriented.width,
                originalHeight = oriented.height,
                maxLongSidePx = maxLongSidePx,
            )
            scaled = if (target.width != oriented.width || target.height != oriented.height) {
                Bitmap.createScaledBitmap(oriented, target.width, target.height, true)
            } else {
                oriented
            }
            if (scaled !== oriented) {
                oriented.recycle()
            }

            val output = ByteArrayOutputStream()
            val compressed = scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, output)
            if (!compressed) {
                return@withContext Result.failure(IllegalStateException("JPEG compression failed"))
            }
            Result.success(output.toByteArray())
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        } finally {
            if (!scaled.isRecycled) scaled.recycle()
            if (!oriented.isRecycled) oriented.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    private fun readExifOrientation(bytes: ByteArray): Int =
        try {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }

            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
