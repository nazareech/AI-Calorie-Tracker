package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "daily_activity")
data class DailyActivityEntity(
    @PrimaryKey
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "steps_count")
    val stepsCount: Int,
    @ColumnInfo(name = "active_calories_burned")
    val activeCaloriesBurned: Int,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long,
)
