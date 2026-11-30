package com.nazareech.nutrikey.android.ui.addmeal

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nazareech.nutrikey.android.R
import com.nazareech.nutrikey.android.ui.common.LocalImageLoader
import com.nazareech.nutrikey.android.ui.common.rememberKmpViewModel
import com.nazareech.nutrikey.android.ui.common.rememberMealPhotoBitmap
import com.nazareech.nutrikey.android.ui.common.toLocalizedMessage
import com.nazareech.nutrikey.android.ui.theme.NutriKeyThemeExtras
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.presentation.addmeal.AddMealStep
import com.nazareech.nutrikey.shared.presentation.addmeal.AddMealUiState
import com.nazareech.nutrikey.shared.presentation.addmeal.AddMealViewModel
import com.nazareech.nutrikey.shared.presentation.common.PresentationAiError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.getKoin
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMealScreen(
    initialMode: MealInputSource,
    initialDate: String?,
    editMealId: String? = null,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val koin = getKoin()
    val viewModel = rememberKmpViewModel(
        create = { koin.get<AddMealViewModel>() },
        onClear = { it.clear() },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var hasInitialized by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialMode, initialDate, editMealId) {
        if (!hasInitialized) {
            if (!editMealId.isNullOrBlank()) {
                viewModel.openForEdit(editMealId)
            } else if (!initialDate.isNullOrBlank()) {
                viewModel.resetForMode(initialMode, initialDate)
            } else {
                viewModel.resetForMode(initialMode)
            }
            hasInitialized = true
        }
    }

    LaunchedEffect(state.step) {
        if (state.step == AddMealStep.SAVED) {
            onNavigateBack()
        }
    }

    var selectedPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var isBarcodeScannerOpen by rememberSaveable { mutableStateOf(false) }
    var cameraPermissionDeniedForScanner by rememberSaveable { mutableStateOf(false) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (success && file != null) {
            coroutineScope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching { file.readBytes() }.getOrNull().also { file.delete() }
                }
                if (bytes != null && bytes.isNotEmpty()) {
                    selectedPhotoBytes = bytes
                    viewModel.clearError()
                }
            }
        } else {
            file?.delete()
        }
    }

    val launchCameraCapture: () -> Unit = {
        val (uri, file) = LocalImageLoader.createCameraCaptureTarget(context)
        pendingCameraFile = file
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionForPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        }
    }

    val pickPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val bytes = LocalImageLoader.readUriBytes(context, uri)
                if (bytes != null && bytes.isNotEmpty()) {
                    selectedPhotoBytes = bytes
                    viewModel.clearError()
                }
            }
        }
    }

    val cameraPermissionForScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionDeniedForScanner = !granted
        isBarcodeScannerOpen = granted
    }

    val requestOpenBarcodeScanner: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            cameraPermissionDeniedForScanner = false
            isBarcodeScannerOpen = true
        } else {
            cameraPermissionForScannerLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val requestTakePhoto: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionForPhotoLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val isEditFlow = state.isEditingExistingMeal || !editMealId.isNullOrBlank()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    val titleRes = when {
                        isEditFlow -> R.string.edit_meal_title
                        state.step == AddMealStep.CONFIRMATION -> R.string.add_meal_confirm_title
                        else -> R.string.add_meal_title
                    }
                    Text(text = stringResource(titleRes))
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (isEditFlow) {
                                onNavigateBack()
                            } else if (state.step == AddMealStep.CONFIRMATION) {
                                viewModel.backToInput()
                            } else {
                                onNavigateBack()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            isEditFlow && (state.isLoadingExistingMeal || (!hasInitialized && state.draft == null)) -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            isEditFlow && state.draft == null && state.step != AddMealStep.SAVED -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.edit_meal_not_found),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(onClick = onNavigateBack) {
                            Text(stringResource(R.string.action_back))
                        }
                    }
                }
            }

            state.step == AddMealStep.INPUT && !isEditFlow -> {
                AddMealInputStep(
                    state = state,
                    selectedPhotoBytes = selectedPhotoBytes,
                    isBarcodeScannerOpen = isBarcodeScannerOpen,
                    cameraPermissionDeniedForScanner = cameraPermissionDeniedForScanner,
                    onSelectMode = { mode ->
                        isBarcodeScannerOpen = false
                        viewModel.selectMode(mode)
                    },
                    onSelectMealType = viewModel::selectMealType,
                    onTakePhotoClick = requestTakePhoto,
                    onPickGalleryClick = {
                        pickPhotoLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onPhotoCommentChange = viewModel::updatePhotoComment,
                    onAnalyzePhotoClick = {
                        selectedPhotoBytes?.let { bytes -> viewModel.analyzePhoto(bytes) }
                    },
                    onTextInputChange = viewModel::updateTextInput,
                    onAnalyzeTextClick = { viewModel.analyzeText() },
                    onToggleBarcodeScanner = {
                        if (isBarcodeScannerOpen) {
                            isBarcodeScannerOpen = false
                        } else {
                            requestOpenBarcodeScanner()
                        }
                    },
                    onBarcodeDetected = { detectedCode ->
                        isBarcodeScannerOpen = false
                        viewModel.lookupBarcode(barcodeOverride = detectedCode)
                    },
                    onBarcodeInputChange = viewModel::updateBarcodeInput,
                    onBarcodeWeightChange = viewModel::updateBarcodeWeightGrams,
                    onLookupBarcodeClick = { viewModel.lookupBarcode() },
                    onSaveManualBarcodeProduct = { name, brand, kcal, p, f, c ->
                        viewModel.saveManualBarcodeProduct(
                            barcode = state.barcodeInput,
                            productName = name,
                            brand = brand,
                            kcalPer100g = kcal,
                            proteinPer100g = p,
                            fatPer100g = f,
                            carbsPer100g = c,
                        )
                    },
                    onStartManualDraft = { viewModel.startManualDraft() },
                    onOpenSettings = onOpenSettings,
                    onRetry = {
                        when (state.selectedMode) {
                            MealInputSource.PHOTO_AI -> selectedPhotoBytes?.let { viewModel.analyzePhoto(it) }
                            MealInputSource.TEXT_AI -> viewModel.analyzeText()
                            MealInputSource.BARCODE -> viewModel.lookupBarcode()
                            MealInputSource.MANUAL -> viewModel.startManualDraft()
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding(),
                )
            }

            state.step == AddMealStep.CONFIRMATION -> {
                val draft = state.draft
                if (draft != null) {
                    AddMealConfirmationStep(
                        draft = draft,
                        isEditingExistingMeal = isEditFlow,
                        portionMultiplier = state.portionMultiplier,
                        totalGrams = state.totalGrams,
                        isSaving = state.isSaving,
                        error = state.error,
                        onSelectMealType = viewModel::selectMealType,
                        onPortionMultiplierChange = viewModel::applyPortionMultiplier,
                        onAddPortion = viewModel::addPortion,
                        onTotalGramsChange = viewModel::updateTotalGrams,
                        onUpdateFields = { name, kcal, p, f, c ->
                            viewModel.updateDraftFields(
                                dishName = name,
                                totalCalories = kcal,
                                proteinGrams = p,
                                fatGrams = f,
                                carbsGrams = c,
                            )
                        },
                        onAddIngredient = viewModel::addIngredient,
                        onUpdateIngredient = viewModel::updateIngredient,
                        onUpdateIngredientGrams = viewModel::updateIngredientGrams,
                        onRemoveIngredient = viewModel::removeIngredient,
                        onSaveClick = { viewModel.saveCurrentDraft() },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                            .imePadding(),
                    )
                }
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun AddMealInputStep(
    state: AddMealUiState,
    selectedPhotoBytes: ByteArray?,
    isBarcodeScannerOpen: Boolean,
    cameraPermissionDeniedForScanner: Boolean,
    onSelectMode: (MealInputSource) -> Unit,
    onSelectMealType: (MealType) -> Unit,
    onTakePhotoClick: () -> Unit,
    onPickGalleryClick: () -> Unit,
    onPhotoCommentChange: (String) -> Unit,
    onAnalyzePhotoClick: () -> Unit,
    onTextInputChange: (String) -> Unit,
    onAnalyzeTextClick: () -> Unit,
    onToggleBarcodeScanner: () -> Unit,
    onBarcodeDetected: (String) -> Unit,
    onBarcodeInputChange: (String) -> Unit,
    onBarcodeWeightChange: (Int) -> Unit,
    onLookupBarcodeClick: () -> Unit,
    onSaveManualBarcodeProduct: (String, String?, Int, Double, Double, Double) -> Unit,
    onStartManualDraft: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "mode_selector") {
            InputModeSelectorRow(
                selectedMode = state.selectedMode,
                onSelectMode = onSelectMode,
            )
        }

        item(key = "meal_type_selector") {
            MealTypeSelectorRow(
                selectedMealType = state.selectedMealType,
                onSelectMealType = onSelectMealType,
            )
        }

        item(key = "mode_body") {
            when (state.selectedMode) {
                MealInputSource.PHOTO_AI -> {
                    PhotoAiInputSection(
                        selectedPhotoBytes = selectedPhotoBytes,
                        comment = state.photoComment,
                        isAnalyzing = state.isAnalyzing,
                        visionWarning = state.visionNotSupportedWarning,
                        onTakePhotoClick = onTakePhotoClick,
                        onPickGalleryClick = onPickGalleryClick,
                        onCommentChange = onPhotoCommentChange,
                        onAnalyzeClick = onAnalyzePhotoClick,
                        onSwitchToTextClick = { onSelectMode(MealInputSource.TEXT_AI) },
                        onOpenSettings = onOpenSettings,
                    )
                }

                MealInputSource.TEXT_AI -> {
                    TextAiInputSection(
                        textInput = state.textInput,
                        isAnalyzing = state.isAnalyzing,
                        onTextChange = onTextInputChange,
                        onAnalyzeClick = onAnalyzeTextClick,
                    )
                }

                MealInputSource.BARCODE -> {
                    BarcodeInputSection(
                        barcode = state.barcodeInput,
                        weightGrams = state.barcodeWeightGrams,
                        isLookingUp = state.isAnalyzing,
                        isScannerOpen = isBarcodeScannerOpen,
                        cameraPermissionDenied = cameraPermissionDeniedForScanner,
                        showManualProductForm = state.error is PresentationAiError.BarcodeNotFound,
                        onToggleScanner = onToggleBarcodeScanner,
                        onBarcodeDetected = onBarcodeDetected,
                        onBarcodeChange = onBarcodeInputChange,
                        onWeightChange = onBarcodeWeightChange,
                        onLookupClick = onLookupBarcodeClick,
                        onSaveManualProduct = onSaveManualBarcodeProduct,
                    )
                }

                MealInputSource.MANUAL -> {
                    ManualInputLauncherCard(onStartManualDraft = onStartManualDraft)
                }
            }
        }

        if (state.isAnalyzing) {
            item(key = "analyzing_status") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                        )
                        Text(
                            text = if (state.selectedMode == MealInputSource.BARCODE) {
                                stringResource(R.string.add_meal_looking_up_barcode)
                            } else {
                                stringResource(R.string.add_meal_analyzing)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        val visibleError = state.error
        if (visibleError != null && visibleError !is PresentationAiError.VisionNotSupported) {
            item(key = "input_error") {
                InputErrorBanner(
                    error = visibleError,
                    onOpenSettings = onOpenSettings,
                    onRetry = onRetry,
                )
            }
        }
    }
}

@Composable
private fun InputModeSelectorRow(
    selectedMode: MealInputSource,
    onSelectMode: (MealInputSource) -> Unit,
) {
    val modes = listOf(
        Triple(MealInputSource.PHOTO_AI, R.string.add_meal_mode_photo, Icons.Rounded.CameraAlt),
        Triple(MealInputSource.TEXT_AI, R.string.add_meal_mode_text, Icons.Rounded.EditNote),
        Triple(MealInputSource.BARCODE, R.string.add_meal_mode_barcode, Icons.Rounded.QrCodeScanner),
        Triple(MealInputSource.MANUAL, R.string.add_meal_mode_manual, Icons.Rounded.Tune),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        modes.forEach { (mode, labelRes, icon) ->
            FilterChip(
                selected = mode == selectedMode,
                onClick = { onSelectMode(mode) },
                leadingIcon = {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text(stringResource(labelRes)) },
            )
        }
    }
}

@Composable
private fun MealTypeSelectorRow(
    selectedMealType: MealType,
    onSelectMealType: (MealType) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MealType.entries.forEach { mealType ->
            FilterChip(
                selected = mealType == selectedMealType,
                onClick = { onSelectMealType(mealType) },
                label = {
                    Text(
                        text = when (mealType) {
                            MealType.BREAKFAST -> stringResource(R.string.meal_type_breakfast)
                            MealType.LUNCH -> stringResource(R.string.meal_type_lunch)
                            MealType.DINNER -> stringResource(R.string.meal_type_dinner)
                            MealType.SNACK -> stringResource(R.string.meal_type_snack)
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun PhotoAiInputSection(
    selectedPhotoBytes: ByteArray?,
    comment: String,
    isAnalyzing: Boolean,
    visionWarning: PresentationAiError.VisionNotSupported?,
    onTakePhotoClick: () -> Unit,
    onPickGalleryClick: () -> Unit,
    onCommentChange: (String) -> Unit,
    onAnalyzeClick: () -> Unit,
    onSwitchToTextClick: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val semantic = NutriKeyThemeExtras.semanticColors
    val previewBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = selectedPhotoBytes) {
        value = selectedPhotoBytes?.let { bytes ->
            LocalImageLoader.decodeBytesToBitmap(bytes, maxDimensionPx = 768)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (visionWarning != null) {
            Surface(
                color = semantic.warningContainer,
                shape = RoundedCornerShape(18.dp),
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
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = semantic.onWarningContainer,
                        )
                        Text(
                            text = stringResource(R.string.add_meal_vision_unsupported_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = semantic.onWarningContainer,
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.add_meal_vision_unsupported_body,
                            visionWarning.provider.name,
                            visionWarning.modelId,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = semantic.onWarningContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onSwitchToTextClick) {
                            Text(stringResource(R.string.add_meal_switch_to_text))
                        }
                        OutlinedButton(onClick = onOpenSettings) {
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

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = onTakePhotoClick,
                        enabled = !isAnalyzing && visionWarning == null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.add_meal_photo_take))
                    }
                    OutlinedButton(
                        onClick = onPickGalleryClick,
                        enabled = !isAnalyzing && visionWarning == null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.add_meal_photo_gallery))
                    }
                }

                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap!!,
                        contentDescription = stringResource(R.string.add_meal_photo_selected),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    Text(
                        text = stringResource(R.string.add_meal_photo_selected),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                OutlinedTextField(
                    value = comment,
                    onValueChange = onCommentChange,
                    label = { Text(stringResource(R.string.add_meal_photo_comment_label)) },
                    placeholder = { Text(stringResource(R.string.add_meal_photo_comment_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !isAnalyzing && visionWarning == null,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = onAnalyzeClick,
                    enabled = selectedPhotoBytes != null && !isAnalyzing && visionWarning == null,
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
                    Text(stringResource(R.string.add_meal_analyze_photo))
                }
            }
        }
    }
}

@Composable
private fun TextAiInputSection(
    textInput: String,
    isAnalyzing: Boolean,
    onTextChange: (String) -> Unit,
    onAnalyzeClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = textInput,
                onValueChange = onTextChange,
                label = { Text(stringResource(R.string.add_meal_text_label)) },
                placeholder = { Text(stringResource(R.string.add_meal_text_hint)) },
                minLines = 4,
                maxLines = 6,
                enabled = !isAnalyzing,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onAnalyzeClick,
                enabled = textInput.trim().isNotEmpty() && !isAnalyzing,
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
                Text(stringResource(R.string.add_meal_analyze_text))
            }
        }
    }
}

@Composable
private fun BarcodeInputSection(
    barcode: String,
    weightGrams: Int,
    isLookingUp: Boolean,
    isScannerOpen: Boolean,
    cameraPermissionDenied: Boolean,
    showManualProductForm: Boolean,
    onToggleScanner: () -> Unit,
    onBarcodeDetected: (String) -> Unit,
    onBarcodeChange: (String) -> Unit,
    onWeightChange: (Int) -> Unit,
    onLookupClick: () -> Unit,
    onSaveManualProduct: (String, String?, Int, Double, Double, Double) -> Unit,
) {
    var weightText by rememberSaveable { mutableStateOf(weightGrams.toString()) }
    LaunchedEffect(weightGrams) {
        if (weightText.toIntOrNull() != weightGrams) {
            weightText = weightGrams.toString()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = onToggleScanner,
                    enabled = !isLookingUp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isScannerOpen) {
                            stringResource(R.string.add_meal_barcode_stop_camera)
                        } else {
                            stringResource(R.string.add_meal_barcode_start_camera)
                        },
                    )
                }

                if (cameraPermissionDenied) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.add_meal_barcode_camera_permission),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            TextButton(onClick = onToggleScanner) {
                                Text(stringResource(R.string.add_meal_barcode_grant_camera))
                            }
                        }
                    }
                }

                if (isScannerOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.add_meal_barcode_scan_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        BarcodeScannerView(
                            onBarcodeDetected = onBarcodeDetected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp)
                                .clip(RoundedCornerShape(16.dp)),
                        )
                    }
                }

                OutlinedTextField(
                    value = barcode,
                    onValueChange = { raw -> onBarcodeChange(raw.filter { it.isDigit() }.take(14)) },
                    label = { Text(stringResource(R.string.add_meal_barcode_label)) },
                    singleLine = true,
                    enabled = !isLookingUp,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = weightText,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(4)
                        weightText = cleaned
                        cleaned.toIntOrNull()?.takeIf { it > 0 }?.let(onWeightChange)
                    },
                    label = { Text(stringResource(R.string.add_meal_barcode_weight_label)) },
                    singleLine = true,
                    enabled = !isLookingUp,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = onLookupClick,
                    enabled = barcode.trim().length >= 8 && !isLookingUp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.add_meal_barcode_lookup))
                }
            }
        }

        if (showManualProductForm) {
            ManualBarcodeProductCard(
                isSaving = isLookingUp,
                onSaveManualProduct = onSaveManualProduct,
            )
        }
    }
}

