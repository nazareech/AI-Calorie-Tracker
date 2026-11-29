package com.nazareech.nutrikey.android.ui.weekly

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.common.rememberKmpViewModel
import com.nazareech.nutrikey.android.ui.common.toLocalizedMessage
import com.nazareech.nutrikey.android.ui.theme.NutriKeyThemeExtras
import com.nazareech.nutrikey.shared.domain.model.DailyWeekPoint
import com.nazareech.nutrikey.shared.domain.model.WeeklyLocalStats
import com.nazareech.nutrikey.shared.domain.model.WeeklyReport
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportError
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportViewModel
import org.koin.compose.getKoin
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyReportScreen(
    initialWeekStartDate: String?,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val koin = getKoin()
    val viewModel = rememberKmpViewModel(
        create = { koin.get<WeeklyReportViewModel>() },
        onClear = { it.clear() },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(initialWeekStartDate) {
        if (!initialWeekStartDate.isNullOrBlank()) {
            viewModel.selectWeek(initialWeekStartDate)
        } else {
            viewModel.loadPreviousCompletedWeek()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Column {
                        Text(stringResource(R.string.weekly_report_title))
                        Text(
                            text = "${state.selectedWeekStartDate} — ${state.selectedWeekEndDate}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "offline_badge") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OfflinePin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.weekly_offline_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            if (state.isLoadingLocalStats && state.localStats == null) {
                item(key = "loading_stats") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            state.localStats?.let { stats ->
                item(key = "calories_bar_chart") {
                    WeeklyCaloriesBarChartCard(stats = stats)
                }

                item(key = "offline_kpis") {
                    WeeklyOfflineStatsGrid(stats = stats)
                }
            }

            if (state.showQuickWeightPrompt) {
                item(key = "quick_weight_prompt") {
                    QuickWeightPromptCard(
                        isSubmitting = state.isSubmittingWeight,
                        onSubmitWeight = { weightKg -> viewModel.submitQuickWeight(weightKg) },
                    )
                }
            }

            item(key = "ai_digest_section") {
                AiWeeklyDigestSection(
                    report = state.report,
                    isGenerating = state.isGeneratingAiReport,
                    error = state.error,
                    onGenerateClick = {
                        viewModel.generateAiReport(forceRegenerate = state.report != null)
                    },
                    onRetryClick = { viewModel.retryGenerateAiReport() },
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun WeeklyCaloriesBarChartCard(
    stats: WeeklyLocalStats,
) {
    val semantic = NutriKeyThemeExtras.semanticColors
    val onTargetColor = MaterialTheme.colorScheme.primary
    val offTargetColor = semantic.fat
    val emptyBarColor = MaterialTheme.colorScheme.surfaceVariant
    val targetLineColor = MaterialTheme.colorScheme.tertiary

    val weekdayLabels = listOf(
        stringResource(R.string.weekday_mon_short),
        stringResource(R.string.weekday_tue_short),
        stringResource(R.string.weekday_wed_short),
        stringResource(R.string.weekday_thu_short),
        stringResource(R.string.weekday_fri_short),
        stringResource(R.string.weekday_sat_short),
        stringResource(R.string.weekday_sun_short),
    )

    val days: List<DailyWeekPoint> = stats.days
    val maxCal = max(
        max(stats.averageCalorieTarget, days.maxOfOrNull { it.caloriesConsumed } ?: 0),
        1000,
    )
    val chartCeil = (maxCal * 1.15f).coerceAtLeast(1000f)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.weekly_calories_chart_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.weekly_target_line_legend, stats.averageCalorieTarget),
                style = MaterialTheme.typography.labelMedium,
                color = targetLineColor,
            )

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
            ) {
                val count = max(days.size, 7)
                val slotWidth = size.width / count.toFloat()
                val barWidth = (slotWidth * 0.56f).coerceAtLeast(12.dp.toPx())
                val topPad = 10.dp.toPx()
                val bottomPad = 4.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val corner = CornerRadius(8.dp.toPx(), 8.dp.toPx())

                days.take(7).forEachIndexed { index, day ->
                    val centerX = slotWidth * index + slotWidth / 2f
                    val barLeft = centerX - barWidth / 2f

                    // Subtle full-height track
                    drawRoundRect(
                        color = emptyBarColor.copy(alpha = 0.5f),
                        topLeft = Offset(barLeft, topPad),
                        size = Size(barWidth, plotH),
                        cornerRadius = corner,
                    )

                    if (day.caloriesConsumed > 0) {
                        val frac = (day.caloriesConsumed.toFloat() / chartCeil).coerceIn(0.04f, 1f)
                        val barH = plotH * frac
                        val barColor = if (day.isWithinCalorieTarget) onTargetColor else offTargetColor
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(barLeft, topPad + plotH - barH),
                            size = Size(barWidth, barH),
                            cornerRadius = corner,
                        )
                    }
                }

                // Dashed daily calorie target line
                if (stats.averageCalorieTarget > 0) {
                    val targetRatio = (stats.averageCalorieTarget.toFloat() / chartCeil).coerceIn(0f, 1f)
                    val targetY = topPad + plotH * (1f - targetRatio)
                    drawLine(
                        color = targetLineColor,
                        start = Offset(0f, targetY),
                        end = Offset(size.width, targetY),
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val day = days.getOrNull(i)
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = weekdayLabels[i],
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (day != null && day.caloriesConsumed > 0) {
                                day.caloriesConsumed.toString()
                            } else {
                                "—"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyOfflineStatsGrid(
    stats: WeeklyLocalStats,
) {
    val semantic = NutriKeyThemeExtras.semanticColors
    val unitKcal = stringResource(R.string.unit_kcal)
    val unitMl = stringResource(R.string.unit_ml)
    val unitKg = stringResource(R.string.unit_kg)
    val unitG = stringResource(R.string.unit_g)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WeeklyStatTile(
                label = stringResource(R.string.weekly_stat_avg_calories),
                value = "${stats.averageCalories} $unitKcal",
                modifier = Modifier.weight(1f),
            )
            WeeklyStatTile(
                label = stringResource(R.string.weekly_stat_days_on_target),
                value = stringResource(
                    R.string.weekly_stat_days_ratio,
                    stats.daysWithinTargetCount,
                    stats.loggedDaysCount,
                ),
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WeeklyStatTile(
                label = stringResource(R.string.weekly_stat_avg_water),
                value = "${stats.averageWaterMl} $unitMl",
                modifier = Modifier.weight(1f),
            )
            WeeklyStatTile(
                label = stringResource(R.string.weekly_stat_steps),
                value = stringResource(R.string.weekly_stat_avg_steps, stats.averageSteps),
                modifier = Modifier.weight(1f),
            )
        }

        stats.weightTrend?.let { trend ->
            val sign = if (trend.deltaKg > 0.0) "+" else ""
            WeeklyStatTile(
                label = stringResource(R.string.weekly_stat_weight_delta),
                value = "$sign${String.format(Locale.US, "%.1f", trend.deltaKg)} $unitKg " +
                    "(${String.format(Locale.US, "%.1f", trend.startWeightKg)} → " +
                    "${String.format(Locale.US, "%.1f", trend.endWeightKg)} $unitKg)",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.weekly_stat_avg_macros),
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MacroAveragePill(
                        label = stringResource(R.string.dashboard_macro_protein),
                        value = "${stats.averageProteinGrams.roundToInt()} $unitG",
                        color = semantic.protein,
                        modifier = Modifier.weight(1f),
                    )
                    MacroAveragePill(
                        label = stringResource(R.string.dashboard_macro_fat),
                        value = "${stats.averageFatGrams.roundToInt()} $unitG",
                        color = semantic.fat,
                        modifier = Modifier.weight(1f),
                    )
                    MacroAveragePill(
                        label = stringResource(R.string.dashboard_macro_carbs),
                        value = "${stats.averageCarbsGrams.roundToInt()} $unitG",
                        color = semantic.carbs,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeeklyStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MacroAveragePill(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun QuickWeightPromptCard(
    isSubmitting: Boolean,
    onSubmitWeight: (Double) -> Unit,
) {
    var weightText by rememberSaveable { mutableStateOf("") }
    val parsed = weightText.trim().replace(',', '.').toDoubleOrNull()
    val valid = parsed != null && parsed in 20.0..350.0 && !isSubmitting

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MonitorWeight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = stringResource(R.string.weekly_quick_weight_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.weekly_quick_weight_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { raw ->
                        weightText = raw.filter { it.isDigit() || it == '.' || it == ',' }.take(6)
                    },
                    label = { Text(stringResource(R.string.progress_log_weight_input)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = {
                        if (valid) {
                            onSubmitWeight(parsed)
                            weightText = ""
                        }
                    },
                    enabled = valid,
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun AiWeeklyDigestSection(
    report: WeeklyReport?,
    isGenerating: Boolean,
    error: WeeklyReportError?,
    onGenerateClick: () -> Unit,
    onRetryClick: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.weekly_ai_section_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            if (error != null) {
                val showSettings = error is WeeklyReportError.MissingApiKey ||
                    error is WeeklyReportError.InvalidApiKey
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = error.toLocalizedMessage(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRetryClick, enabled = !isGenerating) {
                                Text(stringResource(R.string.action_retry))
                            }
                            if (showSettings) {
                                Button(onClick = onOpenSettings) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_open_settings))
                                }
                            }
                        }
                    }
                }
            }

            if (isGenerating) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                    )
                    Text(
                        text = stringResource(R.string.weekly_ai_generating),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (report != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = stringResource(R.string.weekly_ai_provider_badge, report.providerType.name),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = formatMarkdownForDisplay(report.markdownReport),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                Text(
                    text = stringResource(R.string.weekly_ai_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                )
            }

            Button(
                onClick = onGenerateClick,
                enabled = !isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (report == null) {
                        stringResource(R.string.weekly_ai_generate_button)
                    } else {
                        stringResource(R.string.weekly_ai_regenerate_button)
                    },
                )
            }
        }
    }
}

private fun formatMarkdownForDisplay(raw: String): String =
    raw.lineSequence()
        .map { line ->
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("### ") -> trimmed.removePrefix("### ").uppercase()
                trimmed.startsWith("## ") -> trimmed.removePrefix("## ").uppercase()
                trimmed.startsWith("# ") -> trimmed.removePrefix("# ").uppercase()
                trimmed.startsWith("- ") -> "• ${trimmed.removePrefix("- ")}"
                trimmed.startsWith("* ") -> "• ${trimmed.removePrefix("* ")}"
                else -> line
            }.replace("**", "")
        }
        .joinToString("\n")
        .trim()
