package com.nazareech.nutrikey.shared.domain.model

import kotlinx.serialization.Serializable

enum class ChatMessageRole {
    USER,
    ASSISTANT;

    companion object {
        fun fromStorage(raw: String): ChatMessageRole =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: USER
    }
}

@Serializable
enum class ChatToolActionType {
    LOG_MEAL,
    LOG_WATER,
    LOG_WEIGHT,
}

@Serializable
data class ExecutedToolAction(
    val actionId: String,
    val callId: String,
    val type: ChatToolActionType,
    val entityId: String,
    val summary: String,
    val date: String,
    val isUndone: Boolean = false,
)

data class ChatMessage(
    val id: String,
    val date: String,
    val role: ChatMessageRole,
    val content: String,
    val executedActions: List<ExecutedToolAction> = emptyList(),
    val linkedEntityId: String? = null,
    val providerType: AiProviderType? = null,
    val timestamp: Long,
)

data class ToolExecutionOutcome(
    val callId: String,
    val toolName: String,
    val isSuccess: Boolean,
    val resultPayloadJson: String,
    val executedAction: ExecutedToolAction? = null,
)

data class ChatTurnResult(
    val userMessage: ChatMessage,
    val assistantMessage: ChatMessage,
    val executedActions: List<ExecutedToolAction>,
    val toolRoundsExecuted: Int,
    val hitMaxToolRounds: Boolean,
)
