package com.nazareech.nutrikey.shared.core.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Pure description of the geometric transform needed to display an image upright
 * given an EXIF `TAG_ORIENTATION` value.
 *
 * Transform order (matching [Matrix.postRotate] followed by [Matrix.postScale]):
 * 1. Rotate clockwise by [rotationDegrees] (0, 90, 180, or 270).
 * 2. Flip horizontally if [flipHorizontal] and/or vertically if [flipVertical].
 */
data class ExifOrientationTransform(
    val rotationDegrees: Float,
    val flipHorizontal: Boolean,
    val flipVertical: Boolean,
) {
    val isIdentity: Boolean
        get() = rotationDegrees == 0f && !flipHorizontal && !flipVertical

    val swapsDimensions: Boolean
        get() = rotationDegrees == 90f || rotationDegrees == 270f

    fun toMatrix(): Matrix = Matrix().apply {
        if (rotationDegrees != 0f) {
            postRotate(rotationDegrees)
        }
        if (flipHorizontal || flipVertical) {
            postScale(
                if (flipHorizontal) -1f else 1f,
                if (flipVertical) -1f else 1f,
            )
        }
    }

    companion object {
        val IDENTITY = ExifOrientationTransform(
            rotationDegrees = 0f,
            flipHorizontal = false,
            flipVertical = false,
        )
    }
}

/**
 * Android-specific EXIF orientation reader and bitmap/JPEG pixel normalizer.
 *
 * Uses [androidx.exifinterface.media.ExifInterface] so `InputStream` / `ByteArrayInputStream`
 * works reliably across Android API 26+ for JPEG, PNG, WebP, and HEIC inputs.
 */
object AndroidExifOrientation {

    private const val DEFAULT_NORMALIZED_MAX_LONG_SIDE_PX = 2048
    private const val DEFAULT_NORMALIZED_JPEG_QUALITY = 92

    fun resolveTransform(exifOrientation: Int): ExifOrientationTransform = when (exifOrientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifOrientationTransform(
            rotationDegrees = 0f,
            flipHorizontal = true,
            flipVertical = false,
        )

        ExifInterface.ORIENTATION_ROTATE_180 -> ExifOrientationTransform(
            rotationDegrees = 180f,
            flipHorizontal = false,
            flipVertical = false,
        )

        ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifOrientationTransform(
            rotationDegrees = 0f,
            flipHorizontal = false,
            flipVertical = true,
        )

        ExifInterface.ORIENTATION_TRANSPOSE -> ExifOrientationTransform(
            rotationDegrees = 90f,
            flipHorizontal = true,
            flipVertical = false,
        )

        ExifInterface.ORIENTATION_ROTATE_90 -> ExifOrientationTransform(
            rotationDegrees = 90f,
            flipHorizontal = false,
            flipVertical = false,
        )

        ExifInterface.ORIENTATION_TRANSVERSE -> ExifOrientationTransform(
            rotationDegrees = 270f,
            flipHorizontal = true,
            flipVertical = false,
        )

        ExifInterface.ORIENTATION_ROTATE_270 -> ExifOrientationTransform(
            rotationDegrees = 270f,
            flipHorizontal = false,
            flipVertical = false,
        )

        else -> ExifOrientationTransform.IDENTITY
    }

    fun readOrientation(bytes: ByteArray): Int {
        if (bytes.isEmpty()) return ExifInterface.ORIENTATION_NORMAL
        return try {
            val raw = ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            if (raw == ExifInterface.ORIENTATION_UNDEFINED) ExifInterface.ORIENTATION_NORMAL else raw
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    fun readOrientation(file: File): Int {
        if (!file.exists() || !file.isFile) return ExifInterface.ORIENTATION_NORMAL
        return try {
            val raw = ExifInterface(file).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            if (raw == ExifInterface.ORIENTATION_UNDEFINED) ExifInterface.ORIENTATION_NORMAL else raw
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    /**
     * Returns a newly transformed upright [Bitmap] if [exifOrientation] requires rotation or
     * mirroring, or returns [bitmap] unchanged when the orientation is already normal.
     */
    fun applyOrientation(bitmap: Bitmap, exifOrientation: Int): Bitmap {
        val transform = resolveTransform(exifOrientation)
        if (transform.isIdentity) return bitmap
        val matrix = transform.toMatrix()
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Bakes EXIF orientation directly into upright JPEG pixels when [rawBytes] carries a non-normal
     * EXIF orientation tag (such as portrait camera captures with `ORIENTATION_ROTATE_90`).
     *
     * When the image is already upright ([ExifOrientationTransform.isIdentity]), returns [rawBytes]
     * untouched without recompression.
     */
    fun normalizeBytesOrientation(
        rawBytes: ByteArray,
        orientationHint: Int? = null,
        maxLongSidePx: Int = DEFAULT_NORMALIZED_MAX_LONG_SIDE_PX,
        jpegQuality: Int = DEFAULT_NORMALIZED_JPEG_QUALITY,
    ): ByteArray {
        if (rawBytes.isEmpty()) return rawBytes
        val orientation = orientationHint ?: readOrientation(rawBytes)
        val transform = resolveTransform(orientation)
        if (transform.isIdentity) return rawBytes

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return rawBytes

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = ImageResizeCalculator.calculateInSampleSize(
                originalWidth = bounds.outWidth,
                originalHeight = bounds.outHeight,
                maxLongSidePx = maxLongSidePx,
            )
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
            ?: return rawBytes

        var oriented: Bitmap = decoded
        return try {
            oriented = applyOrientation(decoded, orientation)
            if (oriented !== decoded) {
                decoded.recycle()
            }
            val output = ByteArrayOutputStream()
            val ok = oriented.compress(Bitmap.CompressFormat.JPEG, jpegQuality, output)
            if (ok) output.toByteArray() else rawBytes
        } catch (_: Throwable) {
            rawBytes
        } finally {
            if (!oriented.isRecycled) oriented.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }
}
