package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.crypto.FriendDailyProgressPayload
import com.nazareech.nutrikey.shared.core.crypto.FriendPayloadCrypto
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrDefaults
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrEventSigner
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrFilter
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrSyncClient
import com.nazareech.nutrikey.shared.data.repository.FriendRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.domain.friends.FriendIdentity
import com.nazareech.nutrikey.shared.domain.friends.FriendIdentityManager
import com.nazareech.nutrikey.shared.domain.model.Friend
import com.nazareech.nutrikey.shared.domain.model.FriendDailyProgress
import com.nazareech.nutrikey.shared.domain.model.FriendSyncSummary
import com.nazareech.nutrikey.shared.domain.model.FriendWithDailyProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlin.math.round

/**
 * Orchestrates serverless E2EE friend synchronization over Nostr NIP-78 relays (FR-7):
 * - Adding/removing friends via strictly validated `nutrikey://friend?pubkey=...&name=...` links.
 * - Publishing encrypted daily aggregated metrics (respecting each friend's `shareExactNumbers` flag).
 * - Pulling BIP-340-verified NIP-78 events, decrypting via ECDH + AES-256-GCM, and storing into Room.
 */
class FriendSyncUseCase(
    private val identityManager: FriendIdentityManager,
    private val payloadCrypto: FriendPayloadCrypto,
    private val nostrSyncClient: NostrSyncClient,
    private val friendRepository: FriendRepository,
    private val observeDailySummaryUseCase: ObserveDailySummaryUseCase,
    private val mealRepository: MealRepository,
    private val userProfileRepository: UserProfileRepository,
    private val dateTimeProvider: DateTimeProvider,
) {

    fun observeFriends(): Flow<List<Friend>> = friendRepository.observeFriends()

    fun observeFriendsWithProgress(
        date: String = dateTimeProvider.todayIsoDate(),
    ): Flow<List<FriendWithDailyProgress>> =
        friendRepository.observeFriendsWithDailyProgress(date)

    suspend fun getMyIdentity(): Result<FriendIdentity> =
        identityManager.getOrCreateIdentity()

    suspend fun createMyInviteLink(displayNameOverride: String? = null): Result<String> {
        val effectiveName = displayNameOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: userProfileRepository.getProfile()?.nickname?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalArgumentException("Display name is required to build invite link"))
        return identityManager.buildInviteLink(effectiveName)
    }

    suspend fun addFriendFromInviteLink(
        inviteUri: String,
        shareExactNumbers: Boolean = true,
    ): Result<Friend> {
        val parsed = FriendIdentityManager.parseInviteLink(inviteUri)
            .getOrElse { return Result.failure(it) }
        return addFriendByPublicKey(
            publicKeyOrNpub = parsed.publicKeyHex,
            displayName = parsed.displayName,
            shareExactNumbers = shareExactNumbers,
        )
    }

    suspend fun addFriendByPublicKey(
        publicKeyOrNpub: String,
        displayName: String,
        shareExactNumbers: Boolean = true,
    ): Result<Friend> {
        val normalizedPub = FriendIdentityManager.normalizePublicKeyHex(publicKeyOrNpub)
            .getOrElse { return Result.failure(it) }
        val trimmedName = displayName.trim()
        if (trimmedName.isEmpty() || trimmedName.length > FriendIdentityManager.MAX_DISPLAY_NAME_LENGTH) {
            return Result.failure(
                IllegalArgumentException(
                    "Friend display name must be 1..${FriendIdentityManager.MAX_DISPLAY_NAME_LENGTH} characters",
                ),
            )
        }

        return try {
            val myIdentity = identityManager.getOrCreateIdentity()
                .getOrElse { return Result.failure(it) }
            if (myIdentity.publicKeyHex.equals(normalizedPub, ignoreCase = true)) {
                return Result.failure(IllegalArgumentException("Cannot add yourself as a friend"))
            }

            val existing = friendRepository.getFriendByPublicKey(normalizedPub)
            val friend = Friend(
                publicKey = normalizedPub,
                displayName = trimmedName,
                shareExactNumbers = shareExactNumbers,
                addedAt = existing?.addedAt ?: dateTimeProvider.nowEpochMs(),
            )
            friendRepository.upsertFriend(friend)
            Result.success(friend)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    suspend fun updateFriendPrivacy(
        publicKey: String,
        shareExactNumbers: Boolean,
    ): Result<Friend> = try {
        val existing = friendRepository.getFriendByPublicKey(publicKey)
            ?: return Result.failure(IllegalArgumentException("Friend not found"))
        val updated = existing.copy(shareExactNumbers = shareExactNumbers)
        friendRepository.upsertFriend(updated)
        Result.success(updated)
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        Result.failure(t)
    }

    suspend fun removeFriend(publicKey: String): Result<Unit> = try {
        val trimmed = publicKey.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("publicKey must not be blank"))
        }
        friendRepository.deleteFriend(trimmed)
        Result.success(Unit)
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        Result.failure(t)
    }

    /**
     * Encrypts and publishes today's (or [date]'s) aggregated daily progress to every friend
     * via NIP-78 (`kind: 30078`). Returns the count of friends whose event was accepted by at least one relay.
     */
    suspend fun publishMyDailyProgress(
        date: String = dateTimeProvider.todayIsoDate(),
        relays: List<String> = NostrDefaults.DEFAULT_RELAYS,
    ): Result<Pair<Int, Int>> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        return try {
            val friends = friendRepository.getAllFriends()
            if (friends.isEmpty()) {
                return Result.success(0 to 0)
            }

            val myPrivKeyHex = identityManager.getOrCreatePrivateKeyHex()
                .getOrElse { return Result.failure(it) }

            val summary = observeDailySummaryUseCase(normalizedDate).first()
            val streakDays = computeLoggingStreak(LocalDate.parse(normalizedDate))
            val nowMs = dateTimeProvider.nowEpochMs()
            val createdAtSec = nowMs / 1_000L

            val caloriesPercent = percentOf(
                consumed = summary.caloriesConsumed.toDouble(),
                target = summary.effectiveCalorieTarget.toDouble(),
            )
            val proteinPercent = percentOf(
                consumed = summary.proteinConsumedG,
                target = summary.proteinTargetG,
            )
            val waterPercent = percentOf(
                consumed = summary.waterConsumedMl.toDouble(),
                target = summary.waterTargetMl.toDouble(),
            )
            val goalAchieved = summary.effectiveCalorieTarget > 0 &&
                summary.caloriesConsumed > 0 &&
                caloriesPercent in GOAL_ACHIEVED_MIN_PERCENT..GOAL_ACHIEVED_MAX_PERCENT

            var publishedFriends = 0
            var totalAcceptedDeliveries = 0

            for (friend in friends) {
                val payload = FriendDailyProgressPayload(
                    v = FriendDailyProgressPayload.CURRENT_PAYLOAD_VERSION,
                    date = normalizedDate,
                    caloriesPercent = caloriesPercent,
                    proteinPercent = proteinPercent,
                    waterPercent = waterPercent,
                    steps = summary.stepsCount.coerceAtLeast(0),
                    goalAchieved = goalAchieved,
                    caloriesConsumed = if (friend.shareExactNumbers) summary.caloriesConsumed else null,
                    calorieTarget = if (friend.shareExactNumbers) summary.effectiveCalorieTarget else null,
                    streakDays = streakDays,
                    updatedAtEpochMillis = nowMs,
                )

                val ciphertext = payloadCrypto.encrypt(
                    payload = payload,
                    senderPrivateKeyHex = myPrivKeyHex,
                    recipientPublicKeyHex = friend.publicKey,
                ).getOrElse { return Result.failure(it) }

                val event = NostrEventSigner.createSignedEvent(
                    privateKeyHex = myPrivKeyHex,
                    kind = NostrDefaults.KIND_APP_SPECIFIC_DATA,
                    tags = NostrEventSigner.buildProgressTags(
                        date = normalizedDate,
                        recipientPublicKeyHex = friend.publicKey,
                    ),
                    content = ciphertext,
                    createdAtEpochSeconds = createdAtSec,
                )

                val relayResults = nostrSyncClient.publishEvent(event = event, relays = relays)
                val acceptedCount = relayResults.count { it.accepted }
                if (acceptedCount > 0) {
                    publishedFriends += 1
                    totalAcceptedDeliveries += acceptedCount
                }
            }

            Result.success(publishedFriends to totalAcceptedDeliveries)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    /**
     * Fetches BIP-340-verified NIP-78 progress events authored by known friends and addressed to us,
     * decrypts each payload via ECDH + AES-256-GCM, and persists into Room `friend_daily_progress`.
     */
    suspend fun pullFriendsDailyProgress(
        date: String = dateTimeProvider.todayIsoDate(),
        relays: List<String> = NostrDefaults.DEFAULT_RELAYS,
    ): Result<FriendSyncSummary> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        return try {
            val friends = friendRepository.getAllFriends()
            if (friends.isEmpty()) {
                return Result.success(
                    FriendSyncSummary(
                        publishedFriendsCount = 0,
                        acceptedRelayDeliveries = 0,
                        fetchedUpdatesCount = 0,
                        succeededRelays = emptyList(),
                        failedRelays = emptyMap(),
                    ),
                )
            }

            val myPrivKeyHex = identityManager.getOrCreatePrivateKeyHex()
                .getOrElse { return Result.failure(it) }
            val myIdentity = identityManager.getOrCreateIdentity()
                .getOrElse { return Result.failure(it) }

            val friendKeys = friends.mapTo(mutableSetOf()) { it.publicKey.lowercase() }
            val targetDate = LocalDate.parse(normalizedDate)
            val sinceEpochSeconds = LocalDateTime(
                targetDate.minus(DatePeriod(days = 1)),
                LocalTime(0, 0),
            ).toInstant(dateTimeProvider.currentTimeZone()).epochSeconds

            val fetchResult = nostrSyncClient.fetchVerifiedEvents(
                filter = NostrFilter(
                    kinds = listOf(NostrDefaults.KIND_APP_SPECIFIC_DATA),
                    authors = friendKeys.toList(),
                    recipientPubkeys = listOf(myIdentity.publicKeyHex),
                    sinceEpochSeconds = sinceEpochSeconds,
                ),
                relays = relays,
            )

            var storedCount = 0
            for (event in fetchResult.events) {
                val senderPub = event.pubkey.lowercase()
                if (senderPub !in friendKeys) continue

                val payload = payloadCrypto.decrypt(
                    ciphertextEnvelope = event.content,
                    recipientPrivateKeyHex = myPrivKeyHex,
                    senderPublicKeyHex = senderPub,
                ).getOrNull() ?: continue

                val payloadDate = validateIsoDate(payload.date).getOrNull() ?: continue
                val effectiveSyncedAt = payload.updatedAtEpochMillis.coerceAtLeast(event.createdAt * 1_000L)
                val existing = friendRepository.getDailyProgressForFriend(senderPub, payloadDate)
                if (existing != null && existing.syncedAt > effectiveSyncedAt) {
                    continue
                }

                friendRepository.upsertDailyProgress(
                    FriendDailyProgress(
                        id = existing?.id ?: "$senderPub:$payloadDate",
                        friendPublicKey = senderPub,
                        date = payloadDate,
                        caloriesConsumed = payload.caloriesConsumed?.coerceAtLeast(0),
                        calorieTarget = payload.calorieTarget?.coerceAtLeast(0),
                        caloriesPercent = payload.caloriesPercent.coerceAtLeast(0.0).roundOneDecimal(),
                        proteinPercent = payload.proteinPercent.coerceAtLeast(0.0).roundOneDecimal(),
                        stepsCount = payload.steps.coerceAtLeast(0),
                        waterPercent = payload.waterPercent.coerceAtLeast(0.0).roundOneDecimal(),
                        streakDays = payload.streakDays.coerceAtLeast(0),
                        syncedAt = effectiveSyncedAt,
                    ),
                )
                storedCount += 1
            }

            Result.success(
                FriendSyncSummary(
                    publishedFriendsCount = 0,
                    acceptedRelayDeliveries = 0,
                    fetchedUpdatesCount = storedCount,
                    succeededRelays = fetchResult.succeededRelays,
                    failedRelays = fetchResult.failedRelays,
                ),
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    suspend fun syncAll(
        date: String = dateTimeProvider.todayIsoDate(),
        relays: List<String> = NostrDefaults.DEFAULT_RELAYS,
    ): Result<FriendSyncSummary> {
        val (publishedFriends, acceptedDeliveries) = publishMyDailyProgress(date, relays)
            .getOrElse { return Result.failure(it) }
        val pullSummary = pullFriendsDailyProgress(date, relays)
            .getOrElse { return Result.failure(it) }
        return Result.success(
            pullSummary.copy(
                publishedFriendsCount = publishedFriends,
                acceptedRelayDeliveries = acceptedDeliveries,
            ),
        )
    }

    private suspend fun computeLoggingStreak(referenceDate: LocalDate): Int {
        val lookbackStart = referenceDate.minus(DatePeriod(days = MAX_STREAK_LOOKBACK_DAYS))
        val loggedDates = mealRepository.getLoggedDatesInRange(
            startDate = lookbackStart.toString(),
            endDate = referenceDate.toString(),
        )
        var streak = 0
        var cursor = referenceDate
        while (cursor.toString() in loggedDates && streak < MAX_STREAK_LOOKBACK_DAYS) {
            streak += 1
            cursor = cursor.minus(DatePeriod(days = 1))
        }
        return streak
    }

    private fun percentOf(consumed: Double, target: Double): Double {
        if (target <= 0.0 || !consumed.isFinite() || consumed <= 0.0) return 0.0
        return ((consumed / target) * 100.0).roundOneDecimal()
    }

    private fun Double.roundOneDecimal(): Double = round(this * 10.0) / 10.0

    companion object {
        private const val MAX_STREAK_LOOKBACK_DAYS: Int = 365
        private const val GOAL_ACHIEVED_MIN_PERCENT: Double = 80.0
        private const val GOAL_ACHIEVED_MAX_PERCENT: Double = 110.0
    }
}
