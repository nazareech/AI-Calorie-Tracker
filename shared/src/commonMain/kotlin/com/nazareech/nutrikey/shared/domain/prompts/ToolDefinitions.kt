package com.nazareech.nutrikey.shared.domain.prompts

import com.nazareech.nutrikey.shared.data.remote.ai.AiToolCall
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class AiToolProperty(
    val type: String,
    val description: String,
    val enumValues: List<String> = emptyList(),
    val itemProperties: Map<String, AiToolProperty> = emptyMap(),
    val itemRequired: List<String> = emptyList(),
)

data class AiToolDefinition(
    val name: String,
    val description: String,
    val properties: Map<String, AiToolProperty>,
    val required: List<String>,
) {
    fun toParametersJsonSchema(): JsonObject =
        buildJsonObject {
            put("type", "object")
            put(
                "properties",
                buildJsonObject {
                    properties.forEach { (propName, prop) ->
                        put(propName, prop.toJsonSchema())
                    }
                },
            )
            put("required", JsonArray(required.map(::JsonPrimitive)))
        }

    private fun AiToolProperty.toJsonSchema(): JsonObject =
        buildJsonObject {
            put("type", type)
            put("description", description)
            if (enumValues.isNotEmpty()) {
                put("enum", JsonArray(enumValues.map(::JsonPrimitive)))
            }
            if (type == "array" && itemProperties.isNotEmpty()) {
                put(
                    "items",
                    buildJsonObject {
                        put("type", "object")
                        put(
                            "properties",
                            buildJsonObject {
                                itemProperties.forEach { (nestedName, nestedProp) ->
                                    put(nestedName, nestedProp.toJsonSchema())
                                }
                            },
                        )
                        if (itemRequired.isNotEmpty()) {
                            put("required", JsonArray(itemRequired.map(::JsonPrimitive)))
                        }
                    },
                )
            }
        }
}

object ToolDefinitions {

    val logMeal: AiToolDefinition = AiToolDefinition(
        name = AiToolCall.TOOL_LOG_MEAL,
        description = "Log a meal with estimated calories and macronutrients into the user's daily food diary.",
        properties = mapOf(
            "mealType" to AiToolProperty(
                type = "string",
                description = "Meal category for the food entry.",
                enumValues = listOf("BREAKFAST", "LUNCH", "DINNER", "SNACK"),
            ),
            "dishName" to AiToolProperty(
                type = "string",
                description = "Concise human-readable name of the dish in the user's language.",
            ),
            "totalCalories" to AiToolProperty(
                type = "integer",
                description = "Total estimated calories (>= 0).",
            ),
            "proteinGrams" to AiToolProperty(
                type = "number",
                description = "Total protein in grams (>= 0).",
            ),
            "fatGrams" to AiToolProperty(
                type = "number",
                description = "Total fat in grams (>= 0).",
            ),
            "carbsGrams" to AiToolProperty(
                type = "number",
                description = "Total carbohydrates in grams (>= 0).",
            ),
            "ingredients" to AiToolProperty(
                type = "array",
                description = "Optional breakdown of individual ingredients.",
                itemProperties = mapOf(
                    "name" to AiToolProperty("string", "Ingredient name."),
                    "estimatedWeightGrams" to AiToolProperty("integer", "Estimated weight in grams."),
                    "calories" to AiToolProperty("integer", "Ingredient calories."),
                    "proteinGrams" to AiToolProperty("number", "Ingredient protein in grams."),
                    "fatGrams" to AiToolProperty("number", "Ingredient fat in grams."),
                    "carbsGrams" to AiToolProperty("number", "Ingredient carbohydrates in grams."),
                ),
                itemRequired = listOf(
                    "name",
                    "estimatedWeightGrams",
                    "calories",
                    "proteinGrams",
                    "fatGrams",
                    "carbsGrams",
                ),
            ),
        ),
        required = listOf(
            "mealType",
            "dishName",
            "totalCalories",
            "proteinGrams",
            "fatGrams",
            "carbsGrams",
        ),
    )

    val logWater: AiToolDefinition = AiToolDefinition(
        name = AiToolCall.TOOL_LOG_WATER,
        description = "Log a water intake entry in milliliters into the user's daily water tracker.",
        properties = mapOf(
            "amountMl" to AiToolProperty(
                type = "integer",
                description = "Amount of water consumed in milliliters (1 to 5000).",
            ),
        ),
        required = listOf("amountMl"),
    )

    val logWeight: AiToolDefinition = AiToolDefinition(
        name = AiToolCall.TOOL_LOG_WEIGHT,
        description = "Log a body weight measurement in kilograms into the user's weight journal.",
        properties = mapOf(
            "weightKg" to AiToolProperty(
                type = "number",
                description = "Body weight in kilograms (30.0 to 300.0).",
            ),
            "note" to AiToolProperty(
                type = "string",
                description = "Optional short note about the weigh-in.",
            ),
        ),
        required = listOf("weightKg"),
    )

    val defaultTools: List<AiToolDefinition> = listOf(
        logMeal,
        logWater,
        logWeight,
    )
}
