package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.fitness.ActivitySource
import com.nazareech.nutrikey.shared.data.local.dao.DailyActivityDao
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import com.nazareech.nutrikey.shared.domain.model.DailyActivityRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class DailyActivityRepository(
    private val dailyActivityDao: DailyActivityDao,
) {
    fun observeByDate(date: String): Flow<DailyActivityRecord?> =
        dailyActivityDao.observeByDate(date).map { it?.toDomain() }

    suspend fun getByDate(date: String): DailyActivityRecord? =
        dailyActivityDao.getByDate(date)?.toDomain()

    suspend fun upsert(record: DailyActivityRecord) {
        dailyActivityDao.upsert(
            DailyActivityEntity(
                date = record.date,
                stepsCount = record.stepsCount,
                activeCaloriesBurned = record.activeCaloriesBurned,
                source = record.source.name,
                lastSyncedAt = record.lastSyncedAt,
            ),
        )
    }

    private fun DailyActivityEntity.toDomain(): DailyActivityRecord =
        DailyActivityRecord(
            date = date,
            stepsCount = stepsCount,
            activeCaloriesBurned = activeCaloriesBurned,
            source = ActivitySource.fromStorage(source),
            lastSyncedAt = lastSyncedAt,
        )
}
