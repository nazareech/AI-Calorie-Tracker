package com.nazareech.nutrikey.shared

import com.nazareech.nutrikey.shared.core.AppConfig
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.PlatformInfo
import com.nazareech.nutrikey.shared.di.sharedModules
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SharedBootstrapTest {

    @Serializable
    private data class SamplePayload(val name: String, val calories: Int)

    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun appConfigMatchesProjectIdentity() {
        assertEquals("NutriKey", AppConfig.APP_NAME)
        assertEquals("com.nazareech.nutrikey", AppConfig.APPLICATION_ID)
        assertEquals("nutrikey", AppConfig.DEEP_LINK_SCHEME)
    }

    @Test
    fun appLanguageResolvesSupportedCodes() {
        assertEquals(AppLanguage.UK, AppLanguage.fromCode("uk"))
        assertEquals("Ukrainian", AppLanguage.UK.aiLanguageName)
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("en"))
        assertEquals("English", AppLanguage.EN.aiLanguageName)
        assertEquals(AppLanguage.PL, AppLanguage.fromCode("pl"))
        assertEquals("Polish", AppLanguage.PL.aiLanguageName)
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("unsupported"))
    }

    @Test
    fun sharedJsonIgnoresUnknownKeys() {
        val raw = """{"name":"Oatmeal","calories":320,"extraField":true}"""
        val decoded = NutriKeyJson.decodeFromString<SamplePayload>(raw)
        assertEquals(SamplePayload(name = "Oatmeal", calories = 320), decoded)
    }

    @Test
    fun localDateFormatsAsIsoDate() {
        val date = LocalDate(year = 2026, month = 11, day = 28)
        assertEquals("2026-11-28", date.toString())
    }

    @Test
    fun koinSharedModulesProvideJson() {
        val app = startKoin { modules(sharedModules()) }
        val json = app.koin.get<Json>()
        assertNotNull(json)
    }

    @Test
    fun platformInfoReturnsNonBlankName() {
        assertTrue(PlatformInfo.name().isNotBlank())
    }
}
