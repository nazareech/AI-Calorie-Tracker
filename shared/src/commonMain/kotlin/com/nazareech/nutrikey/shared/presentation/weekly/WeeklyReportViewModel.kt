package com.nazareech.nutrikey.shared.presentation.weekly

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import com.nazareech.nutrikey.shared.domain.model.WeeklyLocalStats
import com.nazareech.nutrikey.shared.domain.model.WeeklyReport
import com.nazareech.nutrikey.shared.domain.usecase.GenerateWeeklyReportUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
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

/**
 * Typed SKIE-friendly error model for the Weekly Report screen (Android Compose + iOS SwiftUI).
 */
sealed interface WeeklyReportError {
    data object MissingApiKey : WeeklyReportError
    data class InvalidApiKey(val provider: AiProviderType) : WeeklyReportError
    data class QuotaOrBalanceExceeded(val provider: AiProviderType) : WeeklyReportError
    data object NetworkUnavailable : WeeklyReportError
    data object Timeout : WeeklyReportError
    data class ProviderServerError(val provider: AiProviderType, val httpStatus: Int) : WeeklyReportError
    data class InvalidAiResponse(val reason: String) : WeeklyReportError
    data class ValidationError(val message: String) : WeeklyReportError
    data class Unexpected(val message: String) : WeeklyReportError
}

data class WeeklyReportArchiveItem(
    val id: String,
    val weekStartDate: String,
    val weekEndDate: String,
    val providerType: AiProviderType,
    val createdAt: Long,
)

data class WeeklyReportUiState(
    val selectedWeekStartDate: String,
    val selectedWeekEndDate: String,
    val isLoadingLocalStats: Boolean = false,
    val localStats: WeeklyLocalStats? = null,
    val report: WeeklyReport? = null,
    val isGeneratingAiReport: Boolean = false,
    val isSubmittingWeight: Boolean = false,
    val progressTrackingEnabled: Boolean = true,
    val showQuickWeightPrompt: Boolean = false,
    val activeProviderType: AiProviderType? = null,
    val activeModelId: String? = null,
    val archiveItems: List<WeeklyReportArchiveItem> = emptyList(),
    val error: WeeklyReportError? = null,
)

/**
 * Shared pure-KMP StateHolder / ViewModel for the Weekly Statistics & Foreground AI Digest screen.
 * Designed for direct consumption from Jetpack Compose (Android) and SwiftUI via Touchlab SKIE (iOS).
 *
 * Never triggers background or automatic AI API requests on load — AI generation runs strictly when
 * the user invokes [generateAiReport] or [retryGenerateAiReport].
 */
