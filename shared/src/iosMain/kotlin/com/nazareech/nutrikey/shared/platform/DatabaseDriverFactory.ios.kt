package com.nazareech.nutrikey.shared.platform

import androidx.room.Room
import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.NUTRIKEY_DB_NAME
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

actual class DatabaseDriverFactory {
    actual fun createBuilder(): RoomDatabase.Builder<AppDatabase> {
        val dbFilePath = "${documentDirectoryPath()}/$NUTRIKEY_DB_NAME"
        return Room.databaseBuilder<AppDatabase>(name = dbFilePath)
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun documentDirectoryPath(): String {
        val documentDirectory = NSFileManager.defaultManager.URLForDirectory(
            directory = NSDocumentDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = false,
            error = null,
        )
        return requireNotNull(documentDirectory?.path) {
            "Unable to locate iOS NSDocumentDirectory for Room database"
        }
    }
}
