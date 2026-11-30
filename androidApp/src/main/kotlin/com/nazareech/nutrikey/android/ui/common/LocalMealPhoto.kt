package com.nazareech.nutrikey.android.ui.common

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import com.nazareech.nutrikey.shared.core.media.AndroidExifOrientation
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.File
import java.util.UUID

/**
 * Lightweight local-only bitmap decoder & thumbnail cache for meal photos persisted via
 * [MealPhotoStorage] and camera captures stored via [FileProvider]. Runs exclusively on [Dispatchers.IO].
 */
object LocalImageLoader {
    private const val MAX_CACHE_ENTRIES = 32
    private const val DEFAULT_THUMB_MAX_PX = 512

    private val memoryCache = LruCache<String, ImageBitmap>(MAX_CACHE_ENTRIES)

    suspend fun loadMealPhotoBitmap(
        storage: MealPhotoStorage,
        relativePath: String,
        maxDimensionPx: Int = DEFAULT_THUMB_MAX_PX,
    ): ImageBitmap? {
        val cacheKey = "$relativePath@$maxDimensionPx"
        memoryCache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            val bytes = storage.readPhoto(relativePath).getOrNull() ?: return@withContext null
            decodeDownsampled(bytes, maxDimensionPx)?.also { decoded ->
                memoryCache.put(cacheKey, decoded)
            }
        }
    }

    suspend fun decodeBytesToBitmap(
        bytes: ByteArray,
        maxDimensionPx: Int = 768,
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        decodeDownsampled(bytes, maxDimensionPx)
    }

    /**
     * Reads raw bytes from a picked content [Uri] and immediately bakes any non-normal EXIF
     * orientation into upright JPEG pixels so previews, AI payloads, and saved photos all
     * share identical upright orientation.
     */
    suspend fun readUriBytes(
        context: Context,
        uri: Uri,
    ): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream -> stream.readBytes() }
                ?: return@runCatching null
            AndroidExifOrientation.normalizeBytesOrientation(raw)
        }.getOrNull()
    }

    /**
     * Reads a temporary camera capture [File], normalizes EXIF orientation directly from the
     * file metadata into upright JPEG bytes, and deletes the temporary capture file.
     */
    suspend fun readCameraCaptureBytes(
        file: File,
    ): ByteArray? = withContext(Dispatchers.IO) {
        try {
            if (!file.exists() || !file.isFile) return@withContext null
            val orientation = AndroidExifOrientation.readOrientation(file)
            val raw = file.readBytes()
            if (raw.isEmpty()) return@withContext null
            AndroidExifOrientation.normalizeBytesOrientation(
                rawBytes = raw,
                orientationHint = orientation,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { file.delete() }
        }
    }

    fun createCameraCaptureTarget(context: Context): Pair<Uri, File> {
        val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val photoFile = File(cameraDir, "capture_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            photoFile,
        )
        return uri to photoFile
    }

    private fun decodeDownsampled(bytes: ByteArray, maxDimensionPx: Int): ImageBitmap? {
        if (bytes.isEmpty()) return null
        val orientation = AndroidExifOrientation.readOrientation(bytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        var longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / 2 >= maxDimensionPx) {
            sampleSize *= 2
            longest /= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
            ?: return null
        val oriented = AndroidExifOrientation.applyOrientation(decoded, orientation)
        if (oriented !== decoded && !decoded.isRecycled) {
            decoded.recycle()
        }
        return oriented.asImageBitmap()
    }
}

@Composable
fun rememberMealPhotoBitmap(
    relativePath: String?,
    maxDimensionPx: Int = 360,
): ImageBitmap? {
    val storage: MealPhotoStorage = koinInject()
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = relativePath, key2 = maxDimensionPx) {
        value = if (relativePath.isNullOrBlank()) {
            null
        } else {
            LocalImageLoader.loadMealPhotoBitmap(storage, relativePath, maxDimensionPx)
        }
    }
    return bitmap
}
