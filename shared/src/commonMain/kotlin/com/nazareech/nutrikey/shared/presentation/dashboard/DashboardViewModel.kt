package com.nazareech.nutrikey.shared.presentation.dashboard

import com.nazareech.nutrikey.shared.core.fitness.ActivityPermissionStatus
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.domain.model.DailyNutritionSummary
import com.nazareech.nutrikey.shared.domain.model.MealEntry
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncDailyActivityUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

data class DashboardUiState(
    val selectedDate: String,
    val isToday: Boolean = true,
    val summary: DailyNutritionSummary? = null,
    val meals: List<MealEntry> = emptyList(),
    val isLoading: Boolean = true,
    val isLoggingWater: Boolean = false,
    val isSyncingActivity: Boolean = false,
    val activityPermissionStatus: ActivityPermissionStatus = ActivityPermissionStatus.UNAVAILABLE,
    val showActivityPermissionBanner: Boolean = false,
    val showMondayWeeklyReportBanner: Boolean = false,
    val previousCompletedWeekStartDate: String,
    val errorMessage: String? = null,
)

/**
 * Shared SKIE-friendly Dashboard StateHolder driving date switching, reactive daily calories/macros/water
 * summary, meals list with deletion, quick hydration (`+150/+250/+500 ml` + undo), Health Connect /
 * HealthKit sync + permission banner, and the Monday weekly-report banner (FR-4, FR-6, FR-11).
 */
class DashboardViewModel(
    private val observeDailySummaryUseCase: ObserveDailySummaryUseCase,
    private val mealRepository: MealRepository,
    private val deleteMealUseCase: DeleteMealUseCase,
    private val waterTrackingUseCase: WaterTrackingUseCase,
    private val syncDailyActivityUseCase: SyncDailyActivityUseCase,
    private val weeklyReportRepository: WeeklyReportRepository,
    private val userProfileRepository: UserProfileRepository,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val initialToday = dateTimeProvider.todayLocalDate()
    private val initialPrevWeek = WeeklyCalendarBounds.previousCompletedWeek(initialToday)

    private val _uiState = MutableStateFlow(
        DashboardUiState(
            selectedDate = initialToday.toString(),
            isToday = true,
            previousCompletedWeekStartDate = initialPrevWeek.startDate,
        ),
    )
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private var dateObservationJob: Job? = null

    init {
        observeDate(initialToday.toString())
        observeWeeklyReportBanner()
    }

    fun selectDate(isoDate: String) {
        val parsed = runCatching { LocalDate.parse(isoDate.trim()) }.getOrElse {
            _uiState.update { it.copy(errorMessage = "Invalid date: '$isoDate'") }
            return
        }
        val normalized = parsed.toString()
        val todayStr = dateTimeProvider.todayIsoDate()
        _uiState.update {
            it.copy(
                selectedDate = normalized,
                isToday = normalized == todayStr,
                isLoading = true,
                errorMessage = null,
            )
        }
        observeDate(normalized)
    }

    fun selectPreviousDay() {
        val current = LocalDate.parse(_uiState.value.selectedDate)
        selectDate(current.minus(DatePeriod(days = 1)).toString())
    }

    fun selectNextDay() {
        val current = LocalDate.parse(_uiState.value.selectedDate)
        selectDate(current.plus(DatePeriod(days = 1)).toString())
    }

    fun selectToday() {
        selectDate(dateTimeProvider.todayIsoDate())
    }

    fun addQuickWater(amountMl: Int = DEFAULT_QUICK_WATER_ML): Job = scope.launch {
        val date = _uiState.value.selectedDate
        _uiState.update { it.copy(isLoggingWater = true, errorMessage = null) }
        waterTrackingUseCase.addWater(amountMl = amountMl, date = date).fold(
            onSuccess = {
                _uiState.update { it.copy(isLoggingWater = false) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoggingWater = false,
                        errorMessage = err.message ?: "Failed to log water",
                    )
                }
            },
        )
    }

    fun undoLastWater(): Job = scope.launch {
        val date = _uiState.value.selectedDate
        _uiState.update { it.copy(isLoggingWater = true, errorMessage = null) }
        waterTrackingUseCase.undoLastWaterLog(date = date).fold(
            onSuccess = {
                _uiState.update { it.copy(isLoggingWater = false) }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isLoggingWater = false,
                        errorMessage = err.message ?: "Failed to undo water log",
                    )
                }
            },
        )
    }

    fun deleteMeal(mealId: String): Job = scope.launch {
        deleteMealUseCase(mealId).onFailure { err ->
            _uiState.update { it.copy(errorMessage = err.message ?: "Failed to delete meal") }
        }
    }

    fun syncActivity(): Job = scope.launch {
        if (_uiState.value.isSyncingActivity) return@launch
        val date = LocalDate.parse(_uiState.value.selectedDate)
        _uiState.update { it.copy(isSyncingActivity = true, errorMessage = null) }

        val permissionStatus = syncDailyActivityUseCase.getPermissionStatus()
        syncDailyActivityUseCase(date)

        _uiState.update {
            it.copy(
                isSyncingActivity = false,
                activityPermissionStatus = permissionStatus,
                showActivityPermissionBanner = permissionStatus == ActivityPermissionStatus.PERMISSION_REQUIRED,
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun observeDate(date: String) {
        dateObservationJob?.cancel()
        dateObservationJob = scope.launch {
            combine(
                observeDailySummaryUseCase(date),
                mealRepository.observeMealsByDate(date),
            ) { summary, meals -> summary to meals }.collect { (summary, meals) ->
                _uiState.update {
                    it.copy(
                        summary = summary,
                        meals = meals,
                        isLoading = false,
                    )
                }
            }
        }
    }

    private fun observeWeeklyReportBanner() {
        scope.launch {
            combine(
                userProfileRepository.observeProfile(),
                weeklyReportRepository.observeAllReports(),
            ) { profile, reports ->
                val today = dateTimeProvider.todayLocalDate()
                val prevWeek = WeeklyCalendarBounds.previousCompletedWeek(today)
                val progressEnabled = profile?.progressTrackingEnabled ?: false
                val hasReport = reports.any { it.weekStartDate == prevWeek.startDate }
                Triple(progressEnabled && !hasReport, prevWeek.startDate, prevWeek.endDate)
            }.collect { (candidateVisible, weekStart, weekEnd) ->
                val showBanner = if (candidateVisible) {
                    mealRepository.getLoggedDatesInRange(weekStart, weekEnd).isNotEmpty()
                } else {
                    false
                }
                _uiState.update {
                    it.copy(
                        previousCompletedWeekStartDate = weekStart,
                        showMondayWeeklyReportBanner = showBanner,
                    )
                }
            }
        }
    }

    companion object {
        const val DEFAULT_QUICK_WATER_ML: Int = 250
    }
}