@Composable
private fun ManualBarcodeProductCard(
    isSaving: Boolean,
    onSaveManualProduct: (String, String?, Int, Double, Double, Double) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var brand by rememberSaveable { mutableStateOf("") }
    var kcalText by rememberSaveable { mutableStateOf("") }
    var proteinText by rememberSaveable { mutableStateOf("") }
    var fatText by rememberSaveable { mutableStateOf("") }
    var carbsText by rememberSaveable { mutableStateOf("") }

    val parsedKcal = kcalText.toIntOrNull()
    val parsedProtein = parseDecimal(proteinText)
    val parsedFat = parseDecimal(fatText)
    val parsedCarbs = parseDecimal(carbsText)
    val canSave = name.trim().isNotEmpty() &&
        parsedKcal != null &&
        parsedProtein != null &&
        parsedFat != null &&
        parsedCarbs != null &&
        !isSaving

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.add_meal_barcode_manual_title),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.add_meal_barcode_product_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = brand,
                onValueChange = { brand = it },
                label = { Text(stringResource(R.string.add_meal_barcode_brand)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = kcalText,
                    onValueChange = { kcalText = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text(stringResource(R.string.add_meal_barcode_kcal_100g)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = proteinText,
                    onValueChange = { proteinText = filterDecimal(it) },
                    label = { Text(stringResource(R.string.add_meal_barcode_protein_100g)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = fatText,
                    onValueChange = { fatText = filterDecimal(it) },
                    label = { Text(stringResource(R.string.add_meal_barcode_fat_100g)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = carbsText,
                    onValueChange = { carbsText = filterDecimal(it) },
                    label = { Text(stringResource(R.string.add_meal_barcode_carbs_100g)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = {
                    if (canSave) {
                        onSaveManualProduct(
                            name.trim(),
                            brand.trim().takeIf { it.isNotEmpty() },
                            parsedKcal,
                            parsedProtein,
                            parsedFat,
                            parsedCarbs,
                        )
                    }
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.add_meal_barcode_save_product))
            }
        }
    }
}

@Composable
private fun ManualInputLauncherCard(
    onStartManualDraft: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.add_meal_manual_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onStartManualDraft,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.add_meal_manual_start))
            }
        }
    }
}

