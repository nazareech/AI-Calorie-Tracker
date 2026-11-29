package com.nazareech.nutrikey.shared.data.backup

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.FriendPayloadCrypto
import com.nazareech.nutrikey.shared.core.crypto.HexCodec
import com.nazareech.nutrikey.shared.core.crypto.Secp256k1
import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulePlan
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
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
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.ForeignKeyEnforcingSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.RoomDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.TestWasmSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.buildAppDatabase
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrEvent
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrEventSigner
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrRelaySession
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrRelayTransport
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrSyncClient
import com.nazareech.nutrikey.shared.data.repository.FriendRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.WidgetDailySnapshot
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.friends.FriendIdentityManager
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.usecase.FriendSyncUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveUserProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

class BackupAndFriendSyncIntegrationTest {

    private class FixedClock(
        var today: LocalDate = LocalDate(2026, 11, 29),
        var nowMs: Long = 1_795_950_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = nowMs
        override fun todayLocalDate(): LocalDate = today
        override fun currentTimeZone(): TimeZone = TimeZone.UTC
    }

    private class InMemorySecureKeyStorage : SecureKeyStorage {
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

    private class InMemoryLocaleController(
        var lang: AppLanguage = AppLanguage.EN,
    ) : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = lang.code
        override fun applyLanguage(language: AppLanguage) {
            lang = language
        }
    }

    private class InMemoryNostrBroker : NostrRelayTransport {
        val storedEvents = mutableListOf<NostrEvent>()
        private val json = Json { ignoreUnknownKeys = true }

        override suspend fun connect(relayUrl: String): NostrRelaySession {
            if (relayUrl == "wss://offline.relay") {
                throw IllegalStateException("Relay unreachable")
            }
            return object : NostrRelaySession {
                private val queue = ArrayDeque<String>()

                override suspend fun sendText(frame: String) {
                    val arr = json.parseToJsonElement(frame).jsonArray
                    when (arr[0].jsonPrimitive.content) {
                        "EVENT" -> {
                            val ev = json.decodeFromJsonElement(NostrEvent.serializer(), arr[1])
                            storedEvents += ev
                            queue.addLast("""["OK","${ev.id}",true,"stored"]""")
                        }

                        "REQ" -> {
                            val subId = arr[1].jsonPrimitive.content
                            val filterObj = arr[2].jsonObject
                            val authors = filterObj["authors"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet()
                            val recipients = filterObj["#p"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet()

                            val matched = storedEvents.filter { ev ->
                                val authorOk = authors == null || ev.pubkey in authors
                                val recipientOk = recipients == null || ev.recipientPubkeys().any { it in recipients }
                                authorOk && recipientOk
                            }
                            for (ev in matched) {
                                val evJson = json.encodeToString(NostrEvent.serializer(), ev)
                                queue.addLast("""["EVENT","$subId",$evJson]""")
                            }
                            queue.addLast("""["EOSE","$subId"]""")
                        }
                    }
                }

                override suspend fun receiveTextOrNull(): String? = queue.removeFirstOrNull()
                override suspend fun close() = Unit
            }
        }
    }

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase
    private lateinit var clock: FixedClock
    private lateinit var localeController: InMemoryLocaleController
    private lateinit var languageManager: AppLanguageManager
    private lateinit var backupManager: JsonBackupManager

    private var widgetPublishCalls = 0
    private var notificationRescheduleCalls = 0

    private fun createInMemoryDatabase(name: String): AppDatabase {
        val testContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(dbName: String?): File = File(dbName ?: name)
        }
        val builder = Room.inMemoryDatabaseBuilder<AppDatabase>(testContext)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
        return buildAppDatabase(
            builder = builder,
            driver = ForeignKeyEnforcingSQLiteDriver(TestWasmSQLiteDriver()),
            queryCoroutineContext = queryDispatcher,
        )
    }

