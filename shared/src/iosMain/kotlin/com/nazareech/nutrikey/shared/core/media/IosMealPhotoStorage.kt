package com.nazareech.nutrikey.shared.core.media

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosMealPhotoStorage(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val idGenerator: () -> String = { NSUUID().UUIDString.lowercase() },
) : MealPhotoStorage {

    override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> =
        withContext(ioDispatcher) {
            if (jpegBytes.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("JPEG bytes must not be empty"))
            }
            try {
                val relativePath = MealPhotoPathValidator.buildRelativePath(idGenerator())
                val documentsDir = documentDirectoryPath()
                val mealsDir = "$documentsDir/${MealPhotoPathValidator.MEALS_DIR_NAME}"
                val fileManager = NSFileManager.defaultManager

                if (!fileManager.fileExistsAtPath(mealsDir)) {
                    val created = fileManager.createDirectoryAtPath(
                        path = mealsDir,
                        withIntermediateDirectories = true,
                        attributes = null,
                        error = null,
                    )
                    if (!created) {
                        return@withContext Result.failure(IllegalStateException("Unable to create iOS meals directory"))
                    }
                }

                val targetPath = "$documentsDir/$relativePath"
                val written = jpegBytes.toNSData().writeToFile(path = targetPath, atomically = true)
                if (!written) {
                    return@withContext Result.failure(IllegalStateException("Failed to write meal photo to $relativePath"))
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
                val validated = MealPhotoPathValidator.requireValidRelativePath(relativePath)
                val targetPath = "${documentDirectoryPath()}/$validated"
                val fileManager = NSFileManager.defaultManager
                if (!fileManager.fileExistsAtPath(targetPath)) {
                    return@withContext Result.success(null)
                }
                val data = NSData.dataWithContentsOfFile(targetPath)
                    ?: return@withContext Result.success(null)
                Result.success(data.toByteArray())
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            }
        }

    override suspend fun deletePhoto(relativePath: String): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                val validated = MealPhotoPathValidator.requireValidRelativePath(relativePath)
                val targetPath = "${documentDirectoryPath()}/$validated"
                val fileManager = NSFileManager.defaultManager
                if (!fileManager.fileExistsAtPath(targetPath)) {
                    return@withContext Result.success(Unit)
                }
                val deleted = fileManager.removeItemAtPath(path = targetPath, error = null)
                if (!deleted) {
                    return@withContext Result.failure(IllegalStateException("Failed to delete meal photo at $relativePath"))
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            }
        }

    private fun documentDirectoryPath(): String {
        val documentDirectory = NSFileManager.defaultManager.URLForDirectory(
            directory = NSDocumentDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = false,
            error = null,
        )
        return requireNotNull(documentDirectory?.path) {
            "Unable to locate iOS NSDocumentDirectory for meal photo storage"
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
