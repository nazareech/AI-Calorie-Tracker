package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.ChatMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: ChatMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<ChatMessageEntity>)

    @Query("SELECT * FROM chat_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ChatMessageEntity?

    @Query("UPDATE chat_messages SET tool_call_json = :toolCallJson WHERE id = :id")
    suspend fun updateToolCallJson(id: String, toolCallJson: String?)

    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE date = :date ORDER BY timestamp ASC")
    suspend fun getByDate(date: String): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE linked_entity_id = :linkedEntityId LIMIT 1")
    suspend fun getByLinkedEntityId(linkedEntityId: String): ChatMessageEntity?

    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC")
    suspend fun getAll(): List<ChatMessageEntity>

    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM chat_messages")
    suspend fun deleteAll()
}