    @Before
    fun setUp() {
        queryDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        database = createInMemoryDatabase("backup_test.db")
        clock = FixedClock()
        localeController = InMemoryLocaleController(AppLanguage.EN)
        widgetPublishCalls = 0
        notificationRescheduleCalls = 0

        val widgetPublisher = object : TodayWidgetPublisher {
            override suspend fun publishTodaySnapshot(): WidgetDailySnapshot? {
                widgetPublishCalls += 1
                return null
            }
        }
        val notificationRescheduler = object : ProgressNotificationRescheduler {
            override suspend fun reschedule(): NotificationSchedulePlan {
                notificationRescheduleCalls += 1
                return NotificationSchedulePlan(null, null)
            }
        }
        languageManager = AppLanguageManager(
            userProfileDao = database.userProfileDao(),
            localeController = localeController,
            stringsProvider = LocalizedStringsProvider(),
        )
        backupManager = JsonBackupManager(
            userProfileDao = database.userProfileDao(),
            mealDao = database.mealDao(),
            weightLogDao = database.weightLogDao(),
            waterLogDao = database.waterLogDao(),
            dailyActivityDao = database.dailyActivityDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            chatMessageDao = database.chatMessageDao(),
            weeklyReportDao = database.weeklyReportDao(),
            aiProviderConfigDao = database.aiProviderConfigDao(),
            barcodeProductCacheDao = database.barcodeProductCacheDao(),
            friendDao = database.friendDao(),
            transactionRunner = RoomDatabaseTransactionRunner(database),
            dateTimeProvider = clock,
            languageManager = languageManager,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = notificationRescheduler,
        )
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
    }

    private suspend fun populateAll13Tables(db: AppDatabase) {
        val friendPub = HexCodec.encode(Secp256k1.derivePublicKeyXOnly(Secp256k1.generatePrivateKey()))

        db.userProfileDao().upsert(
            UserProfileEntity(
                nickname = "Oleh",
                gender = "MALE",
                birthDate = "1995-05-10",
                heightCm = 180,
                currentWeightKg = 79.5,
                targetWeightKg = 75.0,
                activityLevel = "MODERATE",
                goalType = "LOSE",
                dailyCalorieTarget = 2100,
                proteinTargetG = 158.0,
                fatTargetG = 58.0,
                carbsTargetG = 236.0,
                waterTargetMl = 2600,
                addBurnedCaloriesToTarget = true,
                progressTrackingEnabled = true,
                weeklyReminderEnabled = true,
                weeklyReminderDayOfWeek = 7,
                weeklyReminderTime = "09:00",
                weeklyReportPromptEnabled = true,
                weeklyReportPromptTime = "10:00",
                appLanguage = "uk",
                updatedAt = 1_795_900_000_000L,
            ),
        )
        db.aiProviderConfigDao().upsert(
            AiProviderConfigEntity(
                providerType = "GEMINI",
                selectedModel = "gemini-2.5-flash",
                customBaseUrl = null,
                supportsVision = true,
                isActive = true,
            ),
        )
        db.mealDao().insertMealWithIngredients(
            meal = MealEntryEntity(
                id = "meal-1",
                date = "2026-11-29",
                timestamp = 1_795_910_000_000L,
                mealType = "LUNCH",
                inputSource = "MANUAL",
                dishName = "Buckwheat Bowl",
                userComment = "No oil",
                photoLocalPath = "meals/meal-1.jpg",
                totalCalories = 540,
                proteinG = 38.0,
                fatG = 12.0,
                carbsG = 70.0,
                isManuallyEdited = true,
            ),
            ingredients = listOf(
                MealIngredientEntity(
                    id = "ing-1",
                    mealEntryId = "meal-1",
                    name = "Buckwheat",
                    weightGrams = 180,
                    calories = 240,
                    proteinG = 8.0,
                    fatG = 2.0,
                    carbsG = 50.0,
                ),
            ),
        )
        db.weightLogDao().upsert(
            WeightLogEntity(
                id = "w-1",
                date = "2026-11-29",
                weightKg = 79.5,
                note = "Morning",
                timestamp = 1_795_905_000_000L,
            ),
        )
        db.waterLogDao().upsert(
            WaterLogEntity(
                id = "water-1",
                date = "2026-11-29",
                amountMl = 500,
                timestamp = 1_795_906_000_000L,
            ),
        )
        db.dailyActivityDao().upsert(
            DailyActivityEntity(
                date = "2026-11-29",
                stepsCount = 9_100,
                activeCaloriesBurned = 340,
                source = "HEALTH_CONNECT",
                lastSyncedAt = 1_795_912_000_000L,
            ),
        )
        db.dailyTargetSnapshotDao().upsert(
            DailyTargetSnapshotEntity(
                date = "2026-11-29",
                calorieTarget = 2100,
                proteinTargetG = 158.0,
                fatTargetG = 58.0,
                carbsTargetG = 236.0,
                waterTargetMl = 2600,
            ),
        )
        db.chatMessageDao().upsert(
            ChatMessageEntity(
                id = "msg-1",
                date = "2026-11-29",
                role = "USER",
                content = "How many calories left?",
                timestamp = 1_795_913_000_000L,
            ),
        )
        db.weeklyReportDao().upsert(
            WeeklyReportEntity(
                id = "rep-1",
                weekStartDate = "2026-11-16",
                weekEndDate = "2026-11-22",
                statsJson = """{"loggedDaysCount":7}""",
                markdownReport = "## Great week",
                providerType = "GEMINI",
                createdAt = 1_795_500_000_000L,
            ),
        )
        db.barcodeProductCacheDao().upsert(
            BarcodeProductCacheEntity(
                barcode = "4820000123456",
                productName = "Greek Yogurt",
                brand = "Dairy",
                kcalPer100g = 72,
                proteinPer100g = 10.0,
                fatPer100g = 2.0,
                carbsPer100g = 3.5,
                cachedAt = 1_795_900_000_000L,
            ),
        )
        db.friendDao().upsertFriend(
            FriendEntity(
                publicKey = friendPub,
                displayName = "Anna",
                shareExactNumbers = true,
                addedAt = 1_795_800_000_000L,
            ),
        )
        db.friendDao().upsertDailyProgress(
            FriendDailyProgressEntity(
                id = "$friendPub:2026-11-29",
                friendPublicKey = friendPub,
                date = "2026-11-29",
                caloriesConsumed = 1600,
                calorieTarget = 1900,
                caloriesPercent = 84.2,
                proteinPercent = 91.0,
                stepsCount = 8_200,
                waterPercent = 80.0,
                streakDays = 5,
                syncedAt = 1_795_915_000_000L,
            ),
        )
    }

