package com.nazareech.nutrikey.shared.core.media

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

class AndroidMealPhotoStorage(
    private val rootDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : MealPhotoStorage {

    constructor(context: Context) : this(rootDir = context.applicationContext.filesDir)

    override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> =
        withContext(ioDispatcher) {
            if (jpegBytes.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("JPEG bytes must not be empty"))
            }
            try {
                val relativePath = MealPhotoPathValidator.buildRelativePath(idGenerator())
                val targetFile = resolveSafeFile(relativePath)
                val parent = requireNotNull(targetFile.parentFile)
                if (!parent.exists() && !parent.mkdirs()) {
                    return@withContext Result.failure(IOException("Unable to create meals directory"))
                }

                val tempFile = File(parent, "${targetFile.name}.tmp")
                tempFile.writeBytes(jpegBytes)
                if (!tempFile.renameTo(targetFile)) {
                    targetFile.writeBytes(jpegBytes)
                    tempFile.delete()
                }
                Result.success(relativePath)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            }
        }

    override suspend fun readPhoto(relativePath: String): Result<ByteArray?> =
        withContext(ioDispatcher) {
            try {
                val targetFile = resolveSafeFile(relativePath)
                if (!targetFile.exists() || !targetFile.isFile) {
                    return@withContext Result.success(null)
                }
                Result.success(targetFile.readBytes())
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            }
        }

    override suspend fun deletePhoto(relativePath: String): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                val targetFile = resolveSafeFile(relativePath)
                if (targetFile.exists() && !targetFile.delete()) {
                    return@withContext Result.failure(IOException("Failed to delete photo at $relativePath"))
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            }
        }

    private fun resolveSafeFile(relativePath: String): File {
        val validated = MealPhotoPathValidator.requireValidRelativePath(relativePath)
        val mealsDir = File(rootDir, MealPhotoPathValidator.MEALS_DIR_NAME).canonicalFile
        val resolved = File(rootDir, validated).canonicalFile
        val mealsPrefix = mealsDir.path + File.separator
        require(resolved.path.startsWith(mealsPrefix)) {
            "Resolved path escapes meals directory: $relativePath"
        }
        return resolved
    }
}
