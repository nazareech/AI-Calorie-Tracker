package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.Embedded
import androidx.room.Relation

data class MealWithIngredients(
    @Embedded
    val meal: MealEntryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "meal_entry_id",
    )
    val ingredients: List<MealIngredientEntity>,
)
