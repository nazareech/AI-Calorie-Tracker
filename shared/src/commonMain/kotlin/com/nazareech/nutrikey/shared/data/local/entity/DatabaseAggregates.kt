package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo

data class DailyNutritionSummary(
    @ColumnInfo(name = "total_calories")
    val totalCalories: Int,
    @ColumnInfo(name = "total_protein_g")
    val totalProteinG: Double,
    @ColumnInfo(name = "total_fat_g")
    val totalFatG: Double,
    @ColumnInfo(name = "total_carbs_g")
    val totalCarbsG: Double,
    @ColumnInfo(name = "meal_count")
    val mealCount: Int,
)

data class DailyMealAggregate(
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "total_calories")
    val totalCalories: Int,
    @ColumnInfo(name = "total_protein_g")
    val totalProteinG: Double,
    @ColumnInfo(name = "total_fat_g")
    val totalFatG: Double,
    @ColumnInfo(name = "total_carbs_g")
    val totalCarbsG: Double,
    @ColumnInfo(name = "meal_count")
    val mealCount: Int,
)

data class DailyWaterTotal(
    @ColumnInfo(name = "date")
    val date: String,
    @ColumnInfo(name = "total_ml")
    val totalMl: Int,
)
