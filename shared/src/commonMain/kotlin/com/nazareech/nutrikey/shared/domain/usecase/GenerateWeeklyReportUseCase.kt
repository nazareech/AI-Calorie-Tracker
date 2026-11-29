package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import com.nazareech.nutrikey.shared.domain.model.WeeklyPreviewData
import com.nazareech.nutrikey.shared.domain.model.WeeklyReport
import com.nazareech.nutrikey.shared.domain.model.WeeklyReportGenerationResult
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import com.nazareech.nutrikey.shared.domain.weekly.WeeklyStatsAggregator
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/**
 * Foreground-only weekly digest orchestrator strictly obeying the Zero Background AI Calls rule:
 * - [loadLocalPreview] computes Room statistics and checks cache 100% offline with zero network calls.
 * - [generate] returns the cached `weekly_reports` entry unless [forceRegenerate] is true, and only
 *   calls the active BYOK [com.nazareech.nutrikey.shared.data.remote.ai.AiProvider] when explicitly requested.
 */
class GenerateWeeklyReportUseCase(
    private val weeklyStatsAggregator: WeeklyStatsAggregator,
    private val weeklyReportRepository: WeeklyReportRepository,
    private val aiProviderRepository: AiProviderRepository,
    private val promptBuilder: PromptBuilder,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val json: Json = NutriKeyJson,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
) {
    /**
     * Loads instant offline weekly statistics and any existing cached AI report from Room.
     * Never invokes network or AI providers.
     */
    suspend fun loadLocalPreview(
        weekStartDate: String = defaultWeekStartDate(),
    ): Result<WeeklyPreviewData> =
        try {
            val stats = weeklyStatsAggregator.aggregateWeek(weekStartDate)
            val cachedReport = weeklyReportRepository.getReportByWeekStart(stats.weekStartDate)
            Result.success(
                WeeklyPreviewData(
                    stats = stats,
                    cachedReport = cachedReport,
                ),
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }

    /**
     * Generates (or returns cached) Markdown AI weekly digest for the Monday..Sunday week starting
     * on [weekStartDate].
     *
     * If an `AiError` occurs (401/402/429/offline/timeout/5xx), returns `Result.failure(aiError)`
     * without modifying cached reports or local statistics.
     */
    suspend fun generate(
        weekStartDate: String = defaultWeekStartDate(),
        forceRegenerate: Boolean = false,
        language: AppLanguage? = null,
    ): Result<WeeklyReportGenerationResult> {
        val stats = try {
            weeklyStatsAggregator.aggregateWeek(weekStartDate)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return Result.failure(t)
        }

        val existing = try {
            weeklyReportRepository.getReportByWeekStart(stats.weekStartDate)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return Result.failure(t)
        }

        if (existing != null && !forceRegenerate) {
            return Result.success(
                WeeklyReportGenerationResult(
                    report = existing,
                    stats = stats,
                    wasServedFromCache = true,
                ),
            )
        }

        val resolved = aiProviderRepository.resolveActiveProvider()
            .getOrElse { return Result.failure(it) }

        val effectiveLanguage = language ?: languageManager.currentLanguage.value
        val systemPrompt = promptBuilder.buildWeeklySummarySystemPrompt(
            weekStart = stats.weekStartDate,
            weekEnd = stats.weekEndDate,
            language = effectiveLanguage,
        )
        val statsJson = json.encodeToString(stats)

        val markdownReport = resolved.provider.generateWeeklySummary(
            config = resolved.config,
            systemPrompt = systemPrompt,
            weeklyStatsJson = statsJson,
        ).getOrElse { return Result.failure(it) }

        val savedReport = WeeklyReport(
            id = existing?.id ?: idGenerator.nextId(),
            weekStartDate = stats.weekStartDate,
            weekEndDate = stats.weekEndDate,
            stats = stats,
            rawStatsJson = statsJson,
            markdownReport = markdownReport,
            providerType = resolved.config.providerType,
            createdAt = dateTimeProvider.nowEpochMs(),
        )

        return try {
            weeklyReportRepository.saveReport(savedReport)
            notificationRescheduler.reschedule()
            Result.success(
                WeeklyReportGenerationResult(
                    report = savedReport,
                    stats = stats,
                    wasServedFromCache = false,
                ),
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    private fun defaultWeekStartDate(): String =
        WeeklyCalendarBounds.previousCompletedWeek(dateTimeProvider.todayLocalDate()).startDate
}
