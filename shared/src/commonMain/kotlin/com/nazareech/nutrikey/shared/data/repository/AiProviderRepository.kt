package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import com.nazareech.nutrikey.shared.data.local.dao.AiProviderConfigDao
import com.nazareech.nutrikey.shared.data.local.entity.AiProviderConfigEntity
import com.nazareech.nutrikey.shared.data.remote.ai.ActiveAiConfig
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.AiModelSpec
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiProviderDefaults
import com.nazareech.nutrikey.shared.di.AiProviderRegistry
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * UI-safe provider configuration model. Never exposes raw API keys — only [hasApiKey].
 */
data class AiProviderSettingsItem(
    val providerType: AiProviderType,
    val selectedModel: String,
    val customBaseUrl: String?,
    val effectiveBaseUrl: String,
    val supportsVision: Boolean,
    val isActive: Boolean,
    val hasApiKey: Boolean,
    val recommendedModels: List<AiModelSpec>,
)

data class ResolvedActiveAiProvider(
    val provider: AiProvider,
    val config: ActiveAiConfig,
)

class AiProviderRepository(
    private val configDao: AiProviderConfigDao,
    private val secureKeyStorage: SecureKeyStorage,
    private val providerRegistry: AiProviderRegistry,
) {
    private val secretRevision = MutableStateFlow(0L)

    fun observeAllProviderSettings(): Flow<List<AiProviderSettingsItem>> =
        combine(configDao.observeAll(), secretRevision) { entities, _ ->
            val entityByType = entities.associateBy { it.providerType }
            AiProviderType.entries.map { type ->
                val stored = entityByType[type.name]
                val defaultModel = AiProviderDefaults.defaultModel(type)
                val selectedModel = stored?.selectedModel ?: defaultModel.id
                val customBaseUrl = stored?.customBaseUrl?.takeIf { it.isNotBlank() }
                val effectiveBaseUrl = customBaseUrl ?: AiProviderDefaults.defaultBaseUrl(type)
                val supportsVision = stored?.supportsVision
                    ?: AiProviderDefaults.supportsVision(type, selectedModel)
                val hasKey = secureKeyStorage
                    .hasSecret(SecretSlot.AiApiKey(type))
                    .getOrDefault(false)

                AiProviderSettingsItem(
                    providerType = type,
                    selectedModel = selectedModel,
                    customBaseUrl = customBaseUrl,
                    effectiveBaseUrl = effectiveBaseUrl,
                    supportsVision = supportsVision,
                    isActive = stored?.isActive ?: false,
                    hasApiKey = hasKey,
                    recommendedModels = AiProviderDefaults.recommendedModels(type),
                )
            }
        }

    fun observeActiveProviderSettings(): Flow<AiProviderSettingsItem?> =
        observeAllProviderSettings().map { items -> items.firstOrNull { it.isActive } }

    suspend fun getActiveConfig(): Result<ActiveAiConfig> {
        val activeEntity = configDao.getActive()
            ?: return Result.failure(AiError.MissingApiKey(DEFAULT_FALLBACK_PROVIDER))

        val providerType = parseProviderType(activeEntity.providerType)
            ?: return Result.failure(
                AiError.InvalidAiResponse(
                    provider = DEFAULT_FALLBACK_PROVIDER,
                    reason = "Unknown persisted AI provider type: ${activeEntity.providerType}",
                ),
            )

        val storedSecret = secureKeyStorage
            .getSecret(SecretSlot.AiApiKey(providerType))
            .getOrElse { return Result.failure(it) }
            ?: return Result.failure(AiError.MissingApiKey(providerType))

        val sanitizedSecret = AiProviderDefaults.sanitizeApiKey(storedSecret.reveal())
            .takeIf { it.isNotEmpty() }
            ?.let(::SecretValue)
            ?: return Result.failure(AiError.MissingApiKey(providerType))

        val effectiveBaseUrl = activeEntity.customBaseUrl
            ?.let(AiProviderDefaults::sanitizeBaseUrl)
            ?.takeIf { it.isNotEmpty() }
            ?: AiProviderDefaults.defaultBaseUrl(providerType)

        return Result.success(
            ActiveAiConfig(
                providerType = providerType,
                apiKey = sanitizedSecret,
                modelId = AiProviderDefaults.normalizeModelId(providerType, activeEntity.selectedModel),
                baseUrl = effectiveBaseUrl,
                supportsVision = activeEntity.supportsVision,
            ),
        )
    }

    suspend fun resolveActiveProvider(): Result<ResolvedActiveAiProvider> =
        getActiveConfig().map { config ->
            ResolvedActiveAiProvider(
                provider = providerRegistry.get(config.providerType),
                config = config,
            )
        }

    suspend fun saveProviderConfiguration(
        providerType: AiProviderType,
        selectedModel: String,
        customBaseUrl: String? = null,
        supportsVision: Boolean = AiProviderDefaults.supportsVision(providerType, selectedModel),
        apiKey: SecretValue? = null,
        activate: Boolean = false,
    ): Result<Unit> {
        val normalizedModel = AiProviderDefaults.normalizeModelId(providerType, selectedModel)
        if (normalizedModel.isEmpty()) {
            return Result.failure(IllegalArgumentException("Selected model ID must not be blank"))
        }

        if (apiKey != null) {
            saveApiKey(providerType, apiKey).onFailure { return Result.failure(it) }
        }

        val normalizedBaseUrl = customBaseUrl
            ?.let(AiProviderDefaults::sanitizeBaseUrl)
            ?.takeIf { it.isNotEmpty() }
        val existing = configDao.getByProviderType(providerType.name)
        configDao.upsert(
            AiProviderConfigEntity(
                providerType = providerType.name,
                selectedModel = normalizedModel,
                customBaseUrl = normalizedBaseUrl,
                supportsVision = supportsVision,
                isActive = existing?.isActive ?: false,
            ),
        )

        if (activate) {
            configDao.setActiveProvider(providerType.name)
        }

        return Result.success(Unit)
    }

    suspend fun setActiveProvider(providerType: AiProviderType): Result<Unit> {
        if (configDao.getByProviderType(providerType.name) == null) {
            val defaultModel = AiProviderDefaults.defaultModel(providerType)
            configDao.upsert(
                AiProviderConfigEntity(
                    providerType = providerType.name,
                    selectedModel = defaultModel.id,
                    customBaseUrl = null,
                    supportsVision = defaultModel.supportsVision,
                    isActive = false,
                ),
            )
        }
        configDao.setActiveProvider(providerType.name)
        return Result.success(Unit)
    }

    suspend fun saveApiKey(
        providerType: AiProviderType,
        apiKey: SecretValue,
    ): Result<Unit> {
        val sanitized = AiProviderDefaults.sanitizeApiKey(apiKey.reveal())
        if (sanitized.isEmpty()) {
            return Result.failure(IllegalArgumentException("API key must not be blank"))
        }
        return secureKeyStorage.putSecret(SecretSlot.AiApiKey(providerType), SecretValue(sanitized)).onSuccess {
            secretRevision.value += 1
        }
    }

    suspend fun deleteApiKey(providerType: AiProviderType): Result<Unit> =
        secureKeyStorage.deleteSecret(SecretSlot.AiApiKey(providerType)).onSuccess {
            secretRevision.value += 1
        }

    suspend fun validateActiveConnection(): Result<Unit> =
        resolveActiveProvider().fold(
            onSuccess = { resolved -> resolved.provider.validateConnection(resolved.config) },
            onFailure = { Result.failure(it) },
        )

    /**
     * Validates a draft (unsaved) configuration from Settings without mutating DB or Keystore.
     * Falls back to the already-stored API key when [draftApiKey] is null.
     */
    suspend fun validateDraftConnection(
        providerType: AiProviderType,
        modelId: String,
        draftApiKey: SecretValue? = null,
        customBaseUrl: String? = null,
        supportsVision: Boolean = AiProviderDefaults.supportsVision(providerType, modelId),
    ): Result<Unit> {
        val normalizedModel = AiProviderDefaults.normalizeModelId(providerType, modelId)
        if (normalizedModel.isEmpty()) {
            return Result.failure(IllegalArgumentException("Model ID must not be blank"))
        }

        val rawEffectiveKey = draftApiKey
            ?: secureKeyStorage.getSecret(SecretSlot.AiApiKey(providerType))
                .getOrElse { return Result.failure(it) }
            ?: return Result.failure(AiError.MissingApiKey(providerType))

        val sanitizedKey = AiProviderDefaults.sanitizeApiKey(rawEffectiveKey.reveal())
            .takeIf { it.isNotEmpty() }
            ?.let(::SecretValue)
            ?: return Result.failure(AiError.MissingApiKey(providerType))

        val effectiveBaseUrl = customBaseUrl
            ?.let(AiProviderDefaults::sanitizeBaseUrl)
            ?.takeIf { it.isNotEmpty() }
            ?: AiProviderDefaults.defaultBaseUrl(providerType)

        val draftConfig = ActiveAiConfig(
            providerType = providerType,
            apiKey = sanitizedKey,
            modelId = normalizedModel,
            baseUrl = effectiveBaseUrl,
            supportsVision = supportsVision,
        )
        return providerRegistry.get(providerType).validateConnection(draftConfig)
    }

    private fun parseProviderType(raw: String): AiProviderType? =
        AiProviderType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }

    companion object {
        private val DEFAULT_FALLBACK_PROVIDER = AiProviderType.GEMINI
    }
}
