package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyTargetSnapshotDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: DailyTargetSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(snapshots: List<DailyTargetSnapshotEntity>)

    @Query("SELECT * FROM daily_target_snapshots WHERE date = :date LIMIT 1")
    fun observeByDate(date: String): Flow<DailyTargetSnapshotEntity?>

    @Query("SELECT * FROM daily_target_snapshots WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): DailyTargetSnapshotEntity?

    @Query("SELECT * FROM daily_target_snapshots WHERE date <= :date ORDER BY date DESC LIMIT 1")
    fun observeLatestOnOrBefore(date: String): Flow<DailyTargetSnapshotEntity?>

    @Query("SELECT * FROM daily_target_snapshots WHERE date <= :date ORDER BY date DESC LIMIT 1")
    suspend fun getLatestOnOrBefore(date: String): DailyTargetSnapshotEntity?

    @Query("SELECT * FROM daily_target_snapshots WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC")
    suspend fun getByDateRange(startDate: String, endDate: String): List<DailyTargetSnapshotEntity>

    @Query("SELECT * FROM daily_target_snapshots ORDER BY date ASC")
    suspend fun getAll(): List<DailyTargetSnapshotEntity>

    @Query("DELETE FROM daily_target_snapshots")
    suspend fun deleteAll()
}
