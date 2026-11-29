package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.nazareech.nutrikey.shared.data.local.entity.AiProviderConfigEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AiProviderConfigDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: AiProviderConfigEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(configs: List<AiProviderConfigEntity>)

    @Query("SELECT * FROM ai_provider_configs ORDER BY provider_type ASC")
    fun observeAll(): Flow<List<AiProviderConfigEntity>>

    @Query("SELECT * FROM ai_provider_configs WHERE is_active = 1 LIMIT 1")
    fun observeActive(): Flow<AiProviderConfigEntity?>

    @Query("SELECT * FROM ai_provider_configs WHERE is_active = 1 LIMIT 1")
    suspend fun getActive(): AiProviderConfigEntity?

    @Query("SELECT * FROM ai_provider_configs WHERE provider_type = :providerType LIMIT 1")
    suspend fun getByProviderType(providerType: String): AiProviderConfigEntity?

    @Query("UPDATE ai_provider_configs SET is_active = 0")
    suspend fun deactivateAll()

    @Query("UPDATE ai_provider_configs SET is_active = 1 WHERE provider_type = :providerType")
    suspend fun activateProvider(providerType: String)

    @Transaction
    suspend fun setActiveProvider(providerType: String) {
        deactivateAll()
        activateProvider(providerType)
    }

    @Query("SELECT * FROM ai_provider_configs ORDER BY provider_type ASC")
    suspend fun getAll(): List<AiProviderConfigEntity>

    @Query("DELETE FROM ai_provider_configs")
    suspend fun deleteAll()
}
