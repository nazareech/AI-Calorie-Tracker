package com.nazareech.nutrikey.android.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.common.rememberKmpViewModel
import com.nazareech.nutrikey.android.ui.theme.NutriKeyThemeExtras
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.NutritionTargets
import com.nazareech.nutrikey.shared.presentation.onboarding.OnboardingViewModel
import org.koin.compose.getKoin
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen() {
    val koin = getKoin()
    val viewModel = rememberKmpViewModel(
        create = { koin.get<OnboardingViewModel>() },
        onClear = { it.clear() },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var heightText by rememberSaveable { mutableStateOf(state.heightCm.toString()) }
    var weightText by rememberSaveable { mutableStateOf(formatInputNumber(state.weightKg)) }
    var targetWeightText by rememberSaveable {
        mutableStateOf(state.targetWeightKg?.let(::formatInputNumber).orEmpty())
    }
    var showBirthDatePicker by rememberSaveable { mutableStateOf(false) }

    if (showBirthDatePicker) {
        val initialMillis = runCatching {
            LocalDate.parse(state.birthDate.trim())
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showBirthDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                            viewModel.updateBirthDate(picked)
                        }
                        showBirthDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBirthDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header") {
                OnboardingHeader()
            }

            item(key = "language") {
                LanguageSelectorCard(
                    selectedLanguage = state.selectedLanguage,
                    onSelectLanguage = { viewModel.updateLanguage(it) },
                )
            }

            item(key = "profile") {
                ProfileFormCard(
                    nickname = state.nickname,
                    gender = state.gender,
                    birthDate = state.birthDate,
                    heightText = heightText,
                    weightText = weightText,
                    targetWeightText = targetWeightText,
                    activityLevel = state.activityLevel,
                    goalType = state.goalType,
                    onNicknameChange = viewModel::updateNickname,
                    onGenderChange = viewModel::updateGender,
                    onBirthDateChange = viewModel::updateBirthDate,
                    onOpenBirthDatePicker = { showBirthDatePicker = true },
                    onHeightTextChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(3)
                        heightText = cleaned
                        cleaned.toIntOrNull()?.let(viewModel::updateHeightCm)
                    },
                    onWeightTextChange = { raw ->
                        weightText = filterDecimalInput(raw)
                        parseLocalizedDouble(weightText)?.let(viewModel::updateWeightKg)
                    },
                    onTargetWeightTextChange = { raw ->
                        targetWeightText = filterDecimalInput(raw)
                        if (targetWeightText.isBlank()) {
                            viewModel.updateTargetWeightKg(null)
                        } else {
                            parseLocalizedDouble(targetWeightText)?.let(viewModel::updateTargetWeightKg)
                        }
                    },
                    onActivityLevelChange = viewModel::updateActivityLevel,
                    onGoalTypeChange = viewModel::updateGoalType,
                )
            }

            item(key = "preview") {
                LiveTargetsPreviewCard(
                    targets = state.livePreviewTargets,
                    previewError = state.previewError,
                )
            }

            item(key = "disclaimer_and_submit") {
                DisclaimerAndSubmitSection(
                    disclaimerAccepted = state.medicalDisclaimerAccepted,
                    canSubmit = state.canSubmit,
                    isSaving = state.isSaving,
                    submissionError = state.submissionError,
                    onDisclaimerChange = viewModel::setMedicalDisclaimerAccepted,
                    onSubmit = { viewModel.completeOnboarding() },
                )
            }
        }
    }
}