    @Test
    fun backupExportImportRoundTripCoversAll13TablesAndExcludesAllSecrets() = runTest {
        val secureStorage = InMemorySecureKeyStorage()
        val apiSecret = "AIzaSy-TOP-SECRET-GEMINI-KEY-987654321"
        val nostrPrivSecret = HexCodec.encode(Secp256k1.generatePrivateKey())
        secureStorage.putSecret(SecretSlot.AiApiKey(AiProviderType.GEMINI), SecretValue(apiSecret))
        secureStorage.putSecret(SecretSlot.FriendSyncPrivateKey, SecretValue(nostrPrivSecret))

        populateAll13Tables(database)

        val exportedJson = backupManager.exportBackupJson().getOrThrow()
        assertEquals("nutrikey_backup_2026-11-29.json", backupManager.suggestedBackupFileName())

        // Strict security invariant: ZERO secrets in backup JSON
        assertFalse(exportedJson.contains(apiSecret))
        assertFalse(exportedJson.contains(nostrPrivSecret))
        assertFalse(exportedJson.contains("friend_sync_privkey"))
        assertFalse(exportedJson.contains("ai_key_"))

        val preview = backupManager.inspectBackup(exportedJson).getOrThrow()
        assertEquals(1, preview.schemaVersion)
        assertTrue(preview.hasUserProfile)
        assertEquals(1, preview.mealsCount)
        assertEquals(1, preview.ingredientsCount)
        assertEquals(1, preview.friendsCount)
        assertEquals(1, preview.friendDailyProgressCount)

        // Wipe database completely
        database.friendDao().deleteAllFriends()
        database.mealDao().deleteAllMeals()
        database.weightLogDao().deleteAll()
        database.waterLogDao().deleteAll()
        database.dailyActivityDao().deleteAll()
        database.dailyTargetSnapshotDao().deleteAll()
        database.chatMessageDao().deleteAll()
        database.weeklyReportDao().deleteAll()
        database.aiProviderConfigDao().deleteAll()
        database.barcodeProductCacheDao().deleteAll()
        database.userProfileDao().deleteAll()

        assertNull(database.userProfileDao().getProfile())
        assertTrue(database.mealDao().getAllMeals().isEmpty())
        assertTrue(database.friendDao().getAllFriends().isEmpty())

        // Restore atomically
        val summary = backupManager.importBackupJson(exportedJson, BackupImportMode.REPLACE_ALL).getOrThrow()
        assertEquals(1, summary.mealsCount)
        assertEquals(1, summary.friendDailyProgressCount)

        // Verify all 13 tables restored
        assertEquals("Oleh", database.userProfileDao().getProfile()?.nickname)
        assertEquals("uk", database.userProfileDao().getProfile()?.appLanguage)
        assertEquals(1, database.aiProviderConfigDao().getAll().size)
        assertEquals(1, database.mealDao().getAllMeals().size)
        assertEquals(1, database.mealDao().getAllIngredients().size)
        assertEquals(1, database.weightLogDao().getAll().size)
        assertEquals(1, database.waterLogDao().getAll().size)
        assertEquals(1, database.dailyActivityDao().getAll().size)
        assertEquals(1, database.dailyTargetSnapshotDao().getAll().size)
        assertEquals(1, database.chatMessageDao().getAll().size)
        assertEquals(1, database.weeklyReportDao().getAll().size)
        assertEquals(1, database.barcodeProductCacheDao().getAll().size)
        assertEquals(1, database.friendDao().getAllFriends().size)
        assertEquals(1, database.friendDao().getAllDailyProgress().size)

        // Verify post-import hooks fired (language sync, widget refresh, notification reschedule)
        assertEquals(AppLanguage.UK, languageManager.currentLanguage.value)
        assertEquals(AppLanguage.UK, localeController.lang)
        assertEquals(1, widgetPublishCalls)
        assertEquals(1, notificationRescheduleCalls)
    }

