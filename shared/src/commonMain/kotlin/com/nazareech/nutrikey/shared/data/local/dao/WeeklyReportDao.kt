package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.WeeklyReportEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WeeklyReportDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(report: WeeklyReportEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(reports: List<WeeklyReportEntity>)

    @Query("SELECT * FROM weekly_reports ORDER BY week_start_date DESC")
    fun observeAll(): Flow<List<WeeklyReportEntity>>

    @Query("SELECT * FROM weekly_reports WHERE week_start_date = :weekStartDate LIMIT 1")
    suspend fun getByWeekStartDate(weekStartDate: String): WeeklyReportEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM weekly_reports WHERE week_start_date = :weekStartDate)")
    suspend fun existsForWeek(weekStartDate: String): Boolean

    @Query("SELECT * FROM weekly_reports ORDER BY week_start_date ASC")
    suspend fun getAll(): List<WeeklyReportEntity>

    @Query("DELETE FROM weekly_reports WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM weekly_reports")
    suspend fun deleteAll()
}
