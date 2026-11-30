package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.data.local.dao.MealDao
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealWithIngredients
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.domain.model.MealEntry
import com.nazareech.nutrikey.shared.domain.model.MealIngredient
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class MealRepository(
    private val mealDao: MealDao,
    private val transactionRunner: DatabaseTransactionRunner = DirectDatabaseTransactionRunner,
) {
    fun observeMealsByDate(date: String): Flow<List<MealEntry>> =
        mealDao.observeMealsWithIngredientsByDate(date).map { list ->
            list.map { it.toDomain() }
        }

    suspend fun getMealsByDate(date: String): List<MealEntry> =
        mealDao.getMealsWithIngredientsByDate(date).map { it.toDomain() }

    suspend fun getMealById(id: String): MealEntry? =
        mealDao.getMealWithIngredientsById(id)?.toDomain()

    suspend fun saveMeal(entry: MealEntry) {
        val mealEntity = MealEntryEntity(
            id = entry.id,
            date = entry.date,
            timestamp = entry.timestamp,
            mealType = entry.mealType.name,
            inputSource = entry.inputSource.name,
            dishName = entry.dishName,
            userComment = entry.userComment,
            photoLocalPath = entry.photoLocalPath,
            totalCalories = entry.totalCalories,
            proteinG = entry.proteinGrams,
            fatG = entry.fatGrams,
            carbsG = entry.carbsGrams,
            isManuallyEdited = entry.isManuallyEdited,
        )
        val ingredientEntities = entry.ingredients.map { ingredient ->
            MealIngredientEntity(
                id = ingredient.id,
                mealEntryId = entry.id,
                name = ingredient.name,
                weightGrams = ingredient.weightGrams,
                calories = ingredient.calories,
                proteinG = ingredient.proteinGrams,
                fatG = ingredient.fatGrams,
                carbsG = ingredient.carbsGrams,
            )
        }
        transactionRunner.runInTransaction {
            mealDao.insertMealWithIngredients(mealEntity, ingredientEntities)
        }
    }

    suspend fun deleteMealById(id: String) {
        mealDao.deleteMealById(id)
    }

    suspend fun getLoggedDatesInRange(
        startDate: String,
        endDate: String,
    ): Set<String> =
        mealDao.getDailySummariesInRange(startDate, endDate)
            .filter { it.mealCount > 0 }
            .mapTo(mutableSetOf()) { it.date }

    private fun MealWithIngredients.toDomain(): MealEntry =
        MealEntry(
            id = meal.id,
            date = meal.date,
            timestamp = meal.timestamp,
            mealType = MealType.fromStorage(meal.mealType),
            inputSource = MealInputSource.fromStorage(meal.inputSource),
            dishName = meal.dishName,
            userComment = meal.userComment,
            photoLocalPath = meal.photoLocalPath,
            totalCalories = meal.totalCalories,
            proteinGrams = meal.proteinG,
            fatGrams = meal.fatG,
            carbsGrams = meal.carbsG,
            isManuallyEdited = meal.isManuallyEdited,
            ingredients = ingredients.map { it.toDomain() },
        )

    private fun MealIngredientEntity.toDomain(): MealIngredient =
        MealIngredient(
            id = id,
            mealEntryId = mealEntryId,
            name = name,
            weightGrams = weightGrams,
            calories = calories,
            proteinGrams = proteinG,
            fatGrams = fatG,
            carbsGrams = carbsG,
        )
}
