package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.data.local.dao.FriendDao
import com.nazareech.nutrikey.shared.data.local.entity.FriendDailyProgressEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendEntity
import com.nazareech.nutrikey.shared.domain.model.Friend
import com.nazareech.nutrikey.shared.domain.model.FriendDailyProgress
import com.nazareech.nutrikey.shared.domain.model.FriendWithDailyProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class FriendRepository(
    private val friendDao: FriendDao,
) {
    fun observeFriends(): Flow<List<Friend>> =
        friendDao.observeFriends().map { list -> list.map { it.toDomain() } }

    fun observeFriendsWithDailyProgress(date: String): Flow<List<FriendWithDailyProgress>> =
        combine(
            friendDao.observeFriends(),
            friendDao.observeDailyProgressByDate(date),
        ) { friends, progressList ->
            val byKey = progressList.associateBy { it.friendPublicKey.lowercase() }
            friends.map { friend ->
                FriendWithDailyProgress(
                    friend = friend.toDomain(),
                    progress = byKey[friend.publicKey.lowercase()]?.toDomain(),
                )
            }
        }

    suspend fun getAllFriends(): List<Friend> =
        friendDao.getAllFriends().map { it.toDomain() }

    suspend fun getFriendByPublicKey(publicKey: String): Friend? =
        friendDao.getFriendByPublicKey(publicKey.trim().lowercase())?.toDomain()

    suspend fun upsertFriend(friend: Friend) {
        friendDao.upsertFriend(friend.toEntity())
    }

    suspend fun deleteFriend(publicKey: String) {
        friendDao.deleteFriendByPublicKey(publicKey.trim().lowercase())
    }

    suspend fun upsertDailyProgress(progress: FriendDailyProgress) {
        friendDao.upsertDailyProgress(progress.toEntity())
    }

    suspend fun getDailyProgressForFriend(
        friendPublicKey: String,
        date: String,
    ): FriendDailyProgress? =
        friendDao.getDailyProgressForFriend(
            friendPublicKey = friendPublicKey.trim().lowercase(),
            date = date,
        )?.toDomain()

    private fun FriendEntity.toDomain(): Friend =
        Friend(
            publicKey = publicKey,
            displayName = displayName,
            shareExactNumbers = shareExactNumbers,
            addedAt = addedAt,
        )

    private fun Friend.toEntity(): FriendEntity =
        FriendEntity(
            publicKey = publicKey.trim().lowercase(),
            displayName = displayName.trim(),
            shareExactNumbers = shareExactNumbers,
            addedAt = addedAt,
        )

    private fun FriendDailyProgressEntity.toDomain(): FriendDailyProgress =
        FriendDailyProgress(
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

    private fun FriendDailyProgress.toEntity(): FriendDailyProgressEntity =
        FriendDailyProgressEntity(
            id = id,
            friendPublicKey = friendPublicKey.trim().lowercase(),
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
