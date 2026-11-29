package com.nazareech.nutrikey.shared.data.backup

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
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
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendDailyProgressEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeeklyReportEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.usecase.validateIsoDate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Exports and atomically imports all 13 local Room tables as a versioned JSON backup (FR-8).
 *
 * Security & Atomicity guarantees:
 * 1. Holds NO reference to `SecureKeyStorage` — AI API keys and the Nostr private key are never exported.
 * 2. Fully parses and validates `schemaVersion` + foreign-key integrity (`meal_ingredients.meal_entry_id`,
 *    `friend_daily_progress.friend_public_key`) BEFORE modifying any table.
 * 3. Executes all database writes inside a single [DatabaseTransactionRunner] transaction with full rollback on failure.
 * 4. After a successful import, synchronizes [AppLanguageManager], [TodayWidgetPublisher], and
 *    [ProgressNotificationRescheduler].
 */
class JsonBackupManager(
    private val userProfileDao: UserProfileDao,
    private val mealDao: MealDao,
    private val weightLogDao: WeightLogDao,
    private val waterLogDao: WaterLogDao,
    private val dailyActivityDao: DailyActivityDao,
    private val dailyTargetSnapshotDao: DailyTargetSnapshotDao,
    private val chatMessageDao: ChatMessageDao,
    private val weeklyReportDao: WeeklyReportDao,
    private val aiProviderConfigDao: AiProviderConfigDao,
    private val barcodeProductCacheDao: BarcodeProductCacheDao,
    private val friendDao: FriendDao,
    private val transactionRunner: DatabaseTransactionRunner,
    private val dateTimeProvider: DateTimeProvider,
    private val languageManager: AppLanguageManager,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
    private val json: Json = NutriKeyJson,
) {

    fun suggestedBackupFileName(): String =
        "nutrikey_backup_${dateTimeProvider.todayIsoDate()}.json"

    suspend fun exportBackupJson(): Result<String> =
        try {
            val payload = transactionRunner.runInTransaction {
                NutriKeyBackupPayload(
                    schemaVersion = NutriKeyBackupPayload.CURRENT_SCHEMA_VERSION,
                    exportedAtEpochMillis = dateTimeProvider.nowEpochMs(),
                    appVersion = NutriKeyBackupPayload.DEFAULT_APP_VERSION,
                    userProfile = userProfileDao.getProfile()?.toBackup(),
                    aiProviderConfigs = aiProviderConfigDao.getAll().map { it.toBackup() },
                    mealEntries = mealDao.getAllMeals().map { it.toBackup() },
                    mealIngredients = mealDao.getAllIngredients().map { it.toBackup() },
                    weightLogs = weightLogDao.getAll().map { it.toBackup() },
                    waterLogs = waterLogDao.getAll().map { it.toBackup() },
                    dailyActivity = dailyActivityDao.getAll().map { it.toBackup() },
                    dailyTargetSnapshots = dailyTargetSnapshotDao.getAll().map { it.toBackup() },
                    chatMessages = chatMessageDao.getAll().map { it.toBackup() },
                    weeklyReports = weeklyReportDao.getAll().map { it.toBackup() },
                    barcodeProductsCache = barcodeProductCacheDao.getAll().map { it.toBackup() },
                    friends = friendDao.getAllFriends().map { it.toBackup() },
                    friendDailyProgress = friendDao.getAllDailyProgress().map { it.toBackup() },
                )
            }
            Result.success(json.encodeToString(payload))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(BackupError.DatabaseFailure("Failed to export backup: ${t.message}", t))
        }

    fun inspectBackup(rawJson: String): Result<BackupSummary> =
        parseAndValidate(rawJson).map { it.toSummary() }

    suspend fun importBackupJson(
        rawJson: String,
        mode: BackupImportMode = BackupImportMode.REPLACE_ALL,
    ): Result<BackupSummary> {
        val payload = parseAndValidate(rawJson).getOrElse { return Result.failure(it) }

        return try {
            transactionRunner.runInTransaction {
                when (mode) {
                    BackupImportMode.REPLACE_ALL -> applyReplaceAll(payload)
                    BackupImportMode.MERGE -> applyMerge(payload)
                }
            }
            languageManager.syncFromProfile()
            widgetPublisher.publishTodaySnapshot()
            notificationRescheduler.reschedule()
            Result.success(payload.toSummary())
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(
                if (t is BackupError) t
                else BackupError.DatabaseFailure("Failed to import backup: ${t.message}", t),
            )
        }
    }

    private fun parseAndValidate(rawJson: String): Result<NutriKeyBackupPayload> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(BackupError.InvalidJson())
        }

        val payload = try {
            json.decodeFromString<NutriKeyBackupPayload>(trimmed)
        } catch (e: SerializationException) {
            return Result.failure(BackupError.InvalidJson(e))
        } catch (e: IllegalArgumentException) {
            return Result.failure(BackupError.InvalidJson(e))
        }

        if (payload.schemaVersion < 1 || payload.schemaVersion > NutriKeyBackupPayload.CURRENT_SCHEMA_VERSION) {
            return Result.failure(
                BackupError.UnsupportedSchemaVersion(
                    foundVersion = payload.schemaVersion,
                    maxSupportedVersion = NutriKeyBackupPayload.CURRENT_SCHEMA_VERSION,
                ),
            )
        }

        if (payload.exportedAtEpochMillis <= 0L) {
            return Result.failure(BackupError.IntegrityViolation("exportedAtEpochMillis must be positive"))
        }

        payload.userProfile?.let { profile ->
            if (profile.nickname.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("userProfile.nickname is blank"))
            }
            validateIsoDate(profile.birthDate).onFailure {
                return Result.failure(BackupError.IntegrityViolation("userProfile.birthDate is invalid ISO date"))
            }
        }

        val mealIds = mutableSetOf<String>()
        for (meal in payload.mealEntries) {
            if (meal.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("mealEntries contains blank id"))
            }
            if (!mealIds.add(meal.id)) {
                return Result.failure(BackupError.IntegrityViolation("Duplicate meal entry id '${meal.id}'"))
            }
            validateIsoDate(meal.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid meal date '${meal.date}'"))
            }
            if (meal.totalCalories < 0) {
                return Result.failure(BackupError.IntegrityViolation("Negative totalCalories on meal '${meal.id}'"))
            }
        }

        val ingredientIds = mutableSetOf<String>()
        for (ingredient in payload.mealIngredients) {
            if (ingredient.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("mealIngredients contains blank id"))
            }
            if (!ingredientIds.add(ingredient.id)) {
                return Result.failure(BackupError.IntegrityViolation("Duplicate meal ingredient id '${ingredient.id}'"))
            }
            if (ingredient.mealEntryId !in mealIds) {
                return Result.failure(
                    BackupError.IntegrityViolation(
                        "Orphan meal ingredient '${ingredient.id}' references unknown meal_entry_id '${ingredient.mealEntryId}'",
                    ),
                )
            }
        }

        val friendPublicKeys = mutableSetOf<String>()
        for (friend in payload.friends) {
            if (friend.publicKey.isBlank() || friend.displayName.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("friends contains blank publicKey or displayName"))
            }
            if (!friendPublicKeys.add(friend.publicKey)) {
                return Result.failure(BackupError.IntegrityViolation("Duplicate friend publicKey '${friend.publicKey}'"))
            }
        }

        val progressIds = mutableSetOf<String>()
        val progressPairs = mutableSetOf<Pair<String, String>>()
        for (progress in payload.friendDailyProgress) {
            if (progress.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("friendDailyProgress contains blank id"))
            }
            if (!progressIds.add(progress.id)) {
                return Result.failure(BackupError.IntegrityViolation("Duplicate friend progress id '${progress.id}'"))
            }
            validateIsoDate(progress.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid friend progress date '${progress.date}'"))
            }
            if (progress.friendPublicKey !in friendPublicKeys) {
                return Result.failure(
                    BackupError.IntegrityViolation(
                        "Orphan friend_daily_progress '${progress.id}' references unknown friend_public_key '${progress.friendPublicKey}'",
                    ),
                )
            }
            if (!progressPairs.add(progress.friendPublicKey to progress.date)) {
                return Result.failure(
                    BackupError.IntegrityViolation(
                        "Duplicate friend_daily_progress for (${progress.friendPublicKey}, ${progress.date})",
                    ),
                )
            }
        }

        val reportIds = mutableSetOf<String>()
        val reportWeeks = mutableSetOf<String>()
        for (report in payload.weeklyReports) {
            if (report.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("weeklyReports contains blank id"))
            }
            if (!reportIds.add(report.id)) {
                return Result.failure(BackupError.IntegrityViolation("Duplicate weekly report id '${report.id}'"))
            }
            validateIsoDate(report.weekStartDate).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid weekly report weekStartDate '${report.weekStartDate}'"))
            }
            validateIsoDate(report.weekEndDate).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid weekly report weekEndDate '${report.weekEndDate}'"))
            }
            if (!reportWeeks.add(report.weekStartDate)) {
                return Result.failure(
                    BackupError.IntegrityViolation("Duplicate weekly report weekStartDate '${report.weekStartDate}'"),
                )
            }
        }

        val providerTypes = mutableSetOf<String>()
        var activeCount = 0
        for (config in payload.aiProviderConfigs) {
            if (config.providerType.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("aiProviderConfigs contains blank providerType"))
            }
            if (!providerTypes.add(config.providerType)) {
                return Result.failure(BackupError.IntegrityViolation("Duplicate providerType '${config.providerType}'"))
            }
            if (config.isActive) activeCount += 1
        }
        if (activeCount > 1) {
            return Result.failure(BackupError.IntegrityViolation("Backup contains more than one active AI provider"))
        }

        for (weight in payload.weightLogs) {
            if (weight.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("weightLogs contains blank id"))
            }
            validateIsoDate(weight.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid weight log date '${weight.date}'"))
            }
        }

        for (water in payload.waterLogs) {
            if (water.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("waterLogs contains blank id"))
            }
            validateIsoDate(water.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid water log date '${water.date}'"))
            }
        }

        for (activity in payload.dailyActivity) {
            validateIsoDate(activity.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid daily activity date '${activity.date}'"))
            }
        }

        for (snapshot in payload.dailyTargetSnapshots) {
            validateIsoDate(snapshot.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid target snapshot date '${snapshot.date}'"))
            }
        }

        for (message in payload.chatMessages) {
            if (message.id.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("chatMessages contains blank id"))
            }
            validateIsoDate(message.date).onFailure {
                return Result.failure(BackupError.IntegrityViolation("Invalid chat message date '${message.date}'"))
            }
        }

        for (product in payload.barcodeProductsCache) {
            if (product.barcode.isBlank()) {
                return Result.failure(BackupError.IntegrityViolation("barcodeProductsCache contains blank barcode"))
            }
        }

        return Result.success(payload)
    }

    private suspend fun applyReplaceAll(payload: NutriKeyBackupPayload) {
        // Clear child-owning tables first (CASCADE cleans meal_ingredients & friend_daily_progress)
        friendDao.deleteAllFriends()
        mealDao.deleteAllMeals()
        weightLogDao.deleteAll()
        waterLogDao.deleteAll()
        dailyActivityDao.deleteAll()
        dailyTargetSnapshotDao.deleteAll()
        chatMessageDao.deleteAll()
        weeklyReportDao.deleteAll()
        aiProviderConfigDao.deleteAll()
        barcodeProductCacheDao.deleteAll()
        userProfileDao.deleteAll()

        payload.userProfile?.let { userProfileDao.upsert(it.toEntity()) }
        if (payload.aiProviderConfigs.isNotEmpty()) {
            aiProviderConfigDao.upsertAll(payload.aiProviderConfigs.map { it.toEntity() })
        }
        if (payload.mealEntries.isNotEmpty()) {
            mealDao.upsertMeals(payload.mealEntries.map { it.toEntity() })
        }
        if (payload.mealIngredients.isNotEmpty()) {
            mealDao.upsertIngredients(payload.mealIngredients.map { it.toEntity() })
        }
        if (payload.weightLogs.isNotEmpty()) {
            weightLogDao.upsertAll(payload.weightLogs.map { it.toEntity() })
        }
        if (payload.waterLogs.isNotEmpty()) {
            waterLogDao.upsertAll(payload.waterLogs.map { it.toEntity() })
        }
        if (payload.dailyActivity.isNotEmpty()) {
            dailyActivityDao.upsertAll(payload.dailyActivity.map { it.toEntity() })
        }
        if (payload.dailyTargetSnapshots.isNotEmpty()) {
            dailyTargetSnapshotDao.upsertAll(payload.dailyTargetSnapshots.map { it.toEntity() })
        }
        if (payload.chatMessages.isNotEmpty()) {
            chatMessageDao.upsertAll(payload.chatMessages.map { it.toEntity() })
        }
        if (payload.weeklyReports.isNotEmpty()) {
            weeklyReportDao.upsertAll(payload.weeklyReports.map { it.toEntity() })
        }
        if (payload.barcodeProductsCache.isNotEmpty()) {
            barcodeProductCacheDao.upsertAll(payload.barcodeProductsCache.map { it.toEntity() })
        }
        if (payload.friends.isNotEmpty()) {
            friendDao.upsertFriends(payload.friends.map { it.toEntity() })
        }
        if (payload.friendDailyProgress.isNotEmpty()) {
            friendDao.upsertDailyProgressList(payload.friendDailyProgress.map { it.toEntity() })
        }
    }

    private suspend fun applyMerge(payload: NutriKeyBackupPayload) {
        if (userProfileDao.getProfile() == null) {
            payload.userProfile?.let { userProfileDao.upsert(it.toEntity()) }
        }

        val existingConfigs = aiProviderConfigDao.getAll()
        val existingProviderTypes = existingConfigs.mapTo(mutableSetOf()) { it.providerType }
        val hasExistingActiveProvider = existingConfigs.any { it.isActive }
        val missingConfigs = payload.aiProviderConfigs
            .filter { it.providerType !in existingProviderTypes }
            .map { config ->
                val adjustedActive = if (hasExistingActiveProvider) false else config.isActive
                config.copy(isActive = adjustedActive).toEntity()
            }
        if (missingConfigs.isNotEmpty()) {
            aiProviderConfigDao.upsertAll(missingConfigs)
        }

        val existingMealIds = mealDao.getAllMeals().mapTo(mutableSetOf()) { it.id }
        val missingMeals = payload.mealEntries.filter { it.id !in existingMealIds }
        if (missingMeals.isNotEmpty()) {
            mealDao.upsertMeals(missingMeals.map { it.toEntity() })
        }

        val existingIngredientIds = mealDao.getAllIngredients().mapTo(mutableSetOf()) { it.id }
        val missingIngredients = payload.mealIngredients.filter { it.id !in existingIngredientIds }
        if (missingIngredients.isNotEmpty()) {
            mealDao.upsertIngredients(missingIngredients.map { it.toEntity() })
        }

        val existingWeightIds = weightLogDao.getAll().mapTo(mutableSetOf()) { it.id }
        val missingWeights = payload.weightLogs.filter { it.id !in existingWeightIds }
        if (missingWeights.isNotEmpty()) {
            weightLogDao.upsertAll(missingWeights.map { it.toEntity() })
        }

        val existingWaterIds = waterLogDao.getAll().mapTo(mutableSetOf()) { it.id }
        val missingWater = payload.waterLogs.filter { it.id !in existingWaterIds }
        if (missingWater.isNotEmpty()) {
            waterLogDao.upsertAll(missingWater.map { it.toEntity() })
        }

        val existingActivityDates = dailyActivityDao.getAll().mapTo(mutableSetOf()) { it.date }
        val missingActivity = payload.dailyActivity.filter { it.date !in existingActivityDates }
        if (missingActivity.isNotEmpty()) {
            dailyActivityDao.upsertAll(missingActivity.map { it.toEntity() })
        }

        val existingSnapshotDates = dailyTargetSnapshotDao.getAll().mapTo(mutableSetOf()) { it.date }
        val missingSnapshots = payload.dailyTargetSnapshots.filter { it.date !in existingSnapshotDates }
        if (missingSnapshots.isNotEmpty()) {
            dailyTargetSnapshotDao.upsertAll(missingSnapshots.map { it.toEntity() })
        }

        val existingMessageIds = chatMessageDao.getAll().mapTo(mutableSetOf()) { it.id }
        val missingMessages = payload.chatMessages.filter { it.id !in existingMessageIds }
        if (missingMessages.isNotEmpty()) {
            chatMessageDao.upsertAll(missingMessages.map { it.toEntity() })
        }

        val existingReports = weeklyReportDao.getAll()
        val existingReportIds = existingReports.mapTo(mutableSetOf()) { it.id }
        val existingReportWeeks = existingReports.mapTo(mutableSetOf()) { it.weekStartDate }
        val missingReports = payload.weeklyReports.filter {
            it.id !in existingReportIds && it.weekStartDate !in existingReportWeeks
        }
        if (missingReports.isNotEmpty()) {
            weeklyReportDao.upsertAll(missingReports.map { it.toEntity() })
        }

        val existingBarcodes = barcodeProductCacheDao.getAll().mapTo(mutableSetOf()) { it.barcode }
        val missingProducts = payload.barcodeProductsCache.filter { it.barcode !in existingBarcodes }
        if (missingProducts.isNotEmpty()) {
            barcodeProductCacheDao.upsertAll(missingProducts.map { it.toEntity() })
        }

        val existingFriendKeys = friendDao.getAllFriends().mapTo(mutableSetOf()) { it.publicKey }
        val missingFriends = payload.friends.filter { it.publicKey !in existingFriendKeys }
        if (missingFriends.isNotEmpty()) {
            friendDao.upsertFriends(missingFriends.map { it.toEntity() })
        }

        val existingProgress = friendDao.getAllDailyProgress()
        val existingProgressIds = existingProgress.mapTo(mutableSetOf()) { it.id }
        val existingProgressPairs = existingProgress.mapTo(mutableSetOf()) { it.friendPublicKey to it.date }
        val missingProgress = payload.friendDailyProgress.filter {
            it.id !in existingProgressIds && (it.friendPublicKey to it.date) !in existingProgressPairs
        }
        if (missingProgress.isNotEmpty()) {
            friendDao.upsertDailyProgressList(missingProgress.map { it.toEntity() })
        }
    }

    private fun UserProfileEntity.toBackup() = BackupUserProfile(
        nickname = nickname,
        gender = gender,
        birthDate = birthDate,
        heightCm = heightCm,
        currentWeightKg = currentWeightKg,
        targetWeightKg = targetWeightKg,
        activityLevel = activityLevel,
        goalType = goalType,
        dailyCalorieTarget = dailyCalorieTarget,
        proteinTargetG = proteinTargetG,
        fatTargetG = fatTargetG,
        carbsTargetG = carbsTargetG,
        waterTargetMl = waterTargetMl,
        addBurnedCaloriesToTarget = addBurnedCaloriesToTarget,
        progressTrackingEnabled = progressTrackingEnabled,
        weeklyReminderEnabled = weeklyReminderEnabled,
        weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
        weeklyReminderTime = weeklyReminderTime,
        weeklyReportPromptEnabled = weeklyReportPromptEnabled,
        weeklyReportPromptTime = weeklyReportPromptTime,
        appLanguage = appLanguage,
        updatedAt = updatedAt,
    )

    private fun BackupUserProfile.toEntity() = UserProfileEntity(
        id = UserProfileEntity.SINGLETON_ID,
        nickname = nickname,
        gender = gender,
        birthDate = birthDate,
        heightCm = heightCm,
        currentWeightKg = currentWeightKg,
        targetWeightKg = targetWeightKg,
        activityLevel = activityLevel,
        goalType = goalType,
        dailyCalorieTarget = dailyCalorieTarget,
        proteinTargetG = proteinTargetG,
        fatTargetG = fatTargetG,
        carbsTargetG = carbsTargetG,
        waterTargetMl = waterTargetMl,
        addBurnedCaloriesToTarget = addBurnedCaloriesToTarget,
        progressTrackingEnabled = progressTrackingEnabled,
        weeklyReminderEnabled = weeklyReminderEnabled,
        weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
        weeklyReminderTime = weeklyReminderTime,
        weeklyReportPromptEnabled = weeklyReportPromptEnabled,
        weeklyReportPromptTime = weeklyReportPromptTime,
        appLanguage = appLanguage,
        updatedAt = updatedAt,
    )

    private fun AiProviderConfigEntity.toBackup() = BackupAiProviderConfig(
        providerType = providerType,
        selectedModel = selectedModel,
        customBaseUrl = customBaseUrl,
        supportsVision = supportsVision,
        isActive = isActive,
    )

    private fun BackupAiProviderConfig.toEntity() = AiProviderConfigEntity(
        providerType = providerType,
        selectedModel = selectedModel,
        customBaseUrl = customBaseUrl,
        supportsVision = supportsVision,
        isActive = isActive,
    )

    private fun MealEntryEntity.toBackup() = BackupMealEntry(
        id = id,
        date = date,
        timestamp = timestamp,
        mealType = mealType,
        inputSource = inputSource,
        dishName = dishName,
        userComment = userComment,
        photoLocalPath = photoLocalPath,
        totalCalories = totalCalories,
        proteinG = proteinG,
        fatG = fatG,
        carbsG = carbsG,
        isManuallyEdited = isManuallyEdited,
    )

    private fun BackupMealEntry.toEntity() = MealEntryEntity(
        id = id,
        date = date,
        timestamp = timestamp,
        mealType = mealType,
        inputSource = inputSource,
        dishName = dishName,
        userComment = userComment,
        photoLocalPath = photoLocalPath,
        totalCalories = totalCalories,
        proteinG = proteinG,
        fatG = fatG,
        carbsG = carbsG,
        isManuallyEdited = isManuallyEdited,
    )

    private fun MealIngredientEntity.toBackup() = BackupMealIngredient(
        id = id,
        mealEntryId = mealEntryId,
        name = name,
        weightGrams = weightGrams,
        calories = calories,
        proteinG = proteinG,
        fatG = fatG,
        carbsG = carbsG,
    )

    private fun BackupMealIngredient.toEntity() = MealIngredientEntity(
        id = id,
        mealEntryId = mealEntryId,
        name = name,
        weightGrams = weightGrams,
        calories = calories,
        proteinG = proteinG,
        fatG = fatG,
        carbsG = carbsG,
    )

    private fun WeightLogEntity.toBackup() = BackupWeightLog(
        id = id,
        date = date,
        weightKg = weightKg,
        note = note,
        timestamp = timestamp,
    )

    private fun BackupWeightLog.toEntity() = WeightLogEntity(
        id = id,
        date = date,
        weightKg = weightKg,
        note = note,
        timestamp = timestamp,
    )

    private fun WaterLogEntity.toBackup() = BackupWaterLog(
        id = id,
        date = date,
        amountMl = amountMl,
        timestamp = timestamp,
    )

    private fun BackupWaterLog.toEntity() = WaterLogEntity(
        id = id,
        date = date,
        amountMl = amountMl,
        timestamp = timestamp,
    )

    private fun DailyActivityEntity.toBackup() = BackupDailyActivity(
        date = date,
        stepsCount = stepsCount,
        activeCaloriesBurned = activeCaloriesBurned,
        source = source,
        lastSyncedAt = lastSyncedAt,
    )

    private fun BackupDailyActivity.toEntity() = DailyActivityEntity(
        date = date,
        stepsCount = stepsCount,
        activeCaloriesBurned = activeCaloriesBurned,
        source = source,
        lastSyncedAt = lastSyncedAt,
    )

    private fun DailyTargetSnapshotEntity.toBackup() = BackupDailyTargetSnapshot(
        date = date,
        calorieTarget = calorieTarget,
        proteinTargetG = proteinTargetG,
        fatTargetG = fatTargetG,
        carbsTargetG = carbsTargetG,
        waterTargetMl = waterTargetMl,
    )

    private fun BackupDailyTargetSnapshot.toEntity() = DailyTargetSnapshotEntity(
        date = date,
        calorieTarget = calorieTarget,
        proteinTargetG = proteinTargetG,
        fatTargetG = fatTargetG,
        carbsTargetG = carbsTargetG,
        waterTargetMl = waterTargetMl,
    )

    private fun ChatMessageEntity.toBackup() = BackupChatMessage(
        id = id,
        date = date,
        role = role,
        content = content,
        toolCallJson = toolCallJson,
        linkedEntityId = linkedEntityId,
        providerType = providerType,
        timestamp = timestamp,
    )

    private fun BackupChatMessage.toEntity() = ChatMessageEntity(
        id = id,
        date = date,
        role = role,
        content = content,
        toolCallJson = toolCallJson,
        linkedEntityId = linkedEntityId,
        providerType = providerType,
        timestamp = timestamp,
    )

    private fun WeeklyReportEntity.toBackup() = BackupWeeklyReport(
        id = id,
        weekStartDate = weekStartDate,
        weekEndDate = weekEndDate,
        statsJson = statsJson,
        markdownReport = markdownReport,
        providerType = providerType,
        createdAt = createdAt,
    )

    private fun BackupWeeklyReport.toEntity() = WeeklyReportEntity(
        id = id,
        weekStartDate = weekStartDate,
        weekEndDate = weekEndDate,
        statsJson = statsJson,
        markdownReport = markdownReport,
        providerType = providerType,
        createdAt = createdAt,
    )

    private fun BarcodeProductCacheEntity.toBackup() = BackupBarcodeProduct(
        barcode = barcode,
        productName = productName,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        fatPer100g = fatPer100g,
        carbsPer100g = carbsPer100g,
        cachedAt = cachedAt,
    )

    private fun BackupBarcodeProduct.toEntity() = BarcodeProductCacheEntity(
        barcode = barcode,
        productName = productName,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        fatPer100g = fatPer100g,
        carbsPer100g = carbsPer100g,
        cachedAt = cachedAt,
    )

    private fun FriendEntity.toBackup() = BackupFriend(
        publicKey = publicKey,
        displayName = displayName,
        shareExactNumbers = shareExactNumbers,
        addedAt = addedAt,
    )

    private fun BackupFriend.toEntity() = FriendEntity(
        publicKey = publicKey,
        displayName = displayName,
        shareExactNumbers = shareExactNumbers,
        addedAt = addedAt,
    )

    private fun FriendDailyProgressEntity.toBackup() = BackupFriendDailyProgress(
        id = id,
        friendPublicKey = friendPublicKey,
        date = date,
        caloriesConsumed = caloriesConsumed,
        calorieTarget = calorieTarget,
        caloriesPercent = caloriesPercent,
        proteinPercent = proteinPercent,
        stepsCount = stepsCount,
        waterPercent = waterPercent,
        streakDays = streakDays,
        syncedAt = syncedAt,
    )

    private fun BackupFriendDailyProgress.toEntity() = FriendDailyProgressEntity(
        id = id,
        friendPublicKey = friendPublicKey,
        date = date,
        caloriesConsumed = caloriesConsumed,
        calorieTarget = calorieTarget,
        caloriesPercent = caloriesPercent,
        proteinPercent = proteinPercent,
        stepsCount = stepsCount,
        waterPercent = waterPercent,
        streakDays = streakDays,
        syncedAt = syncedAt,
    )
}