@Composable
private fun InputErrorBanner(
    error: PresentationAiError,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
) {
    val showSettingsAction = error is PresentationAiError.MissingApiKey ||
        error is PresentationAiError.InvalidApiKey
    val showRetryAction = error is PresentationAiError.NetworkUnavailable ||
        error is PresentationAiError.Timeout ||
        error is PresentationAiError.ProviderServerError ||
        error is PresentationAiError.InvalidAiResponse

    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = error.toLocalizedMessage(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (showSettingsAction || showRetryAction) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showSettingsAction) {
                        Button(onClick = onOpenSettings) {
                            Text(stringResource(R.string.action_open_settings))
                        }
                    }
                    if (showRetryAction) {
                        OutlinedButton(onClick = onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMealConfirmationStep(
    draft: MealDraft,
    isEditingExistingMeal: Boolean,
    portionMultiplier: Double,
    totalGrams: Int?,
    isSaving: Boolean,
    error: PresentationAiError?,
    onSelectMealType: (MealType) -> Unit,
    onPortionMultiplierChange: (Double) -> Unit,
    onAddPortion: (Double) -> Unit,
    onTotalGramsChange: (Int) -> Unit,
    onUpdateFields: (String?, Int?, Double?, Double?, Double?) -> Unit,
    onAddIngredient: (MealIngredientDraft) -> Unit,
    onUpdateIngredient: (Int, MealIngredientDraft) -> Unit,
    onUpdateIngredientGrams: (Int, Int) -> Unit,
    onRemoveIngredient: (Int) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dishNameText by remember { mutableStateOf(draft.dishName) }
    var caloriesText by remember { mutableStateOf(draft.totalCalories.toString()) }
    var proteinText by remember { mutableStateOf(formatMacroValue(draft.proteinGrams)) }
    var fatText by remember { mutableStateOf(formatMacroValue(draft.fatGrams)) }
    var carbsText by remember { mutableStateOf(formatMacroValue(draft.carbsGrams)) }
    var showAddIngredientDialog by rememberSaveable { mutableStateOf(false) }
    var editingIngredientIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    LaunchedEffect(draft.dishName) {
        if (dishNameText != draft.dishName) dishNameText = draft.dishName
    }
    LaunchedEffect(draft.totalCalories) {
        if (caloriesText.toIntOrNull() != draft.totalCalories) {
            caloriesText = draft.totalCalories.toString()
        }
    }
    LaunchedEffect(draft.proteinGrams) {
        if (parseDecimal(proteinText) != draft.proteinGrams) {
            proteinText = formatMacroValue(draft.proteinGrams)
        }
    }
    LaunchedEffect(draft.fatGrams) {
        if (parseDecimal(fatText) != draft.fatGrams) {
            fatText = formatMacroValue(draft.fatGrams)
        }
    }
    LaunchedEffect(draft.carbsGrams) {
        if (parseDecimal(carbsText) != draft.carbsGrams) {
            carbsText = formatMacroValue(draft.carbsGrams)
        }
    }

    val draftPhotoFromBytes by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = draft.compressedJpegBytes,
    ) {
        value = draft.compressedJpegBytes?.let { bytes ->
            LocalImageLoader.decodeBytesToBitmap(bytes, maxDimensionPx = 768)
        }
    }
    val persistedPhoto = rememberMealPhotoBitmap(relativePath = draft.existingPhotoLocalPath)
    val displayPhoto = draftPhotoFromBytes ?: persistedPhoto

    if (showAddIngredientDialog) {
        IngredientEditorDialog(
            existing = null,
            onDismiss = { showAddIngredientDialog = false },
            onConfirm = { ingredient ->
                onAddIngredient(ingredient)
                showAddIngredientDialog = false
            },
        )
    }

    editingIngredientIndex?.let { targetIndex ->
        val existingIngredient = draft.ingredients.getOrNull(targetIndex)
        if (existingIngredient != null) {
            IngredientEditorDialog(
                existing = existingIngredient,
                onDismiss = { editingIngredientIndex = null },
                onConfirm = { updated ->
                    onUpdateIngredient(targetIndex, updated)
                    editingIngredientIndex = null
                },
            )
        } else {
            editingIngredientIndex = null
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (displayPhoto != null) {
            item(key = "draft_photo") {
                Image(
                    bitmap = displayPhoto,
                    contentDescription = draft.dishName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(20.dp)),
                )
            }
        }

        if (draft.confidenceScore != null || !draft.aiNotes.isNullOrBlank()) {
            item(key = "ai_meta") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        draft.confidenceScore?.let { confidence ->
                            val percent = (confidence * 100.0).roundToInt().coerceIn(0, 100)
                            Text(
                                text = stringResource(R.string.add_meal_ai_confidence, percent),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (!draft.aiNotes.isNullOrBlank()) {
                            Text(
                                text = draft.aiNotes.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
        }

        item(key = "confirm_meal_type") {
            MealTypeSelectorRow(
                selectedMealType = draft.mealType,
                onSelectMealType = onSelectMealType,
            )
        }

        item(key = "portion_scaling") {
            PortionScalingCard(
                multiplier = portionMultiplier,
                totalGrams = totalGrams,
                onMultiplierChange = onPortionMultiplierChange,
                onAddPortion = onAddPortion,
                onTotalGramsChange = onTotalGramsChange,
            )
        }

        item(key = "nutrition_fields") {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = dishNameText,
                        onValueChange = { value ->
                            dishNameText = value
                            onUpdateFields(value, null, null, null, null)
                        },
                        label = { Text(stringResource(R.string.add_meal_dish_name_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = caloriesText,
                        onValueChange = { raw ->
                            val cleaned = raw.filter { it.isDigit() }.take(5)
                            caloriesText = cleaned
                            cleaned.toIntOrNull()?.let { kcal ->
                                onUpdateFields(null, kcal, null, null, null)
                            }
                        },
                        label = { Text(stringResource(R.string.add_meal_calories_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = proteinText,
                            onValueChange = { raw ->
                                proteinText = filterDecimal(raw)
                                parseDecimal(proteinText)?.let { value ->
                                    onUpdateFields(null, null, value, null, null)
                                }
                            },
                            label = { Text(stringResource(R.string.add_meal_protein_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = fatText,
                            onValueChange = { raw ->
                                fatText = filterDecimal(raw)
                                parseDecimal(fatText)?.let { value ->
                                    onUpdateFields(null, null, null, value, null)
                                }
                            },
                            label = { Text(stringResource(R.string.add_meal_fat_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = carbsText,
                            onValueChange = { raw ->
                                carbsText = filterDecimal(raw)
                                parseDecimal(carbsText)?.let { value ->
                                    onUpdateFields(null, null, null, null, value)
                                }
                            },
                            label = { Text(stringResource(R.string.add_meal_carbs_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item(key = "ingredients_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.add_meal_ingredients_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = { showAddIngredientDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.add_meal_add_ingredient))
                }
            }
        }

        itemsIndexed(
            items = draft.ingredients,
            key = { index, item -> item.id ?: "ingredient_$index" },
        ) { index, ingredient ->
            IngredientRowCard(
                ingredient = ingredient,
                onGramsChange = { newGrams -> onUpdateIngredientGrams(index, newGrams) },
                onEditClick = { editingIngredientIndex = index },
                onRemove = { onRemoveIngredient(index) },
            )
        }

        if (error != null) {
            item(key = "confirm_error") {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error.toLocalizedMessage(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        item(key = "save_meal_cta") {
            Button(
                onClick = onSaveClick,
                enabled = !isSaving && dishNameText.trim().isNotEmpty(),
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
                        text = stringResource(
                            if (isEditingExistingMeal) {
                                R.string.edit_meal_save_button
                            } else {
                                R.string.add_meal_save_button
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun PortionScalingCard(
    multiplier: Double,
    totalGrams: Int?,
    onMultiplierChange: (Double) -> Unit,
    onAddPortion: (Double) -> Unit,
    onTotalGramsChange: (Int) -> Unit,
) {
    val presets = listOf(0.5, 1.0, 1.5, 2.0)
    val formattedMultiplier = String.format(Locale.US, "%.2f", multiplier)
        .trimEnd('0')
        .trimEnd('.')

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.add_meal_portion_scale_title, formattedMultiplier),
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { preset ->
                    FilterChip(
                        selected = kotlin.math.abs(multiplier - preset) < 0.01,
                        onClick = { onMultiplierChange(preset) },
                        label = { Text("${formatMacroValue(preset)}x") },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = { onAddPortion(0.5) },
                    enabled = multiplier < AddMealViewModel.MAX_PORTION_MULTIPLIER,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.add_meal_portion_add_half),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalButton(
                    onClick = { onAddPortion(1.0) },
                    enabled = multiplier < AddMealViewModel.MAX_PORTION_MULTIPLIER,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.add_meal_portion_add_one),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Slider(
                value = multiplier.toFloat().coerceIn(0.25f, 3.0f),
                onValueChange = { value ->
                    val snapped = ((value * 4f).roundToInt() / 4.0).coerceIn(0.25, 3.0)
                    onMultiplierChange(snapped)
                },
                valueRange = 0.25f..3.0f,
                steps = 10,
            )

            if (totalGrams != null) {
                var totalWeightText by remember { mutableStateOf(totalGrams.toString()) }
                LaunchedEffect(totalGrams) {
                    if (totalWeightText.toIntOrNull() != totalGrams) {
                        totalWeightText = totalGrams.toString()
                    }
                }
                OutlinedTextField(
                    value = totalWeightText,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(5)
                        totalWeightText = cleaned
                        cleaned.toIntOrNull()?.takeIf { it > 0 }?.let(onTotalGramsChange)
                    },
                    label = { Text(stringResource(R.string.add_meal_total_weight_label)) },
                    suffix = { Text(stringResource(R.string.unit_g)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun IngredientRowCard(
    ingredient: MealIngredientDraft,
    onGramsChange: (Int) -> Unit,
    onEditClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val unitG = stringResource(R.string.unit_g)
    val unitKcal = stringResource(R.string.unit_kcal)
    var gramsText by remember { mutableStateOf(ingredient.weightGrams.toString()) }

    LaunchedEffect(ingredient.weightGrams) {
        val isClearedZero = gramsText.isEmpty() && ingredient.weightGrams == 0
        if (!isClearedZero && gramsText.toIntOrNull() != ingredient.weightGrams) {
            gramsText = ingredient.weightGrams.toString()
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = ingredient.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            R.string.add_meal_ingredient_macros,
                            ingredient.calories,
                            unitKcal,
                            formatMacroValue(ingredient.proteinGrams),
                            formatMacroValue(ingredient.fatGrams),
                            formatMacroValue(ingredient.carbsGrams),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedTextField(
                    value = gramsText,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() }.take(4)
                        gramsText = cleaned
                        onGramsChange(cleaned.toIntOrNull() ?: 0)
                    },
                    suffix = { Text(unitG) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(88.dp),
                )
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.action_edit),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}

@Composable
private fun IngredientEditorDialog(
    existing: MealIngredientDraft?,
    onDismiss: () -> Unit,
    onConfirm: (MealIngredientDraft) -> Unit,
) {
    var name by rememberSaveable(existing?.id, existing?.name) {
        mutableStateOf(existing?.name.orEmpty())
    }
    var weightText by rememberSaveable(existing?.id, existing?.weightGrams) {
        mutableStateOf(existing?.weightGrams?.toString() ?: "100")
    }
    var kcalText by rememberSaveable(existing?.id, existing?.calories) {
        mutableStateOf(existing?.calories?.toString().orEmpty())
    }
    var proteinText by rememberSaveable(existing?.id, existing?.proteinGrams) {
        mutableStateOf(existing?.let { formatMacroValue(it.proteinGrams) } ?: "0")
    }
    var fatText by rememberSaveable(existing?.id, existing?.fatGrams) {
        mutableStateOf(existing?.let { formatMacroValue(it.fatGrams) } ?: "0")
    }
    var carbsText by rememberSaveable(existing?.id, existing?.carbsGrams) {
        mutableStateOf(existing?.let { formatMacroValue(it.carbsGrams) } ?: "0")
    }

    val canSave = name.trim().isNotEmpty() &&
        (weightText.toIntOrNull() ?: 0) >= 0 &&
        kcalText.toIntOrNull() != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (existing != null) {
                        R.string.add_meal_edit_ingredient
                    } else {
                        R.string.add_meal_add_ingredient
                    },
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.add_meal_ingredient_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.add_meal_ingredient_weight)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = kcalText,
                        onValueChange = { kcalText = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text(stringResource(R.string.add_meal_calories_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = proteinText,
                        onValueChange = { proteinText = filterDecimal(it) },
                        label = { Text(stringResource(R.string.add_meal_protein_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = fatText,
                        onValueChange = { fatText = filterDecimal(it) },
                        label = { Text(stringResource(R.string.add_meal_fat_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = carbsText,
                        onValueChange = { carbsText = filterDecimal(it) },
                        label = { Text(stringResource(R.string.add_meal_carbs_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onConfirm(
                        MealIngredientDraft(
                            id = existing?.id,
                            name = name.trim(),
                            weightGrams = (weightText.toIntOrNull() ?: 0).coerceAtLeast(0),
                            calories = (kcalText.toIntOrNull() ?: 0).coerceAtLeast(0),
                            proteinGrams = (parseDecimal(proteinText) ?: 0.0).coerceAtLeast(0.0),
                            fatGrams = (parseDecimal(fatText) ?: 0.0).coerceAtLeast(0.0),
                            carbsGrams = (parseDecimal(carbsText) ?: 0.0).coerceAtLeast(0.0),
                        ),
                    )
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

private fun filterDecimal(raw: String): String {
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

private fun parseDecimal(raw: String): Double? =
    raw.trim().replace(',', '.').toDoubleOrNull()

private fun formatMacroValue(value: Double): String =
    if (value % 1.0 == 0.0) {
        value.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
