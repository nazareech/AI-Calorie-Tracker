package com.nazareech.nutrikey.shared.platform

import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase

expect class DatabaseDriverFactory {
    fun createBuilder(): RoomDatabase.Builder<AppDatabase>
}
