package com.nazareech.nutrikey.shared.presentation

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.core.fitness.ActivityPermissionStatus
import com.nazareech.nutrikey.shared.core.fitness.ActivityReadResult
import com.nazareech.nutrikey.shared.core.fitness.ActivityTracker
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.ImageCompressor
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.notifications.LocalNotificationScheduler
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulePlan
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.local.dao.AiProviderConfigDao
import com.nazareech.nutrikey.shared.data.local.dao.BarcodeProductCacheDao
import com.nazareech.nutrikey.shared.data.local.dao.ChatMessageDao
import com.nazareech.nutrikey.shared.data.local.dao.DailyActivityDao
import com.nazareech.nutrikey.shared.data.local.dao.DailyTargetSnapshotDao
import com.nazareech.nutrikey.shared.data.local.dao.FriendDao
import com.nazareech.nutrikey.shared.data.local.dao.MealDao
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.dao.WaterLogDao
import com.nazareech.nutrikey.shared.data.local.dao.WeeklyReportDao
import com.nazareech.nutrikey.shared.data.local.dao.WeightLogDao
import com.nazareech.nutrikey.shared.data.local.entity.AiProviderConfigEntity
import com.nazareech.nutrikey.shared.data.local.entity.BarcodeProductCacheEntity
import com.nazareech.nutrikey.shared.data.local.entity.ChatMessageEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyMealAggregate
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyWaterTotal
import com.nazareech.nutrikey.shared.data.local.entity.FriendDailyProgressEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealDayTotals
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealWithIngredients
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeeklyReportEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import com.nazareech.nutrikey.shared.data.remote.ai.ActiveAiConfig
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatResponse
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeLookupError
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeRemoteDataSource
import com.nazareech.nutrikey.shared.data.widget.PendingWidgetWaterDelta
import com.nazareech.nutrikey.shared.data.widget.WidgetBridge
import com.nazareech.nutrikey.shared.data.widget.WidgetDailySnapshot
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

internal class FakeDateTimeProvider(
    var today: LocalDate = LocalDate(2026, 11, 29),
    var epochMs: Long = 1_795_950_000_000L,
) : DateTimeProvider {
    override fun nowEpochMs(): Long = epochMs
    override fun todayLocalDate(): LocalDate = today
    override fun currentTimeZone(): TimeZone = TimeZone.UTC
}

internal class FakeLocaleController(
    var current: AppLanguage = AppLanguage.EN,
) : PlatformLocaleController {
    override fun getSystemLanguageTag(): String = current.code
    override fun applyLanguage(language: AppLanguage) {
        current = language
    }
}

internal class FakeSecureKeyStorage : SecureKeyStorage {
    private val map = mutableMapOf<String, String>()
    override suspend fun putSecret(slot: SecretSlot, value: SecretValue): Result<Unit> {
        map[slot.storageKey] = value.reveal()
        return Result.success(Unit)
    }

    override suspend fun getSecret(slot: SecretSlot): Result<SecretValue?> =
        Result.success(map[slot.storageKey]?.let(::SecretValue))

    override suspend fun deleteSecret(slot: SecretSlot): Result<Unit> {
        map.remove(slot.storageKey)
        return Result.success(Unit)
    }

    override suspend fun hasSecret(slot: SecretSlot): Result<Boolean> =
        Result.success(slot.storageKey in map)

    override suspend fun clearAllSecrets(): Result<Unit> {
        map.clear()
        return Result.success(Unit)
    }
}

internal class FakeWidgetBridge : WidgetBridge {
    var latestSnapshot: WidgetDailySnapshot? = null
    var reloadCount: Int = 0
    val pendingDeltas = mutableListOf<PendingWidgetWaterDelta>()

    override suspend fun writeSnapshot(snapshot: WidgetDailySnapshot) {
        latestSnapshot = snapshot
    }

