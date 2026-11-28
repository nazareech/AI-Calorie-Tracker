package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.data.local.dao.WaterLogDao
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import com.nazareech.nutrikey.shared.domain.model.WaterLogEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class WaterRepository(
    private val waterLogDao: WaterLogDao,
) {
    fun observeLogsByDate(date: String): Flow<List<WaterLogEntry>> =
        waterLogDao.observeByDate(date).map { list -> list.map { it.toDomain() } }

    fun observeTotalMlByDate(date: String): Flow<Int> =
        waterLogDao.observeTotalMlByDate(date)

    suspend fun getTotalMlByDate(date: String): Int =
        waterLogDao.getTotalMlByDate(date)

    suspend fun getLatestForDate(date: String): WaterLogEntry? =
        waterLogDao.getLatestForDate(date)?.toDomain()

    suspend fun upsert(entry: WaterLogEntry) {
        waterLogDao.upsert(
            WaterLogEntity(
                id = entry.id,
                date = entry.date,
                amountMl = entry.amountMl,
                timestamp = entry.timestamp,
            ),
        )
    }

    suspend fun deleteById(id: String) {
        waterLogDao.deleteById(id)
    }

    private fun WaterLogEntity.toDomain(): WaterLogEntry =
        WaterLogEntry(
            id = id,
            date = date,
            amountMl = amountMl,
            timestamp = timestamp,
        )
}
