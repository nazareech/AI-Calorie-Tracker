package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "daily_target_snapshots")
data class DailyTargetSnapshotEntity(
    @PrimaryKey
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "calorie_target")
    val calorieTarget: Int,
    @ColumnInfo(name = "protein_target_g")
    val proteinTargetG: Double,
    @ColumnInfo(name = "fat_target_g")
    val fatTargetG: Double,
    @ColumnInfo(name = "carbs_target_g")
    val carbsTargetG: Double,
    @ColumnInfo(name = "water_target_ml")
    val waterTargetMl: Int,
)
