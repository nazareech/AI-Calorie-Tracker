package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WeightLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: WeightLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<WeightLogEntity>)

    @Query("SELECT * FROM weight_logs ORDER BY date DESC, timestamp DESC")
    fun observeAll(): Flow<List<WeightLogEntity>>

    @Query("SELECT * FROM weight_logs WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC, timestamp ASC")
    fun observeByDateRange(startDate: String, endDate: String): Flow<List<WeightLogEntity>>

    @Query("SELECT * FROM weight_logs WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC, timestamp ASC")
    suspend fun getByDateRange(startDate: String, endDate: String): List<WeightLogEntity>

    @Query("SELECT * FROM weight_logs ORDER BY date DESC, timestamp DESC LIMIT 1")
    suspend fun getLatest(): WeightLogEntity?

    @Query("SELECT * FROM weight_logs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WeightLogEntity?

    @Query("SELECT * FROM weight_logs ORDER BY date ASC, timestamp ASC")
    suspend fun getAll(): List<WeightLogEntity>

    @Query("DELETE FROM weight_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM weight_logs")
    suspend fun deleteAll()
}
