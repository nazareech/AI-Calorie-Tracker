package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.nazareech.nutrikey.shared.data.local.entity.FriendDailyProgressEntity
import com.nazareech.nutrikey.shared.data.local.entity.FriendEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FriendDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFriendOrIgnore(friend: FriendEntity): Long

    @Update
    suspend fun updateFriend(friend: FriendEntity): Int

    /**
     * Safe parent-table upsert (`INSERT OR IGNORE` -> `UPDATE`) that never triggers
     * SQLite's `REPLACE` delete step and therefore preserves child `friend_daily_progress`.
     */
    @Transaction
    suspend fun upsertFriend(friend: FriendEntity) {
        if (insertFriendOrIgnore(friend) == -1L) {
            updateFriend(friend)
        }
    }

    @Transaction
    suspend fun upsertFriends(friends: List<FriendEntity>) {
        for (friend in friends) {
            upsertFriend(friend)
        }
    }

    @Query("SELECT * FROM friends ORDER BY display_name ASC")
    fun observeFriends(): Flow<List<FriendEntity>>

    @Query("SELECT * FROM friends WHERE public_key = :publicKey LIMIT 1")
    suspend fun getFriendByPublicKey(publicKey: String): FriendEntity?

    @Query("SELECT * FROM friends ORDER BY display_name ASC")
    suspend fun getAllFriends(): List<FriendEntity>

    @Query("DELETE FROM friends WHERE public_key = :publicKey")
    suspend fun deleteFriendByPublicKey(publicKey: String)

    @Query("DELETE FROM friends")
    suspend fun deleteAllFriends()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyProgress(progress: FriendDailyProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyProgressList(items: List<FriendDailyProgressEntity>)

    @Query("SELECT * FROM friend_daily_progress WHERE date = :date ORDER BY synced_at DESC")
    fun observeDailyProgressByDate(date: String): Flow<List<FriendDailyProgressEntity>>

    @Query(
        "SELECT * FROM friend_daily_progress WHERE friend_public_key = :friendPublicKey AND date = :date LIMIT 1",
    )
    suspend fun getDailyProgressForFriend(
        friendPublicKey: String,
        date: String,
    ): FriendDailyProgressEntity?

    @Query("SELECT * FROM friend_daily_progress WHERE friend_public_key = :friendPublicKey ORDER BY date DESC")
    suspend fun getAllDailyProgressForFriend(friendPublicKey: String): List<FriendDailyProgressEntity>

    @Query("SELECT * FROM friend_daily_progress ORDER BY date DESC, synced_at DESC")
    suspend fun getAllDailyProgress(): List<FriendDailyProgressEntity>
}
