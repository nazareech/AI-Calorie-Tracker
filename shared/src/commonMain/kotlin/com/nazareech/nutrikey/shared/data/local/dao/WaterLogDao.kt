package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.DailyWaterTotal
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WaterLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(log: WaterLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(logs: List<WaterLogEntity>)

    @Query("SELECT * FROM water_logs WHERE date = :date ORDER BY timestamp ASC")
    fun observeByDate(date: String): Flow<List<WaterLogEntity>>

    @Query("SELECT * FROM water_logs WHERE date = :date ORDER BY timestamp ASC")
    suspend fun getByDate(date: String): List<WaterLogEntity>

    @Query("SELECT COALESCE(SUM(amount_ml), 0) FROM water_logs WHERE date = :date")
    fun observeTotalMlByDate(date: String): Flow<Int>

    @Query("SELECT COALESCE(SUM(amount_ml), 0) FROM water_logs WHERE date = :date")
    suspend fun getTotalMlByDate(date: String): Int

    @Query(
        """
        SELECT date, COALESCE(SUM(amount_ml), 0) AS total_ml
        FROM water_logs
        WHERE date BETWEEN :startDate AND :endDate
        GROUP BY date
        ORDER BY date ASC
        """,
    )
    suspend fun getDailyWaterTotalsInRange(
        startDate: String,
        endDate: String,
    ): List<DailyWaterTotal>

    @Query("SELECT * FROM water_logs WHERE date = :date ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestForDate(date: String): WaterLogEntity?

    @Query("SELECT * FROM water_logs ORDER BY date ASC, timestamp ASC")
    suspend fun getAll(): List<WaterLogEntity>

    @Query("DELETE FROM water_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM water_logs")
    suspend fun deleteAll()
}
