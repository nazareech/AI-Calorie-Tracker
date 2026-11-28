package com.nazareech.nutrikey.shared.data.local.room

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.SQLiteDriver
import com.nazareech.nutrikey.shared.data.local.dao.AiProviderConfigDao
import com.nazareech.nutrikey.shared.data.local.dao.BarcodeProductCacheDao
import com.nazareech.nutrikey.shared.data.local.dao.ChatMessageDao
import com.nazareech.nutrikey.shared.data.local.dao.DailyActivityDao
import com.nazareech.nutrikey.shared.data.local.dao.DailyTargetSnapshotDao
import com.nazareech.nutrikey.shared.data.local.dao.FriendDao
import com.nazareech.nutrikey.shared.data.local.dao.MealDao
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.dao.WaterLogDao
import com.nazareech.nutrikey.shared.data.local.dao.WeightLogDao
import com.nazareech.nutrikey.shared.data.local.dao.WeeklyReportDao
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlin.coroutines.CoroutineContext

const val NUTRIKEY_DB_NAME = "nutrikey.db"

@Database(
    entities = [
        UserProfileEntity::class,
        MealEntryEntity::class,
        MealIngredientEntity::class,
        WeightLogEntity::class,
        WaterLogEntity::class,
        DailyActivityEntity::class,
        DailyTargetSnapshotEntity::class,
        ChatMessageEntity::class,
        WeeklyReportEntity::class,
        AiProviderConfigEntity::class,
        BarcodeProductCacheEntity::class,
        FriendEntity::class,
        FriendDailyProgressEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao
    abstract fun mealDao(): MealDao
    abstract fun weightLogDao(): WeightLogDao
    abstract fun waterLogDao(): WaterLogDao
    abstract fun dailyActivityDao(): DailyActivityDao
    abstract fun dailyTargetSnapshotDao(): DailyTargetSnapshotDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun weeklyReportDao(): WeeklyReportDao
    abstract fun aiProviderConfigDao(): AiProviderConfigDao
    abstract fun barcodeProductCacheDao(): BarcodeProductCacheDao
    abstract fun friendDao(): FriendDao
}

@Suppress("KotlinNoActualForExpect", "NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

fun buildAppDatabase(
    builder: RoomDatabase.Builder<AppDatabase>,
    driver: SQLiteDriver = ForeignKeyEnforcingSQLiteDriver(),
    queryCoroutineContext: CoroutineContext = Dispatchers.IO,
): AppDatabase =
    builder
        .setDriver(driver)
        .setQueryCoroutineContext(queryCoroutineContext)
        .build()
