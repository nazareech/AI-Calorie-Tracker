package com.nazareech.nutrikey.shared.data.local.room

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL

class ForeignKeyEnforcingSQLiteDriver(
    private val delegate: SQLiteDriver = BundledSQLiteDriver(),
) : SQLiteDriver by delegate {

    override fun open(fileName: String): SQLiteConnection =
        delegate.open(fileName).also { connection ->
            connection.execSQL(ENABLE_FOREIGN_KEYS_PRAGMA)
        }

    companion object {
        const val ENABLE_FOREIGN_KEYS_PRAGMA = "PRAGMA foreign_keys = ON"
    }
}