    override suspend fun readSnapshot(): WidgetDailySnapshot? = latestSnapshot
    override suspend fun triggerWidgetReload() {
        reloadCount += 1
    }

    override suspend fun readPendingWaterDeltas(): List<PendingWidgetWaterDelta> = pendingDeltas.toList()
    override suspend fun clearPendingWaterDeltas(processedIds: Set<String>) {
        pendingDeltas.removeAll { it.id in processedIds }
    }
}

internal class FakeNotificationScheduler : LocalNotificationScheduler {
    var lastPlan: NotificationSchedulePlan? = null
    var cancelAllCalls: Int = 0

    override suspend fun applySchedule(plan: NotificationSchedulePlan) {
        lastPlan = plan
    }

    override suspend fun cancelAllProgressNotifications() {
        lastPlan = NotificationSchedulePlan(null, null)
        cancelAllCalls += 1
    }

    override suspend fun hasNotificationPermission(): Boolean = true
}

internal class FakeActivityTracker(
    var permissionStatus: ActivityPermissionStatus = ActivityPermissionStatus.PERMISSION_REQUIRED,
    var nextReadResult: ActivityReadResult = ActivityReadResult.PermissionRequired,
) : ActivityTracker {
    override suspend fun getPermissionStatus(): ActivityPermissionStatus = permissionStatus
    override suspend fun readDailyActivity(date: LocalDate): ActivityReadResult = nextReadResult
}

internal class FakeImageCompressor : ImageCompressor {
    override suspend fun compressToJpeg(
        rawImageBytes: ByteArray,
        maxLongSidePx: Int,
        jpegQuality: Int,
    ): Result<ByteArray> = Result.success(rawImageBytes)
}

internal class FakeMealPhotoStorage : MealPhotoStorage {
    val saved = mutableMapOf<String, ByteArray>()
    private var seq = 1
    override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> {
        val path = "meals/photo-${seq++}.jpg"
        saved[path] = jpegBytes
        return Result.success(path)
    }

    override suspend fun readPhoto(relativePath: String): Result<ByteArray?> =
        Result.success(saved[relativePath])

    override suspend fun deletePhoto(relativePath: String): Result<Unit> {
        saved.remove(relativePath)
        return Result.success(Unit)
    }
}

internal class FakeBarcodeRemoteDataSource : BarcodeRemoteDataSource {
    val products = mutableMapOf<String, BarcodeProduct>()
    override suspend fun fetchProduct(barcode: String, language: AppLanguage): Result<BarcodeProduct> =
        products[barcode]?.let { Result.success(it) }
            ?: Result.failure(BarcodeLookupError.ProductNotFound(barcode))
}

internal class FakeAiProvider(
    override val providerType: AiProviderType,
    var onValidate: suspend (ActiveAiConfig) -> Result<Unit> = { Result.success(Unit) },
    var onAnalyzePhoto: suspend (ActiveAiConfig) -> Result<MealAnalysisResult> = {
        Result.success(
            MealAnalysisResult(
                dishName = "Grilled Chicken Bowl",
                totalCalories = 500,
                proteinGrams = 40.0,
                fatGrams = 12.0,
                carbsGrams = 56.0,
                confidenceScore = 0.9,
            ),
        )
    },
    var onAnalyzeText: suspend (ActiveAiConfig, String) -> Result<MealAnalysisResult> = { _, _ ->
        Result.success(
            MealAnalysisResult(
                dishName = "Oatmeal with Banana",
                totalCalories = 400,
                proteinGrams = 14.0,
                fatGrams = 8.0,
                carbsGrams = 68.0,
                confidenceScore = 0.85,
            ),
        )
    },
) : AiProvider {
    var lastValidatedConfig: ActiveAiConfig? = null

    override suspend fun validateConnection(config: ActiveAiConfig): Result<Unit> {
        lastValidatedConfig = config
        return onValidate(config)
    }

    override suspend fun analyzeMealPhoto(
        config: ActiveAiConfig,
        imageJpegBytes: ByteArray,
        userComment: String?,
        language: AppLanguage?,
    ): Result<MealAnalysisResult> = onAnalyzePhoto(config)

    override suspend fun analyzeMealText(
        config: ActiveAiConfig,
        mealDescription: String,
        language: AppLanguage?,
    ): Result<MealAnalysisResult> = onAnalyzeText(config, mealDescription)

    override suspend fun sendChatMessage(
        config: ActiveAiConfig,
        systemPrompt: String,
        messages: List<AiMessagePayload>,
        tools: List<AiToolDefinition>,
    ): Result<AiChatResponse> = Result.success(AiChatResponse(textContent = "OK", toolCalls = emptyList()))

    override suspend fun generateWeeklySummary(
        config: ActiveAiConfig,
        systemPrompt: String,
        weeklyStatsJson: String,
    ): Result<String> = Result.success("## Weekly Summary")
}

