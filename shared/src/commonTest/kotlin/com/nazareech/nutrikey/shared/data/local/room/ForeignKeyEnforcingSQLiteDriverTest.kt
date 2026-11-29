package com.nazareech.nutrikey.shared.data.local.room

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.SQLITE_OPEN_CREATE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_FULLMUTEX
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    @Test
    fun fullMutexOpenFlagsIncludeSerializedThreadSafetyMode() {
        val flags = ForeignKeyEnforcingSQLiteDriver.FULL_MUTEX_OPEN_FLAGS
        assertTrue((flags and SQLITE_OPEN_READWRITE) != 0)
        assertTrue((flags and SQLITE_OPEN_CREATE) != 0)
        assertTrue((flags and SQLITE_OPEN_FULLMUTEX) != 0)
    }

    @Test
    fun openClosesConnectionWhenPragmaExecutionThrows() {
        val failingConnection = RecordingSQLiteConnection(failOnStep = true)
        val delegate = object : SQLiteDriver {
            override fun open(fileName: String): SQLiteConnection = failingConnection
        }
        val driver = ForeignKeyEnforcingSQLiteDriver(delegate = delegate)

        assertFailsWith<IllegalStateException> {
            driver.open("nutrikey.db")
        }
        assertTrue(failingConnection.closed)
    }

    private class RecordingSQLiteDriver : SQLiteDriver {
        val openedFiles = mutableListOf<String>()

        override val hasConnectionPool: Boolean = true

        override fun open(fileName: String): SQLiteConnection {
            openedFiles += fileName
            return RecordingSQLiteConnection()
        }
    }

    private class RecordingSQLiteConnection(
        private val failOnStep: Boolean = false,
    ) : SQLiteConnection {
        val executedSql = mutableListOf<String>()
        var closed: Boolean = false

        override fun prepare(sql: String): SQLiteStatement =
            RecordingSQLiteStatement(sql, executedSql, failOnStep)

        override fun close() {
            closed = true
        }
    }

    private class RecordingSQLiteStatement(
        private val sql: String,
        private val sink: MutableList<String>,
        private val failOnStep: Boolean,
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
            if (failOnStep) throw IllegalStateException("Simulated pragma failure")
            sink += sql
            return false
        }

        override fun reset() = Unit
        override fun clearBindings() = Unit
        override fun close() = Unit
    }
}
