package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.data.local.dao.WeeklyReportDao
import com.nazareech.nutrikey.shared.data.local.entity.WeeklyReportEntity
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.WeeklyLocalStats
import com.nazareech.nutrikey.shared.domain.model.WeeklyReport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

class WeeklyReportRepository(
    private val weeklyReportDao: WeeklyReportDao,
    private val json: Json = NutriKeyJson,
) {
    fun observeAllReports(): Flow<List<WeeklyReport>> =
        weeklyReportDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    suspend fun getReportByWeekStart(weekStartDate: String): WeeklyReport? =
        weeklyReportDao.getByWeekStartDate(weekStartDate)?.toDomain()

    suspend fun existsForWeek(weekStartDate: String): Boolean =
        weeklyReportDao.existsForWeek(weekStartDate)

    suspend fun getAllReports(): List<WeeklyReport> =
        weeklyReportDao.getAll().map { it.toDomain() }

    suspend fun saveReport(report: WeeklyReport) {
        weeklyReportDao.upsert(
            WeeklyReportEntity(
                id = report.id,
                weekStartDate = report.weekStartDate,
                weekEndDate = report.weekEndDate,
                statsJson = report.rawStatsJson,
                markdownReport = report.markdownReport,
                providerType = report.providerType.name,
                createdAt = report.createdAt,
            ),
        )
    }

    suspend fun deleteReportById(id: String) {
        weeklyReportDao.deleteById(id)
    }

    private fun WeeklyReportEntity.toDomain(): WeeklyReport {
        val decodedStats = runCatching {
            json.decodeFromString<WeeklyLocalStats>(statsJson)
        }.getOrNull()
        val parsedProvider = AiProviderType.entries
            .firstOrNull { it.name.equals(providerType, ignoreCase = true) }
            ?: AiProviderType.GEMINI

        return WeeklyReport(
            id = id,
            weekStartDate = weekStartDate,
            weekEndDate = weekEndDate,
            stats = decodedStats,
            rawStatsJson = statsJson,
            markdownReport = markdownReport,
            providerType = parsedProvider,
            createdAt = createdAt,
        )
    }
}