    @Test
    fun backupImportRejectsMalformedJsonUnsupportedSchemaAndOrphanForeignKeysWithoutModifyingDb() = runTest {
        populateAll13Tables(database)
        val validJson = backupManager.exportBackupJson().getOrThrow()

        // 1. Broken JSON syntax
        val brokenResult = backupManager.importBackupJson("{not valid json")
        assertTrue(brokenResult.exceptionOrNull() is BackupError.InvalidJson)

        // 2. Empty object missing required schemaVersion
        val emptyObjResult = backupManager.importBackupJson("{}")
        assertTrue(emptyObjResult.exceptionOrNull() is BackupError.InvalidJson)

        // 3. Unsupported newer schemaVersion
        val newerSchemaJson = validJson.replace(""""schemaVersion":1""", """"schemaVersion":99""")
        val newerSchemaResult = backupManager.importBackupJson(newerSchemaJson)
        val versionErr = newerSchemaResult.exceptionOrNull() as? BackupError.UnsupportedSchemaVersion
        assertNotNull(versionErr)
        assertEquals(99, versionErr?.foundVersion)

        // 4. Orphan meal_ingredient referencing non-existent meal_entry_id
        val orphanIngredientJson = validJson.replace(""""mealEntryId":"meal-1"""", """"mealEntryId":"missing-meal"""")
        val orphanIngResult = backupManager.importBackupJson(orphanIngredientJson)
        assertTrue(orphanIngResult.exceptionOrNull() is BackupError.IntegrityViolation)

        // 5. Orphan friend_daily_progress referencing non-existent friend_public_key
        val orphanProgressJson = validJson.replace(
            """"friendPublicKey":"${database.friendDao().getAllFriends().single().publicKey}"""",
            """"friendPublicKey":"${"00".repeat(32)}"""",
        )
        val orphanProgressResult = backupManager.importBackupJson(orphanProgressJson)
        assertTrue(orphanProgressResult.exceptionOrNull() is BackupError.IntegrityViolation)

        // Existing database MUST remain completely intact
        assertEquals("Oleh", database.userProfileDao().getProfile()?.nickname)
        assertEquals(1, database.mealDao().getAllMeals().size)
        assertEquals(1, database.mealDao().getAllIngredients().size)
        assertEquals(1, database.friendDao().getAllFriends().size)
        assertEquals(1, database.friendDao().getAllDailyProgress().size)
        assertEquals(0, widgetPublishCalls)
        assertEquals(0, notificationRescheduleCalls)
    }

    @Test
    fun friendSyncEndToEndPublishesEncryptedProgressAndPullsDecryptedUpdatesIntoRoom() = runTest {
        val aliceDb = createInMemoryDatabase("alice_friends.db")
        val bobDb = createInMemoryDatabase("bob_friends.db")
        try {
            val broker = InMemoryNostrBroker()
            val relays = listOf("wss://offline.relay", "wss://mock.nostr.relay")
            val crypto = FriendPayloadCrypto()
            val calculator = NutritionCalculator()
            val noOpPhotoStorage = object : MealPhotoStorage {
                override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> = Result.success("meals/a.jpg")
                override suspend fun readPhoto(relativePath: String): Result<ByteArray?> = Result.success(null)
                override suspend fun deletePhoto(relativePath: String): Result<Unit> = Result.success(Unit)
            }

            fun buildPeerStack(db: AppDatabase, peerTag: String): Pair<FriendSyncUseCase, Triple<SaveUserProfileUseCase, SaveMealUseCase, WaterTrackingUseCase>> {
                var counter = 1
                val idGen = IdGenerator { "$peerTag-${counter++}" }
                val storage = InMemorySecureKeyStorage()
                val txRunner = RoomDatabaseTransactionRunner(db)
                val mealRepo = MealRepository(db.mealDao())
                val waterRepo = WaterRepository(db.waterLogDao())
                val profileRepo = UserProfileRepository(db.userProfileDao(), db.dailyTargetSnapshotDao(), txRunner)
                val friendRepo = FriendRepository(db.friendDao())
                val langMgr = AppLanguageManager(db.userProfileDao(), InMemoryLocaleController(AppLanguage.UK))
                val observeDaily = ObserveDailySummaryUseCase(
                    userProfileRepository = profileRepo,
                    mealRepository = mealRepo,
                    waterRepository = waterRepo,
                    dailyActivityDao = db.dailyActivityDao(),
                    nutritionCalculator = calculator,
                    dateTimeProvider = clock,
                )
                val identityMgr = FriendIdentityManager(storage)
                val nostrClient = NostrSyncClient(transport = broker, defaultRelays = relays, idGenerator = idGen)
                val friendSync = FriendSyncUseCase(
                    identityManager = identityMgr,
                    payloadCrypto = crypto,
                    nostrSyncClient = nostrClient,
                    friendRepository = friendRepo,
                    observeDailySummaryUseCase = observeDaily,
                    mealRepository = mealRepo,
                    userProfileRepository = profileRepo,
                    dateTimeProvider = clock,
                )
                val saveProfile = SaveUserProfileUseCase(profileRepo, calculator, langMgr, clock)
                val saveMeal = SaveMealUseCase(mealRepo, noOpPhotoStorage, clock, idGen)
                val waterUc = WaterTrackingUseCase(waterRepo, profileRepo, clock, idGen)
                return friendSync to Triple(saveProfile, saveMeal, waterUc)
            }

            val (aliceSync, aliceTools) = buildPeerStack(aliceDb, "alice")
            val (bobSync, _) = buildPeerStack(bobDb, "bob")

            // Setup Alice's profile, meal, water, and activity
            aliceTools.first(
                SaveUserProfileInput(
                    nickname = "Аліса",
                    gender = Gender.FEMALE,
                    birthDate = "1997-03-14",
                    heightCm = 168,
                    currentWeightKg = 60.0,
                    activityLevel = ActivityLevel.MODERATE,
                    goalType = GoalType.MAINTAIN,
                    appLanguage = AppLanguage.UK,
                ),
            ).getOrThrow()
            aliceTools.second(
                MealDraft(
                    date = "2026-11-29",
                    mealType = MealType.LUNCH,
                    inputSource = MealInputSource.MANUAL,
                    dishName = "Salmon Salad",
                    totalCalories = 620,
                    proteinGrams = 42.0,
                    fatGrams = 20.0,
                    carbsGrams = 45.0,
                ),
            ).getOrThrow()
            aliceTools.third.addWater(1000, date = "2026-11-29").getOrThrow()
            aliceDb.dailyActivityDao().upsert(
                DailyActivityEntity(
                    date = "2026-11-29",
                    stepsCount = 9_800,
                    activeCaloriesBurned = 310,
                    source = "HEALTH_CONNECT",
                    lastSyncedAt = clock.nowEpochMs(),
                ),
            )

            // Mutual invite exchange via deep links
            val aliceInvite = aliceSync.createMyInviteLink().getOrThrow()
            val bobInvite = bobSync.createMyInviteLink("Боб").getOrThrow()

            // Self-add must fail
            assertTrue(aliceSync.addFriendFromInviteLink(aliceInvite).isFailure)

            // Alice adds Bob with shareExactNumbers = false (percentages only)
            val bobOnAlice = aliceSync.addFriendFromInviteLink(bobInvite, shareExactNumbers = false).getOrThrow()
            assertEquals("Боб", bobOnAlice.displayName)
            assertFalse(bobOnAlice.shareExactNumbers)

            // Bob adds Alice
            val aliceOnBob = bobSync.addFriendFromInviteLink(aliceInvite).getOrThrow()
            assertEquals("Аліса", aliceOnBob.displayName)

            // Alice publishes encrypted NIP-78 progress event
            val (publishedCount, acceptedDeliveries) = aliceSync.publishMyDailyProgress("2026-11-29", relays).getOrThrow()
            assertEquals(1, publishedCount)
            assertEquals(1, acceptedDeliveries)

            // Relay sees ONLY ciphertext (no dish names, no steps, no calories)
            assertEquals(1, broker.storedEvents.size)
            val rawEvent = broker.storedEvents.single()
            assertTrue(NostrEventSigner.verifyEvent(rawEvent))
            assertFalse(rawEvent.content.contains("Salmon"))
            assertFalse(rawEvent.content.contains("9800"))
            assertFalse(rawEvent.content.contains("620"))

            // Bob pulls verified event, decrypts, and stores in Room friend_daily_progress
            val pullSummary = bobSync.pullFriendsDailyProgress("2026-11-29", relays).getOrThrow()
            assertEquals(1, pullSummary.fetchedUpdatesCount)
            assertEquals(listOf("wss://mock.nostr.relay"), pullSummary.succeededRelays)
            assertTrue("wss://offline.relay" in pullSummary.failedRelays)

            val friendsWithProgress = bobSync.observeFriendsWithProgress("2026-11-29").first()
            assertEquals(1, friendsWithProgress.size)
            val progress = friendsWithProgress.single().progress
            assertNotNull(progress)
            assertEquals(9_800, progress?.stepsCount)
            assertEquals(1, progress?.streakDays)
            assertTrue((progress?.caloriesPercent ?: 0.0) > 0.0)
            assertTrue((progress?.waterPercent ?: 0.0) > 0.0)
            // Privacy toggle respected: Alice disabled shareExactNumbers for Bob
            assertNull(progress?.caloriesConsumed)
            assertNull(progress?.calorieTarget)
        } finally {
            aliceDb.close()
            bobDb.close()
        }
    }
}
