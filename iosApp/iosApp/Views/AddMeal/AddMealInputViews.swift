import PhotosUI
import Shared
import SwiftUI
import UIKit

struct AddMealInputContainerView: View {
    @Environment(\.appLanguage) private var language
    @ObservedObject var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    private var state: AddMealUiState { host.state }

    private var modeBinding: Binding<MealInputSource> {
        Binding(
            get: { state.selectedMode },
            set: { host.viewModel.selectMode(mode: $0) }
        )
    }

    private var mealTypeBinding: Binding<MealType> {
        Binding(
            get: { state.selectedMealType },
            set: { host.viewModel.selectMealType(mealType: $0) }
        )
    }

    var body: some View {
        Form {
            Section {
                Picker(
                    AppLocaleSupport.localizedString("add_meal_mode_label", language: language),
                    selection: modeBinding
                ) {
                    ForEach(MealInputSource.allCases, id: \.self) { mode in
                        Text(mode.localizedTitle(language: language)).tag(mode)
                    }
                }
                .pickerStyle(.segmented)

                Picker(
                    AppLocaleSupport.localizedString("add_meal_type_label", language: language),
                    selection: mealTypeBinding
                ) {
                    ForEach(MealType.allCases, id: \.self) { mealType in
                        Text(mealType.localizedTitle(language: language)).tag(mealType)
                    }
                }
            }

            if let error = state.error {
                Section {
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundStyle(.red)
                        Text(PresentationErrorFormatter.message(for: error, language: language))
                            .font(.subheadline)
                            .foregroundStyle(.primary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Button {
                            host.viewModel.clearError()
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.vertical, 2)
                }
            }

            switch state.selectedMode {
            case .photoAi:
                PhotoAiInputSections(host: host)
            case .textAi:
                TextAiInputSections(host: host)
            case .barcode:
                BarcodeInputSections(host: host)
            case .manual:
                ManualInputSections(host: host)
            }
        }
        .keyboardDismissSupport()
    }
}

// MARK: - 1. Photo (AI)

private struct PhotoAiInputSections: View {
    @Environment(\.appLanguage) private var language
    @ObservedObject var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var selectedImageData: Data?
    @State private var selectedPreviewImage: UIImage?
    @State private var showCameraPicker = false

    private var state: AddMealUiState { host.state }
    private var isVisionBlocked: Bool { state.visionNotSupportedWarning != nil || !state.activeProviderSupportsVision }

    private var commentBinding: Binding<String> {
        Binding(
            get: { state.photoComment },
            set: { host.viewModel.updatePhotoComment(comment: $0) }
        )
    }