@Composable
private fun OnboardingHeader() {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Spa,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(12.dp),
            )
        }
        Text(
            text = stringResource(R.string.onboarding_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.onboarding_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LanguageSelectorCard(
    selectedLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    val languages = listOf(AppLanguage.UK, AppLanguage.EN, AppLanguage.PL)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_section_language),
                style = MaterialTheme.typography.titleMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                languages.forEachIndexed { index, language ->
                    SegmentedButton(
                        selected = language == selectedLanguage,
                        onClick = { onSelectLanguage(language) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = languages.size),
                    ) {
                        Text(
                            text = when (language) {
                                AppLanguage.UK -> stringResource(R.string.language_uk)
                                AppLanguage.EN -> stringResource(R.string.language_en)
                                AppLanguage.PL -> stringResource(R.string.language_pl)
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileFormCard(
    nickname: String,
    gender: Gender,
    birthDate: String,
    heightText: String,
    weightText: String,
    targetWeightText: String,
    activityLevel: ActivityLevel,
    goalType: GoalType,
    onNicknameChange: (String) -> Unit,
    onGenderChange: (Gender) -> Unit,
    onBirthDateChange: (String) -> Unit,
    onOpenBirthDatePicker: () -> Unit,
    onHeightTextChange: (String) -> Unit,
    onWeightTextChange: (String) -> Unit,
    onTargetWeightTextChange: (String) -> Unit,
    onActivityLevelChange: (ActivityLevel) -> Unit,
    onGoalTypeChange: (GoalType) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_section_profile),
                style = MaterialTheme.typography.titleMedium,
            )

            OutlinedTextField(
                value = nickname,
                onValueChange = onNicknameChange,
                label = { Text(stringResource(R.string.onboarding_nickname_label)) },
                placeholder = { Text(stringResource(R.string.onboarding_nickname_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_gender_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val genders = Gender.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    genders.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = option == gender,
                            onClick = { onGenderChange(option) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = genders.size),
                        ) {
                            Text(
                                text = when (option) {
                                    Gender.MALE -> stringResource(R.string.onboarding_gender_male)
                                    Gender.FEMALE -> stringResource(R.string.onboarding_gender_female)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = birthDate,
                onValueChange = onBirthDateChange,
                label = { Text(stringResource(R.string.onboarding_birth_date_label)) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = onOpenBirthDatePicker) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = stringResource(R.string.dashboard_pick_date),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = heightText,
                    onValueChange = onHeightTextChange,
                    label = { Text(stringResource(R.string.onboarding_height_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = weightText,
                    onValueChange = onWeightTextChange,
                    label = { Text(stringResource(R.string.onboarding_weight_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = targetWeightText,
                onValueChange = onTargetWeightTextChange,
                label = { Text(stringResource(R.string.onboarding_target_weight_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_activity_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ActivityLevel.entries.forEach { option ->
                    val selected = option == activityLevel
                    Surface(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.RadioButton) { onActivityLevelChange(option) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = activityLevelLabel(option),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_goal_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val goals = GoalType.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    goals.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = option == goalType,
                            onClick = { onGoalTypeChange(option) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = goals.size),
                        ) {
                            Text(
                                text = when (option) {
                                    GoalType.LOSE -> stringResource(R.string.onboarding_goal_lose)
                                    GoalType.MAINTAIN -> stringResource(R.string.onboarding_goal_maintain)
                                    GoalType.GAIN -> stringResource(R.string.onboarding_goal_gain)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTargetsPreviewCard(
    targets: NutritionTargets?,
    previewError: String?,
) {
    val semantic = NutriKeyThemeExtras.semanticColors
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (targets != null) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.onboarding_preview_title),
                style = MaterialTheme.typography.titleMedium,
            )
            if (targets != null) {
                Text(
                    text = stringResource(R.string.onboarding_preview_kcal, targets.dailyCalorieTarget),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(
                        R.string.onboarding_preview_bmr_tdee,
                        targets.bmrKcal.roundToInt(),
                        targets.tdeeKcal.roundToInt(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MacroPreviewChip(
                        label = stringResource(R.string.dashboard_macro_protein),
                        grams = targets.macros.proteinGrams,
                        accent = semantic.protein,
                        modifier = Modifier.weight(1f),
                    )
                    MacroPreviewChip(
                        label = stringResource(R.string.dashboard_macro_fat),
                        grams = targets.macros.fatGrams,
                        accent = semantic.fat,
                        modifier = Modifier.weight(1f),
                    )
                    MacroPreviewChip(
                        label = stringResource(R.string.dashboard_macro_carbs),
                        grams = targets.macros.carbsGrams,
                        accent = semantic.carbs,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalDrink,
                        contentDescription = null,
                        tint = semantic.water,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.onboarding_preview_water, targets.waterTargetMl),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (targets.wasClampedToSafeMinimum) {
                    Surface(
                        color = semantic.warningContainer,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = semantic.onWarningContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.onboarding_safe_minimum_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = semantic.onWarningContainer,
                            )
                        }
                    }
                }
            } else if (!previewError.isNullOrBlank()) {
                Text(
                    text = previewError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun MacroPreviewChip(
    label: String,
    grams: Double,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${grams.roundToInt()} ${stringResource(R.string.unit_g)}",
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun DisclaimerAndSubmitSection(
    disclaimerAccepted: Boolean,
    canSubmit: Boolean,
    isSaving: Boolean,
    submissionError: String?,
    onDisclaimerChange: (Boolean) -> Unit,
    onSubmit: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Checkbox) { onDisclaimerChange(!disclaimerAccepted) },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    checked = disclaimerAccepted,
                    onCheckedChange = null,
                )
                Text(
                    text = stringResource(R.string.onboarding_disclaimer_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!submissionError.isNullOrBlank()) {
            Text(
                text = submissionError,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = onSubmit,
            enabled = canSubmit,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text(
                    text = stringResource(R.string.onboarding_finish_button),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun activityLevelLabel(level: ActivityLevel): String = when (level) {
    ActivityLevel.SEDENTARY -> stringResource(R.string.onboarding_activity_sedentary)
    ActivityLevel.LIGHT -> stringResource(R.string.onboarding_activity_light)
    ActivityLevel.MODERATE -> stringResource(R.string.onboarding_activity_moderate)
    ActivityLevel.ACTIVE -> stringResource(R.string.onboarding_activity_active)
    ActivityLevel.VERY_ACTIVE -> stringResource(R.string.onboarding_activity_very_active)
}

private fun filterDecimalInput(raw: String): String {
    var seenSeparator = false
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if ((ch == '.' || ch == ',') && !seenSeparator) {
            seenSeparator = true
            sb.append(ch)
        }
    }
    return sb.toString().take(6)
}

private fun parseLocalizedDouble(raw: String): Double? =
    raw.trim().replace(',', '.').toDoubleOrNull()

private fun formatInputNumber(value: Double): String =
    if (value % 1.0 == 0.0) {
        value.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
