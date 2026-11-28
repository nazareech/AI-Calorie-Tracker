package com.nazareech.nutrikey.shared.data.local.room

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ForeignKeyEnforcingSQLiteDriverTest {

    @Test
    fun openEnablesForeignKeysPragmaOnEveryConnection() {
        val delegate = RecordingSQLiteDriver()
        val driver = ForeignKeyEnforcingSQLiteDriver(delegate = delegate)

        val firstConnection = driver.open("nutrikey.db")
        val secondConnection = driver.open(":memory:")

        assertEquals(listOf("nutrikey.db", ":memory:"), delegate.openedFiles)
        assertEquals(
            listOf(ForeignKeyEnforcingSQLiteDriver.ENABLE_FOREIGN_KEYS_PRAGMA),
            (firstConnection as RecordingSQLiteConnection).executedSql,
        )
        assertEquals(
            listOf(ForeignKeyEnforcingSQLiteDriver.ENABLE_FOREIGN_KEYS_PRAGMA),
            (secondConnection as RecordingSQLiteConnection).executedSql,
        )
        assertTrue(driver.hasConnectionPool)
    }

    private class RecordingSQLiteDriver : SQLiteDriver {
        val openedFiles = mutableListOf<String>()

        override val hasConnectionPool: Boolean = true

        override fun open(fileName: String): SQLiteConnection {
            openedFiles += fileName
            return RecordingSQLiteConnection()
        }
    }

    private class RecordingSQLiteConnection : SQLiteConnection {
        val executedSql = mutableListOf<String>()

        override fun prepare(sql: String): SQLiteStatement = RecordingSQLiteStatement(sql, executedSql)

        override fun close() = Unit
    }

    private class RecordingSQLiteStatement(
        private val sql: String,
        private val sink: MutableList<String>,
    ) : SQLiteStatement {
        override fun bindBlob(index: Int, value: ByteArray) = Unit
        override fun bindDouble(index: Int, value: Double) = Unit
        override fun bindLong(index: Int, value: Long) = Unit
        override fun bindText(index: Int, value: String) = Unit
        override fun bindNull(index: Int) = Unit
        override fun getBlob(index: Int): ByteArray = ByteArray(0)
        override fun getDouble(index: Int): Double = 0.0
        override fun getLong(index: Int): Long = 0L
        override fun getText(index: Int): String = ""
        override fun isNull(index: Int): Boolean = true
        override fun getColumnCount(): Int = 0
        override fun getColumnName(index: Int): String = ""
        override fun getColumnType(index: Int): Int = 0
        override fun step(): Boolean {
            sink += sql
            return false
        }

        override fun reset() = Unit
        override fun clearBindings() = Unit
        override fun close() = Unit
    }
}