    var body: some View {
        Group {
            if let visionWarning = state.visionNotSupportedWarning {
                Section {
                    VStack(alignment: .leading, spacing: 10) {
                        Label(
                            AppLocaleSupport.localizedString("add_meal_vision_blocked_title", language: language),
                            systemImage: "eye.slash.fill"
                        )
                        .font(.headline)
                        .foregroundStyle(.orange)

                        Text(PresentationErrorFormatter.message(for: visionWarning, language: language))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)

                        Button {
                            host.viewModel.selectMode(mode: .textAi)
                        } label: {
                            Label(
                                AppLocaleSupport.localizedString("add_meal_switch_to_text_ai", language: language),
                                systemImage: MealInputSource.textAi.systemImageName
                            )
                            .font(.subheadline.weight(.semibold))
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.orange)
                    }
                    .padding(.vertical, 4)
                }
            }

            if !state.activeProviderHasApiKey {
                Section {
                    Label(
                        AppLocaleSupport.localizedString("add_meal_missing_key_hint", language: language),
                        systemImage: "key.fill"
                    )
                    .font(.footnote)
                    .foregroundStyle(.orange)
                }
            }

            Section(header: Text(AppLocaleSupport.localizedString("add_meal_photo_section", language: language))) {
                if let preview = selectedPreviewImage {
                    Image(uiImage: preview)
                        .resizable()
                        .scaledToFill()
                        .frame(maxWidth: .infinity)
                        .frame(height: 210)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .listRowInsets(EdgeInsets(top: 10, leading: 16, bottom: 10, trailing: 16))
                } else {
                    VStack(spacing: 8) {
                        Image(systemName: "photo.on.rectangle.angled")
                            .font(.system(size: 36))
                            .foregroundStyle(.secondary)
                        Text(AppLocaleSupport.localizedString("add_meal_photo_empty_hint", language: language))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 20)
                }

                HStack(spacing: 10) {
                    let photoDisabled = isVisionBlocked || state.isAnalyzing
                    let cameraDisabled = !CameraImagePicker.isCameraAvailable || isVisionBlocked || state.isAnalyzing

                    PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                        Label(
                            AppLocaleSupport.localizedString("add_meal_pick_gallery", language: language),
                            systemImage: "photo.fill"
                        )
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(photoDisabled ? Color.secondary : Color.accentColor)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(
                            Color.accentColor.opacity(photoDisabled ? 0.06 : 0.14),
                            in: RoundedRectangle(cornerRadius: 8)
                        )
                        .contentShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                    .disabled(photoDisabled)

                    Button {
                        KeyboardDismiss.dismiss()
                        showCameraPicker = true
                    } label: {
                        Label(
                            AppLocaleSupport.localizedString("add_meal_take_photo", language: language),
                            systemImage: "camera.fill"
                        )
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(cameraDisabled ? Color.secondary : Color.accentColor)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(
                            Color.accentColor.opacity(cameraDisabled ? 0.06 : 0.14),
                            in: RoundedRectangle(cornerRadius: 8)
                        )
                        .contentShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                    .disabled(cameraDisabled)
                }

                if !CameraImagePicker.isCameraAvailable {
                    Text(AppLocaleSupport.localizedString("add_meal_camera_unavailable_hint", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            Section(header: Text(AppLocaleSupport.localizedString("add_meal_photo_comment_label", language: language))) {
                TextField(
                    AppLocaleSupport.localizedString("add_meal_photo_comment_placeholder", language: language),
                    text: commentBinding,
                    axis: .vertical
                )
                .lineLimit(2...4)
                .disabled(isVisionBlocked || state.isAnalyzing)
            }

            Section {
                Button {
                    guard let data = selectedImageData else { return }
                    _ = host.viewModel.analyzePhoto(
                        rawImageBytes: data.toKotlinByteArray(),
                        commentOverride: nil
                    )
                } label: {
                    HStack {
                        Spacer()
                        if state.isAnalyzing {
                            ProgressView()
                                .tint(.white)
                            Text(AppLocaleSupport.localizedString("add_meal_analyzing", language: language))
                                .font(.headline)
                        } else {
                            Label(
                                AppLocaleSupport.localizedString("add_meal_analyze_photo_button", language: language),
                                systemImage: "sparkles"
                            )
                            .font(.headline)
                        }
                        Spacer()
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.borderedProminent)
                .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                .listRowBackground(Color.clear)
                .disabled(selectedImageData == nil || isVisionBlocked || state.isAnalyzing)
            }
        }
        .onChange(of: selectedPhotoItem) { newItem in
            guard let newItem else { return }
            Task {
                if let rawData = try? await newItem.loadTransferable(type: Data.self),
                   let image = UIImage(data: rawData) {
                    let normalized = image.jpegData(compressionQuality: 0.9) ?? rawData
                    await MainActor.run {
                        selectedImageData = normalized
                        selectedPreviewImage = image
                    }
                }
            }
        }
        .fullScreenCover(isPresented: $showCameraPicker) {
            CameraImagePicker { capturedData in
                selectedImageData = capturedData
                selectedPreviewImage = UIImage(data: capturedData)
            }
            .ignoresSafeArea()
        }
    }
}

// MARK: - 2. Text (AI)

private struct TextAiInputSections: View {
    @Environment(\.appLanguage) private var language
    @ObservedObject var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    private var state: AddMealUiState { host.state }

    private var textBinding: Binding<String> {
        Binding(
            get: { state.textInput },
            set: { host.viewModel.updateTextInput(text: $0) }
        )
    }

    var body: some View {
        Group {
            if !state.activeProviderHasApiKey {
                Section {
                    Label(
                        AppLocaleSupport.localizedString("add_meal_missing_key_hint", language: language),
                        systemImage: "key.fill"
                    )
                    .font(.footnote)
                    .foregroundStyle(.orange)
                }
            }

            Section(
                header: Text(AppLocaleSupport.localizedString("add_meal_text_section", language: language)),
                footer: Text(AppLocaleSupport.localizedString("add_meal_text_footer", language: language))
            ) {
                TextField(
                    AppLocaleSupport.localizedString("add_meal_text_placeholder", language: language),
                    text: textBinding,
                    axis: .vertical
                )
                .lineLimit(4...8)
                .disabled(state.isAnalyzing)
            }

            Section {
                Button {
                    _ = host.viewModel.analyzeText(textOverride: nil)
                } label: {
                    HStack {
                        Spacer()
                        if state.isAnalyzing {
                            ProgressView()
                                .tint(.white)
                            Text(AppLocaleSupport.localizedString("add_meal_analyzing", language: language))
                                .font(.headline)
                        } else {
                            Label(
                                AppLocaleSupport.localizedString("add_meal_analyze_text_button", language: language),
                                systemImage: "sparkles"
                            )
                            .font(.headline)
                        }
                        Spacer()
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.borderedProminent)
                .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                .listRowBackground(Color.clear)
                .disabled(state.textInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || state.isAnalyzing)
            }
        }
    }
}

// MARK: - 3. Barcode

private struct BarcodeInputSections: View {
    @Environment(\.appLanguage) private var language
    @ObservedObject var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    @State private var showScannerSheet = false
    @State private var weightText: String
    @State private var showManualProductForm = false
    @State private var manualProductName = ""
    @State private var manualBrand = ""
    @State private var manualKcalPer100 = ""
    @State private var manualProteinPer100 = ""
    @State private var manualFatPer100 = ""
    @State private var manualCarbsPer100 = ""

    private let weightPresets: [Int32] = [50, 100, 150, 200]

    init(host: SharedViewModelHost<AddMealViewModel, AddMealUiState>) {
        self.host = host
        _weightText = State(initialValue: "\(host.state.barcodeWeightGrams)")
    }

    private var state: AddMealUiState { host.state }

    private var isBarcodeNotFoundError: Bool {
        guard let error = state.error else { return false }
        if case .barcodeNotFound = onEnum(of: error) {
            return true
        }
        return false
    }

    private var barcodeBinding: Binding<String> {
        Binding(
            get: { state.barcodeInput },
            set: { host.viewModel.updateBarcodeInput(barcode: $0) }
        )
    }

    private var canSubmitManualBarcodeProduct: Bool {
        let code = state.barcodeInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let name = manualProductName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !code.isEmpty, !name.isEmpty,
              let kcal = Int32(manualKcalPer100.trimmingCharacters(in: .whitespaces)),
              kcal >= 0 else {
            return false
        }
        return !state.isAnalyzing
    }

    var body: some View {
        Group {
            Section(header: Text(AppLocaleSupport.localizedString("barcode_section_title", language: language))) {
                if BarcodeScannerRepresentable.isScannerAvailable {
                    Button {
                        showScannerSheet = true
                    } label: {
                        HStack {
                            Spacer()
                            Label(
                                AppLocaleSupport.localizedString("barcode_scan_button", language: language),
                                systemImage: "barcode.viewfinder"
                            )
                            .font(.headline)
                            Spacer()
                        }
                        .padding(.vertical, 4)
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(state.isAnalyzing)
                } else {
                    Label(
                        AppLocaleSupport.localizedString("barcode_scanner_fallback_hint", language: language),
                        systemImage: "keyboard"
                    )
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }

                TextField(
                    AppLocaleSupport.localizedString("barcode_input_placeholder", language: language),
                    text: barcodeBinding
                )
                .keyboardType(.numberPad)
                .disabled(state.isAnalyzing)
            }

            Section(header: Text(AppLocaleSupport.localizedString("barcode_portion_section", language: language))) {
                HStack {
                    Text(AppLocaleSupport.localizedString("barcode_weight_label", language: language))
                    Spacer()
                    TextField("100", text: $weightText)
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                        .onChange(of: weightText) { newValue in
                            if let grams = Int32(newValue.trimmingCharacters(in: .whitespaces)), grams > 0 {
                                host.viewModel.updateBarcodeWeightGrams(weightGrams: grams)
                            }
                        }
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack(spacing: 8) {
                    ForEach(weightPresets, id: \.self) { preset in
                        let isSelected = state.barcodeWeightGrams == preset
                        Button {
                            KeyboardDismiss.dismiss()
                            weightText = "\(preset)"
                            host.viewModel.updateBarcodeWeightGrams(weightGrams: preset)
                        } label: {
                            Text("\(preset)\(AppLocaleSupport.localizedString("unit_g", language: language))")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(isSelected ? Color.white : Color.primary)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background(
                                    isSelected ? Color.accentColor : Color(.secondarySystemFill),
                                    in: RoundedRectangle(cornerRadius: 8)
                                )
                                .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Section {
                Button {
                    _ = host.viewModel.lookupBarcode(
                        barcodeOverride: nil,
                        weightGramsOverride: nil,
                        forceRefresh: false
                    )
                } label: {
                    HStack {
                        Spacer()
                        if state.isAnalyzing {
                            ProgressView()
                                .tint(.white)
                            Text(AppLocaleSupport.localizedString("barcode_searching", language: language))
                                .font(.headline)
                        } else {
                            Label(
                                AppLocaleSupport.localizedString("barcode_lookup_button", language: language),
                                systemImage: "magnifyingglass"
                            )
                            .font(.headline)
                        }
                        Spacer()
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.borderedProminent)
                .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                .listRowBackground(Color.clear)
                .disabled(state.barcodeInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || state.isAnalyzing)
            }

            if isBarcodeNotFoundError || showManualProductForm {
                Section(
                    header: Text(AppLocaleSupport.localizedString("barcode_manual_product_title", language: language)),
                    footer: Text(AppLocaleSupport.localizedString("barcode_manual_product_footer", language: language))
                ) {
                    TextField(
                        AppLocaleSupport.localizedString("barcode_product_name_placeholder", language: language),
                        text: $manualProductName
                    )
                    TextField(
                        AppLocaleSupport.localizedString("barcode_brand_placeholder", language: language),
                        text: $manualBrand
                    )
                    numericInputRow(
                        labelKey: "barcode_kcal_per_100g",
                        unitKey: "unit_kcal",
                        text: $manualKcalPer100,
                        decimal: false
                    )
                    numericInputRow(
                        labelKey: "barcode_protein_per_100g",
                        unitKey: "unit_g",
                        text: $manualProteinPer100,
                        decimal: true
                    )
                    numericInputRow(
                        labelKey: "barcode_fat_per_100g",
                        unitKey: "unit_g",
                        text: $manualFatPer100,
                        decimal: true
                    )
                    numericInputRow(
                        labelKey: "barcode_carbs_per_100g",
                        unitKey: "unit_g",
                        text: $manualCarbsPer100,
                        decimal: true
                    )

                    Button {
                        let code = state.barcodeInput.trimmingCharacters(in: .whitespacesAndNewlines)
                        let brand = manualBrand.trimmingCharacters(in: .whitespacesAndNewlines)
                        let kcal = Int32(manualKcalPer100.trimmingCharacters(in: .whitespaces)) ?? 0
                        let protein = NumberFormatting.parseDecimal(manualProteinPer100) ?? 0
                        let fat = NumberFormatting.parseDecimal(manualFatPer100) ?? 0
                        let carbs = NumberFormatting.parseDecimal(manualCarbsPer100) ?? 0
                        _ = host.viewModel.saveManualBarcodeProduct(
                            barcode: code,
                            productName: manualProductName.trimmingCharacters(in: .whitespacesAndNewlines),
                            brand: brand.isEmpty ? nil : brand,
                            kcalPer100g: kcal,
                            proteinPer100g: protein,
                            fatPer100g: fat,
                            carbsPer100g: carbs,
                            portionWeightGrams: state.barcodeWeightGrams
                        )
                    } label: {
                        HStack {
                            Spacer()
                            Text(AppLocaleSupport.localizedString("barcode_save_manual_product_button", language: language))
                                .font(.subheadline.weight(.semibold))
                            Spacer()
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(!canSubmitManualBarcodeProduct)
                }
            } else {
                Section {
                    Button {
                        showManualProductForm = true
                    } label: {
                        Label(
                            AppLocaleSupport.localizedString("barcode_add_missing_product_action", language: language),
                            systemImage: "plus.square.on.square"
                        )
                    }
                }
            }
        }
        .sheet(isPresented: $showScannerSheet) {
            BarcodeScannerSheet { scannedCode in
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

    private func numericInputRow(
        labelKey: String,
        unitKey: String,
        text: Binding<String>,
        decimal: Bool
    ) -> some View {
        HStack {
            Text(AppLocaleSupport.localizedString(labelKey, language: language))
            Spacer()
            TextField("0", text: text)
                .keyboardType(decimal ? .decimalPad : .numberPad)
                .multilineTextAlignment(.trailing)
                .frame(width: 80)
            Text(AppLocaleSupport.localizedString(unitKey, language: language))
                .foregroundStyle(.secondary)
        }
    }
}

// MARK: - 4. Manual

private struct ManualInputSections: View {
    @Environment(\.appLanguage) private var language
    @ObservedObject var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    @State private var dishName = ""
    @State private var weightGramsText = ""
    @State private var caloriesText = ""
    @State private var proteinText = ""
    @State private var fatText = ""
    @State private var carbsText = ""

    private var canContinue: Bool {
        let name = dishName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty,
              let calories = Int32(caloriesText.trimmingCharacters(in: .whitespaces)),
              calories >= 0 else {
            return false
        }
        return true
    }

    var body: some View {
        Group {
            Section(header: Text(AppLocaleSupport.localizedString("manual_meal_section", language: language))) {
                TextField(
                    AppLocaleSupport.localizedString("meal_dish_name_placeholder", language: language),
                    text: $dishName
                )

                HStack {
                    Text(AppLocaleSupport.localizedString("meal_weight_optional_label", language: language))
                    Spacer()
                    TextField("—", text: $weightGramsText)
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("meal_calories_label", language: language))
                    Spacer()
                    TextField("0", text: $caloriesText)
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                    Text(AppLocaleSupport.localizedString("unit_kcal", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("macro_protein", language: language))
                    Spacer()
                    TextField("0", text: $proteinText)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("macro_fat", language: language))
                    Spacer()
                    TextField("0", text: $fatText)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("macro_carbs", language: language))
                    Spacer()
                    TextField("0", text: $carbsText)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }
            }

            Section {
                Button {
                    let trimmedName = dishName.trimmingCharacters(in: .whitespacesAndNewlines)
                    let calories = Int32(caloriesText.trimmingCharacters(in: .whitespaces)) ?? 0
                    let protein = NumberFormatting.parseDecimal(proteinText) ?? 0
                    let fat = NumberFormatting.parseDecimal(fatText) ?? 0
                    let carbs = NumberFormatting.parseDecimal(carbsText) ?? 0
                    let weight = Int32(weightGramsText.trimmingCharacters(in: .whitespaces))
                    host.viewModel.startManualDraft(
                        dishName: trimmedName,
                        totalCalories: calories,
                        proteinGrams: protein,
                        fatGrams: fat,
                        carbsGrams: carbs,
                        portionWeightGrams: weight.map { KotlinInt(value: $0) }
                    )
                } label: {
                    HStack {
                        Spacer()
                        Text(AppLocaleSupport.localizedString("manual_continue_to_confirm", language: language))
                            .font(.headline)
                        Spacer()
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.borderedProminent)
                .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                .listRowBackground(Color.clear)
                .disabled(!canContinue)
            }
        }
    }
}
