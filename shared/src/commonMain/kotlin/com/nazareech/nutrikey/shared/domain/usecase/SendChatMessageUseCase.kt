package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatRole
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.ChatRepository
import com.nazareech.nutrikey.shared.domain.chat.AiToolExecutor
import com.nazareech.nutrikey.shared.domain.chat.ChatContextBuilder
import com.nazareech.nutrikey.shared.domain.model.ChatMessage
import com.nazareech.nutrikey.shared.domain.model.ChatMessageRole
import com.nazareech.nutrikey.shared.domain.model.ChatTurnResult
import com.nazareech.nutrikey.shared.domain.model.ExecutedToolAction
import com.nazareech.nutrikey.shared.domain.prompts.ToolDefinitions
import kotlinx.coroutines.CancellationException
import kotlin.math.max

/**
 * Orchestrates a full AI assistant chat turn with multi-round Function Calling:
 * 1. Persists the user's message to `chat_messages` BEFORE invoking the network so input is never lost.
 * 2. Builds a token-bounded sliding history window + fresh daily nutrition context system prompt.
 * 3. Loops Function Calling rounds (`log_meal`, `log_water`, `log_weight`) via [AiToolExecutor] up to
 *    [maxToolRounds] (default 3) to prevent runaway LLM loops, rebuilding context after tool mutations.
 * 4. Persists the final assistant response along with [ExecutedToolAction] metadata for UI Undo chips.
 */
class SendChatMessageUseCase(
    private val chatRepository: ChatRepository,
    private val chatContextBuilder: ChatContextBuilder,
    private val aiProviderRepository: AiProviderRepository,
    private val aiToolExecutor: AiToolExecutor,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val maxToolRounds: Int = DEFAULT_MAX_TOOL_ROUNDS,
    private val historyWindowSize: Int = ChatContextBuilder.DEFAULT_HISTORY_WINDOW_SIZE,
) {
    init {
        require(maxToolRounds in 1..MAX_ALLOWED_TOOL_ROUNDS) {
            "maxToolRounds must be within 1..$MAX_ALLOWED_TOOL_ROUNDS, was $maxToolRounds"
        }
        require(historyWindowSize in 1..ChatContextBuilder.MAX_HISTORY_WINDOW_SIZE) {
            "historyWindowSize must be within 1..${ChatContextBuilder.MAX_HISTORY_WINDOW_SIZE}, was $historyWindowSize"
        }
    }

    suspend operator fun invoke(
        userText: String,
        date: String = dateTimeProvider.todayIsoDate(),
        language: AppLanguage? = null,
    ): Result<ChatTurnResult> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        val trimmedText = userText.trim()
        if (trimmedText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Chat message must not be blank"))
        }

        // Persist user message BEFORE any AI call so text is preserved even on AiError / offline failure.
        val userTimestamp = dateTimeProvider.nowEpochMs()
        val userMessage = ChatMessage(
            id = idGenerator.nextId(),
            date = normalizedDate,
            role = ChatMessageRole.USER,
            content = trimmedText,
            timestamp = userTimestamp,
        )
        try {
            chatRepository.saveMessage(userMessage)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return Result.failure(t)
        }

        val resolved = aiProviderRepository.resolveActiveProvider()
            .getOrElse { return Result.failure(it) }

        val effectiveLanguage = language ?: languageManager.currentLanguage.value
        val recentHistory = chatRepository.getRecentMessagesChronological(historyWindowSize)
        val conversation = chatContextBuilder
            .buildConversationWindow(recentHistory, maxMessages = historyWindowSize)
            .toMutableList()

        val allExecutedActions = mutableListOf<ExecutedToolAction>()
        var toolRoundsExecuted = 0
        var hitMaxToolRounds = false
        var finalAssistantText: String? = null

        while (true) {
            val systemPrompt = chatContextBuilder.buildSystemPrompt(
                date = normalizedDate,
                language = effectiveLanguage,
            )
            val toolsAllowed = toolRoundsExecuted < maxToolRounds
            val response = resolved.provider.sendChatMessage(
                config = resolved.config,
                systemPrompt = systemPrompt,
                messages = conversation.toList(),
                tools = if (toolsAllowed) ToolDefinitions.defaultTools else emptyList(),
            ).getOrElse { return Result.failure(it) }

            if (response.toolCalls.isEmpty()) {
                finalAssistantText = response.textContent
                break
            }

            if (!toolsAllowed) {
                hitMaxToolRounds = true
                finalAssistantText = response.textContent
                break
            }

            conversation += AiMessagePayload(
                role = AiChatRole.ASSISTANT,
                content = response.textContent,
                toolCalls = response.toolCalls,
            )

            for (toolCall in response.toolCalls) {
                val outcome = aiToolExecutor.execute(toolCall = toolCall, date = normalizedDate)
                outcome.executedAction?.let { allExecutedActions += it }
                conversation += AiMessagePayload(
                    role = AiChatRole.TOOL,
                    content = outcome.resultPayloadJson,
                    toolCallId = outcome.callId,
                    toolName = outcome.toolName,
                )
            }

            toolRoundsExecuted += 1
        }

        val resolvedContent = finalAssistantText
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: allExecutedActions.joinToString(separator = "; ") { it.summary }.ifEmpty { "OK" }

        val assistantTimestamp = max(dateTimeProvider.nowEpochMs(), userTimestamp + 1L)
        val assistantMessage = ChatMessage(
            id = idGenerator.nextId(),
            date = normalizedDate,
            role = ChatMessageRole.ASSISTANT,
            content = resolvedContent,
            executedActions = allExecutedActions.toList(),
            linkedEntityId = allExecutedActions.firstOrNull()?.entityId,
            providerType = resolved.config.providerType,
            timestamp = assistantTimestamp,
        )

        return try {
            chatRepository.saveMessage(assistantMessage)
            Result.success(
                ChatTurnResult(
                    userMessage = userMessage,
                    assistantMessage = assistantMessage,
                    executedActions = assistantMessage.executedActions,
                    toolRoundsExecuted = toolRoundsExecuted,
                    hitMaxToolRounds = hitMaxToolRounds,
                ),
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    companion object {
        const val DEFAULT_MAX_TOOL_ROUNDS = 3
        const val MAX_ALLOWED_TOOL_ROUNDS = 5
    }
}
