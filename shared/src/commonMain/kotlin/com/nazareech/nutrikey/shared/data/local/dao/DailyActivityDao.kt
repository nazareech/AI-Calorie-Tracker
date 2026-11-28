package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyActivityDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(activity: DailyActivityEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(activities: List<DailyActivityEntity>)

    @Query("SELECT * FROM daily_activity WHERE date = :date LIMIT 1")
    fun observeByDate(date: String): Flow<DailyActivityEntity?>

    @Query("SELECT * FROM daily_activity WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): DailyActivityEntity?

    @Query("SELECT * FROM daily_activity WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC")
    suspend fun getByDateRange(startDate: String, endDate: String): List<DailyActivityEntity>

    @Query("SELECT * FROM daily_activity ORDER BY date ASC")
    suspend fun getAll(): List<DailyActivityEntity>

    @Query("DELETE FROM daily_activity")
    suspend fun deleteAll()
}
