package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chat_messages",
    indices = [Index(value = ["date"])],
)
data class ChatMessageEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "role")
    val role: String,
    @ColumnInfo(name = "content")
    val content: String,
    @ColumnInfo(name = "tool_call_json")
    val toolCallJson: String? = null,
    @ColumnInfo(name = "linked_entity_id")
    val linkedEntityId: String? = null,
    @ColumnInfo(name = "provider_type")
    val providerType: String? = null,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
)
