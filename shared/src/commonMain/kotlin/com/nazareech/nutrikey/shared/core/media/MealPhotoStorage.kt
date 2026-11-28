package com.nazareech.nutrikey.shared.core.media

object MealPhotoPathValidator {
    const val MEALS_DIR_NAME = "meals"
    const val PHOTO_EXTENSION = ".jpg"

    private val SAFE_RELATIVE_PATH_REGEX = Regex("^meals/[A-Za-z0-9_-]+\\.jpg$")

    fun isValidRelativePath(relativePath: String): Boolean =
        SAFE_RELATIVE_PATH_REGEX.matches(relativePath)

    fun requireValidRelativePath(relativePath: String): String {
        require(isValidRelativePath(relativePath)) {
            "Unsafe or invalid meal photo relative path: '$relativePath'"
        }
        return relativePath
    }

    fun buildRelativePath(photoId: String): String {
        val candidate = "$MEALS_DIR_NAME/$photoId$PHOTO_EXTENSION"
        return requireValidRelativePath(candidate)
    }
}

interface MealPhotoStorage {
    /**
     * Saves compressed JPEG bytes into private app storage and returns a stable relative path
     * in the format `meals/{uuid}.jpg`.
     */
    suspend fun savePhoto(jpegBytes: ByteArray): Result<String>

    /**
     * Reads previously saved meal photo bytes by relative path (`meals/{uuid}.jpg`),
     * returning `null` if the file no longer exists. Rejects path traversal attempts.
     */
    suspend fun readPhoto(relativePath: String): Result<ByteArray?>

    /**
     * Idempotently deletes a meal photo by relative path (`meals/{uuid}.jpg`).
     * Succeeds even if the file does not exist. Rejects path traversal attempts.
     */
    suspend fun deletePhoto(relativePath: String): Result<Unit>
}
