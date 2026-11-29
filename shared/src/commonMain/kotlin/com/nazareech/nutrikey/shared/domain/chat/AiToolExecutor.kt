package com.nazareech.nutrikey.shared.domain.chat

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.remote.ai.AiToolCall
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ChatToolActionType
import com.nazareech.nutrikey.shared.domain.model.DailyTargets
import com.nazareech.nutrikey.shared.domain.model.ExecutedToolAction
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import com.nazareech.nutrikey.shared.domain.model.ToolExecutionOutcome
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Validates and executes LLM Function Calling tool invocations (`log_meal`, `log_water`, `log_weight`)
 * exclusively through Phase 3.2 domain UseCases, and provides safe rollback via [undoToolAction].
 */
class AiToolExecutor(
    private val saveMealUseCase: SaveMealUseCase,
    private val deleteMealUseCase: DeleteMealUseCase,
    private val waterTrackingUseCase: WaterTrackingUseCase,
    private val logWeightUseCase: LogWeightUseCase,
    private val weightRepository: WeightRepository,
    private val userProfileRepository: UserProfileRepository,
    private val nutritionCalculator: NutritionCalculator,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val transactionRunner: DatabaseTransactionRunner = DirectDatabaseTransactionRunner,
    private val json: Json = NutriKeyJson,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
) {
    suspend fun execute(
        toolCall: AiToolCall,
        date: String = dateTimeProvider.todayIsoDate(),
    ): ToolExecutionOutcome =
        when (toolCall) {
            is AiToolCall.LogMeal -> executeLogMeal(toolCall, date)
            is AiToolCall.LogWater -> executeLogWater(toolCall, date)
            is AiToolCall.LogWeight -> executeLogWeight(toolCall, date)
        }

    /**
     * Reverts a previously executed AI tool action.
     * For [ChatToolActionType.LOG_WEIGHT], if the undone weight log was the latest weigh-in,
     * recalculates `user_profile` and today's `daily_target_snapshots` from the previous latest weigh-in.
     */
    suspend fun undoToolAction(action: ExecutedToolAction): Result<Unit> {
        if (action.isUndone) {
            return Result.success(Unit)
        }
        return when (action.type) {
            ChatToolActionType.LOG_MEAL -> deleteMealUseCase(action.entityId)
            ChatToolActionType.LOG_WATER -> waterTrackingUseCase.deleteWaterLog(action.entityId)
            ChatToolActionType.LOG_WEIGHT -> undoWeightLog(action.entityId)
        }
    }

    private suspend fun executeLogMeal(
        call: AiToolCall.LogMeal,
        date: String,
    ): ToolExecutionOutcome {
        val trimmedName = call.dishName.trim()
        val validationError = validateMealToolCall(call, trimmedName)
        if (validationError != null) {
            return errorOutcome(call.callId, call.toolName, validationError)
        }

        val draft = MealDraft(
            date = date,
            mealType = MealType.fromStorage(call.mealType),
            inputSource = MealInputSource.TEXT_AI,
            dishName = trimmedName,
            totalCalories = call.totalCalories,
            proteinGrams = call.proteinGrams,
            fatGrams = call.fatGrams,
            carbsGrams = call.carbsGrams,
            ingredients = call.ingredients.map { ingredient ->
                MealIngredientDraft(
                    name = ingredient.name.trim(),
                    weightGrams = ingredient.estimatedWeightGrams,
                    calories = ingredient.calories,
                    proteinGrams = ingredient.proteinGrams,
                    fatGrams = ingredient.fatGrams,
                    carbsGrams = ingredient.carbsGrams,
                )
            },
            isManuallyEdited = false,
        )

        return saveMealUseCase(draft).fold(
            onSuccess = { saved ->
                val action = ExecutedToolAction(
                    actionId = idGenerator.nextId(),
                    callId = call.callId,
                    type = ChatToolActionType.LOG_MEAL,
                    entityId = saved.id,
                    summary = "${saved.dishName} (${saved.totalCalories} kcal, " +
                        "P:${saved.proteinGrams}g F:${saved.fatGrams}g C:${saved.carbsGrams}g)",
                    date = saved.date,
                )
                val payload = json.encodeToString(
                    buildJsonObject {
                        put("status", "ok")
                        put("actionId", action.actionId)
                        put("entityId", saved.id)
                        put("mealType", saved.mealType.name)
                        put("dishName", saved.dishName)
                        put("totalCalories", saved.totalCalories)
                        put("proteinGrams", saved.proteinGrams)
                        put("fatGrams", saved.fatGrams)
                        put("carbsGrams", saved.carbsGrams)
                    },
                )
                ToolExecutionOutcome(
                    callId = call.callId,
                    toolName = call.toolName,
                    isSuccess = true,
                    resultPayloadJson = payload,
                    executedAction = action,
                )
            },
            onFailure = { err ->
                errorOutcome(call.callId, call.toolName, err.message ?: "Failed to save meal")
            },
        )
    }

    private suspend fun executeLogWater(
        call: AiToolCall.LogWater,
        date: String,
    ): ToolExecutionOutcome {
        if (call.amountMl !in WaterTrackingUseCase.MIN_WATER_LOG_ML..WaterTrackingUseCase.MAX_WATER_LOG_ML) {
            return errorOutcome(
                callId = call.callId,
                toolName = call.toolName,
                reason = "Water amount must be within ${WaterTrackingUseCase.MIN_WATER_LOG_ML}..${WaterTrackingUseCase.MAX_WATER_LOG_ML} ml",
            )
        }

        return waterTrackingUseCase.addWater(amountMl = call.amountMl, date = date).fold(
            onSuccess = { saved ->
                val action = ExecutedToolAction(
                    actionId = idGenerator.nextId(),
                    callId = call.callId,
                    type = ChatToolActionType.LOG_WATER,
                    entityId = saved.id,
                    summary = "+${saved.amountMl} ml",
                    date = saved.date,
                )
                val payload = json.encodeToString(
                    buildJsonObject {
                        put("status", "ok")
                        put("actionId", action.actionId)
                        put("entityId", saved.id)
                        put("amountMl", saved.amountMl)
                        put("date", saved.date)
                    },
                )
                ToolExecutionOutcome(
                    callId = call.callId,
                    toolName = call.toolName,
                    isSuccess = true,
                    resultPayloadJson = payload,
                    executedAction = action,
                )
            },
            onFailure = { err ->
                errorOutcome(call.callId, call.toolName, err.message ?: "Failed to save water intake")
            },
        )
    }

    private suspend fun executeLogWeight(
        call: AiToolCall.LogWeight,
        date: String,
    ): ToolExecutionOutcome {
        if (!call.weightKg.isFinite() ||
            call.weightKg !in NutritionCalculator.MIN_WEIGHT_KG..NutritionCalculator.MAX_WEIGHT_KG
        ) {
            return errorOutcome(
                callId = call.callId,
                toolName = call.toolName,
                reason = "Weight must be within ${NutritionCalculator.MIN_WEIGHT_KG}..${NutritionCalculator.MAX_WEIGHT_KG} kg",
            )
        }

        return logWeightUseCase(
            weightKg = call.weightKg,
            date = date,
            note = call.note,
        ).fold(
            onSuccess = { result ->
                val action = ExecutedToolAction(
                    actionId = idGenerator.nextId(),
                    callId = call.callId,
                    type = ChatToolActionType.LOG_WEIGHT,
                    entityId = result.entry.id,
                    summary = "${result.entry.weightKg} kg",
                    date = result.entry.date,
                )
                val payload = json.encodeToString(
                    buildJsonObject {
                        put("status", "ok")
                        put("actionId", action.actionId)
                        put("entityId", result.entry.id)
                        put("weightKg", result.entry.weightKg)
                        put("date", result.entry.date)
                        put("targetsRecalculated", result.didUpdateProfileAndTodayTargets)
                        result.updatedTargets?.let { targets ->
                            put("newCalorieTarget", targets.dailyCalorieTarget)
                            put("newWaterTargetMl", targets.waterTargetMl)
                        }
                    },
                )
                ToolExecutionOutcome(
                    callId = call.callId,
                    toolName = call.toolName,
                    isSuccess = true,
                    resultPayloadJson = payload,
                    executedAction = action,
                )
            },
            onFailure = { err ->
                errorOutcome(call.callId, call.toolName, err.message ?: "Failed to save weight measurement")
            },
        )
    }

    private suspend fun undoWeightLog(weightLogId: String): Result<Unit> =
        try {
            val didRevertProfile = transactionRunner.runInTransaction {
                val target = weightRepository.getById(weightLogId)
                    ?: return@runInTransaction false
                val latestBeforeDelete = weightRepository.getLatest()

                weightRepository.deleteById(weightLogId)

                val deletedWasLatest = latestBeforeDelete?.id == target.id
                if (deletedWasLatest) {
                    val fallbackLatest = weightRepository.getLatest()
                    val existingProfile = userProfileRepository.getProfile()
                    if (fallbackLatest != null && existingProfile != null) {
                        val today = dateTimeProvider.todayLocalDate()
                        val todayIso = today.toString()
                        val nowMs = dateTimeProvider.nowEpochMs()
                        val ageYears = nutritionCalculator.calculateAgeYears(
                            birthDate = LocalDate.parse(existingProfile.birthDate),
                            referenceDate = today,
                        )
                        val recalculated = nutritionCalculator.calculate(
                            NutritionCalculationInput(
                                gender = existingProfile.gender,
                                ageYears = ageYears,
                                heightCm = existingProfile.heightCm,
                                weightKg = fallbackLatest.weightKg,
                                activityLevel = existingProfile.activityLevel,
                                goalType = existingProfile.goalType,
                            ),
                        )
                        val revertedProfile = existingProfile.copy(
                            currentWeightKg = fallbackLatest.weightKg,
                            dailyCalorieTarget = recalculated.dailyCalorieTarget,
                            proteinTargetG = recalculated.macros.proteinGrams,
                            fatTargetG = recalculated.macros.fatGrams,
                            carbsTargetG = recalculated.macros.carbsGrams,
                            waterTargetMl = recalculated.waterTargetMl,
                            updatedAt = nowMs,
                        )
                        val todaySnapshot = DailyTargets(
                            date = todayIso,
                            calorieTarget = revertedProfile.dailyCalorieTarget,
                            proteinTargetG = revertedProfile.proteinTargetG,
                            fatTargetG = revertedProfile.fatTargetG,
                            carbsTargetG = revertedProfile.carbsTargetG,
                            waterTargetMl = revertedProfile.waterTargetMl,
                        )
                        userProfileRepository.saveProfileAndSnapshot(
                            profile = revertedProfile,
                            snapshot = todaySnapshot,
                        )
                        return@runInTransaction true
                    }
                }

                false
            }
            if (didRevertProfile) {
                widgetPublisher.publishTodaySnapshot()
            }
            notificationRescheduler.reschedule()
            Result.success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }

    private fun validateMealToolCall(
        call: AiToolCall.LogMeal,
        trimmedDishName: String,
    ): String? {
        if (trimmedDishName.isEmpty()) return "Dish name must not be blank"
        if (call.totalCalories !in 0..MAX_TOOL_MEAL_CALORIES) {
            return "totalCalories must be within 0..$MAX_TOOL_MEAL_CALORIES"
        }
        if (!call.proteinGrams.isFinite() || call.proteinGrams !in 0.0..MAX_TOOL_MACRO_GRAMS ||
            !call.fatGrams.isFinite() || call.fatGrams !in 0.0..MAX_TOOL_MACRO_GRAMS ||
            !call.carbsGrams.isFinite() || call.carbsGrams !in 0.0..MAX_TOOL_MACRO_GRAMS
        ) {
            return "Macronutrients must be finite and within 0..$MAX_TOOL_MACRO_GRAMS g"
        }
        for (ingredient in call.ingredients) {
            if (ingredient.name.trim().isEmpty()) return "Ingredient name must not be blank"
            if (ingredient.estimatedWeightGrams < 0 || ingredient.calories < 0) {
                return "Ingredient weight and calories must be non-negative"
            }
            if (!ingredient.proteinGrams.isFinite() || ingredient.proteinGrams < 0.0 ||
                !ingredient.fatGrams.isFinite() || ingredient.fatGrams < 0.0 ||
                !ingredient.carbsGrams.isFinite() || ingredient.carbsGrams < 0.0
            ) {
                return "Ingredient macros must be finite and non-negative"
            }
        }
        return null
    }

    private fun errorOutcome(
        callId: String,
        toolName: String,
        reason: String,
    ): ToolExecutionOutcome =
        ToolExecutionOutcome(
            callId = callId,
            toolName = toolName,
            isSuccess = false,
            resultPayloadJson = json.encodeToString(
                buildJsonObject {
                    put("status", "error")
                    put("reason", reason)
                },
            ),
            executedAction = null,
        )

    companion object {
        const val MAX_TOOL_MEAL_CALORIES = 10_000
        const val MAX_TOOL_MACRO_GRAMS = 1_000.0
    }
}
