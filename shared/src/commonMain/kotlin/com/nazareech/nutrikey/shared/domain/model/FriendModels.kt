package com.nazareech.nutrikey.shared.domain.model

data class Friend(
    val publicKey: String,
    val displayName: String,
    val shareExactNumbers: Boolean,
    val addedAt: Long,
)

data class FriendDailyProgress(
    val id: String,
    val friendPublicKey: String,
    val date: String,
    val caloriesConsumed: Int?,
    val calorieTarget: Int?,
    val caloriesPercent: Double,
    val proteinPercent: Double,
    val stepsCount: Int,
    val waterPercent: Double,
    val streakDays: Int,
    val syncedAt: Long,
)

data class FriendWithDailyProgress(
    val friend: Friend,
    val progress: FriendDailyProgress?,
)

data class FriendSyncSummary(
    val publishedFriendsCount: Int,
    val acceptedRelayDeliveries: Int,
    val fetchedUpdatesCount: Int,
    val succeededRelays: List<String>,
    val failedRelays: Map<String, String>,
)