// --- Pure KMP In-Memory DAO Fakes ---

internal class InMemoryUserProfileDao : UserProfileDao {
    private val state = MutableStateFlow<UserProfileEntity?>(null)
    override fun observeProfile(id: Int): Flow<UserProfileEntity?> = state
    override suspend fun getProfile(id: Int): UserProfileEntity? = state.value
    override suspend fun upsert(profile: UserProfileEntity) {
        state.value = profile
    }

    override suspend fun updateProgressAndNotificationSettings(
        progressTrackingEnabled: Boolean,
        weeklyReminderEnabled: Boolean,
        weeklyReminderDayOfWeek: Int,
        weeklyReminderTime: String,
        weeklyReportPromptEnabled: Boolean,
        weeklyReportPromptTime: String,
        updatedAt: Long,
        id: Int,
    ) {
        state.value = state.value?.copy(
            progressTrackingEnabled = progressTrackingEnabled,
            weeklyReminderEnabled = weeklyReminderEnabled,
            weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
            weeklyReminderTime = weeklyReminderTime,
            weeklyReportPromptEnabled = weeklyReportPromptEnabled,
            weeklyReportPromptTime = weeklyReportPromptTime,
            updatedAt = updatedAt,
        )
    }

    override suspend fun updateAppLanguage(languageCode: String, updatedAt: Long, id: Int) {
        state.value = state.value?.copy(appLanguage = languageCode, updatedAt = updatedAt)
    }

    override suspend fun updateAddBurnedCaloriesToTarget(enabled: Boolean, updatedAt: Long, id: Int) {
        state.value = state.value?.copy(addBurnedCaloriesToTarget = enabled, updatedAt = updatedAt)
    }

    override suspend fun deleteAll() {
        state.value = null
    }
}

internal class InMemoryDailyTargetSnapshotDao : DailyTargetSnapshotDao {
    private val map = MutableStateFlow<Map<String, DailyTargetSnapshotEntity>>(emptyMap())
    override suspend fun upsert(snapshot: DailyTargetSnapshotEntity) {
        map.value = map.value + (snapshot.date to snapshot)
    }

    override suspend fun upsertAll(snapshots: List<DailyTargetSnapshotEntity>) {
        map.value = map.value + snapshots.associateBy { it.date }
    }

    override fun observeByDate(date: String): Flow<DailyTargetSnapshotEntity?> = map.map { it[date] }
    override suspend fun getByDate(date: String): DailyTargetSnapshotEntity? = map.value[date]
    override fun observeLatestOnOrBefore(date: String): Flow<DailyTargetSnapshotEntity?> =
        map.map { m -> m.values.filter { it.date <= date }.maxByOrNull { it.date } }

    override suspend fun getLatestOnOrBefore(date: String): DailyTargetSnapshotEntity? =
        map.value.values.filter { it.date <= date }.maxByOrNull { it.date }

    override suspend fun getByDateRange(startDate: String, endDate: String): List<DailyTargetSnapshotEntity> =
        map.value.values.filter { it.date in startDate..endDate }.sortedBy { it.date }

