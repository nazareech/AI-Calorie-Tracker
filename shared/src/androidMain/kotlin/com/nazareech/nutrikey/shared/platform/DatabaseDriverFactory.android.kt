package com.nazareech.nutrikey.shared.platform

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.NUTRIKEY_DB_NAME
import kotlinx.coroutines.Dispatchers

actual class DatabaseDriverFactory(
    private val context: Context,
) {
    actual fun createBuilder(): RoomDatabase.Builder<AppDatabase> {
        val appContext = context.applicationContext
        val dbFile = appContext.getDatabasePath(NUTRIKEY_DB_NAME)
        dbFile.parentFile?.mkdirs()
        return Room.databaseBuilder<AppDatabase>(
            context = appContext,
            name = dbFile.absolutePath,
        ).setQueryCoroutineContext(Dispatchers.IO)
    }
}
