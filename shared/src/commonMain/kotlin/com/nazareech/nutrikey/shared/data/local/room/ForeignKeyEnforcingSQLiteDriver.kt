package com.nazareech.nutrikey.shared.data.local.room

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_CREATE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_FULLMUTEX
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import androidx.sqlite.execSQL

class ForeignKeyEnforcingSQLiteDriver(
    private val delegate: SQLiteDriver = BundledSQLiteDriver(),
) : SQLiteDriver by delegate {

    override fun open(fileName: String): SQLiteConnection {
        val connection = if (delegate is BundledSQLiteDriver) {
            delegate.open(fileName, FULL_MUTEX_OPEN_FLAGS)
        } else {
            delegate.open(fileName)
        }
        try {
            connection.execSQL(ENABLE_FOREIGN_KEYS_PRAGMA)
        } catch (t: Throwable) {
            runCatching { connection.close() }
            throw t
        }
        return connection
    }

    companion object {
        const val ENABLE_FOREIGN_KEYS_PRAGMA = "PRAGMA foreign_keys = ON"
        const val FULL_MUTEX_OPEN_FLAGS: Int =
            SQLITE_OPEN_READWRITE or SQLITE_OPEN_CREATE or SQLITE_OPEN_FULLMUTEX
    }
}
