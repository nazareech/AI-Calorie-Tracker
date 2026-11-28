package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "friends")
data class FriendEntity(
    @PrimaryKey
    @ColumnInfo(name = "public_key")
    val publicKey: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "share_exact_numbers")
    val shareExactNumbers: Boolean = true,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
)
