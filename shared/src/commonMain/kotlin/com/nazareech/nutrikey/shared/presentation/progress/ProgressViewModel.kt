package com.nazareech.nutrikey.shared.presentation.progress

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.domain.model.WeightLogEntry
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesInput
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WeightTrackingUseCase
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportArchiveItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import kotlin.math.round

enum class ProgressPeriod(val days: Int?) {
    DAYS_7(7),
    DAYS_30(30),
    DAYS_90(90),
    ALL(null),
}

data class ProgressUiState(
    val progressTrackingEnabled: Boolean = true,
    val selectedPeriod: ProgressPeriod = ProgressPeriod.DAYS_30,
    val currentWeightKg: Double? = null,
    val targetWeightKg: Double? = null,
    val weightEntries: List<WeightLogEntry> = emptyList(),
    val weightDeltaKg: Double? = null,
    val recentReports: List<WeeklyReportArchiveItem> = emptyList(),
    val isLoggingWeight: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Shared SKIE-friendly Progress StateHolder managing weight history, target recalculation via
 * [WeightTrackingUseCase], weekly report archive preview, and strict respect for
 * `progressTrackingEnabled` without ever deleting historical records (AGENTS.md Invariant #5).
 */
class ProgressViewModel(
    private val userProfileRepository: UserProfileRepository,
    private val weightTrackingUseCase: WeightTrackingUseCase,
    private val weeklyReportRepository: WeeklyReportRepository,
    private val updateNotificationPreferencesUseCase: UpdateNotificationPreferencesUseCase,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val selectedPeriodFlow = MutableStateFlow(ProgressPeriod.DAYS_30)
    private val _uiState = MutableStateFlow(ProgressUiState())
    val uiState: StateFlow<ProgressUiState> = _uiState.asStateFlow()

    init {
        observeProgressData()
    }

    fun selectPeriod(period: ProgressPeriod) {
        selectedPeriodFlow.value = period
        _uiState.update { it.copy(selectedPeriod = period) }
    }

    fun logWeight(
        weightKg: Double,
        date: String = dateTimeProvider.todayIsoDate(),
        note: String? = null,
    ): Job = scope.launch {
        _uiState.update { it.copy(isLoggingWeight = true, errorMessage = null) }
        weightTrackingUseCase.logWeight(weightKg = weightKg, date = date, note = note).fold(
            onSuccess = {
                _uiState.update { it.copy(isLoggingWeight = false) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoggingWeight = false,
                        errorMessage = err.message ?: "Failed to log weight",
                    )
                }
            },
        )
    }

    fun deleteWeightLog(logId: String): Job = scope.launch {
        weightTrackingUseCase.deleteWeightLog(logId).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to delete weight log") }
        }
    }

    /**
     * Re-enables `progressTrackingEnabled` directly from the Progress tab disabled placeholder
     * while preserving existing notification preferences and all historical records.
     */
    fun enableProgressTracking(): Job = scope.launch {
        val profile = userProfileRepository.getProfile() ?: return@launch
        updateNotificationPreferencesUseCase(
            UpdateNotificationPreferencesInput(
                progressTrackingEnabled = true,
                weeklyReminderEnabled = profile.weeklyReminderEnabled,
                weeklyReminderDayOfWeek = profile.weeklyReminderDayOfWeek,
                weeklyReminderTime = profile.weeklyReminderTime,
                weeklyReportPromptEnabled = profile.weeklyReportPromptEnabled,
                weeklyReportPromptTime = profile.weeklyReportPromptTime,
            ),
        ).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to enable progress tracking") }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun observeProgressData() {
        scope.launch {
            combine(
                userProfileRepository.observeProfile(),
                weightTrackingUseCase.observeAllWeights(),
                weeklyReportRepository.observeAllReports(),
                selectedPeriodFlow,
            ) { profile, allWeights, reports, period ->
                val enabled = profile?.progressTrackingEnabled ?: true
                val filteredWeights = filterByPeriod(allWeights, period)
                val chronological = filteredWeights.sortedWith(
                    compareBy<WeightLogEntry> { it.date }.thenBy { it.timestamp },
                )
                val delta = if (chronological.size >= 2) {
                    val raw = chronological.last().weightKg - chronological.first().weightKg
                    round(raw * 10.0) / 10.0
                } else {
                    null
                }
                val archive = reports.map { r ->
                    WeeklyReportArchiveItem(
                        id = r.id,
                        weekStartDate = r.weekStartDate,
                        weekEndDate = r.weekEndDate,
                        providerType = r.providerType,
                        createdAt = r.createdAt,
                    )
                }
                _uiState.value.copy(
                    progressTrackingEnabled = enabled,
                    selectedPeriod = period,
                    currentWeightKg = profile?.currentWeightKg ?: chronological.lastOrNull()?.weightKg,
                    targetWeightKg = profile?.targetWeightKg,
                    weightEntries = if (enabled) chronological else emptyList(),
                    weightDeltaKg = if (enabled) delta else null,
                    recentReports = if (enabled) archive else emptyList(),
                )
            }.collect { updated ->
                _uiState.value = updated
            }
        }
    }

    private fun filterByPeriod(
        entries: List<WeightLogEntry>,
        period: ProgressPeriod,
    ): List<WeightLogEntry> {
        val days = period.days ?: return entries
        val cutoff = dateTimeProvider.todayLocalDate().minus(DatePeriod(days = days - 1)).toString()
        return entries.filter { it.date >= cutoff }
    }
}
