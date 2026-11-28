package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.data.local.dao.WeightLogDao
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import com.nazareech.nutrikey.shared.domain.model.WeightLogEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class WeightRepository(
    private val weightLogDao: WeightLogDao,
) {
    fun observeAll(): Flow<List<WeightLogEntry>> =
        weightLogDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeByDateRange(startDate: String, endDate: String): Flow<List<WeightLogEntry>> =
        weightLogDao.observeByDateRange(startDate, endDate).map { list -> list.map { it.toDomain() } }

    suspend fun getLatest(): WeightLogEntry? =
        weightLogDao.getLatest()?.toDomain()

    suspend fun getById(id: String): WeightLogEntry? =
        weightLogDao.getById(id)?.toDomain()

    suspend fun upsert(entry: WeightLogEntry) {
        weightLogDao.upsert(
            WeightLogEntity(
                id = entry.id,
                date = entry.date,
                weightKg = entry.weightKg,
                note = entry.note,
                timestamp = entry.timestamp,
            ),
        )
    }

    suspend fun deleteById(id: String) {
        weightLogDao.deleteById(id)
    }

    private fun WeightLogEntity.toDomain(): WeightLogEntry =
        WeightLogEntry(
            id = id,
            date = date,
            weightKg = weightKg,
            note = note,
            timestamp = timestamp,
        )
}
