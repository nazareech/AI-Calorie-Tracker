package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.FakeSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.data.local.dao.AiProviderConfigDao
import com.nazareech.nutrikey.shared.data.local.entity.AiProviderConfigEntity
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiProviderDefaults
import com.nazareech.nutrikey.shared.data.remote.ai.ClaudeAdapter
import com.nazareech.nutrikey.shared.data.remote.ai.GeminiAdapter
import com.nazareech.nutrikey.shared.data.remote.ai.OpenAiCompatibleAdapter
import com.nazareech.nutrikey.shared.data.remote.http.HttpClientFactory
import com.nazareech.nutrikey.shared.di.AiProviderRegistry
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiProviderRepositoryTest {

    private class InMemoryAiProviderConfigDao : AiProviderConfigDao {
        private val configs = MutableStateFlow<Map<String, AiProviderConfigEntity>>(emptyMap())

        override suspend fun upsert(config: AiProviderConfigEntity) {
            configs.value = configs.value + (config.providerType to config)
        }

        override suspend fun upsertAll(configs: List<AiProviderConfigEntity>) {
            this.configs.value = this.configs.value + configs.associateBy { it.providerType }
        }

        override fun observeAll(): Flow<List<AiProviderConfigEntity>> =
            configs.map { map -> map.values.sortedBy { it.providerType } }

        override fun observeActive(): Flow<AiProviderConfigEntity?> =
            configs.map { map -> map.values.firstOrNull { it.isActive } }

        override suspend fun getActive(): AiProviderConfigEntity? =
            configs.value.values.firstOrNull { it.isActive }

        override suspend fun getByProviderType(providerType: String): AiProviderConfigEntity? =
            configs.value[providerType]

        override suspend fun deactivateAll() {
            configs.value = configs.value.mapValues { (_, entity) -> entity.copy(isActive = false) }
        }

        override suspend fun activateProvider(providerType: String) {
            val existing = configs.value[providerType] ?: return
            configs.value = configs.value + (providerType to existing.copy(isActive = true))
        }

        override suspend fun getAll(): List<AiProviderConfigEntity> =
            configs.value.values.sortedBy { it.providerType }

        override suspend fun deleteAll() {
            configs.value = emptyMap()
        }
    }

    private fun buildRegistry(mockEngine: MockEngine): Pair<AiProviderRegistry, io.ktor.client.HttpClient> {
        val client = HttpClientFactory.createAiHttpClient(engine = mockEngine)
        val promptBuilder = PromptBuilder { AppLanguage.EN.aiLanguageName }
        val providers = buildMap<AiProviderType, AiProvider> {
            AiProviderDefaults.openAiCompatibleProviders.forEach { type ->
                put(type, OpenAiCompatibleAdapter(type, client, promptBuilder))
            }
            put(AiProviderType.GEMINI, GeminiAdapter(client, promptBuilder))
            put(AiProviderType.CLAUDE, ClaudeAdapter(client, promptBuilder))
        }
        return AiProviderRegistry(providers) to client
    }

    @Test
    fun enforcesSingleActiveProviderAndStoresKeysExclusivelyInSecureStorage() = runTest {
        val dao = InMemoryAiProviderConfigDao()
        val keyStorage = FakeSecureKeyStorage()
        val (registry, client) = buildRegistry(
            MockEngine { respond("{}", HttpStatusCode.OK) },
        )
        val repository = AiProviderRepository(dao, keyStorage, registry)

        // All 7 providers appear in settings UI with hasApiKey = false initially.
        val initialItems = repository.observeAllProviderSettings().first()
        assertEquals(7, initialItems.size)
        assertTrue(initialItems.none { it.isActive })
        assertTrue(initialItems.none { it.hasApiKey })
        val groqDefault = initialItems.first { it.providerType == AiProviderType.GROQ }
        assertEquals("https://api.groq.com/openai/v1", groqDefault.effectiveBaseUrl)
        assertEquals("qwen/qwen3.8-27b", groqDefault.selectedModel)
        assertTrue(groqDefault.supportsVision)

        // Save GEMINI config + key + activate.
        val geminiSecret = "synthetic-gemini-stored-key"
        repository.saveProviderConfiguration(
            providerType = AiProviderType.GEMINI,
            selectedModel = "models/gemini-flash-latest \n",
            apiKey = SecretValue("  $geminiSecret\r\n "),
            activate = true,
        ).getOrThrow()

        // Verify key lives ONLY in SecureKeyStorage, sanitized of whitespace/newlines, never in Room entity.
        assertEquals(
            geminiSecret,
            keyStorage.getSecret(SecretSlot.AiApiKey(AiProviderType.GEMINI)).getOrThrow()?.reveal(),
        )
        val persistedDbRow = requireNotNull(dao.getByProviderType("GEMINI"))
        assertEquals("gemini-flash-latest", persistedDbRow.selectedModel)
        assertFalse(persistedDbRow.toString().contains(geminiSecret))
        assertTrue(persistedDbRow.isActive)

        val activeSettings = requireNotNull(repository.observeActiveProviderSettings().first())
        assertEquals(AiProviderType.GEMINI, activeSettings.providerType)
        assertTrue(activeSettings.hasApiKey)
        assertFalse(activeSettings.toString().contains(geminiSecret))

        // Switch active provider to DEEPSEEK -> GEMINI must become inactive atomically.
        repository.saveProviderConfiguration(
            providerType = AiProviderType.DEEPSEEK,
            selectedModel = "deepseek-chat",
            apiKey = SecretValue("synthetic-deepseek-key"),
            activate = true,
        ).getOrThrow()

        val allAfterSwitch = repository.observeAllProviderSettings().first()
        val activeOnes = allAfterSwitch.filter { it.isActive }
        assertEquals(1, activeOnes.size)
        assertEquals(AiProviderType.DEEPSEEK, activeOnes.single().providerType)
        assertFalse(activeOnes.single().supportsVision)

        val resolved = repository.resolveActiveProvider().getOrThrow()
        assertEquals(AiProviderType.DEEPSEEK, resolved.provider.providerType)
        assertEquals("deepseek-chat", resolved.config.modelId)

        // Deleting key for active provider keeps DB metadata but fails config resolution with MissingApiKey.
        repository.deleteApiKey(AiProviderType.DEEPSEEK).getOrThrow()
        assertNull(keyStorage.getSecret(SecretSlot.AiApiKey(AiProviderType.DEEPSEEK)).getOrThrow())

        val missingResult = repository.getActiveConfig()
        assertTrue(missingResult.isFailure)
        val missingError = missingResult.exceptionOrNull() as AiError.MissingApiKey
        assertEquals(AiProviderType.DEEPSEEK, missingError.provider)
        assertFalse(requireNotNull(repository.observeActiveProviderSettings().first()).hasApiKey)

        client.close()
    }

    @Test
    fun validateDraftConnectionTestsUnsavedKeyWithoutMutatingStorageOrDatabase() = runTest {
        val dao = InMemoryAiProviderConfigDao()
        val keyStorage = FakeSecureKeyStorage()
        var capturedClaudeKey = ""
        var capturedUrl = ""

        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedClaudeKey = request.headers[ClaudeAdapter.CLAUDE_API_KEY_HEADER].orEmpty()
            respond(
                content = """{"content":[{"type":"text","text":"pong"}]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val (registry, client) = buildRegistry(mockEngine)
        val repository = AiProviderRepository(dao, keyStorage, registry)

        val draftSecret = "synthetic-unsaved-claude-draft-key"
        val validation = repository.validateDraftConnection(
            providerType = AiProviderType.CLAUDE,
            modelId = "claude-sonnet-4-20250514",
            draftApiKey = SecretValue(draftSecret),
            customBaseUrl = "https://custom.anthropic.example/v1",
        )

        assertTrue(validation.isSuccess)
        assertEquals("https://custom.anthropic.example/v1/messages", capturedUrl)
        assertEquals(draftSecret, capturedClaudeKey)

        // Draft check must NOT persist anything to DB or SecureKeyStorage.
        assertTrue(dao.getAll().isEmpty())
        assertFalse(keyStorage.hasSecret(SecretSlot.AiApiKey(AiProviderType.CLAUDE)).getOrThrow())

        // Without draft key and without stored key, validateDraftConnection fails with MissingApiKey.
        val missingDraft = repository.validateDraftConnection(
            providerType = AiProviderType.CLAUDE,
            modelId = "claude-sonnet-4-20250514",
            draftApiKey = null,
        )
        assertTrue(missingDraft.exceptionOrNull() is AiError.MissingApiKey)

        // Once stored, validateDraftConnection with draftApiKey = null reuses the stored key.
        repository.saveApiKey(AiProviderType.CLAUDE, SecretValue("synthetic-saved-claude-key")).getOrThrow()
        assertTrue(
            repository.validateDraftConnection(
                providerType = AiProviderType.CLAUDE,
                modelId = "claude-3-5-haiku-20241022",
                draftApiKey = null,
            ).isSuccess,
        )
        assertEquals("synthetic-saved-claude-key", capturedClaudeKey)

        client.close()
    }

    @Test
    fun registryContainsAllSevenProvidersAcrossThreeAdapterImplementations() {
        val (registry, client) = buildRegistry(MockEngine { respond("{}", HttpStatusCode.OK) })
        assertEquals(AiProviderType.entries.toSet(), registry.registeredTypes())
        assertTrue(registry.get(AiProviderType.OPENAI) is OpenAiCompatibleAdapter)
        assertTrue(registry.get(AiProviderType.KIMI) is OpenAiCompatibleAdapter)
        assertTrue(registry.get(AiProviderType.DEEPSEEK) is OpenAiCompatibleAdapter)
        assertTrue(registry.get(AiProviderType.QWEN) is OpenAiCompatibleAdapter)
        assertTrue(registry.get(AiProviderType.GROQ) is OpenAiCompatibleAdapter)
        assertTrue(registry.get(AiProviderType.GEMINI) is GeminiAdapter)
        assertTrue(registry.get(AiProviderType.CLAUDE) is ClaudeAdapter)
        client.close()
    }

    @Test
    fun groqSupportsVisionForQwen38AndMarksGptOssModelsTextOnly() = runTest {
        assertEquals("https://api.groq.com/openai/v1", AiProviderDefaults.defaultBaseUrl(AiProviderType.GROQ))
        assertEquals("qwen/qwen3.8-27b", AiProviderDefaults.defaultModel(AiProviderType.GROQ).id)
        assertEquals(
            listOf("qwen/qwen3.8-27b", "openai/gpt-oss-120b", "openai/gpt-oss-20b"),
            AiProviderDefaults.recommendedModels(AiProviderType.GROQ).map { it.id },
        )

        assertTrue(AiProviderDefaults.supportsVision(AiProviderType.GROQ, "qwen/qwen3.8-27b"))
        assertFalse(AiProviderDefaults.supportsVision(AiProviderType.GROQ, "openai/gpt-oss-120b"))
        assertFalse(AiProviderDefaults.supportsVision(AiProviderType.GROQ, "openai/gpt-oss-20b"))
        assertFalse(AiProviderDefaults.supportsVision(AiProviderType.GROQ, "openai/gpt-oss-70b"))

        val dao = InMemoryAiProviderConfigDao()
        val keyStorage = FakeSecureKeyStorage()
        val (registry, client) = buildRegistry(MockEngine { respond("{}", HttpStatusCode.OK) })
        val repository = AiProviderRepository(dao, keyStorage, registry)

        repository.saveProviderConfiguration(
            providerType = AiProviderType.GROQ,
            selectedModel = "openai/gpt-oss-120b",
            apiKey = SecretValue("gsk_synthetic_groq_key"),
            activate = true,
        ).getOrThrow()

        val activeConfig = repository.getActiveConfig().getOrThrow()
        assertEquals(AiProviderType.GROQ, activeConfig.providerType)
        assertEquals("https://api.groq.com/openai/v1", activeConfig.baseUrl)
        assertEquals("openai/gpt-oss-120b", activeConfig.modelId)
        assertFalse(activeConfig.supportsVision)
        client.close()
    }
}
