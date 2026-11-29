package com.nazareech.nutrikey.android.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.common.rememberKmpViewModel
import com.nazareech.nutrikey.android.ui.common.toLocalizedMessage
import com.nazareech.nutrikey.android.ui.theme.NutriKeyThemeExtras
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.fitness.AndroidActivityTracker
import com.nazareech.nutrikey.shared.data.backup.BackupImportMode
import com.nazareech.nutrikey.shared.data.backup.BackupSummary
import com.nazareech.nutrikey.shared.data.remote.ai.AiProviderDefaults
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.UserProfile
import com.nazareech.nutrikey.shared.presentation.settings.BackupActionState
import com.nazareech.nutrikey.shared.presentation.settings.ConnectionTestState
import com.nazareech.nutrikey.shared.presentation.settings.SettingsUiState
import com.nazareech.nutrikey.shared.presentation.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.getKoin
import java.util.Locale

private enum class ActiveTimePickerTarget {
    WEEKLY_REMINDER,
    WEEKLY_REPORT_PROMPT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpenEditProfile: () -> Unit = {},
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val koin = getKoin()
    val viewModel = rememberKmpViewModel(
        create = { koin.get<SettingsViewModel>() },
        onClear = { it.clear() },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showDeleteKeyDialog by rememberSaveable { mutableStateOf(false) }
    var activeTimePicker by remember { mutableStateOf<ActiveTimePickerTarget?>(null) }
    var notificationPermissionDenied by rememberSaveable { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var selectedImportMode by rememberSaveable { mutableStateOf(BackupImportMode.REPLACE_ALL) }

    val exportSuccessText = stringResource(R.string.settings_backup_export_success)

    val appVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { "1.0.0" }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationPermissionDenied = !granted
    }

    val ensureNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                notificationPermissionDenied = false
            }
        }
    }

    val healthConnectLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract(),
    ) { /* Health Connect permissions updated */ }

    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* Activity recognition permission updated */ }

    val openHealthPermissions: () -> Unit = {
        val hcStatus = runCatching { HealthConnectClient.getSdkStatus(context) }
            .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)
        if (hcStatus == HealthConnectClient.SDK_AVAILABLE) {
            healthConnectLauncher.launch(AndroidActivityTracker.REQUIRED_HEALTH_CONNECT_PERMISSIONS)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }

    val createBackupDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val jsonPayload = pendingExportJson
        pendingExportJson = null
        if (uri != null && jsonPayload != null) {
            coroutineScope.launch {
                val writeResult = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(jsonPayload.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }
                }
                viewModel.resetBackupState()
                if (writeResult.isSuccess) {
                    snackbarHostState.showSnackbar(exportSuccessText)
                } else {
                    snackbarHostState.showSnackbar(
                        writeResult.exceptionOrNull()?.message ?: "Export failed",
                    )
                }
            }
        } else {
            viewModel.resetBackupState()
        }
    }

    val openBackupDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            stream.readBytes().toString(Charsets.UTF_8)
                        }
                    }.getOrNull()
                }
                if (raw != null) {
                    pendingImportJson = raw
                    selectedImportMode = BackupImportMode.REPLACE_ALL
                    viewModel.inspectBackupJson(raw)
                }
            }
        }
    }

    LaunchedEffect(state.backupState) {
        val ready = state.backupState as? BackupActionState.ExportReady ?: return@LaunchedEffect
        pendingExportJson = ready.jsonContent
        createBackupDocumentLauncher.launch(ready.suggestedFileName)
    }

    if (showDeleteKeyDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteKeyDialog = false },
            title = { Text(stringResource(R.string.settings_ai_delete_key_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.settings_ai_delete_key_body,
                        state.selectedProviderType.name,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSelectedProviderApiKey()
                        showDeleteKeyDialog = false
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteKeyDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    activeTimePicker?.let { target ->
        val currentTime = when (target) {
            ActiveTimePickerTarget.WEEKLY_REMINDER -> state.weeklyReminderTime
            ActiveTimePickerTarget.WEEKLY_REPORT_PROMPT -> state.weeklyReportPromptTime
        }
        val (initHour, initMinute) = parseHourMinute(currentTime)
        val pickerState = rememberTimePickerState(
            initialHour = initHour,
            initialMinute = initMinute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { activeTimePicker = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        val formatted = String.format(
                            Locale.US,
                            "%02d:%02d",
                            pickerState.hour,
                            pickerState.minute,
                        )
                        when (target) {
                            ActiveTimePickerTarget.WEEKLY_REMINDER -> viewModel.setWeeklyReminder(
                                enabled = state.weeklyReminderEnabled,
                                dayOfWeek = state.weeklyReminderDayOfWeek,
                                time = formatted,
                            )

                            ActiveTimePickerTarget.WEEKLY_REPORT_PROMPT -> viewModel.setWeeklyReportPrompt(
                                enabled = state.weeklyReportPromptEnabled,
                                time = formatted,
                            )
                        }
                        activeTimePicker = null
                    },
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { activeTimePicker = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            text = { TimePicker(state = pickerState) },
        )
    }

    val preview = state.backupPreview
    val rawImport = pendingImportJson
    if (preview != null && rawImport != null) {
        BackupImportConfirmDialog(
            summary = preview,
            selectedMode = selectedImportMode,
            onSelectMode = { selectedImportMode = it },
            onDismiss = {
                pendingImportJson = null
                viewModel.resetBackupState()
            },
            onConfirmImport = {
                viewModel.importBackupJson(rawJson = rawImport, mode = selectedImportMode)
                pendingImportJson = null
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = { Text(stringResource(R.string.settings_title)) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "settings_error") {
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

            item(key = "edit_profile_section") {
                ProfileSettingsEntryCard(
                    profile = state.profile,
                    onClick = onOpenEditProfile,
                )
            }

            item(key = "ai_provider_section") {
                AiProviderConfigCard(
                    state = state,
                    onSelectProvider = viewModel::selectProvider,
                    onModelChange = viewModel::updateDraftModelId,
                    onBaseUrlChange = viewModel::updateDraftCustomBaseUrl,
                    onSupportsVisionChange = viewModel::updateDraftSupportsVision,
                    onApiKeyChange = viewModel::updateDraftApiKeyInput,
                    onTestConnection = { viewModel.validateDraftConnection() },
                    onSaveAndActivate = { viewModel.saveProviderSettings(activate = true) },
                    onRequestDeleteKey = { showDeleteKeyDialog = true },
                )
            }

            item(key = "fitness_section") {
                FitnessPreferencesCard(
                    addBurnedCalories = state.addBurnedCaloriesToTarget,
                    onToggleBurnedCalories = { viewModel.setAddBurnedCaloriesToTarget(it) },
                    onManageHealthConnect = openHealthPermissions,
                )
            }

            item(key = "progress_notifications_section") {
                ProgressAndNotificationsCard(
                    progressTrackingEnabled = state.progressTrackingEnabled,
                    weeklyReminderEnabled = state.weeklyReminderEnabled,
                    weeklyReminderDayOfWeek = state.weeklyReminderDayOfWeek,
                    weeklyReminderTime = state.weeklyReminderTime,
                    weeklyReportPromptEnabled = state.weeklyReportPromptEnabled,
                    weeklyReportPromptTime = state.weeklyReportPromptTime,
                    notificationPermissionDenied = notificationPermissionDenied,
                    onToggleProgressTracking = { enabled ->
                        if (enabled && (state.weeklyReminderEnabled || state.weeklyReportPromptEnabled)) {
                            ensureNotificationPermission()
                        }
                        viewModel.setProgressTrackingEnabled(enabled)
                    },
                    onToggleWeeklyReminder = { enabled ->
                        if (enabled) ensureNotificationPermission()
                        viewModel.setWeeklyReminder(enabled = enabled)
                    },
                    onSelectReminderDay = { day ->
                        viewModel.setWeeklyReminder(
                            enabled = state.weeklyReminderEnabled,
                            dayOfWeek = day,
                            time = state.weeklyReminderTime,
                        )
                    },
                    onEditReminderTime = { activeTimePicker = ActiveTimePickerTarget.WEEKLY_REMINDER },
                    onToggleReportPrompt = { enabled ->
                        if (enabled) ensureNotificationPermission()
                        viewModel.setWeeklyReportPrompt(enabled = enabled)
                    },
                    onEditReportPromptTime = {
                        activeTimePicker = ActiveTimePickerTarget.WEEKLY_REPORT_PROMPT
                    },
                )
            }

            item(key = "language_section") {
                LanguageSettingsCard(
                    activeLanguage = state.activeLanguage,
                    onSelectLanguage = { viewModel.setLanguage(it) },
                )
            }

            item(key = "backup_section") {
                LocalBackupCard(
                    backupState = state.backupState,
                    onExportClick = { viewModel.exportBackup() },
                    onImportClick = {
                        openBackupDocumentLauncher.launch(
                            arrayOf("application/json", "text/plain", "*/*"),
                        )
                    },
                )
            }

            item(key = "about_section") {
                AboutNutriKeyCard(appVersion = appVersion)
            }
        }
    }
}

@Composable
private fun ProfileSettingsEntryCard(
    profile: UserProfile?,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_edit_profile_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                val subtitle = if (profile != null) {
                    val goalLabel = when (profile.goalType) {
                        GoalType.LOSE -> stringResource(R.string.onboarding_goal_lose)
                        GoalType.MAINTAIN -> stringResource(R.string.onboarding_goal_maintain)
                        GoalType.GAIN -> stringResource(R.string.onboarding_goal_gain)
                    }
                    stringResource(
                        R.string.settings_edit_profile_summary,
                        profile.nickname,
                        profile.dailyCalorieTarget,
                        goalLabel,
                    )
                } else {
                    stringResource(R.string.settings_edit_profile_subtitle)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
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

@Composable
private fun AiProviderConfigCard(
    state: SettingsUiState,
    onSelectProvider: (AiProviderType) -> Unit,
    onModelChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onSupportsVisionChange: (Boolean) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onTestConnection: () -> Unit,
    onSaveAndActivate: () -> Unit,
    onRequestDeleteKey: () -> Unit,
) {
    val recommendedModels = remember(state.selectedProviderType) {
        AiProviderDefaults.recommendedModels(state.selectedProviderType)
    }
    val defaultBaseUrl = remember(state.selectedProviderType) {
        AiProviderDefaults.defaultBaseUrl(state.selectedProviderType)
    }
    val isTesting = state.connectionTestState is ConnectionTestState.Testing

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
                text = stringResource(R.string.settings_section_ai),
                style = MaterialTheme.typography.titleMedium,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiProviderType.entries.forEach { provider ->
                    val item = state.providers.firstOrNull { it.providerType == provider }
                    val isActive = item?.isActive == true
                    FilterChip(
                        selected = provider == state.selectedProviderType,
                        onClick = { onSelectProvider(provider) },
                        leadingIcon = if (isActive) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                        label = { Text(provider.displayName()) },
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.selectedProviderIsActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_ai_active_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Surface(
                    color = if (state.selectedProviderHasApiKey) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (state.selectedProviderHasApiKey) {
                                stringResource(R.string.settings_ai_key_saved_badge)
                            } else {
                                stringResource(R.string.settings_ai_key_missing_badge)
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.settings_ai_recommended_models),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    recommendedModels.forEach { spec ->
                        FilterChip(
                            selected = state.draftModelId.equals(spec.id, ignoreCase = true),
                            onClick = { onModelChange(spec.id) },
                            label = { Text(spec.displayName) },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.draftModelId,
                onValueChange = onModelChange,
                label = { Text(stringResource(R.string.settings_ai_model_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = state.draftCustomBaseUrl,
                onValueChange = onBaseUrlChange,
                label = { Text(stringResource(R.string.settings_ai_base_url_label)) },
                placeholder = { Text(defaultBaseUrl) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_ai_supports_vision),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = state.draftSupportsVision,
                    onCheckedChange = onSupportsVisionChange,
                )
            }

            OutlinedTextField(
                value = state.draftApiKeyInput,
                onValueChange = onApiKeyChange,
                label = { Text(stringResource(R.string.settings_ai_api_key_label)) },
                placeholder = {
                    if (state.selectedProviderHasApiKey) {
                        Text(stringResource(R.string.settings_ai_api_key_placeholder))
                    }
                },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            when (val testState = state.connectionTestState) {
                ConnectionTestState.Idle -> Unit
                ConnectionTestState.Testing -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.settings_ai_testing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                ConnectionTestState.Success -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircleOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_ai_test_success),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                is ConnectionTestState.Failed -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = testState.error.toLocalizedMessage(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onTestConnection,
                    enabled = !isTesting && !state.isSavingProvider &&
                        (state.draftApiKeyInput.isNotBlank() || state.selectedProviderHasApiKey),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.settings_ai_test_connection),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onSaveAndActivate,
                    enabled = !state.isSavingProvider && state.draftModelId.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    if (state.isSavingProvider) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.settings_ai_save_activate),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (state.selectedProviderHasApiKey) {
                TextButton(
                    onClick = onRequestDeleteKey,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_ai_delete_key),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun FitnessPreferencesCard(
    addBurnedCalories: Boolean,
    onToggleBurnedCalories: (Boolean) -> Unit,
    onManageHealthConnect: () -> Unit,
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
            Text(
                text = stringResource(R.string.settings_section_fitness),
                style = MaterialTheme.typography.titleMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_burned_calories_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_burned_calories_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = addBurnedCalories,
                    onCheckedChange = onToggleBurnedCalories,
                )
            }

            FilledTonalButton(
                onClick = onManageHealthConnect,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.FavoriteBorder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.settings_health_connect_action))
            }
        }
    }
}

@Composable
private fun ProgressAndNotificationsCard(
    progressTrackingEnabled: Boolean,
    weeklyReminderEnabled: Boolean,
    weeklyReminderDayOfWeek: Int,
    weeklyReminderTime: String,
    weeklyReportPromptEnabled: Boolean,
    weeklyReportPromptTime: String,
    notificationPermissionDenied: Boolean,
    onToggleProgressTracking: (Boolean) -> Unit,
    onToggleWeeklyReminder: (Boolean) -> Unit,
    onSelectReminderDay: (Int) -> Unit,
    onEditReminderTime: () -> Unit,
    onToggleReportPrompt: (Boolean) -> Unit,
    onEditReportPromptTime: () -> Unit,
) {
    val weekdays = listOf(
        1 to R.string.weekday_mon_short,
        2 to R.string.weekday_tue_short,
        3 to R.string.weekday_wed_short,
        4 to R.string.weekday_thu_short,
        5 to R.string.weekday_fri_short,
        6 to R.string.weekday_sat_short,
        7 to R.string.weekday_sun_short,
    )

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
                text = stringResource(R.string.settings_section_progress_notifications),
                style = MaterialTheme.typography.titleMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_progress_tracking_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_progress_tracking_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = progressTrackingEnabled,
                    onCheckedChange = onToggleProgressTracking,
                )
            }

            if (progressTrackingEnabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_weekly_reminder_title),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.settings_weekly_reminder_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = weeklyReminderEnabled,
                        onCheckedChange = onToggleWeeklyReminder,
                    )
                }

                if (weeklyReminderEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.settings_day_of_week_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            weekdays.forEach { (isoDay, labelRes) ->
                                FilterChip(
                                    selected = isoDay == weeklyReminderDayOfWeek,
                                    onClick = { onSelectReminderDay(isoDay) },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                        OutlinedButton(onClick = onEditReminderTime) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_time_label, weeklyReminderTime))
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_weekly_report_prompt_title),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.settings_weekly_report_prompt_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = weeklyReportPromptEnabled,
                        onCheckedChange = onToggleReportPrompt,
                    )
                }

                if (weeklyReportPromptEnabled) {
                    OutlinedButton(onClick = onEditReportPromptTime) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_time_label, weeklyReportPromptTime))
                    }
                }

                if (notificationPermissionDenied) {
                    Surface(
                        color = NutriKeyThemeExtras.semanticColors.warningContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_notifications_permission_denied),
                            style = MaterialTheme.typography.bodySmall,
                            color = NutriKeyThemeExtras.semanticColors.onWarningContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageSettingsCard(
    activeLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    val languages = listOf(AppLanguage.UK, AppLanguage.EN, AppLanguage.PL)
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
                text = stringResource(R.string.settings_language_title),
                style = MaterialTheme.typography.titleMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                languages.forEachIndexed { index, language ->
                    SegmentedButton(
                        selected = language == activeLanguage,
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
private fun LocalBackupCard(
    backupState: BackupActionState,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit,
) {
    val semantic = NutriKeyThemeExtras.semanticColors
    val isBusy = backupState is BackupActionState.Exporting || backupState is BackupActionState.Importing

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
                text = stringResource(R.string.settings_section_backup),
                style = MaterialTheme.typography.titleMedium,
            )

            Surface(
                color = semantic.warningContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = semantic.onWarningContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.settings_backup_security_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.onWarningContainer,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onExportClick,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_backup_export),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onImportClick,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_backup_import),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            when (backupState) {
                is BackupActionState.ImportSuccess -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.settings_backup_import_success,
                                backupState.summary.mealsCount,
                                backupState.summary.weightLogsCount,
                                backupState.summary.waterLogsCount,
                                backupState.summary.weeklyReportsCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                is BackupActionState.Failed -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = backupState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                else -> Unit
            }
        }
    }
}

@Composable
private fun BackupImportConfirmDialog(
    summary: BackupSummary,
    selectedMode: BackupImportMode,
    onSelectMode: (BackupImportMode) -> Unit,
    onDismiss: () -> Unit,
    onConfirmImport: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_backup_import_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(
                        R.string.settings_backup_preview_summary,
                        summary.schemaVersion,
                        summary.mealsCount,
                        summary.weightLogsCount,
                        summary.waterLogsCount,
                        summary.weeklyReportsCount,
                        summary.friendsCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )

                BackupImportMode.entries.forEach { mode ->
                    val labelRes = when (mode) {
                        BackupImportMode.REPLACE_ALL -> R.string.settings_backup_mode_replace
                        BackupImportMode.MERGE -> R.string.settings_backup_mode_merge
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.RadioButton) { onSelectMode(mode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == selectedMode, onClick = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.settings_backup_security_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirmImport) {
                Text(stringResource(R.string.settings_backup_confirm_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun AboutNutriKeyCard(appVersion: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.settings_section_about),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = stringResource(R.string.settings_about_version, appVersion),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.settings_about_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Text(
                text = stringResource(R.string.onboarding_disclaimer_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AiProviderType.displayName(): String = when (this) {
    AiProviderType.OPENAI -> stringResource(R.string.provider_openai)
    AiProviderType.GEMINI -> stringResource(R.string.provider_gemini)
    AiProviderType.CLAUDE -> stringResource(R.string.provider_claude)
    AiProviderType.KIMI -> stringResource(R.string.provider_kimi)
    AiProviderType.DEEPSEEK -> stringResource(R.string.provider_deepseek)
    AiProviderType.QWEN -> stringResource(R.string.provider_qwen)
    AiProviderType.GROQ -> stringResource(R.string.provider_groq)
}

private fun parseHourMinute(raw: String): Pair<Int, Int> {
    val parts = raw.trim().split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
    val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    return hour to minute
}
