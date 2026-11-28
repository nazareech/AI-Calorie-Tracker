package com.nazareech.nutrikey.shared.data.local.room

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteException
import com.nazareech.nutrikey.shared.data.local.entity.AiProviderConfigEntity
import com.nazareech.nutrikey.shared.data.local.entity.BarcodeProductCacheEntity
import com.nazareech.nutrikey.shared.data.local.entity.ChatMessageEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendDailyProgressEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeeklyReportEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

class AppDatabaseDaoTest {

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        queryDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val testContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String?): File = File(requireNotNull(name))
        }
        val builder = Room.inMemoryDatabaseBuilder<AppDatabase>(context = testContext)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .allowMainThreadQueries()
        database = buildAppDatabase(
            builder = builder,
            driver = ForeignKeyEnforcingSQLiteDriver(TestWasmSQLiteDriver()),
            queryCoroutineContext = queryDispatcher,
        )
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
    }

    @Test
    fun foreignKeysAreEnforcedOnInMemoryConnection() = runTest {
        var threwForeignKeyException = false
        try {
            database.mealDao().upsertIngredients(
                listOf(
                    MealIngredientEntity(
                        id = "ing-orphan",
                        mealEntryId = "non-existent-meal",
                        name = "Buckwheat",
                        weightGrams = 150,
                        calories = 180,
                        proteinG = 6.0,
                        fatG = 1.5,
                        carbsG = 35.0,
                    ),
                ),
            )
        } catch (_: SQLiteException) {
            threwForeignKeyException = true
        }
        assertTrue(
            "Expected SQLiteException for FK violation when PRAGMA foreign_keys = ON",
            threwForeignKeyException,
        )
    }

    @Test
    fun userProfileCrudAndProgressNotificationSettingsPersistCorrectly() = runTest {
        val profileDao = database.userProfileDao()
        val weightDao = database.weightLogDao()
        val weeklyReportDao = database.weeklyReportDao()

        val initialProfile = UserProfileEntity(
            nickname = "Nazar",
            gender = "MALE",
            birthDate = "1996-05-14",
            heightCm = 182,
            currentWeightKg = 80.5,
            targetWeightKg = 76.0,
            activityLevel = "MODERATE",
            goalType = "LOSE",
            dailyCalorieTarget = 2250,
            proteinTargetG = 169.0,
            fatTargetG = 62.5,
            carbsTargetG = 253.0,
            waterTargetMl = 2650,
            appLanguage = "uk",
            updatedAt = 1_795_865_000L,
        )
        profileDao.upsert(initialProfile)

        val stored = requireNotNull(profileDao.getProfile())
        assertEquals(UserProfileEntity.SINGLETON_ID, stored.id)
        assertTrue(stored.progressTrackingEnabled)
        assertTrue(stored.weeklyReminderEnabled)
        assertEquals(7, stored.weeklyReminderDayOfWeek)
        assertEquals("09:00", stored.weeklyReminderTime)
        assertTrue(stored.weeklyReportPromptEnabled)
        assertEquals("10:00", stored.weeklyReportPromptTime)
        assertFalse(stored.addBurnedCaloriesToTarget)

        // Historical records must remain intact when disabling progress tracking.
        weightDao.upsert(
            WeightLogEntity(
                id = "w-1",
                date = "2026-11-28",
                weightKg = 80.5,
                note = "Morning weigh-in",
                timestamp = 1_795_865_100L,
            ),
        )
        weeklyReportDao.upsert(
            WeeklyReportEntity(
                id = "wr-1",
                weekStartDate = "2026-11-16",
                weekEndDate = "2026-11-22",
                statsJson = """{"avgCalories":2180}""",
                markdownReport = "# Weekly Review",
                providerType = "GEMINI",
                createdAt = 1_795_865_200L,
            ),
        )

        profileDao.updateProgressAndNotificationSettings(
            progressTrackingEnabled = false,
            weeklyReminderEnabled = false,
            weeklyReminderDayOfWeek = 6,
            weeklyReminderTime = "08:30",
            weeklyReportPromptEnabled = false,
            weeklyReportPromptTime = "11:15",
            updatedAt = 1_795_866_000L,
        )
        profileDao.updateAddBurnedCaloriesToTarget(enabled = true, updatedAt = 1_795_866_100L)
        profileDao.updateAppLanguage(languageCode = "pl", updatedAt = 1_795_866_200L)

        val updated = requireNotNull(profileDao.observeProfile().first())
        assertFalse(updated.progressTrackingEnabled)
        assertFalse(updated.weeklyReminderEnabled)
        assertEquals(6, updated.weeklyReminderDayOfWeek)
        assertEquals("08:30", updated.weeklyReminderTime)
        assertFalse(updated.weeklyReportPromptEnabled)
        assertEquals("11:15", updated.weeklyReportPromptTime)
        assertTrue(updated.addBurnedCaloriesToTarget)
        assertEquals("pl", updated.appLanguage)

        assertEquals(1, weightDao.getAll().size)
        assertEquals(1, weeklyReportDao.getAll().size)
    }

    @Test
    fun mealEntriesCascadeDeleteIngredients() = runTest {
        val mealDao = database.mealDao()

        val breakfast = MealEntryEntity(
            id = "meal-1",
            date = "2026-11-28",
            timestamp = 1_000L,
            mealType = "BREAKFAST",
            inputSource = "PHOTO_AI",
            dishName = "Oatmeal with banana",
            userComment = "60g dry oats",
            photoLocalPath = "meals/meal-1.jpg",
            totalCalories = 420,
            proteinG = 14.0,
            fatG = 10.0,
            carbsG = 68.0,
            isManuallyEdited = false,
        )
        val breakfastIngredients = listOf(
            MealIngredientEntity(
                id = "ing-1",
                mealEntryId = "meal-1",
                name = "Oats",
                weightGrams = 60,
                calories = 228,
                proteinG = 8.0,
                fatG = 4.0,
                carbsG = 40.0,
            ),
            MealIngredientEntity(
                id = "ing-2",
                mealEntryId = "meal-1",
                name = "Banana",
                weightGrams = 120,
                calories = 107,
                proteinG = 1.3,
                fatG = 0.4,
                carbsG = 27.0,
            ),
        )

        val lunch = MealEntryEntity(
            id = "meal-2",
            date = "2026-11-28",
            timestamp = 2_000L,
            mealType = "LUNCH",
            inputSource = "TEXT_AI",
            dishName = "Grilled chicken & buckwheat",
            totalCalories = 580,
            proteinG = 48.0,
            fatG = 12.0,
            carbsG = 64.0,
            isManuallyEdited = true,
        )
        val lunchIngredients = listOf(
            MealIngredientEntity(
                id = "ing-3",
                mealEntryId = "meal-2",
                name = "Chicken breast",
                weightGrams = 180,
                calories = 297,
                proteinG = 40.0,
                fatG = 6.5,
                carbsG = 0.0,
            ),
        )

        mealDao.insertMealWithIngredients(breakfast, breakfastIngredients)
        mealDao.insertMealWithIngredients(lunch, lunchIngredients)

        val dayMeals = mealDao.observeMealsWithIngredientsByDate("2026-11-28").first()
        assertEquals(2, dayMeals.size)
        assertEquals(2, dayMeals[0].ingredients.size)
        assertEquals(1, dayMeals[1].ingredients.size)

        // Updating existing meal via upsertMeal must NOT cascade-delete its meal_ingredients.
        mealDao.upsertMeal(breakfast.copy(dishName = "Oatmeal with banana (updated)", totalCalories = 450))
        val updatedBreakfast = requireNotNull(mealDao.getMealWithIngredientsById("meal-1"))
        assertEquals("Oatmeal with banana (updated)", updatedBreakfast.meal.dishName)
        assertEquals(450, updatedBreakfast.meal.totalCalories)
        assertEquals(2, updatedBreakfast.ingredients.size)

        // Delete breakfast -> its 2 ingredients must cascade-delete while lunch's ingredient stays.
        mealDao.deleteMealById("meal-1")

        assertNull(mealDao.getMealWithIngredientsById("meal-1"))
        assertTrue(mealDao.getIngredientsByMealId("meal-1").isEmpty())
        assertEquals(1, mealDao.getIngredientsByMealId("meal-2").size)
        assertEquals(1, mealDao.getAllIngredients().size)
    }

    @Test
    fun dailyAndWeeklyMealAggregationsComputeAccurateTotals() = runTest {
        val mealDao = database.mealDao()

        val emptySummary = mealDao.getDailyNutritionSummary("2026-11-23")
        assertEquals(0, emptySummary.totalCalories)
        assertEquals(0.0, emptySummary.totalProteinG, 0.001)
        assertEquals(0, emptySummary.mealCount)

        mealDao.upsertMeals(
            listOf(
                sampleMeal("m-prev", "2026-11-22", 1_000L, 900, 50.0, 30.0, 100.0),
                sampleMeal("m-mon-1", "2026-11-23", 1_000L, 500, 35.0, 15.0, 55.0),
                sampleMeal("m-mon-2", "2026-11-23", 2_000L, 750, 45.0, 25.0, 80.0),
                sampleMeal("m-wed-1", "2026-11-25", 1_000L, 1800, 130.0, 60.0, 185.0),
                sampleMeal("m-sun-1", "2026-11-29", 1_000L, 2100, 150.0, 70.0, 215.0),
                sampleMeal("m-next", "2026-11-30", 1_000L, 600, 40.0, 20.0, 65.0),
            ),
        )

        val mondaySummary = mealDao.observeDailyNutritionSummary("2026-11-23").first()
        assertEquals(1250, mondaySummary.totalCalories)
        assertEquals(80.0, mondaySummary.totalProteinG, 0.001)
        assertEquals(40.0, mondaySummary.totalFatG, 0.001)
        assertEquals(135.0, mondaySummary.totalCarbsG, 0.001)
        assertEquals(2, mondaySummary.mealCount)

        val weeklyRows = mealDao.getDailySummariesInRange("2026-11-23", "2026-11-29")
        assertEquals(3, weeklyRows.size)
        assertEquals("2026-11-23", weeklyRows[0].date)
        assertEquals(1250, weeklyRows[0].totalCalories)
        assertEquals("2026-11-25", weeklyRows[1].date)
        assertEquals(1800, weeklyRows[1].totalCalories)
        assertEquals("2026-11-29", weeklyRows[2].date)
        assertEquals(2100, weeklyRows[2].totalCalories)
    }

    @Test
    fun waterWeightActivityAndTargetSnapshotQueriesWorkAsExpected() = runTest {
        val waterDao = database.waterLogDao()
        val weightDao = database.weightLogDao()
        val activityDao = database.dailyActivityDao()
        val snapshotDao = database.dailyTargetSnapshotDao()

        assertEquals(0, waterDao.getTotalMlByDate("2026-11-28"))
        waterDao.upsertAll(
            listOf(
                WaterLogEntity("wl-1", "2026-11-27", 500, 1_000L),
                WaterLogEntity("wl-2", "2026-11-28", 250, 1_000L),
                WaterLogEntity("wl-3", "2026-11-28", 500, 2_000L),
            ),
        )
        assertEquals(750, waterDao.observeTotalMlByDate("2026-11-28").first())
        assertEquals("wl-3", waterDao.getLatestForDate("2026-11-28")?.id)

        val waterRange = waterDao.getDailyWaterTotalsInRange("2026-11-23", "2026-11-29")
        assertEquals(2, waterRange.size)
        assertEquals(500, waterRange[0].totalMl)
        assertEquals(750, waterRange[1].totalMl)

        weightDao.upsertAll(
            listOf(
                WeightLogEntity("wt-1", "2026-11-20", 81.2, null, 1_000L),
                WeightLogEntity("wt-2", "2026-11-28", 80.1, "Post-run", 2_000L),
            ),
        )
        assertEquals(80.1, requireNotNull(weightDao.getLatest()).weightKg, 0.001)

        activityDao.upsert(
            DailyActivityEntity(
                date = "2026-11-28",
                stepsCount = 9420,
                activeCaloriesBurned = 360,
                source = "HEALTH_CONNECT",
                lastSyncedAt = 3_000L,
            ),
        )
        assertEquals(9420, activityDao.getByDate("2026-11-28")?.stepsCount)

        snapshotDao.upsertAll(
            listOf(
                DailyTargetSnapshotEntity("2026-11-20", 2300, 170.0, 65.0, 258.0, 2700),
                DailyTargetSnapshotEntity("2026-11-28", 2200, 165.0, 61.0, 247.0, 2650),
            ),
        )
        assertEquals(2300, snapshotDao.getLatestOnOrBefore("2026-11-25")?.calorieTarget)
        assertEquals(2200, snapshotDao.getLatestOnOrBefore("2026-11-28")?.calorieTarget)
    }

    @Test
    fun chatReportsAiConfigBarcodeCacheAndFriendsCascadeWork() = runTest {
        val chatDao = database.chatMessageDao()
        val reportDao = database.weeklyReportDao()
        val aiConfigDao = database.aiProviderConfigDao()
        val barcodeDao = database.barcodeProductCacheDao()
        val friendDao = database.friendDao()

        chatDao.upsertAll(
            listOf(
                ChatMessageEntity("c-1", "2026-11-28", "USER", "Log 250ml water", timestamp = 1_000L),
                ChatMessageEntity(
                    id = "c-2",
                    date = "2026-11-28",
                    role = "ASSISTANT",
                    content = "Logged 250 ml of water.",
                    toolCallJson = """{"name":"log_water","amountMl":250}""",
                    linkedEntityId = "wl-2",
                    providerType = "GEMINI",
                    timestamp = 2_000L,
                ),
            ),
        )
        assertEquals(2, chatDao.getRecent(15).size)
        assertEquals("c-2", chatDao.getByLinkedEntityId("wl-2")?.id)

        reportDao.upsert(
            WeeklyReportEntity("r-1", "2026-11-16", "2026-11-22", "{}", "v1", "GEMINI", 1_000L),
        )
        assertTrue(reportDao.existsForWeek("2026-11-16"))
        reportDao.upsert(
            WeeklyReportEntity("r-2", "2026-11-16", "2026-11-22", "{}", "v2", "OPENAI", 2_000L),
        )
        assertEquals(1, reportDao.getAll().size)
        assertEquals("v2", reportDao.getByWeekStartDate("2026-11-16")?.markdownReport)

        aiConfigDao.upsertAll(
            listOf(
                AiProviderConfigEntity("GEMINI", "gemini-2.5-flash", null, supportsVision = true, isActive = true),
                AiProviderConfigEntity("DEEPSEEK", "deepseek-chat", null, supportsVision = false, isActive = false),
            ),
        )
        assertEquals("GEMINI", aiConfigDao.getActive()?.providerType)
        aiConfigDao.setActiveProvider("DEEPSEEK")
        val activeProvider = requireNotNull(aiConfigDao.observeActive().first())
        assertEquals("DEEPSEEK", activeProvider.providerType)
        assertFalse(activeProvider.supportsVision)
        assertFalse(requireNotNull(aiConfigDao.getByProviderType("GEMINI")).isActive)

        barcodeDao.upsert(
            BarcodeProductCacheEntity("4820000123456", "Cottage Cheese 5%", "Local", 121, 17.2, 5.0, 1.8, 1_000L),
        )
        assertNotNull(barcodeDao.getByBarcode("4820000123456"))

        friendDao.upsertFriend(
            FriendEntity("pub_friend_1", "Oleh", shareExactNumbers = false, addedAt = 1_000L),
        )
        friendDao.upsertDailyProgress(
            FriendDailyProgressEntity(
                id = "fp-1",
                friendPublicKey = "pub_friend_1",
                date = "2026-11-28",
                caloriesConsumed = null,
                calorieTarget = null,
                caloriesPercent = 78.5,
                proteinPercent = 84.0,
                stepsCount = 8420,
                waterPercent = 75.0,
                streakDays = 12,
                syncedAt = 2_000L,
            ),
        )
        friendDao.upsertDailyProgress(
            FriendDailyProgressEntity(
                id = "fp-2",
                friendPublicKey = "pub_friend_1",
                date = "2026-11-28",
                caloriesConsumed = null,
                calorieTarget = null,
                caloriesPercent = 91.0,
                proteinPercent = 96.0,
                stepsCount = 10200,
                waterPercent = 100.0,
                streakDays = 12,
                syncedAt = 3_000L,
            ),
        )
        val friendProgress = requireNotNull(friendDao.getDailyProgressForFriend("pub_friend_1", "2026-11-28"))
        assertEquals("fp-2", friendProgress.id)
        assertNull(friendProgress.caloriesConsumed)
        assertEquals(91.0, friendProgress.caloriesPercent, 0.001)

        // Updating existing friend via upsertFriend must NOT cascade-delete friend_daily_progress.
        friendDao.upsertFriend(
            FriendEntity("pub_friend_1", "Oleh Updated", shareExactNumbers = true, addedAt = 1_000L),
        )
        assertEquals("Oleh Updated", friendDao.getFriendByPublicKey("pub_friend_1")?.displayName)
        assertEquals(1, friendDao.getAllDailyProgressForFriend("pub_friend_1").size)

        // Deleting friend must cascade-delete friend_daily_progress rows.
        friendDao.deleteFriendByPublicKey("pub_friend_1")
        assertTrue(friendDao.getAllDailyProgressForFriend("pub_friend_1").isEmpty())
    }

    private fun sampleMeal(
        id: String,
        date: String,
        timestamp: Long,
        calories: Int,
        protein: Double,
        fat: Double,
        carbs: Double,
    ) = MealEntryEntity(
        id = id,
        date = date,
        timestamp = timestamp,
        mealType = "LUNCH",
        inputSource = "MANUAL",
        dishName = "Dish $id",
        totalCalories = calories,
        proteinG = protein,
        fatG = fat,
        carbsG = carbs,
        isManuallyEdited = false,
    )
}
