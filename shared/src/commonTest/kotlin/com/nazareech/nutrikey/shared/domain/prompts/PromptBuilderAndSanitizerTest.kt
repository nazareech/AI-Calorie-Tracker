package com.nazareech.nutrikey.shared.domain.prompts

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.JsonResponseSanitizer
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromptBuilderAndSanitizerTest {

    private val sanitizer = JsonResponseSanitizer()

    @Test
    fun promptBuilderUsesCurrentLanguageProviderAndPrioritizesUserClarifications() {
        var activeLanguage = AppLanguage.UK
        val builder = PromptBuilder(aiLanguageNameProvider = { activeLanguage.aiLanguageName })

        val ukMealPrompt = builder.buildMealAnalysisSystemPrompt()
        assertTrue(ukMealPrompt.contains("Ukrainian"))
        assertTrue(ukMealPrompt.contains("User text clarifications"))
        assertTrue(ukMealPrompt.contains("ALWAYS override visual estimates"))

        activeLanguage = AppLanguage.PL
        val plMealPrompt = builder.buildMealAnalysisSystemPrompt()
        assertTrue(plMealPrompt.contains("Polish"))

        // Explicit language argument overrides active provider language.
        val enOverridePrompt = builder.buildMealAnalysisSystemPrompt(AppLanguage.EN)
        assertTrue(enOverridePrompt.contains("English"))

        val photoWithComment = builder.buildMealPhotoUserPrompt("200g buckwheat, cooked without oil")
        assertTrue(photoWithComment.contains("200g buckwheat, cooked without oil"))
        assertTrue(photoWithComment.contains("override visual estimates"))

        val photoWithoutComment = builder.buildMealPhotoUserPrompt(null)
        assertTrue(photoWithoutComment.contains("JSON"))
    }

    @Test
    fun promptBuilderGeneratesContextualChatAndWeeklySummaryPrompts() {
        val builder = PromptBuilder(aiLanguageNameProvider = { AppLanguage.UK.aiLanguageName })

        val chatPrompt = builder.buildChatSystemPrompt(
            ChatUserContext(
                currentDate = "2026-11-28",
                goalType = "LOSE",
                currentWeightKg = 80.0,
                effectiveCalorieTarget = 2200,
                proteinTargetG = 165.0,
                fatTargetG = 61.0,
                carbsTargetG = 247.5,
                consumedKcal = 1350,
                consumedProteinG = 102.0,
                consumedFatG = 38.0,
                consumedCarbsG = 148.0,
                remainingKcal = 850,
                remainingProteinG = 63.0,
                waterConsumedMl = 1500,
                waterTargetMl = 2650,
                stepsCount = 7400,
                activeBurnedKcal = 280,
                addBurnedCaloriesToTarget = false,
                todaysMealsCompactJson = """[{"dish":"Oatmeal","kcal":420}]""",
            ),
        )
        assertTrue(chatPrompt.contains("Respond strictly in Ukrainian"))
        assertTrue(chatPrompt.contains("2026-11-28"))
        assertTrue(chatPrompt.contains("log_meal"))
        assertTrue(chatPrompt.contains("log_water"))
        assertTrue(chatPrompt.contains("log_weight"))

        val weeklyPrompt = builder.buildWeeklySummarySystemPrompt(
            weekStart = "2026-11-16",
            weekEnd = "2026-11-22",
            language = AppLanguage.EN,
        )
        assertTrue(weeklyPrompt.contains("2026-11-16 to 2026-11-22"))
        assertTrue(weeklyPrompt.contains("Respond strictly in English"))
        assertTrue(weeklyPrompt.contains("3 Actionable Focus Points"))
    }

    @Test
    fun toolDefinitionsExposeValidSchemasForAllThreeTools() {
        assertEquals(
            listOf("log_meal", "log_water", "log_weight"),
            ToolDefinitions.defaultTools.map { it.name },
        )

        val logMealSchema = ToolDefinitions.logMeal.toParametersJsonSchema()
        assertEquals("object", logMealSchema["type"]?.jsonPrimitive?.content)
        val required = logMealSchema["required"]?.jsonArray?.map { it.jsonPrimitive.content }
        assertEquals(
            listOf("mealType", "dishName", "totalCalories", "proteinGrams", "fatGrams", "carbsGrams"),
            required,
        )
        val props = requireNotNull(logMealSchema["properties"]?.jsonObject)
        assertTrue(props.containsKey("ingredients"))
    }

    @Test
    fun sanitizerDecodesCleanJsonMarkdownFencedJsonAndProseWrappedJson() {
        val rawJson = """
            {
              "dishName": "Борщ {домашній \"червоний\"}",
              "totalCalories": 340,
              "proteinGrams": 18.5,
              "fatGrams": 11.0,
              "carbsGrams": 42.0,
              "confidenceScore": 0.91,
              "ingredients": [
                {
                  "name": "Буряк",
                  "estimatedWeightGrams": 120,
                  "calories": 52,
                  "proteinGrams": 1.9,
                  "fatGrams": 0.2,
                  "carbsGrams": 11.5
                }
              ],
              "aiNotes": "Без сметани",
              "unexpectedModelMetadata": 12345
            }
        """.trimIndent()

        val fromClean = sanitizer.decode<MealAnalysisResult>(rawJson, AiProviderType.OPENAI).getOrThrow()
        assertEquals("Борщ {домашній \"червоний\"}", fromClean.dishName)
        assertEquals(340, fromClean.totalCalories)
        assertEquals(1, fromClean.ingredients.size)

        val markdownWrapped = "```json\n$rawJson\n```"
        val fromMarkdown = sanitizer.decode<MealAnalysisResult>(markdownWrapped, AiProviderType.KIMI).getOrThrow()
        assertEquals(fromClean, fromMarkdown)

        val proseWrapped = "Sure! Here is your nutritional breakdown:\n\n$rawJson\n\nLet me know if you want edits."
        val fromProse = sanitizer.decode<MealAnalysisResult>(proseWrapped, AiProviderType.QWEN).getOrThrow()
        assertEquals(fromClean, fromProse)
    }

    @Test
    fun sanitizerRejectsBrokenTruncatedAndNonJsonResponses() {
        assertNull(sanitizer.extractJsonObject("Just plain text without braces"))
        assertNull(sanitizer.extractJsonObject("""{"dishName": "Truncated""""))

        val brokenResult = sanitizer.decode<MealAnalysisResult>(
            raw = """```json { "dishName": "Oats", "totalCalories": "not-an-int" } ```""",
            provider = AiProviderType.DEEPSEEK,
        )
        assertTrue(brokenResult.isFailure)
        assertTrue(brokenResult.exceptionOrNull() is AiError.InvalidAiResponse)

        val emptyResult = sanitizer.decode<MealAnalysisResult>(
            raw = "   ",
            provider = AiProviderType.OPENAI,
        )
        assertTrue(emptyResult.isFailure)
        assertTrue(emptyResult.exceptionOrNull() is AiError.InvalidAiResponse)
    }
}
