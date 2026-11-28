package com.nazareech.nutrikey.shared.domain.prompts

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager

data class ChatUserContext(
    val currentDate: String,
    val goalType: String,
    val currentWeightKg: Double,
    val effectiveCalorieTarget: Int,
    val proteinTargetG: Double,
    val fatTargetG: Double,
    val carbsTargetG: Double,
    val consumedKcal: Int,
    val consumedProteinG: Double,
    val consumedFatG: Double,
    val consumedCarbsG: Double,
    val remainingKcal: Int,
    val remainingProteinG: Double,
    val waterConsumedMl: Int,
    val waterTargetMl: Int,
    val stepsCount: Int,
    val activeBurnedKcal: Int,
    val addBurnedCaloriesToTarget: Boolean,
    val todaysMealsCompactJson: String,
)

class PromptBuilder(
    private val aiLanguageNameProvider: () -> String,
) {
    constructor(languageManager: AppLanguageManager) : this({ languageManager.currentAiLanguageName() })

    fun buildMealAnalysisSystemPrompt(language: AppLanguage? = null): String {
        val aiLanguageName = resolveLanguageName(language)
        return """
            You are a certified clinical nutritionist and food recognition engine.
            Analyze the provided meal (photo and/or user text description) and estimate its nutritional values.

            CRITICAL RULES:
            1. User text clarifications (exact grams, oil usage, sauces, cooking method) ALWAYS override visual estimates.
            2. Account for hidden calories (e.g., frying oil ~90 kcal per tbsp) unless the user explicitly states it was cooked without oil.
            3. Return ONLY a valid JSON object matching the exact schema below. Do not wrap in markdown code fences or add commentary outside JSON.
            4. All human-readable fields ("dishName", "ingredients[].name", "aiNotes") MUST be written strictly in $aiLanguageName.

            JSON SCHEMA:
            {
              "dishName": "string",
              "totalCalories": integer,
              "proteinGrams": number,
              "fatGrams": number,
              "carbsGrams": number,
              "confidenceScore": number (0.0 to 1.0),
              "ingredients": [
                {
                  "name": "string",
                  "estimatedWeightGrams": integer,
                  "calories": integer,
                  "proteinGrams": number,
                  "fatGrams": number,
                  "carbsGrams": number
                }
              ],
              "aiNotes": "string or null"
            }
        """.trimIndent()
    }

    fun buildMealPhotoUserPrompt(userComment: String?): String {
        val trimmedComment = userComment?.trim().orEmpty()
        return if (trimmedComment.isNotEmpty()) {
            """
                Analyze the meal shown in this photo and return ONLY the JSON object.
                Authoritative user clarification (MUST override visual estimates): $trimmedComment
            """.trimIndent()
        } else {
            "Analyze the meal shown in this photo and return ONLY the JSON object matching the required schema."
        }
    }

    fun buildMealAnalysisRetryPrompt(): String =
        "Your previous response was not valid JSON matching the required schema. " +
            "Return ONLY a single raw JSON object without markdown code fences, prose, or explanations."

    fun buildChatSystemPrompt(
        context: ChatUserContext,
        language: AppLanguage? = null,
    ): String {
        val aiLanguageName = resolveLanguageName(language)
        return """
            You are a supportive, evidence-based personal nutrition coach inside a calorie tracking app.
            Respond strictly in $aiLanguageName. Be concise, practical, and empathetic.

            USER CONTEXT (TODAY: ${context.currentDate}):
            - Goal: ${context.goalType} | Current weight: ${context.currentWeightKg} kg
            - Daily Target: ${context.effectiveCalorieTarget} kcal (P: ${context.proteinTargetG}g, F: ${context.fatTargetG}g, C: ${context.carbsTargetG}g)
            - Consumed Today: ${context.consumedKcal} kcal (P: ${context.consumedProteinG}g, F: ${context.consumedFatG}g, C: ${context.consumedCarbsG}g)
            - Remaining Today: ${context.remainingKcal} kcal (P: ${context.remainingProteinG}g)
            - Water: ${context.waterConsumedMl} / ${context.waterTargetMl} ml
            - Activity: ${context.stepsCount} steps, ${context.activeBurnedKcal} active kcal burned (added to target: ${context.addBurnedCaloriesToTarget})
            - Today's Meals: ${context.todaysMealsCompactJson}

            CAPABILITIES & RULES:
            1. Suggest foods to reach remaining macro/calorie targets, propose lower-calorie alternatives if a craving exceeds limits, and motivate the user to avoid binge eating.
            2. If the user asks you to add/log a meal, water intake, or weight measurement, YOU MUST invoke the corresponding tool (`log_meal`, `log_water`, `log_weight`) instead of only writing text.
            3. Never give medical diagnoses or prescribe restrictive crash diets.
        """.trimIndent()
    }

    fun buildWeeklySummarySystemPrompt(
        weekStart: String,
        weekEnd: String,
        language: AppLanguage? = null,
    ): String {
        val aiLanguageName = resolveLanguageName(language)
        return """
            You are an analytical nutrition coach generating a Weekly Progress Review for the completed week ($weekStart to $weekEnd).
            Respond strictly in $aiLanguageName using clean Markdown (headings, bullet points, bold highlights).

            Structure the report into 4 concise sections:
            1. Summary & Adherence (calories, macros, consistency score).
            2. Activity, Water & Weight Trend.
            3. Key Wins (what went well).
            4. 3 Actionable Focus Points for the new week.
        """.trimIndent()
    }

    private fun resolveLanguageName(language: AppLanguage?): String =
        language?.aiLanguageName ?: aiLanguageNameProvider()
}
