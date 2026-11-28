package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "meal_entries",
    indices = [Index(value = ["date"])],
)
data class MealEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
    @ColumnInfo(name = "meal_type")
    val mealType: String,
    @ColumnInfo(name = "input_source")
    val inputSource: String,
    @ColumnInfo(name = "dish_name")
    val dishName: String,
    @ColumnInfo(name = "user_comment")
    val userComment: String? = null,
    @ColumnInfo(name = "photo_local_path")
    val photoLocalPath: String? = null,
    @ColumnInfo(name = "total_calories")
    val totalCalories: Int,
    @ColumnInfo(name = "protein_g")
    val proteinG: Double,
    @ColumnInfo(name = "fat_g")
    val fatG: Double,
    @ColumnInfo(name = "carbs_g")
    val carbsG: Double,
    @ColumnInfo(name = "is_manually_edited")
    val isManuallyEdited: Boolean = false,
)