    override suspend fun getAll(): List<DailyTargetSnapshotEntity> = map.value.values.sortedBy { it.date }
    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryMealDao : MealDao {
    private val meals = MutableStateFlow<Map<String, MealEntryEntity>>(emptyMap())
    private val ingredients = MutableStateFlow<Map<String, MealIngredientEntity>>(emptyMap())

    override suspend fun insertMealOrIgnore(meal: MealEntryEntity): Long {
        if (meal.id in meals.value) return -1L
        meals.value = meals.value + (meal.id to meal)
        return 1L
    }

    override suspend fun updateMeal(meal: MealEntryEntity): Int {
        if (meal.id !in meals.value) return 0
        meals.value = meals.value + (meal.id to meal)
        return 1
    }

    override suspend fun upsertIngredients(ingredients: List<MealIngredientEntity>) {
        this.ingredients.value = this.ingredients.value + ingredients.associateBy { it.id }
    }

    override suspend fun deleteIngredientsByMealId(mealEntryId: String) {
        ingredients.value = ingredients.value.filterValues { it.mealEntryId != mealEntryId }
    }

    override fun observeMealsWithIngredientsByDate(date: String): Flow<List<MealWithIngredients>> =
        combine(meals, ingredients) { m, ing ->
            m.values.filter { it.date == date }.sortedBy { it.timestamp }.map { meal ->
                MealWithIngredients(
                    meal = meal,
                    ingredients = ing.values.filter { it.mealEntryId == meal.id },
                )
            }
        }

    override suspend fun getMealsWithIngredientsByDate(date: String): List<MealWithIngredients> =
        meals.value.values.filter { it.date == date }.sortedBy { it.timestamp }.map { meal ->
            MealWithIngredients(
                meal = meal,
                ingredients = ingredients.value.values.filter { it.mealEntryId == meal.id },
            )
        }

    override suspend fun getMealWithIngredientsById(id: String): MealWithIngredients? =
        meals.value[id]?.let { meal ->
            MealWithIngredients(
                meal = meal,
                ingredients = ingredients.value.values.filter { it.mealEntryId == meal.id },
            )
        }

    override suspend fun getMealsByDateRange(startDate: String, endDate: String): List<MealEntryEntity> =
        meals.value.values.filter { it.date in startDate..endDate }

    override suspend fun getIngredientsByMealId(mealEntryId: String): List<MealIngredientEntity> =
        ingredients.value.values.filter { it.mealEntryId == mealEntryId }

    override suspend fun getAllMeals(): List<MealEntryEntity> = meals.value.values.toList()
    override suspend fun getAllIngredients(): List<MealIngredientEntity> = ingredients.value.values.toList()

    override suspend fun getDailyNutritionSummary(date: String): MealDayTotals {
        val day = meals.value.values.filter { it.date == date }
        return MealDayTotals(
            totalCalories = day.sumOf { it.totalCalories },
            totalProteinG = day.sumOf { it.proteinG },
            totalFatG = day.sumOf { it.fatG },
            totalCarbsG = day.sumOf { it.carbsG },
            mealCount = day.size,
        )
    }

    override fun observeDailyNutritionSummary(date: String): Flow<MealDayTotals> =
        meals.map { m ->
            val day = m.values.filter { it.date == date }
            MealDayTotals(
                totalCalories = day.sumOf { it.totalCalories },
                totalProteinG = day.sumOf { it.proteinG },
                totalFatG = day.sumOf { it.fatG },
                totalCarbsG = day.sumOf { it.carbsG },
                mealCount = day.size,
            )
        }

    override suspend fun getDailySummariesInRange(startDate: String, endDate: String): List<DailyMealAggregate> =
        meals.value.values.filter { it.date in startDate..endDate }
            .groupBy { it.date }
            .entries
            .sortedBy { it.key }
            .map { (date, list) ->
                DailyMealAggregate(
                    date = date,
                    totalCalories = list.sumOf { it.totalCalories },
                    totalProteinG = list.sumOf { it.proteinG },
                    totalFatG = list.sumOf { it.fatG },
                    totalCarbsG = list.sumOf { it.carbsG },
                    mealCount = list.size,
                )
            }

    override suspend fun deleteMealById(id: String) {
        meals.value = meals.value - id
        deleteIngredientsByMealId(id)
    }

    override suspend fun deleteAllMeals() {
        meals.value = emptyMap()
        ingredients.value = emptyMap()
    }
}

internal class InMemoryWaterLogDao : WaterLogDao {
    private val map = MutableStateFlow<Map<String, WaterLogEntity>>(emptyMap())
    override suspend fun upsert(log: WaterLogEntity) {
        map.value = map.value + (log.id to log)
    }

