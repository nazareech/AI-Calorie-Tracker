package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "meal_ingredients",
    foreignKeys = [
        ForeignKey(
            entity = MealEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["meal_entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["meal_entry_id"])],
)
data class MealIngredientEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "meal_entry_id")
    val mealEntryId: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "weight_grams")
    val weightGrams: Int,
    @ColumnInfo(name = "calories")
    val calories: Int,
    @ColumnInfo(name = "protein_g")
    val proteinG: Double,
    @ColumnInfo(name = "fat_g")
    val fatG: Double,
    @ColumnInfo(name = "carbs_g")
    val carbsG: Double,
)
