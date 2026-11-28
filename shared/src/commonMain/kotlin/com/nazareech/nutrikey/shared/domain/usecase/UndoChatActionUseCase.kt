package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.data.repository.ChatRepository
import com.nazareech.nutrikey.shared.domain.chat.AiToolExecutor
import com.nazareech.nutrikey.shared.domain.model.ChatMessage
import kotlinx.coroutines.CancellationException

/**
 * Reverts a previously executed AI chat tool action in Room/storage and marks the corresponding
 * action chip as `isUndone = true` in `chat_messages.tool_call_json`.
 */
class UndoChatActionUseCase(
    private val chatRepository: ChatRepository,
    private val aiToolExecutor: AiToolExecutor,
) {
    suspend operator fun invoke(
        messageId: String,
        actionId: String,
    ): Result<ChatMessage> {
        val trimmedMessageId = messageId.trim()
        val trimmedActionId = actionId.trim()
        if (trimmedMessageId.isEmpty() || trimmedActionId.isEmpty()) {
            return Result.failure(IllegalArgumentException("messageId and actionId must not be blank"))
        }

        return try {
            val message = chatRepository.getMessageById(trimmedMessageId)
                ?: return Result.failure(IllegalArgumentException("Chat message not found: $trimmedMessageId"))

            val action = message.executedActions.firstOrNull { it.actionId == trimmedActionId }
                ?: return Result.failure(
                    IllegalArgumentException("Tool action '$trimmedActionId' not found on message '$trimmedMessageId'"),
                )

            if (action.isUndone) {
                return Result.success(message)
            }

            aiToolExecutor.undoToolAction(action)
                .getOrElse { return Result.failure(it) }

            val updated = chatRepository.markActionUndone(
                messageId = trimmedMessageId,
                actionId = trimmedActionId,
            ) ?: message.copy(
                executedActions = message.executedActions.map {
                    if (it.actionId == trimmedActionId) it.copy(isUndone = true) else it
                },
            )
            Result.success(updated)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }
}
