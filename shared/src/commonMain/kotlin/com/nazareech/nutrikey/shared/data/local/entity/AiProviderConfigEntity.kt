package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "ai_provider_configs")
data class AiProviderConfigEntity(
    @PrimaryKey
    @ColumnInfo(name = "provider_type")
    val providerType: String,
    @ColumnInfo(name = "selected_model")
    val selectedModel: String,
    @ColumnInfo(name = "custom_base_url")
    val customBaseUrl: String? = null,
    @ColumnInfo(name = "supports_vision")
    val supportsVision: Boolean,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean,
)
