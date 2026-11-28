package com.nazareech.nutrikey.shared.data.local.room

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import at.released.wasm.sqlite.binary.aot.SqliteAndroidWasmEmscriptenIcuAot349
import at.released.wasm.sqlite.binary.aot.SqliteAndroidWasmEmscriptenIcuAot349Machine
import at.released.wasm.sqlite.driver.WasmSQLiteDriver
import at.released.wasm.sqlite.open.helper.chicory.ChicorySqliteEmbedder

/**
 * Pure-JVM Wasm SQLite driver for Windows/macOS/Linux host tests (no native .dll/.so files).
 * Adds [SQLiteConnection.inTransaction] tracking required by androidx.sqlite 2.7.x / Room 2.8.x.
 */
internal class TestWasmSQLiteDriver : SQLiteDriver {
    private val delegate: SQLiteDriver = WasmSQLiteDriver(ChicorySqliteEmbedder) {
        embedder {
            sqlite3Binary = SqliteAndroidWasmEmscriptenIcuAot349
            machineFactory = ::SqliteAndroidWasmEmscriptenIcuAot349Machine
        }
    }

    override val hasConnectionPool: Boolean
        get() = delegate.hasConnectionPool

    override fun open(fileName: String): SQLiteConnection =
        TransactionTrackingConnection(delegate.open(fileName))

    private class TransactionTrackingConnection(
        private val delegate: SQLiteConnection,
    ) : SQLiteConnection {
        private var transactionActive: Boolean = false

        override fun inTransaction(): Boolean = transactionActive

        override fun prepare(sql: String): SQLiteStatement {
            val normalized = sql.trimStart().uppercase()
            val stmt = delegate.prepare(sql)
            val transition = when {
                normalized.startsWith("BEGIN") -> true
                normalized.startsWith("COMMIT") -> false
                normalized.startsWith("END") -> false
                normalized.startsWith("ROLLBACK") && !normalized.startsWith("ROLLBACK TO") -> false
                else -> null
            }
            return if (transition == null) {
                stmt
            } else {
                TransactionTrackingStatement(stmt) { transactionActive = transition }
            }
        }

        override fun close() {
            transactionActive = false
            delegate.close()
        }
    }

    private class TransactionTrackingStatement(
        private val delegate: SQLiteStatement,
        private val onExecuted: () -> Unit,
    ) : SQLiteStatement by delegate {
        override fun step(): Boolean {
            val hasRow = delegate.step()
            onExecuted()
            return hasRow
        }
    }
}
