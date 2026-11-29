package com.nazareech.nutrikey.shared.presentation.chat

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.ChatRepository
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.ChatMessage
import com.nazareech.nutrikey.shared.domain.usecase.SendChatMessageUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UndoChatActionUseCase
import com.nazareech.nutrikey.shared.presentation.common.PresentationAiError
import com.nazareech.nutrikey.shared.presentation.common.toPresentationAiError
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isSending: Boolean = false,
    val undoingActionIds: Set<String> = emptySet(),
    val activeProviderType: AiProviderType? = null,
    val activeModelId: String? = null,
    val hasActiveApiKey: Boolean = false,
    val error: PresentationAiError? = null,
)

/**
 * Shared SKIE-friendly AI Nutritionist Chat StateHolder supporting reactive history, Function Calling
 * action chips with one-tap `Undo` (`UndoChatActionUseCase`), and typed `AiError` surfacing (FR-4).
 */
class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val sendChatMessageUseCase: SendChatMessageUseCase,
    private val undoChatActionUseCase: UndoChatActionUseCase,
    private val aiProviderRepository: AiProviderRepository,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    init {
        observeMessages()
        observeActiveProvider()
    }

    fun updateInputText(text: String) {
        _uiState.update { it.copy(inputText = text, error = null) }
    }

    fun sendMessage(overrideText: String? = null): Job = scope.launch {
        if (_uiState.value.isSending) return@launch
        val messageText = (overrideText ?: _uiState.value.inputText).trim()
        if (messageText.isEmpty()) return@launch

        _uiState.update {
            it.copy(
                inputText = if (overrideText == null) "" else it.inputText,
                isSending = true,
                error = null,
            )
        }

        sendChatMessageUseCase(
            userText = messageText,
            date = dateTimeProvider.todayIsoDate(),
        ).fold(
            onSuccess = {
                _uiState.update { it.copy(isSending = false, error = null) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isSending = false,
                        error = err.toPresentationAiError(),
                    )
                }
            },
        )
    }

    fun undoAction(messageId: String, actionId: String): Job = scope.launch {
        if (actionId in _uiState.value.undoingActionIds) return@launch
        _uiState.update {
            it.copy(
                undoingActionIds = it.undoingActionIds + actionId,
                error = null,
            )
        }

        undoChatActionUseCase(messageId = messageId, actionId = actionId).fold(
            onSuccess = {
                _uiState.update { it.copy(undoingActionIds = it.undoingActionIds - actionId) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        undoingActionIds = it.undoingActionIds - actionId,
                        error = err.toPresentationAiError(),
                    )
                }
            },
        )
    }

    fun clearHistory(): Job = scope.launch {
        runCatching { chatRepository.clearHistory() }.onFailure { err ->
            _uiState.update { it.copy(error = err.toPresentationAiError()) }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun observeMessages() {
        scope.launch {
            chatRepository.observeRecentMessages().collect { messages ->
                _uiState.update { it.copy(messages = messages) }
            }
        }
    }

    private fun observeActiveProvider() {
        scope.launch {
            aiProviderRepository.observeActiveProviderSettings().collect { active ->
                _uiState.update {
                    it.copy(
                        activeProviderType = active?.providerType,
                        activeModelId = active?.selectedModel,
                        hasActiveApiKey = active?.hasApiKey ?: false,
                    )
                }
            }
        }
    }
}
