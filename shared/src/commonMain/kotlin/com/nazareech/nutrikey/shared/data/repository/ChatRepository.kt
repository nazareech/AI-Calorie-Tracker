package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.data.local.dao.ChatMessageDao
import com.nazareech.nutrikey.shared.data.local.entity.ChatMessageEntity
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.ChatMessage
import com.nazareech.nutrikey.shared.domain.model.ChatMessageRole
import com.nazareech.nutrikey.shared.domain.model.ExecutedToolAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

class ChatRepository(
    private val chatMessageDao: ChatMessageDao,
    private val json: Json = NutriKeyJson,
) {
    private val actionsSerializer = ListSerializer(ExecutedToolAction.serializer())

    /**
     * Observes the latest [limit] messages ordered chronologically (oldest -> newest) for chat UI rendering.
     */
    fun observeRecentMessages(limit: Int = DEFAULT_OBSERVE_LIMIT): Flow<List<ChatMessage>> =
        chatMessageDao.observeRecent(limit).map { rows ->
            rows.asReversed().map { it.toDomain() }
        }

    suspend fun getRecentMessagesChronological(limit: Int): List<ChatMessage> =
        chatMessageDao.getRecent(limit).asReversed().map { it.toDomain() }

    suspend fun getMessageById(id: String): ChatMessage? =
        chatMessageDao.getById(id)?.toDomain()

    suspend fun getAllMessages(): List<ChatMessage> =
        chatMessageDao.getAll().map { it.toDomain() }

    suspend fun saveMessage(message: ChatMessage) {
        val serializedActions = if (message.executedActions.isEmpty()) {
            null
        } else {
            json.encodeToString(actionsSerializer, message.executedActions)
        }
        val effectiveLinkedEntityId = message.linkedEntityId
            ?: message.executedActions.firstOrNull()?.entityId

        chatMessageDao.upsert(
            ChatMessageEntity(
                id = message.id,
                date = message.date,
                role = message.role.name,
                content = message.content,
                toolCallJson = serializedActions,
                linkedEntityId = effectiveLinkedEntityId,
                providerType = message.providerType?.name,
                timestamp = message.timestamp,
            ),
        )
    }

    suspend fun markActionUndone(
        messageId: String,
        actionId: String,
    ): ChatMessage? {
        val existing = getMessageById(messageId) ?: return null
        val updatedActions = existing.executedActions.map { action ->
            if (action.actionId == actionId) action.copy(isUndone = true) else action
        }
        val serialized = if (updatedActions.isEmpty()) {
            null
        } else {
            json.encodeToString(actionsSerializer, updatedActions)
        }
        chatMessageDao.updateToolCallJson(id = messageId, toolCallJson = serialized)
        return existing.copy(executedActions = updatedActions)
    }

    suspend fun clearHistory() {
        chatMessageDao.deleteAll()
    }

    private fun ChatMessageEntity.toDomain(): ChatMessage {
        val actions = toolCallJson
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                runCatching { json.decodeFromString(actionsSerializer, raw) }.getOrDefault(emptyList())
            }
            .orEmpty()

        val parsedProvider = providerType?.let { raw ->
            AiProviderType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        }

        return ChatMessage(
            id = id,
            date = date,
            role = ChatMessageRole.fromStorage(role),
            content = content,
            executedActions = actions,
            linkedEntityId = linkedEntityId,
            providerType = parsedProvider,
            timestamp = timestamp,
        )
    }

    companion object {
        const val DEFAULT_OBSERVE_LIMIT = 100
    }
}
