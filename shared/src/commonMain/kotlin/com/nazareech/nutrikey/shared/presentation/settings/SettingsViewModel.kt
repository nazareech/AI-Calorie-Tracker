package com.nazareech.nutrikey.shared.presentation.settings

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.backup.BackupImportMode
import com.nazareech.nutrikey.shared.data.backup.BackupSummary
import com.nazareech.nutrikey.shared.data.backup.JsonBackupManager
import com.nazareech.nutrikey.shared.data.remote.ai.AiProviderDefaults
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.AiProviderSettingsItem
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.UserProfile
import com.nazareech.nutrikey.shared.domain.usecase.ToggleBurnedCaloriesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesInput
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesUseCase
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

sealed interface ConnectionTestState {
    data object Idle : ConnectionTestState
    data object Testing : ConnectionTestState
    data object Success : ConnectionTestState
    data class Failed(val error: PresentationAiError) : ConnectionTestState
}

sealed interface BackupActionState {
    data object Idle : BackupActionState
    data object Exporting : BackupActionState
    data class ExportReady(
        val suggestedFileName: String,
        val jsonContent: String,
    ) : BackupActionState

    data object Importing : BackupActionState
    data class ImportSuccess(val summary: BackupSummary) : BackupActionState
    data class Failed(val message: String) : BackupActionState
}

data class SettingsUiState(
    val profile: UserProfile? = null,
    val providers: List<AiProviderSettingsItem> = emptyList(),
    val selectedProviderType: AiProviderType = AiProviderType.GEMINI,
    val draftModelId: String = AiProviderDefaults.defaultModel(AiProviderType.GEMINI).id,
    val draftCustomBaseUrl: String = "",
    val draftSupportsVision: Boolean = AiProviderDefaults.defaultModel(AiProviderType.GEMINI).supportsVision,
    /**
     * Strictly holds unsaved user keystrokes only — never prefilled with stored secrets from
     * `SecureKeyStorage` (stored presence is represented solely by [selectedProviderHasApiKey]).
     */
    val draftApiKeyInput: String = "",
    val selectedProviderHasApiKey: Boolean = false,
    val selectedProviderIsActive: Boolean = false,
    val connectionTestState: ConnectionTestState = ConnectionTestState.Idle,
    val isSavingProvider: Boolean = false,
    val addBurnedCaloriesToTarget: Boolean = false,
    val progressTrackingEnabled: Boolean = true,
    val weeklyReminderEnabled: Boolean = true,
    val weeklyReminderDayOfWeek: Int = 7,
    val weeklyReminderTime: String = "09:00",
    val weeklyReportPromptEnabled: Boolean = true,
    val weeklyReportPromptTime: String = "10:00",
    val activeLanguage: AppLanguage = AppLanguage.EN,
    val backupPreview: BackupSummary? = null,
    val backupState: BackupActionState = BackupActionState.Idle,
    val errorMessage: String? = null,
)

/**
 * Shared SKIE-friendly Settings StateHolder covering BYOK AI provider configuration (6 providers),
 * draft API key validation (`validateDraftConnection`), burned calories toggle, progress & local
 * notification preferences, app language (`uk`/`en`/`pl`), and atomic JSON backup export/import.
 */