class WeeklyReportViewModel(
    private val generateWeeklyReportUseCase: GenerateWeeklyReportUseCase,
    private val weeklyReportRepository: WeeklyReportRepository,
    private val logWeightUseCase: LogWeightUseCase,
    private val userProfileRepository: UserProfileRepository,
    private val aiProviderRepository: AiProviderRepository,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val initialRange = WeeklyCalendarBounds.previousCompletedWeek(dateTimeProvider.todayLocalDate())
    private val _uiState = MutableStateFlow(
        WeeklyReportUiState(
            selectedWeekStartDate = initialRange.startDate,
            selectedWeekEndDate = initialRange.endDate,
        ),
    )
    val uiState: StateFlow<WeeklyReportUiState> = _uiState.asStateFlow()

    private var activeLoadJob: Job? = null
    private var activeGenerateJob: Job? = null

    init {
        observeArchive()
        observeProfileFlags()
        observeActiveAiProvider()
    }

    fun loadPreviousCompletedWeek(): Job {
        val range = WeeklyCalendarBounds.previousCompletedWeek(dateTimeProvider.todayLocalDate())
        return selectWeek(range.startDate)
    }

    fun selectWeek(weekStartDate: String): Job {
        activeLoadJob?.cancel()
        val job = scope.launch {
            loadWeekInternal(weekStartDate)
        }
        activeLoadJob = job
        return job
    }

    fun generateAiReport(forceRegenerate: Boolean = false): Job {
        if (_uiState.value.isGeneratingAiReport) {
            return activeGenerateJob ?: scope.launch {}
        }
        val job = scope.launch {
            generateAiReportInternal(forceRegenerate)
        }
        activeGenerateJob = job
        return job
    }

    fun retryGenerateAiReport(): Job =
        generateAiReport(forceRegenerate = _uiState.value.report != null)

    fun submitQuickWeight(
        weightKg: Double,
        note: String? = null,
    ): Job = scope.launch {
        submitQuickWeightInternal(weightKg = weightKg, note = note)
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun observeArchive() {
        scope.launch {
            weeklyReportRepository.observeAllReports().collect { reports ->
                val archive = reports.map { report ->
                    WeeklyReportArchiveItem(
                        id = report.id,
                        weekStartDate = report.weekStartDate,
                        weekEndDate = report.weekEndDate,
                        providerType = report.providerType,
                        createdAt = report.createdAt,
                    )
                }
                _uiState.update { it.copy(archiveItems = archive) }
            }
        }
    }

    private fun observeProfileFlags() {
        scope.launch {
            userProfileRepository.observeProfile().collect { profile ->
                val progressEnabled = profile?.progressTrackingEnabled ?: true
                _uiState.update { state ->
                    val updatedStats = state.localStats?.let { stats ->
                        if (progressEnabled) {
                            stats.copy(progressTrackingEnabled = true)
                        } else {
                            stats.copy(progressTrackingEnabled = false, weightTrend = null)
                        }
                    }
                    state.copy(
                        progressTrackingEnabled = progressEnabled,
                        localStats = updatedStats,
                        showQuickWeightPrompt = updatedStats != null && computeQuickWeightPromptVisible(
                            progressTrackingEnabled = progressEnabled,
                            weekStartDate = state.selectedWeekStartDate,
                            hasWeightLoggedInWeek = updatedStats.hasWeightLoggedInWeek,
                        ),
                    )
                }
            }
        }
    }

    private fun observeActiveAiProvider() {
        scope.launch {
            aiProviderRepository.observeActiveProviderSettings().collect { active ->
                _uiState.update {
                    it.copy(
                        activeProviderType = active?.providerType,
                        activeModelId = active?.selectedModel,
                    )
                }
            }
        }
    }

    private suspend fun loadWeekInternal(weekStartDate: String) {
        val parsedRange = runCatching {
            WeeklyCalendarBounds.requireMondayWeekRange(weekStartDate)
        }.getOrElse { err ->
            _uiState.update {
                it.copy(
                    isLoadingLocalStats = false,
                    error = WeeklyReportError.ValidationError(err.message ?: "Invalid week start date"),
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                selectedWeekStartDate = parsedRange.startDate,
                selectedWeekEndDate = parsedRange.endDate,
                isLoadingLocalStats = true,
                error = null,
            )
        }

        generateWeeklyReportUseCase.loadLocalPreview(parsedRange.startDate).fold(
            onSuccess = { preview ->
                val stats = preview.stats
                _uiState.update { state ->
                    state.copy(
                        selectedWeekStartDate = stats.weekStartDate,
                        selectedWeekEndDate = stats.weekEndDate,
                        isLoadingLocalStats = false,
                        localStats = stats,
                        report = preview.cachedReport,
                        progressTrackingEnabled = stats.progressTrackingEnabled,
                        showQuickWeightPrompt = computeQuickWeightPromptVisible(
                            progressTrackingEnabled = stats.progressTrackingEnabled,
                            weekStartDate = stats.weekStartDate,
                            hasWeightLoggedInWeek = stats.hasWeightLoggedInWeek,
                        ),
                        error = null,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoadingLocalStats = false,
                        error = mapError(err),
                    )
                }
            },
        )
    }

    private suspend fun generateAiReportInternal(forceRegenerate: Boolean) {
        val weekStart = _uiState.value.selectedWeekStartDate
        _uiState.update {
            it.copy(
                isGeneratingAiReport = true,
                error = null,
            )
        }

        generateWeeklyReportUseCase.generate(
            weekStartDate = weekStart,
            forceRegenerate = forceRegenerate,
        ).fold(
            onSuccess = { result ->
                _uiState.update { state ->
                    state.copy(
                        isGeneratingAiReport = false,
                        localStats = result.stats,
                        report = result.report,
                        progressTrackingEnabled = result.stats.progressTrackingEnabled,
                        showQuickWeightPrompt = computeQuickWeightPromptVisible(
                            progressTrackingEnabled = result.stats.progressTrackingEnabled,
                            weekStartDate = result.stats.weekStartDate,
                            hasWeightLoggedInWeek = result.stats.hasWeightLoggedInWeek,
                        ),
                        error = null,
                    )
                }
            },
            onFailure = { err ->
                // Preserve localStats intact so user continues seeing offline figures and can retry.
                _uiState.update { state ->
                    state.copy(
                        isGeneratingAiReport = false,
                        error = mapError(err),
                    )
                }
            },
        )
    }

    private suspend fun submitQuickWeightInternal(
        weightKg: Double,
        note: String?,
    ) {
        val currentState = _uiState.value
        val todayIso = dateTimeProvider.todayIsoDate()
        val targetWeightDate = if (todayIso in currentState.selectedWeekStartDate..currentState.selectedWeekEndDate) {
            todayIso
        } else {
            currentState.selectedWeekEndDate
        }

        _uiState.update { it.copy(isSubmittingWeight = true, error = null) }

        logWeightUseCase(
            weightKg = weightKg,
            date = targetWeightDate,
            note = note,
            treatAsCurrentIfLatest = true,
        ).fold(
            onSuccess = {
                _uiState.update { it.copy(isSubmittingWeight = false) }
                loadWeekInternal(currentState.selectedWeekStartDate)
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isSubmittingWeight = false,
                        error = mapError(err),
                    )
                }
            },
        )
    }

    private fun computeQuickWeightPromptVisible(
        progressTrackingEnabled: Boolean,
        weekStartDate: String,
        hasWeightLoggedInWeek: Boolean,
    ): Boolean {
        if (!progressTrackingEnabled || hasWeightLoggedInWeek) return false
        val today = dateTimeProvider.todayLocalDate()
        val previousWeekStart = WeeklyCalendarBounds.previousCompletedWeek(today).startDate
        val currentWeekStart = WeeklyCalendarBounds.weekBoundsContaining(today).startDate
        return weekStartDate == previousWeekStart || weekStartDate == currentWeekStart
    }

    private fun mapError(throwable: Throwable): WeeklyReportError =
        when (throwable) {
            is AiError.MissingApiKey -> WeeklyReportError.MissingApiKey
            is AiError.InvalidApiKey -> WeeklyReportError.InvalidApiKey(throwable.provider)
            is AiError.QuotaOrBalanceExceeded -> WeeklyReportError.QuotaOrBalanceExceeded(throwable.provider)
            is AiError.NetworkUnavailable -> WeeklyReportError.NetworkUnavailable
            is AiError.Timeout -> WeeklyReportError.Timeout
            is AiError.ProviderServerError -> WeeklyReportError.ProviderServerError(
                provider = throwable.provider,
                httpStatus = throwable.httpStatus,
            )

            is AiError.InvalidAiResponse -> WeeklyReportError.InvalidAiResponse(throwable.reason)
            is AiError.VisionNotSupported -> WeeklyReportError.InvalidAiResponse(throwable.message)
            is AiError.RequestRejected -> WeeklyReportError.InvalidAiResponse(throwable.reason)
            is IllegalArgumentException -> WeeklyReportError.ValidationError(
                throwable.message ?: "Invalid input",
            )

            else -> WeeklyReportError.Unexpected(throwable.message ?: "Unexpected error")
        }
}
