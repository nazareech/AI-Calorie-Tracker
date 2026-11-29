package com.nazareech.nutrikey.android.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.common.rememberKmpViewModel
import com.nazareech.nutrikey.shared.domain.model.WeightLogEntry
import com.nazareech.nutrikey.shared.presentation.progress.ProgressPeriod
import com.nazareech.nutrikey.shared.presentation.progress.ProgressViewModel
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportArchiveItem
import org.koin.compose.getKoin
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(
    openLogWeightOnLaunch: Boolean = false,
    onOpenLogWeightHandled: () -> Unit = {},
    onOpenWeeklyReport: (String?) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val koin = getKoin()
    val viewModel = rememberKmpViewModel(
        create = { koin.get<ProgressViewModel>() },
        onClear = { it.clear() },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showLogWeightDialog by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteEntry by remember { mutableStateOf<WeightLogEntry?>(null) }

    LaunchedEffect(openLogWeightOnLaunch, state.progressTrackingEnabled) {
        if (openLogWeightOnLaunch) {
            if (state.progressTrackingEnabled) {
                showLogWeightDialog = true
            }
            onOpenLogWeightHandled()
        }
    }

    if (showLogWeightDialog) {
        LogWeightDialog(
            initialWeightKg = state.currentWeightKg,
            isSubmitting = state.isLoggingWeight,
            onDismiss = { showLogWeightDialog = false },
            onSave = { weightKg, note ->
                viewModel.logWeight(weightKg = weightKg, note = note)
                showLogWeightDialog = false
            },
        )
    }

    pendingDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text(stringResource(R.string.progress_delete_weight_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.progress_delete_weight_body,
                        formatWeight(entry.weightKg),
                        entry.date,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteWeightLog(entry.id)
                        pendingDeleteEntry = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEntry = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = { Text(stringResource(R.string.progress_title)) },
            )
        },
        floatingActionButton = {
            if (state.progressTrackingEnabled) {
                ExtendedFloatingActionButton(
                    onClick = { showLogWeightDialog = true },
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.progress_log_weight_action)) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { innerPadding ->
        if (!state.progressTrackingEnabled) {
            ProgressTrackingDisabledView(
                onEnableClick = { viewModel.enableProgressTracking() },
                onOpenSettings = onOpenSettings,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "progress_error") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = viewModel::clearError) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "period_selector") {
                    ProgressPeriodSelector(
                        selectedPeriod = state.selectedPeriod,
                        onSelectPeriod = viewModel::selectPeriod,
                    )
                }

                item(key = "summary_kpis") {
                    WeightKpiRow(
                        currentWeightKg = state.currentWeightKg,
                        targetWeightKg = state.targetWeightKg,
                        deltaKg = state.weightDeltaKg,
                    )
                }

                item(key = "weight_chart") {
                    WeightTrendChartCard(
                        entries = state.weightEntries,
                        targetWeightKg = state.targetWeightKg,
                    )
                }

                item(key = "weekly_reports") {
                    WeeklyReportsArchiveCard(
                        reports = state.recentReports,
                        onOpenLatest = { onOpenWeeklyReport(null) },
                        onOpenWeek = { weekStart -> onOpenWeeklyReport(weekStart) },
                    )
                }

                item(key = "weight_history_header") {
                    Text(
                        text = stringResource(R.string.progress_weight_history_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                if (state.weightEntries.isEmpty()) {
                    item(key = "weight_history_empty") {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.progress_weight_history_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                } else {
                    items(
                        items = state.weightEntries.asReversed(),
                        key = { it.id },
                    ) { entry ->
                        WeightEntryRowCard(
                            entry = entry,
                            onDeleteClick = { pendingDeleteEntry = entry },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressTrackingDisabledView(
    onEnableClick: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PauseCircleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = stringResource(R.string.progress_disabled_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.progress_disabled_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onEnableClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.progress_disabled_enable_action))
                }
                OutlinedButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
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

@Composable
private fun ProgressPeriodSelector(
    selectedPeriod: ProgressPeriod,
    onSelectPeriod: (ProgressPeriod) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ProgressPeriod.entries.forEach { period ->
            FilterChip(
                selected = period == selectedPeriod,
                onClick = { onSelectPeriod(period) },
                label = {
                    Text(
                        text = when (period) {
                            ProgressPeriod.DAYS_7 -> stringResource(R.string.progress_period_7d)
                            ProgressPeriod.DAYS_30 -> stringResource(R.string.progress_period_30d)
                            ProgressPeriod.DAYS_90 -> stringResource(R.string.progress_period_90d)
                            ProgressPeriod.ALL -> stringResource(R.string.progress_period_all)
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun WeightKpiRow(
    currentWeightKg: Double?,
    targetWeightKg: Double?,
    deltaKg: Double?,
) {
    val unitKg = stringResource(R.string.unit_kg)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WeightKpiTile(
            label = stringResource(R.string.progress_current_weight),
            value = currentWeightKg?.let { "${formatWeight(it)} $unitKg" } ?: "—",
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        WeightKpiTile(
            label = stringResource(R.string.progress_target_weight),
            value = targetWeightKg?.let { "${formatWeight(it)} $unitKg" } ?: "—",
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f),
        )
        WeightKpiTile(
            label = stringResource(R.string.progress_period_delta),
            value = deltaKg?.let { delta ->
                val sign = if (delta > 0.0) "+" else ""
                "$sign${formatWeight(delta)} $unitKg"
            } ?: "—",
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun WeightKpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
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
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WeightTrendChartCard(
    entries: List<WeightLogEntry>,
    targetWeightKg: Double?,
) {
    val unitKg = stringResource(R.string.unit_kg)
    val lineColor = MaterialTheme.colorScheme.primary
    val targetLineColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val dotCenterColor = MaterialTheme.colorScheme.surface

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
            Text(
                text = stringResource(R.string.progress_weight_chart_title),
                style = MaterialTheme.typography.titleMedium,
            )

            if (entries.size < 2) {
                Text(
                    text = stringResource(R.string.progress_weight_chart_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val values = entries.map { it.weightKg }
                val rawMin = targetWeightKg?.let { min(values.min(), it) } ?: values.min()
                val rawMax = targetWeightKg?.let { max(values.max(), it) } ?: values.max()
                val padding = max(0.5, (rawMax - rawMin) * 0.15)
                val minVal = rawMin - padding
                val maxVal = rawMax + padding
                val span = max(0.5, maxVal - minVal)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${formatWeight(maxVal)} $unitKg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${formatWeight(minVal)} $unitKg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp),
                ) {
                    val leftPad = 8.dp.toPx()
                    val rightPad = 8.dp.toPx()
                    val topPad = 12.dp.toPx()
                    val bottomPad = 12.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                    // Horizontal reference gridlines
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                    for (step in 0..2) {
                        val y = topPad + plotH * (step / 2f)
                        drawLine(
                            color = gridColor,
                            start = Offset(leftPad, y),
                            end = Offset(leftPad + plotW, y),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }

                    // Optional dashed target weight line
                    targetWeightKg?.let { target ->
                        val ratio = ((target - minVal) / span).toFloat().coerceIn(0f, 1f)
                        val targetY = topPad + plotH * (1f - ratio)
                        drawLine(
                            color = targetLineColor,
                            start = Offset(leftPad, targetY),
                            end = Offset(leftPad + plotW, targetY),
                            strokeWidth = 2.dp.toPx(),
                            pathEffect = dashEffect,
                        )
                    }

                    val points = entries.mapIndexed { index, entry ->
                        val x = leftPad + plotW * (index.toFloat() / (entries.size - 1).toFloat())
                        val ratio = ((entry.weightKg - minVal) / span).toFloat().coerceIn(0f, 1f)
                        val y = topPad + plotH * (1f - ratio)
                        Offset(x, y)
                    }

                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            lineTo(points[i].x, points[i].y)
                        }
                    }

                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, topPad + plotH)
                        lineTo(points.first().x, topPad + plotH)
                        close()
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lineColor.copy(alpha = 0.25f),
                                lineColor.copy(alpha = 0.0f),
                            ),
                            startY = topPad,
                            endY = topPad + plotH,
                        ),
                    )

                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )

                    val dotRadius = 4.5.dp.toPx()
                    val innerRadius = 2.2.dp.toPx()
                    points.forEach { pt ->
                        drawCircle(color = lineColor, radius = dotRadius, center = pt)
                        drawCircle(color = dotCenterColor, radius = innerRadius, center = pt)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = entries.first().date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = entries.last().date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeeklyReportsArchiveCard(
    reports: List<WeeklyReportArchiveItem>,
    onOpenLatest: () -> Unit,
    onOpenWeek: (String) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.progress_weekly_reports_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onOpenLatest) {
                    Text(stringResource(R.string.progress_open_latest_weekly))
                }
            }

            if (reports.isEmpty()) {
                Text(
                    text = stringResource(R.string.progress_weekly_reports_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                reports.forEach { item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenWeek(item.weekStartDate) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.weekStartDate} — ${item.weekEndDate}",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = item.providerType.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeightEntryRowCard(
    entry: WeightLogEntry,
    onDeleteClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "${formatWeight(entry.weightKg)} ${stringResource(R.string.unit_kg)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = entry.date,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!entry.note.isNullOrBlank()) {
                    Text(
                        text = entry.note.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onDeleteClick) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LogWeightDialog(
    initialWeightKg: Double?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (Double, String?) -> Unit,
) {
    var weightText by rememberSaveable {
        mutableStateOf(initialWeightKg?.let(::formatWeight).orEmpty())
    }
    var noteText by rememberSaveable { mutableStateOf("") }

    val parsedWeight = weightText.trim().replace(',', '.').toDoubleOrNull()
    val isValid = parsedWeight != null && parsedWeight in 20.0..350.0 && !isSubmitting

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.progress_log_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { raw -> weightText = filterWeightInput(raw) },
                    label = { Text(stringResource(R.string.progress_log_weight_input)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(stringResource(R.string.progress_log_note_input)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = isValid,
                onClick = {
                    if (isValid) {
                        onSave(
                            parsedWeight,
                            noteText.trim().takeIf { it.isNotEmpty() },
                        )
                    }
                },
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

private fun filterWeightInput(raw: String): String {
    var seenSep = false
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if ((ch == '.' || ch == ',') && !seenSep) {
            seenSep = true
            sb.append(ch)
        }
    }
    return sb.toString().take(6)
}

private fun formatWeight(value: Double): String =
    String.format(Locale.US, "%.1f", value)
