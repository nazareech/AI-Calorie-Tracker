import Shared
import SwiftUI
import UIKit

private enum AddMealCameraSheet: String, Identifiable {
    case photoCamera
    case barcodeScanner

    var id: String { rawValue }
}

struct AddMealView: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss
    @StateObject private var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    @State private var selectedPhotoData: Data?
    @State private var selectedPreviewImage: UIImage?
    @State private var activeCameraSheet: AddMealCameraSheet?
    @State private var showCameraPermissionAlert = false

    private let openedInEditMode: Bool

    init(
        initialMode: MealInputSource = .photoAi,
        initialDate: String? = nil,
        editingMealId: String? = nil,
        editingMeal: MealEntry? = nil
    ) {
        self.openedInEditMode = editingMealId != nil || editingMeal != nil
        let vm = KoinHelper.shared.createAddMealViewModel()
        if let editingMealId {
            _ = vm.openForEdit(mealId: editingMealId)
        } else if let editingMeal {
            vm.openExistingMealForEditing(meal: editingMeal)
        } else {
            let targetDate = initialDate ?? vm.uiState.value.selectedDate
            vm.resetForMode(mode: initialMode, date: targetDate)
        }
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: AddMealUiState { host.state }
    private var isEditMode: Bool { openedInEditMode || state.isEditingExistingMeal }

    private var navigationTitleText: String {
        if isEditMode {
            return AppLocaleSupport.localizedString("add_meal_edit_title", language: language)
        }
        switch state.step {
        case .input:
            return AppLocaleSupport.localizedString("add_meal_title", language: language)
        case .confirmation, .saved:
            return AppLocaleSupport.localizedString("add_meal_confirm_title", language: language)
        }
    }

    var body: some View {
        NavigationStack {
            Group {
                if state.step == .saved {
                    savedPlaceholderView
                } else if state.isLoadingExistingMeal || (isEditMode && state.draft == nil && state.error == nil) {
                    loadingExistingMealView
                } else if isEditMode {
                    if let draft = state.draft {
                        MealConfirmationView(
                            host: host,
                            draft: draft,
                            canReturnToInput: false
                        )
                    } else {
                        mealNotFoundView
                    }
                } else {
                    switch state.step {
                    case .input:
                        AddMealInputContainerView(
                            host: host,
                            selectedImageData: $selectedPhotoData,
                            selectedPreviewImage: $selectedPreviewImage,
                            onRequestCamera: requestCameraCapture,
                            onRequestBarcodeScanner: requestBarcodeScanner
                        )
                    case .confirmation:
                        if let draft = state.draft {
                            MealConfirmationView(
                                host: host,
                                draft: draft,
                                canReturnToInput: true
                            )
                        } else {
                            AddMealInputContainerView(
                                host: host,
                                selectedImageData: $selectedPhotoData,
                                selectedPreviewImage: $selectedPreviewImage,
                                onRequestCamera: requestCameraCapture,
                                onRequestBarcodeScanner: requestBarcodeScanner
                            )
                        }
                    case .saved:
                        savedPlaceholderView
                    }
                }
            }
            .navigationTitle(navigationTitleText)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if state.step == .confirmation && !isEditMode {
                        Button(AppLocaleSupport.localizedString("action_back", language: language)) {
                            KeyboardDismiss.dismiss()
                            host.viewModel.backToInput()
                        }
                    } else {
                        Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
                            KeyboardDismiss.dismiss()
                            dismiss()
                        }
                    }
                }
            }
            .onChange(of: state.step) { newStep in
                if newStep == .saved {
                    dismiss()
                }
            }
        }
        .fullScreenCover(item: $activeCameraSheet) { sheet in
            switch sheet {
            case .photoCamera:
                CameraImagePicker(
                    onImageCaptured: { capturedData, uprightImage in
                        selectedPhotoData = capturedData
                        selectedPreviewImage = uprightImage
                        activeCameraSheet = nil
                    },
                    onCancel: {
                        activeCameraSheet = nil
                    }
                )
                .ignoresSafeArea()
            case .barcodeScanner:
                BarcodeScannerSheet(mode: .barcode) { scannedCode in
                    host.viewModel.updateBarcodeInput(barcode: scannedCode)
                    _ = host.viewModel.lookupBarcode(
                        barcodeOverride: scannedCode,
                        weightGramsOverride: KotlinInt(value: state.barcodeWeightGrams),
                        forceRefresh: false
                    )
                }
                .environment(\.appLanguage, language)
                .environment(\.locale, AppLocaleSupport.locale(for: language))
            }
        }
        .alert(
            AppLocaleSupport.localizedString("camera_permission_denied_title", language: language),
            isPresented: $showCameraPermissionAlert
        ) {
            Button(AppLocaleSupport.localizedString("camera_permission_open_settings", language: language)) {
                CameraPermissionHelper.openAppSettings()
            }
            Button(AppLocaleSupport.localizedString("action_cancel", language: language), role: .cancel) {}
        } message: {
            Text(AppLocaleSupport.localizedString("camera_permission_denied_message", language: language))
        }
    }

    private func requestCameraCapture() {
        guard CameraImagePicker.isCameraAvailable else { return }
        KeyboardDismiss.dismiss()
        Task { @MainActor in
            let status = await CameraPermissionHelper.requestAccessIfNeeded()
            guard status == .authorized else {
                showCameraPermissionAlert = true
                return
            }
            await Task.yield()
            activeCameraSheet = .photoCamera
        }
    }

    private func requestBarcodeScanner() {
        guard BarcodeScannerRepresentable.isScannerSupported else { return }
        KeyboardDismiss.dismiss()
        Task { @MainActor in
            let status = await CameraPermissionHelper.requestAccessIfNeeded()
            guard status == .authorized else {
                showCameraPermissionAlert = true
                return
            }
            await Task.yield()
            activeCameraSheet = .barcodeScanner
        }
    }

    private var loadingExistingMealView: some View {
        VStack(spacing: 12) {
            ProgressView()
                .controlSize(.large)
            Text(AppLocaleSupport.localizedString("edit_meal_loading", language: language))
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }

    private var mealNotFoundView: some View {
        VStack(spacing: 14) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 40))
                .foregroundStyle(.orange)
            Text(AppLocaleSupport.localizedString("edit_meal_not_found", language: language))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 28)
            Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
                dismiss()
            }
            .buttonStyle(.borderedProminent)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }

    private var savedPlaceholderView: some View {
        VStack(spacing: 12) {
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 48))
                .foregroundStyle(.green)
            Text(AppLocaleSupport.localizedString("add_meal_saved", language: language))
                .font(.headline)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }
}
