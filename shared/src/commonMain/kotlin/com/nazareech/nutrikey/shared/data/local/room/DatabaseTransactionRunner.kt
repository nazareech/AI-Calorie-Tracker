package com.nazareech.nutrikey.shared.data.local.room

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

interface DatabaseTransactionRunner {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
}

object DirectDatabaseTransactionRunner : DatabaseTransactionRunner {
    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
}

private class ActiveTransactionElement : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ActiveTransactionElement>
}

class RoomDatabaseTransactionRunner(
    private val database: AppDatabase,
) : DatabaseTransactionRunner {
    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        if (coroutineContext[ActiveTransactionElement] != null) {
            return block()
        }
        return database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                withContext(ActiveTransactionElement()) {
                    block()
                }
            }
        }
    }
}
