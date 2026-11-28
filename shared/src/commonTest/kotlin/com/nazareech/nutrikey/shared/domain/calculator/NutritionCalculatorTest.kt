package com.nazareech.nutrikey.shared.domain.calculator

import com.nazareech.nutrikey.shared.di.sharedModules
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.MacroSplit
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import kotlinx.datetime.LocalDate
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NutritionCalculatorTest {

    private val calculator = NutritionCalculator()

    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun mifflinStJeorBmrMatchesSpecificationForMaleAndFemale() {
        // Male: 10*80 + 6.25*180 - 5*30 + 5 = 800 + 1125 - 150 + 5 = 1780.0
        val maleBmr = calculator.calculateBmr(
            gender = Gender.MALE,
            weightKg = 80.0,
            heightCm = 180,
            ageYears = 30,
        )
        assertEquals(1780.0, maleBmr, 0.001)

        // Female: 10*60 + 6.25*165 - 5*28 - 161 = 600 + 1031.25 - 140 - 161 = 1330.25
        val femaleBmr = calculator.calculateBmr(
            gender = Gender.FEMALE,
            weightKg = 60.0,
            heightCm = 165,
            ageYears = 28,
        )
        assertEquals(1330.25, femaleBmr, 0.001)
    }

    @Test
    fun tdeeScalesAcrossAllFiveActivityLevels() {
        val baseBmr = 1780.0
        val expectedByLevel = mapOf(
            ActivityLevel.SEDENTARY to 1780.0 * 1.2,
            ActivityLevel.LIGHT to 1780.0 * 1.375,
            ActivityLevel.MODERATE to 1780.0 * 1.55,
            ActivityLevel.ACTIVE to 1780.0 * 1.725,
            ActivityLevel.VERY_ACTIVE to 1780.0 * 1.9,
        )

        expectedByLevel.forEach { (level, expectedTdee) ->
            val actual = calculator.calculateTdee(bmrKcal = baseBmr, activityLevel = level)
            assertEquals(expectedTdee, actual, 0.001, "Mismatch for activity level $level")
        }
    }

    @Test
    fun loseMaintainAndGainGoalsApplyCorrectMultipliersAndMacroSplits() {
        val baseInput = NutritionCalculationInput(
            gender = Gender.MALE,
            ageYears = 30,
            heightCm = 180,
            weightKg = 80.0,
            activityLevel = ActivityLevel.MODERATE,
            goalType = GoalType.MAINTAIN,
        )
        // BMR = 1780.0, TDEE = 1780 * 1.55 = 2759.0
        val maintain = calculator.calculate(baseInput)
        assertEquals(1780.0, maintain.bmrKcal, 0.001)
        assertEquals(2759.0, maintain.tdeeKcal, 0.001)
        assertEquals(2759, maintain.dailyCalorieTarget)
        assertFalse(maintain.wasClampedToSafeMinimum)
        // MAINTAIN split: 25% P, 30% F, 45% C
        assertEquals(172.4, maintain.macros.proteinGrams, 0.001)
        assertEquals(92.0, maintain.macros.fatGrams, 0.001)
        assertEquals(310.4, maintain.macros.carbsGrams, 0.001)

        // LOSE: 2759 * 0.85 = 2345.15 -> 2345 kcal, split 30% P, 25% F, 45% C
        val lose = calculator.calculate(baseInput.copy(goalType = GoalType.LOSE))
        assertEquals(2345, lose.dailyCalorieTarget)
        assertFalse(lose.wasClampedToSafeMinimum)
        assertEquals(175.9, lose.macros.proteinGrams, 0.001)
        assertEquals(65.1, lose.macros.fatGrams, 0.001)
        assertEquals(263.8, lose.macros.carbsGrams, 0.001)

        // GAIN: 2759 * 1.12 = 3090.08 -> 3090 kcal, split 25% P, 25% F, 50% C
        val gain = calculator.calculate(baseInput.copy(goalType = GoalType.GAIN))
        assertEquals(3090, gain.dailyCalorieTarget)
        assertFalse(gain.wasClampedToSafeMinimum)
        assertEquals(193.1, gain.macros.proteinGrams, 0.001)
        assertEquals(85.8, gain.macros.fatGrams, 0.001)
        assertEquals(386.3, gain.macros.carbsGrams, 0.001)
    }

    @Test
    fun loseGoalClampsToSafeCalorieMinimumForFemaleAndMale() {
        // Female: BMR = 10*45 + 6.25*150 - 5*65 - 161 = 901.5; TDEE (SEDENTARY) = 1081.8; *0.85 = 919.53 < 1200
        val femaleResult = calculator.calculate(
            NutritionCalculationInput(
                gender = Gender.FEMALE,
                ageYears = 65,
                heightCm = 150,
                weightKg = 45.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalType = GoalType.LOSE,
            ),
        )
        assertEquals(1200, femaleResult.dailyCalorieTarget)
        assertTrue(femaleResult.wasClampedToSafeMinimum)
        // Macros must be derived from clamped 1200 kcal (30% P = 90g, 25% F = 33.3g, 45% C = 135g)
        assertEquals(90.0, femaleResult.macros.proteinGrams, 0.001)
        assertEquals(33.3, femaleResult.macros.fatGrams, 0.001)
        assertEquals(135.0, femaleResult.macros.carbsGrams, 0.001)

        // Male: BMR = 10*52 + 6.25*160 - 5*70 + 5 = 1175.0; TDEE (SEDENTARY) = 1410.0; *0.85 = 1198.5 < 1500
        val maleResult = calculator.calculate(
            NutritionCalculationInput(
                gender = Gender.MALE,
                ageYears = 70,
                heightCm = 160,
                weightKg = 52.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalType = GoalType.LOSE,
            ),
        )
        assertEquals(1500, maleResult.dailyCalorieTarget)
        assertTrue(maleResult.wasClampedToSafeMinimum)
        // Macros derived from clamped 1500 kcal (30% P = 112.5g, 25% F = 41.7g, 45% C = 168.8g)
        assertEquals(112.5, maleResult.macros.proteinGrams, 0.001)
        assertEquals(41.7, maleResult.macros.fatGrams, 0.001)
        assertEquals(168.8, maleResult.macros.carbsGrams, 0.001)
    }

    @Test
    fun customMacroSplitOverridesGoalDefault() {
        val customSplit = MacroSplit(proteinRatio = 0.35, fatRatio = 0.25, carbsRatio = 0.40)
        val result = calculator.calculate(
            NutritionCalculationInput(
                gender = Gender.FEMALE,
                ageYears = 25,
                heightCm = 168,
                weightKg = 62.0,
                activityLevel = ActivityLevel.LIGHT,
                goalType = GoalType.MAINTAIN,
                customMacroSplit = customSplit,
            ),
        )
        val expectedProtein = ((result.dailyCalorieTarget * 0.35 / 4.0) * 10.0).roundToInt() / 10.0
        val expectedFat = ((result.dailyCalorieTarget * 0.25 / 9.0) * 10.0).roundToInt() / 10.0
        val expectedCarbs = ((result.dailyCalorieTarget * 0.40 / 4.0) * 10.0).roundToInt() / 10.0

        assertEquals(expectedProtein, result.macros.proteinGrams, 0.001)
        assertEquals(expectedFat, result.macros.fatGrams, 0.001)
        assertEquals(expectedCarbs, result.macros.carbsGrams, 0.001)
    }

    @Test
    fun waterTargetRoundsToNearest50MlAcrossWeights() {
        val cases = listOf(
            30.0 to 1000, // 990 -> 1000
            55.0 to 1800, // 1815 -> 1800
            70.0 to 2300, // 2310 -> 2300
            75.0 to 2500, // 2475 -> 49.5 * 50 -> 2500
            80.0 to 2650, // 2640 -> 2650
            92.5 to 3050, // 3052.5 -> 3050
            300.0 to 9900, // 9900 -> 9900
        )

        cases.forEach { (weightKg, expectedWaterMl) ->
            val actual = calculator.calculateWaterTargetMl(weightKg)
            assertEquals(expectedWaterMl, actual, "Unexpected water target for $weightKg kg")
            assertEquals(0, actual % 50, "Water target must be a multiple of 50 ml")
        }
    }

    @Test
    fun birthDateAgeCalculationHandlesBeforeOnAndAfterBirthday() {
        val ref = LocalDate(year = 2026, month = 11, day = 28)

        assertEquals(30, calculator.calculateAgeYears(LocalDate(1996, 5, 14), ref))
        assertEquals(30, calculator.calculateAgeYears(LocalDate(1996, 11, 28), ref))
        assertEquals(29, calculator.calculateAgeYears(LocalDate(1996, 11, 29), ref))
        // Leap day birthday on non-leap year: Feb 28 is before Feb 29, Mar 1 is after.
        assertEquals(25, calculator.calculateAgeYears(LocalDate(2000, 2, 29), LocalDate(2026, 2, 28)))
        assertEquals(26, calculator.calculateAgeYears(LocalDate(2000, 2, 29), LocalDate(2026, 3, 1)))
    }

    @Test
    fun effectiveCalorieTargetRespectsBurnedCaloriesToggle() {
        assertEquals(
            2100,
            calculator.calculateEffectiveCalorieTarget(
                baseTargetKcal = 2100,
                activeBurnedKcal = 350,
                addBurnedCaloriesToTarget = false,
            ),
        )
        assertEquals(
            2450,
            calculator.calculateEffectiveCalorieTarget(
                baseTargetKcal = 2100,
                activeBurnedKcal = 350,
                addBurnedCaloriesToTarget = true,
            ),
        )
    }

    @Test
    fun exactBoundaryBiometricsAreAccepted() {
        val minBoundary = calculator.calculate(
            NutritionCalculationInput(
                gender = Gender.FEMALE,
                ageYears = NutritionCalculator.MIN_AGE_YEARS,
                heightCm = NutritionCalculator.MIN_HEIGHT_CM,
                weightKg = NutritionCalculator.MIN_WEIGHT_KG,
                activityLevel = ActivityLevel.SEDENTARY,
                goalType = GoalType.LOSE,
            ),
        )
        assertEquals(1200, minBoundary.dailyCalorieTarget)
        assertEquals(1000, minBoundary.waterTargetMl)

        val maxBoundary = calculator.calculate(
            NutritionCalculationInput(
                gender = Gender.MALE,
                ageYears = NutritionCalculator.MAX_AGE_YEARS,
                heightCm = NutritionCalculator.MAX_HEIGHT_CM,
                weightKg = NutritionCalculator.MAX_WEIGHT_KG,
                activityLevel = ActivityLevel.VERY_ACTIVE,
                goalType = GoalType.GAIN,
            ),
        )
        assertTrue(maxBoundary.dailyCalorieTarget > 0)
        assertEquals(9900, maxBoundary.waterTargetMl)
    }

    @Test
    fun invalidBiometricsAndMacroSplitsThrowIllegalArgumentException() {
        // Weight out of range / non-finite
        assertFailsWith<IllegalArgumentException> { calculator.calculateWaterTargetMl(29.9) }
        assertFailsWith<IllegalArgumentException> { calculator.calculateWaterTargetMl(300.1) }
        assertFailsWith<IllegalArgumentException> { calculator.calculateWaterTargetMl(0.0) }
        assertFailsWith<IllegalArgumentException> { calculator.calculateWaterTargetMl(-70.0) }
        assertFailsWith<IllegalArgumentException> { calculator.calculateWaterTargetMl(Double.NaN) }
        assertFailsWith<IllegalArgumentException> { calculator.calculateWaterTargetMl(Double.POSITIVE_INFINITY) }

        // Height out of range
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateBmr(Gender.MALE, weightKg = 75.0, heightCm = 99, ageYears = 25)
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateBmr(Gender.MALE, weightKg = 75.0, heightCm = 251, ageYears = 25)
        }

        // Age out of range & future birth date
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateBmr(Gender.FEMALE, weightKg = 60.0, heightCm = 165, ageYears = 9)
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateBmr(Gender.FEMALE, weightKg = 60.0, heightCm = 165, ageYears = 121)
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateAgeYears(LocalDate(2027, 1, 1), LocalDate(2026, 11, 28))
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateAgeYears(LocalDate(2020, 1, 1), LocalDate(2026, 11, 28))
        }

        // Invalid MacroSplit
        assertFailsWith<IllegalArgumentException> {
            MacroSplit(proteinRatio = 0.5, fatRatio = 0.5, carbsRatio = 0.2)
        }
        assertFailsWith<IllegalArgumentException> {
            MacroSplit(proteinRatio = -0.1, fatRatio = 0.6, carbsRatio = 0.5)
        }
        assertFailsWith<IllegalArgumentException> {
            MacroSplit(proteinRatio = Double.NaN, fatRatio = 0.5, carbsRatio = 0.5)
        }

        // Negative effective calories inputs
        assertFailsWith<IllegalArgumentException> {
            calculator.calculateEffectiveCalorieTarget(baseTargetKcal = 2000, activeBurnedKcal = -10, addBurnedCaloriesToTarget = true)
        }
    }

    @Test
    fun koinProvidesNutritionCalculator() {
        val app = startKoin { modules(sharedModules()) }
        assertNotNull(app.koin.get<NutritionCalculator>())
    }
}