class SettingsViewModel(
    private val aiProviderRepository: AiProviderRepository,
    private val userProfileRepository: UserProfileRepository,
    private val toggleBurnedCaloriesUseCase: ToggleBurnedCaloriesUseCase,
    private val updateNotificationPreferencesUseCase: UpdateNotificationPreferencesUseCase,
    private val languageManager: AppLanguageManager,
    private val jsonBackupManager: JsonBackupManager,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(
        SettingsUiState(activeLanguage = languageManager.currentLanguage.value),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private var hasInitializedSelectedProvider = false

    init {
        observeProviders()
        observeProfile()
        observeLanguage()
    }

    fun selectProvider(providerType: AiProviderType) {
        hasInitializedSelectedProvider = true
        val item = _uiState.value.providers.firstOrNull { it.providerType == providerType }
        val defaultModel = AiProviderDefaults.defaultModel(providerType)
        _uiState.update { state ->
            state.copy(
                selectedProviderType = providerType,
                draftModelId = item?.selectedModel ?: defaultModel.id,
                draftCustomBaseUrl = item?.customBaseUrl.orEmpty(),
                draftSupportsVision = item?.supportsVision ?: defaultModel.supportsVision,
                draftApiKeyInput = "",
                selectedProviderHasApiKey = item?.hasApiKey ?: false,
                selectedProviderIsActive = item?.isActive ?: false,
                connectionTestState = ConnectionTestState.Idle,
                errorMessage = null,
            )
        }
    }

    fun updateDraftModelId(modelId: String) {
        val provider = _uiState.value.selectedProviderType
        val inferredVision = AiProviderDefaults.supportsVision(provider, modelId)
        _uiState.update {
            it.copy(
                draftModelId = modelId,
                draftSupportsVision = inferredVision,
                connectionTestState = ConnectionTestState.Idle,
                errorMessage = null,
            )
        }
    }

    fun updateDraftCustomBaseUrl(baseUrl: String) {
        _uiState.update {
            it.copy(
                draftCustomBaseUrl = baseUrl,
                connectionTestState = ConnectionTestState.Idle,
                errorMessage = null,
            )
        }
    }

    fun updateDraftSupportsVision(supportsVision: Boolean) {
        _uiState.update { it.copy(draftSupportsVision = supportsVision) }
    }

    fun updateDraftApiKeyInput(rawKeyInput: String) {
        _uiState.update {
            it.copy(
                draftApiKeyInput = rawKeyInput,
                connectionTestState = ConnectionTestState.Idle,
                errorMessage = null,
            )
        }
    }

    fun saveProviderSettings(activate: Boolean = true): Job = scope.launch {
        val state = _uiState.value
        if (state.isSavingProvider) return@launch
        _uiState.update { it.copy(isSavingProvider = true, errorMessage = null) }

        val draftSecret = AiProviderDefaults.sanitizeApiKey(state.draftApiKeyInput)
            .takeIf { it.isNotEmpty() }
            ?.let(::SecretValue)
        val normalizedModel = AiProviderDefaults.normalizeModelId(
            providerType = state.selectedProviderType,
            rawModelId = state.draftModelId,
        )
        val normalizedBaseUrl = AiProviderDefaults.sanitizeBaseUrl(state.draftCustomBaseUrl)
            .takeIf { it.isNotEmpty() }

        aiProviderRepository.saveProviderConfiguration(
            providerType = state.selectedProviderType,
            selectedModel = normalizedModel,
            customBaseUrl = normalizedBaseUrl,
            supportsVision = state.draftSupportsVision,
            apiKey = draftSecret,
            activate = activate,
        ).fold(
            onSuccess = {
                _uiState.update {
                    it.copy(
                        isSavingProvider = false,
                        draftModelId = normalizedModel,
                        draftCustomBaseUrl = normalizedBaseUrl.orEmpty(),
                        draftApiKeyInput = "",
                        errorMessage = null,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isSavingProvider = false,
                        errorMessage = err.message ?: "Failed to save AI provider configuration",
                    )
                }
            },
        )
    }

    fun activateSelectedProvider(): Job = scope.launch {
        val provider = _uiState.value.selectedProviderType
        aiProviderRepository.setActiveProvider(provider).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to activate provider") }
        }
    }

    fun deleteSelectedProviderApiKey(): Job = scope.launch {
        val provider = _uiState.value.selectedProviderType
        aiProviderRepository.deleteApiKey(provider).fold(
            onSuccess = {
                _uiState.update {
                    it.copy(
                        draftApiKeyInput = "",
                        connectionTestState = ConnectionTestState.Idle,
                        errorMessage = null,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "Failed to delete API key") }
            },
        )
    }

    fun validateDraftConnection(): Job = scope.launch {
        val state = _uiState.value
        _uiState.update {
            it.copy(connectionTestState = ConnectionTestState.Testing, errorMessage = null)
        }

        val draftKey = AiProviderDefaults.sanitizeApiKey(state.draftApiKeyInput)
            .takeIf { it.isNotEmpty() }
            ?.let(::SecretValue)
        val normalizedModel = AiProviderDefaults.normalizeModelId(
            providerType = state.selectedProviderType,
            rawModelId = state.draftModelId,
        )
        val normalizedBaseUrl = AiProviderDefaults.sanitizeBaseUrl(state.draftCustomBaseUrl)
            .takeIf { it.isNotEmpty() }

        aiProviderRepository.validateDraftConnection(
            providerType = state.selectedProviderType,
            modelId = normalizedModel,
            draftApiKey = draftKey,
            customBaseUrl = normalizedBaseUrl,
            supportsVision = state.draftSupportsVision,
        ).fold(
            onSuccess = {
                _uiState.update { it.copy(connectionTestState = ConnectionTestState.Success) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(connectionTestState = ConnectionTestState.Failed(err.toPresentationAiError()))
                }
            },
        )
    }

    fun setAddBurnedCaloriesToTarget(enabled: Boolean): Job = scope.launch {
        toggleBurnedCaloriesUseCase(enabled).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to update burned calories setting") }
        }
    }

    fun setProgressTrackingEnabled(enabled: Boolean): Job = scope.launch {
        val state = _uiState.value
        applyNotificationPreferences(
            UpdateNotificationPreferencesInput(
                progressTrackingEnabled = enabled,
                weeklyReminderEnabled = state.weeklyReminderEnabled,
                weeklyReminderDayOfWeek = state.weeklyReminderDayOfWeek,
                weeklyReminderTime = state.weeklyReminderTime,
                weeklyReportPromptEnabled = state.weeklyReportPromptEnabled,
                weeklyReportPromptTime = state.weeklyReportPromptTime,
            ),
        )
    }

    fun setWeeklyReminder(
        enabled: Boolean,
        dayOfWeek: Int = _uiState.value.weeklyReminderDayOfWeek,
        time: String = _uiState.value.weeklyReminderTime,
    ): Job = scope.launch {
        val state = _uiState.value
        applyNotificationPreferences(
            UpdateNotificationPreferencesInput(
                progressTrackingEnabled = state.progressTrackingEnabled,
                weeklyReminderEnabled = enabled,
                weeklyReminderDayOfWeek = dayOfWeek,
                weeklyReminderTime = time,
                weeklyReportPromptEnabled = state.weeklyReportPromptEnabled,
                weeklyReportPromptTime = state.weeklyReportPromptTime,
            ),
        )
    }

    fun setWeeklyReportPrompt(
        enabled: Boolean,
        time: String = _uiState.value.weeklyReportPromptTime,
    ): Job = scope.launch {
        val state = _uiState.value
        applyNotificationPreferences(
            UpdateNotificationPreferencesInput(
                progressTrackingEnabled = state.progressTrackingEnabled,
                weeklyReminderEnabled = state.weeklyReminderEnabled,
                weeklyReminderDayOfWeek = state.weeklyReminderDayOfWeek,
                weeklyReminderTime = state.weeklyReminderTime,
                weeklyReportPromptEnabled = enabled,
                weeklyReportPromptTime = time,
            ),
        )
    }

    fun setLanguage(language: AppLanguage): Job = scope.launch {
        languageManager.setLanguage(
            language = language,
            updatedAtEpochMs = dateTimeProvider.nowEpochMs(),
        )
    }

    fun exportBackup(): Job = scope.launch {
        _uiState.update { it.copy(backupState = BackupActionState.Exporting, errorMessage = null) }
        jsonBackupManager.exportBackupJson().fold(
            onSuccess = { exportedJson ->
                _uiState.update {
                    it.copy(
                        backupState = BackupActionState.ExportReady(
                            suggestedFileName = jsonBackupManager.suggestedBackupFileName(),
                            jsonContent = exportedJson,
                        ),
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(backupState = BackupActionState.Failed(err.message ?: "Backup export failed"))
                }
            },
        )
    }

    fun inspectBackupJson(rawJson: String) {
        jsonBackupManager.inspectBackup(rawJson).fold(
            onSuccess = { summary ->
                _uiState.update { it.copy(backupPreview = summary, errorMessage = null) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        backupPreview = null,
                        backupState = BackupActionState.Failed(err.message ?: "Invalid backup file"),
                    )
                }
            },
        )
    }

    fun importBackupJson(
        rawJson: String,
        mode: BackupImportMode = BackupImportMode.REPLACE_ALL,
    ): Job = scope.launch {
        _uiState.update { it.copy(backupState = BackupActionState.Importing, errorMessage = null) }
        jsonBackupManager.importBackupJson(rawJson = rawJson, mode = mode).fold(
            onSuccess = { summary ->
                _uiState.update {
                    it.copy(
                        backupPreview = null,
                        backupState = BackupActionState.ImportSuccess(summary),
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(backupState = BackupActionState.Failed(err.message ?: "Backup import failed"))
                }
            },
        )
    }

    fun resetBackupState() {
        _uiState.update { it.copy(backupState = BackupActionState.Idle, backupPreview = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private suspend fun applyNotificationPreferences(input: UpdateNotificationPreferencesInput) {
        updateNotificationPreferencesUseCase(input).onFailure { err ->
            _uiState.update {
                it.copy(errorMessage = err.message ?: "Failed to update notification preferences")
            }
        }
    }

    private fun observeProviders() {
        scope.launch {
            aiProviderRepository.observeAllProviderSettings().collect { items ->
                _uiState.update { state ->
                    val targetType = if (!hasInitializedSelectedProvider) {
                        hasInitializedSelectedProvider = true
                        items.firstOrNull { it.isActive }?.providerType ?: state.selectedProviderType
                    } else {
                        state.selectedProviderType
                    }
                    val selectedItem = items.firstOrNull { it.providerType == targetType }
                    val isInitialSwitch = targetType != state.selectedProviderType ||
                        state.providers.isEmpty()

                    state.copy(
                        providers = items,
                        selectedProviderType = targetType,
                        draftModelId = if (isInitialSwitch && selectedItem != null) {
                            selectedItem.selectedModel
                        } else {
                            state.draftModelId
                        },
                        draftCustomBaseUrl = if (isInitialSwitch && selectedItem != null) {
                            selectedItem.customBaseUrl.orEmpty()
                        } else {
                            state.draftCustomBaseUrl
                        },
                        draftSupportsVision = if (isInitialSwitch && selectedItem != null) {
                            selectedItem.supportsVision
                        } else {
                            state.draftSupportsVision
                        },
                        selectedProviderHasApiKey = selectedItem?.hasApiKey ?: false,
                        selectedProviderIsActive = selectedItem?.isActive ?: false,
                    )
                }
            }
        }
    }

    private fun observeProfile() {
        scope.launch {
            userProfileRepository.observeProfile().collect { profile ->
                if (profile != null) {
                    _uiState.update {
                        it.copy(
                            profile = profile,
                            addBurnedCaloriesToTarget = profile.addBurnedCaloriesToTarget,
                            progressTrackingEnabled = profile.progressTrackingEnabled,
                            weeklyReminderEnabled = profile.weeklyReminderEnabled,
                            weeklyReminderDayOfWeek = profile.weeklyReminderDayOfWeek,
                            weeklyReminderTime = profile.weeklyReminderTime,
                            weeklyReportPromptEnabled = profile.weeklyReportPromptEnabled,
                            weeklyReportPromptTime = profile.weeklyReportPromptTime,
                        )
                    }
                }
            }
        }
    }

    private fun observeLanguage() {
        scope.launch {
            languageManager.currentLanguage.collect { lang ->
                _uiState.update { it.copy(activeLanguage = lang) }
            }
        }
    }
}
