package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.nazareech.nutrikey.shared.data.local.entity.DailyMealAggregate
import com.nazareech.nutrikey.shared.data.local.entity.MealDayTotals
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealWithIngredients
import kotlinx.coroutines.flow.Flow

@Dao
interface MealDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMealOrIgnore(meal: MealEntryEntity): Long

    @Update
    suspend fun updateMeal(meal: MealEntryEntity): Int

    /**
     * Safe parent-table upsert (`INSERT OR IGNORE` -> `UPDATE`) that never triggers
     * SQLite's `REPLACE` delete step and therefore preserves child `meal_ingredients`.
     */
    @Transaction
    suspend fun upsertMeal(meal: MealEntryEntity) {
        if (insertMealOrIgnore(meal) == -1L) {
            updateMeal(meal)
        }
    }

    @Transaction
    suspend fun upsertMeals(meals: List<MealEntryEntity>) {
        for (meal in meals) {
            upsertMeal(meal)
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIngredients(ingredients: List<MealIngredientEntity>)

    @Query("DELETE FROM meal_ingredients WHERE meal_entry_id = :mealEntryId")
    suspend fun deleteIngredientsByMealId(mealEntryId: String)

    @Transaction
    suspend fun insertMealWithIngredients(
        meal: MealEntryEntity,
        ingredients: List<MealIngredientEntity>,
    ) {
        upsertMeal(meal)
        deleteIngredientsByMealId(meal.id)
        if (ingredients.isNotEmpty()) {
            upsertIngredients(ingredients)
        }
    }

    @Transaction
    @Query("SELECT * FROM meal_entries WHERE date = :date ORDER BY timestamp ASC")
    fun observeMealsWithIngredientsByDate(date: String): Flow<List<MealWithIngredients>>

    @Transaction
    @Query("SELECT * FROM meal_entries WHERE date = :date ORDER BY timestamp ASC")
    suspend fun getMealsWithIngredientsByDate(date: String): List<MealWithIngredients>

    @Transaction
    @Query("SELECT * FROM meal_entries WHERE id = :id LIMIT 1")
    suspend fun getMealWithIngredientsById(id: String): MealWithIngredients?

    @Query("SELECT * FROM meal_entries WHERE date BETWEEN :startDate AND :endDate ORDER BY date ASC, timestamp ASC")
    suspend fun getMealsByDateRange(startDate: String, endDate: String): List<MealEntryEntity>

    @Query("SELECT * FROM meal_ingredients WHERE meal_entry_id = :mealEntryId")
    suspend fun getIngredientsByMealId(mealEntryId: String): List<MealIngredientEntity>

    @Query("SELECT * FROM meal_entries ORDER BY date ASC, timestamp ASC")
    suspend fun getAllMeals(): List<MealEntryEntity>

    @Query("SELECT * FROM meal_ingredients")
    suspend fun getAllIngredients(): List<MealIngredientEntity>

    @Query(
        """
        SELECT
            COALESCE(SUM(total_calories), 0) AS total_calories,
            COALESCE(SUM(protein_g), 0.0) AS total_protein_g,
            COALESCE(SUM(fat_g), 0.0) AS total_fat_g,
            COALESCE(SUM(carbs_g), 0.0) AS total_carbs_g,
            COUNT(*) AS meal_count
        FROM meal_entries
        WHERE date = :date
        """,
    )
    suspend fun getDailyNutritionSummary(date: String): MealDayTotals

    @Query(
        """
        SELECT
            COALESCE(SUM(total_calories), 0) AS total_calories,
            COALESCE(SUM(protein_g), 0.0) AS total_protein_g,
            COALESCE(SUM(fat_g), 0.0) AS total_fat_g,
            COALESCE(SUM(carbs_g), 0.0) AS total_carbs_g,
            COUNT(*) AS meal_count
        FROM meal_entries
        WHERE date = :date
        """,
    )
    fun observeDailyNutritionSummary(date: String): Flow<MealDayTotals>

    @Query(
        """
        SELECT
            date,
            COALESCE(SUM(total_calories), 0) AS total_calories,
            COALESCE(SUM(protein_g), 0.0) AS total_protein_g,
            COALESCE(SUM(fat_g), 0.0) AS total_fat_g,
            COALESCE(SUM(carbs_g), 0.0) AS total_carbs_g,
            COUNT(*) AS meal_count
        FROM meal_entries
        WHERE date BETWEEN :startDate AND :endDate
        GROUP BY date
        ORDER BY date ASC
        """,
    )
    suspend fun getDailySummariesInRange(
        startDate: String,
        endDate: String,
    ): List<DailyMealAggregate>

    @Query("DELETE FROM meal_entries WHERE id = :id")
    suspend fun deleteMealById(id: String)

    @Query("DELETE FROM meal_entries")
    suspend fun deleteAllMeals()
}
