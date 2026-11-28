package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "friend_daily_progress",
    foreignKeys = [
        ForeignKey(
            entity = FriendEntity::class,
            parentColumns = ["public_key"],
            childColumns = ["friend_public_key"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            value = ["friend_public_key", "date"],
            unique = true,
        ),
    ],
)
data class FriendDailyProgressEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "friend_public_key")
    val friendPublicKey: String,
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "calories_consumed")
    val caloriesConsumed: Int? = null,
    @ColumnInfo(name = "calorie_target")
    val calorieTarget: Int? = null,
    @ColumnInfo(name = "calories_percent")
    val caloriesPercent: Double,
    @ColumnInfo(name = "protein_percent")
    val proteinPercent: Double,
    @ColumnInfo(name = "steps_count")
    val stepsCount: Int,
    @ColumnInfo(name = "water_percent")
    val waterPercent: Double,
    @ColumnInfo(name = "streak_days")
    val streakDays: Int,
    @ColumnInfo(name = "synced_at")
    val syncedAt: Long,
)