    override suspend fun upsertAll(logs: List<WaterLogEntity>) {
        map.value = map.value + logs.associateBy { it.id }
    }

    override fun observeByDate(date: String): Flow<List<WaterLogEntity>> =
        map.map { m -> m.values.filter { it.date == date }.sortedBy { it.timestamp } }

    override suspend fun getByDate(date: String): List<WaterLogEntity> =
        map.value.values.filter { it.date == date }.sortedBy { it.timestamp }

    override fun observeTotalMlByDate(date: String): Flow<Int> =
        map.map { m -> m.values.filter { it.date == date }.sumOf { it.amountMl } }

    override suspend fun getTotalMlByDate(date: String): Int =
        map.value.values.filter { it.date == date }.sumOf { it.amountMl }

    override suspend fun getDailyWaterTotalsInRange(startDate: String, endDate: String): List<DailyWaterTotal> =
        map.value.values.filter { it.date in startDate..endDate }
            .groupBy { it.date }
            .map { (d, l) -> DailyWaterTotal(d, l.sumOf { it.amountMl }) }

    override suspend fun getLatestForDate(date: String): WaterLogEntity? =
        map.value.values.filter { it.date == date }.maxByOrNull { it.timestamp }

    override suspend fun getAll(): List<WaterLogEntity> = map.value.values.toList()
    override suspend fun deleteById(id: String) {
        map.value = map.value - id
    }

    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryWeightLogDao : WeightLogDao {
    private val map = MutableStateFlow<Map<String, WeightLogEntity>>(emptyMap())
    override suspend fun upsert(log: WeightLogEntity) {
        map.value = map.value + (log.id to log)
    }

    override suspend fun upsertAll(logs: List<WeightLogEntity>) {
        map.value = map.value + logs.associateBy { it.id }
    }

    override fun observeAll(): Flow<List<WeightLogEntity>> =
        map.map { m -> m.values.sortedWith(compareByDescending<WeightLogEntity> { it.date }.thenByDescending { it.timestamp }) }

    override fun observeByDateRange(startDate: String, endDate: String): Flow<List<WeightLogEntity>> =
        map.map { m -> m.values.filter { it.date in startDate..endDate }.sortedBy { it.date } }

    override suspend fun getByDateRange(startDate: String, endDate: String): List<WeightLogEntity> =
        map.value.values.filter { it.date in startDate..endDate }.sortedBy { it.date }

    override suspend fun getLatest(): WeightLogEntity? =
        map.value.values.maxWithOrNull(compareBy<WeightLogEntity> { it.date }.thenBy { it.timestamp })

    override suspend fun getById(id: String): WeightLogEntity? = map.value[id]
    override suspend fun getAll(): List<WeightLogEntity> = map.value.values.toList()
    override suspend fun deleteById(id: String) {
        map.value = map.value - id
    }

    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryDailyActivityDao : DailyActivityDao {
    private val map = MutableStateFlow<Map<String, DailyActivityEntity>>(emptyMap())
    override suspend fun upsert(activity: DailyActivityEntity) {
        map.value = map.value + (activity.date to activity)
    }

    override suspend fun upsertAll(activities: List<DailyActivityEntity>) {
        map.value = map.value + activities.associateBy { it.date }
    }

    override fun observeByDate(date: String): Flow<DailyActivityEntity?> = map.map { it[date] }
    override suspend fun getByDate(date: String): DailyActivityEntity? = map.value[date]
    override suspend fun getByDateRange(startDate: String, endDate: String): List<DailyActivityEntity> =
        map.value.values.filter { it.date in startDate..endDate }

    override suspend fun getAll(): List<DailyActivityEntity> = map.value.values.toList()
    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryWeeklyReportDao : WeeklyReportDao {
    private val map = MutableStateFlow<Map<String, WeeklyReportEntity>>(emptyMap())
    override suspend fun upsert(report: WeeklyReportEntity) {
        map.value = map.value + (report.id to report)
    }

    override suspend fun upsertAll(reports: List<WeeklyReportEntity>) {
        map.value = map.value + reports.associateBy { it.id }
    }

    override fun observeAll(): Flow<List<WeeklyReportEntity>> =
        map.map { m -> m.values.sortedByDescending { it.weekStartDate } }

    override suspend fun getByWeekStartDate(weekStartDate: String): WeeklyReportEntity? =
        map.value.values.firstOrNull { it.weekStartDate == weekStartDate }

    override suspend fun existsForWeek(weekStartDate: String): Boolean =
        map.value.values.any { it.weekStartDate == weekStartDate }

    override suspend fun getAll(): List<WeeklyReportEntity> = map.value.values.toList()
    override suspend fun deleteById(id: String) {
        map.value = map.value - id
    }

    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryAiProviderConfigDao : AiProviderConfigDao {
    private val map = MutableStateFlow<Map<String, AiProviderConfigEntity>>(emptyMap())
    override suspend fun upsert(config: AiProviderConfigEntity) {
        map.value = map.value + (config.providerType to config)
    }

    override suspend fun upsertAll(configs: List<AiProviderConfigEntity>) {
        map.value = map.value + configs.associateBy { it.providerType }
    }

    override fun observeAll(): Flow<List<AiProviderConfigEntity>> = map.map { it.values.toList() }
    override fun observeActive(): Flow<AiProviderConfigEntity?> = map.map { m -> m.values.firstOrNull { it.isActive } }
    override suspend fun getActive(): AiProviderConfigEntity? = map.value.values.firstOrNull { it.isActive }
    override suspend fun getByProviderType(providerType: String): AiProviderConfigEntity? = map.value[providerType]
    override suspend fun deactivateAll() {
        map.value = map.value.mapValues { (_, v) -> v.copy(isActive = false) }
    }

    override suspend fun activateProvider(providerType: String) {
        map.value = map.value.mapValues { (k, v) -> if (k == providerType) v.copy(isActive = true) else v }
    }

    override suspend fun getAll(): List<AiProviderConfigEntity> = map.value.values.toList()
    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryBarcodeProductCacheDao : BarcodeProductCacheDao {
    private val map = mutableMapOf<String, BarcodeProductCacheEntity>()
    override suspend fun upsert(product: BarcodeProductCacheEntity) {
        map[product.barcode] = product
    }

    override suspend fun upsertAll(products: List<BarcodeProductCacheEntity>) {
        products.forEach { map[it.barcode] = it }
    }

    override suspend fun getByBarcode(barcode: String): BarcodeProductCacheEntity? = map[barcode]
    override suspend fun getAll(): List<BarcodeProductCacheEntity> = map.values.toList()
    override suspend fun deleteByBarcode(barcode: String) {
        map.remove(barcode)
    }

    override suspend fun deleteAll() {
        map.clear()
    }
}

internal class InMemoryChatMessageDao : ChatMessageDao {
    private val map = MutableStateFlow<Map<String, ChatMessageEntity>>(emptyMap())
    override suspend fun upsert(message: ChatMessageEntity) {
        map.value = map.value + (message.id to message)
    }

    override suspend fun upsertAll(messages: List<ChatMessageEntity>) {
        map.value = map.value + messages.associateBy { it.id }
    }

    override suspend fun getById(id: String): ChatMessageEntity? = map.value[id]
    override suspend fun updateToolCallJson(id: String, toolCallJson: String?) {
        map.value[id]?.let { map.value = map.value + (id to it.copy(toolCallJson = toolCallJson)) }
    }

    override fun observeRecent(limit: Int): Flow<List<ChatMessageEntity>> =
        map.map { m -> m.values.sortedByDescending { it.timestamp }.take(limit) }

    override suspend fun getRecent(limit: Int): List<ChatMessageEntity> =
        map.value.values.sortedByDescending { it.timestamp }.take(limit)

    override suspend fun getByDate(date: String): List<ChatMessageEntity> =
        map.value.values.filter { it.date == date }.sortedBy { it.timestamp }

    override suspend fun getByLinkedEntityId(linkedEntityId: String): ChatMessageEntity? =
        map.value.values.firstOrNull { it.linkedEntityId == linkedEntityId }

    override suspend fun getAll(): List<ChatMessageEntity> = map.value.values.toList()
    override suspend fun deleteById(id: String) {
        map.value = map.value - id
    }

    override suspend fun deleteAll() {
        map.value = emptyMap()
    }
}

internal class InMemoryFriendDao : FriendDao {
    private val friends = MutableStateFlow<Map<String, FriendEntity>>(emptyMap())
    private val progress = MutableStateFlow<Map<String, FriendDailyProgressEntity>>(emptyMap())

    override suspend fun insertFriendOrIgnore(friend: FriendEntity): Long {
        if (friend.publicKey in friends.value) return -1L
        friends.value = friends.value + (friend.publicKey to friend)
        return 1L
    }

    override suspend fun updateFriend(friend: FriendEntity): Int {
        if (friend.publicKey !in friends.value) return 0
        friends.value = friends.value + (friend.publicKey to friend)
        return 1
    }

    override fun observeFriends(): Flow<List<FriendEntity>> =
        friends.map { it.values.sortedBy { f -> f.displayName } }

    override suspend fun getFriendByPublicKey(publicKey: String): FriendEntity? = friends.value[publicKey]
    override suspend fun getAllFriends(): List<FriendEntity> = friends.value.values.toList()
    override suspend fun deleteFriendByPublicKey(publicKey: String) {
        friends.value = friends.value - publicKey
        progress.value = progress.value.filterValues { it.friendPublicKey != publicKey }
    }

    override suspend fun deleteAllFriends() {
        friends.value = emptyMap()
        progress.value = emptyMap()
    }

    override suspend fun upsertDailyProgress(progress: FriendDailyProgressEntity) {
        this.progress.value = this.progress.value + (progress.id to progress)
    }

    override suspend fun upsertDailyProgressList(items: List<FriendDailyProgressEntity>) {
        progress.value = progress.value + items.associateBy { it.id }
    }

    override fun observeDailyProgressByDate(date: String): Flow<List<FriendDailyProgressEntity>> =
        progress.map { m -> m.values.filter { it.date == date }.sortedByDescending { it.syncedAt } }

    override suspend fun getDailyProgressForFriend(friendPublicKey: String, date: String): FriendDailyProgressEntity? =
        progress.value.values.firstOrNull { it.friendPublicKey == friendPublicKey && it.date == date }

    override suspend fun getAllDailyProgressForFriend(friendPublicKey: String): List<FriendDailyProgressEntity> =
        progress.value.values.filter { it.friendPublicKey == friendPublicKey }

    override suspend fun getAllDailyProgress(): List<FriendDailyProgressEntity> = progress.value.values.toList()
}
