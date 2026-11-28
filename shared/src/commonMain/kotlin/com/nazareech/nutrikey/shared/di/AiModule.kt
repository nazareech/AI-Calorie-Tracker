package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiProviderDefaults
import com.nazareech.nutrikey.shared.data.remote.ai.AiToolCallParser
import com.nazareech.nutrikey.shared.data.remote.ai.ClaudeAdapter
import com.nazareech.nutrikey.shared.data.remote.ai.GeminiAdapter
import com.nazareech.nutrikey.shared.data.remote.ai.JsonResponseSanitizer
import com.nazareech.nutrikey.shared.data.remote.ai.OpenAiCompatibleAdapter
import com.nazareech.nutrikey.shared.data.remote.http.HttpClientFactory
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module

class AiProviderRegistry(
    private val providers: Map<AiProviderType, AiProvider>,
) {
    fun get(providerType: AiProviderType): AiProvider =
        requireNotNull(providers[providerType]) {
            "No AiProvider adapter registered for providerType=$providerType"
        }

    fun registeredTypes(): Set<AiProviderType> = providers.keys
}

val sharedAiModule: Module = module {
    single<HttpClient> { HttpClientFactory.createAiHttpClient() }
    single { JsonResponseSanitizer(get()) }
    single { AiToolCallParser(get(), get()) }
    single { PromptBuilder(get<AppLanguageManager>()) }
    single {
        val httpClient: HttpClient = get()
        val promptBuilder: PromptBuilder = get()
        val sanitizer: JsonResponseSanitizer = get()
        val toolCallParser: AiToolCallParser = get()
        val json: Json = get()

        val adapters = buildMap<AiProviderType, AiProvider> {
            AiProviderDefaults.openAiCompatibleProviders.forEach { type ->
                put(
                    type,
                    OpenAiCompatibleAdapter(
                        providerType = type,
                        httpClient = httpClient,
                        promptBuilder = promptBuilder,
                        sanitizer = sanitizer,
                        toolCallParser = toolCallParser,
                        json = json,
                    ),
                )
            }
            put(
                AiProviderType.GEMINI,
                GeminiAdapter(
                    httpClient = httpClient,
                    promptBuilder = promptBuilder,
                    sanitizer = sanitizer,
                    toolCallParser = toolCallParser,
                    json = json,
                ),
            )
            put(
                AiProviderType.CLAUDE,
                ClaudeAdapter(
                    httpClient = httpClient,
                    promptBuilder = promptBuilder,
                    sanitizer = sanitizer,
                    toolCallParser = toolCallParser,
                    json = json,
                ),
            )
        }
        AiProviderRegistry(adapters)
    }
    single { AiProviderRepository(get(), get(), get()) }
}
