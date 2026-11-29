import Shared
import SwiftUI
import UIKit

struct MealConfirmationView: View {
    @Environment(\.appLanguage) private var language
    @ObservedObject var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    let draft: MealDraft
    let canReturnToInput: Bool

    @State private var dishNameText: String
    @State private var caloriesText: String
    @State private var proteinText: String
    @State private var fatText: String
    @State private var carbsText: String
    @State private var previewImage: UIImage?
    @State private var ingredientEditorContext: IngredientEditorContext?

    private let portionMultipliers: [Double] = [0.5, 1.0, 1.5, 2.0]

    init(
        host: SharedViewModelHost<AddMealViewModel, AddMealUiState>,
        draft: MealDraft,
        canReturnToInput: Bool
    ) {
        self.host = host
        self.draft = draft
        self.canReturnToInput = canReturnToInput
        _dishNameText = State(initialValue: draft.dishName)
        _caloriesText = State(initialValue: "\(draft.totalCalories)")
        _proteinText = State(initialValue: NumberFormatting.grams(draft.proteinGrams))
        _fatText = State(initialValue: NumberFormatting.grams(draft.fatGrams))
        _carbsText = State(initialValue: NumberFormatting.grams(draft.carbsGrams))
    }

    private var state: AddMealUiState { host.state }

    private var mealTypeBinding: Binding<MealType> {
        Binding(
            get: { draft.mealType },
            set: { host.viewModel.selectMealType(mealType: $0) }
        )
    }

    private var draftTotalsSignature: String {
        "\(draft.totalCalories)|\(draft.proteinGrams)|\(draft.fatGrams)|\(draft.carbsGrams)|\(state.portionMultiplier)|\(draft.ingredients.count)"
    }

    var body: some View {
        Form {
            if let error = state.error {
                Section {
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundStyle(.red)
                        Text(PresentationErrorFormatter.message(for: error, language: language))
                            .font(.subheadline)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Button {
                            host.viewModel.clearError()
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            if previewImage != nil || draft.aiNotes != nil || draft.confidenceScore != nil {
                Section {
                    if let previewImage {
                        Image(uiImage: previewImage)
                            .resizable()
                            .scaledToFill()
                            .frame(maxWidth: .infinity)
                            .frame(height: 180)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .listRowInsets(EdgeInsets(top: 10, leading: 16, bottom: 10, trailing: 16))
                    }

                    if let confidence = draft.confidenceScore?.doubleValue {
                        HStack {
                            Label(
                                AppLocaleSupport.localizedString("meal_confirm_ai_confidence", language: language),
                                systemImage: "sparkles"
                            )
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            Spacer()
                            Text("\(Int((confidence * 100).rounded()))%")
                                .font(.caption.bold())
                                .foregroundStyle(Color.accentColor)
                                .monospacedDigit()
                        }
                    }

                    if let notes = draft.aiNotes, !notes.isEmpty {
                        Text(notes)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Section(header: Text(AppLocaleSupport.localizedString("meal_confirm_type_and_portion", language: language))) {
                Picker(
                    AppLocaleSupport.localizedString("add_meal_type_label", language: language),
                    selection: mealTypeBinding
                ) {
                    ForEach(MealType.allCases, id: \.self) { type in
                        Text(type.localizedTitle(language: language)).tag(type)
                    }
                }
                .pickerStyle(.segmented)

                VStack(alignment: .leading, spacing: 8) {
                    Text(AppLocaleSupport.localizedString("meal_confirm_portion_scale", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    HStack(spacing: 8) {
                        ForEach(portionMultipliers, id: \.self) { multiplier in
                            let isSelected = abs(state.portionMultiplier - multiplier) < 0.01
                            Button {
                                host.viewModel.applyPortionMultiplier(multiplier: multiplier)
                            } label: {
                                Text(String(format: "%.1fx", multiplier))
                                    .font(.caption.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.bordered)
                            .tint(isSelected ? .accentColor : .secondary)
                        }
                    }
                }
                .padding(.vertical, 2)
            }

            Section(header: Text(AppLocaleSupport.localizedString("meal_confirm_nutrition_section", language: language))) {
                TextField(
                    AppLocaleSupport.localizedString("meal_dish_name_placeholder", language: language),
                    text: $dishNameText
                )
                .onChange(of: dishNameText) { newName in
                    if newName != draft.dishName {
                        host.viewModel.updateDraftFields(
                            dishName: newName,
                            totalCalories: nil,
                            proteinGrams: nil,
                            fatGrams: nil,
                            carbsGrams: nil,
                            mealType: nil
                        )
                    }
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("meal_calories_label", language: language))
                    Spacer()
                    TextField("0", text: $caloriesText)
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                        .onChange(of: caloriesText) { newValue in
                            if let parsed = Int32(newValue.trimmingCharacters(in: .whitespaces)),
                               parsed >= 0,
                               parsed != draft.totalCalories {
                                host.viewModel.updateDraftFields(
                                    dishName: nil,
                                    totalCalories: KotlinInt(value: parsed),
                                    proteinGrams: nil,
                                    fatGrams: nil,
                                    carbsGrams: nil,
                                    mealType: nil
                                )
                            }
                        }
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
                        .onChange(of: proteinText) { newValue in
                            if let parsed = NumberFormatting.parseDecimal(newValue),
                               parsed >= 0,
                               abs(parsed - draft.proteinGrams) > 0.01 {
                                host.viewModel.updateDraftFields(
                                    dishName: nil,
                                    totalCalories: nil,
                                    proteinGrams: KotlinDouble(value: parsed),
                                    fatGrams: nil,
                                    carbsGrams: nil,
                                    mealType: nil
                                )
                            }
                        }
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
                        .onChange(of: fatText) { newValue in
                            if let parsed = NumberFormatting.parseDecimal(newValue),
                               parsed >= 0,
                               abs(parsed - draft.fatGrams) > 0.01 {
                                host.viewModel.updateDraftFields(
                                    dishName: nil,
                                    totalCalories: nil,
                                    proteinGrams: nil,
                                    fatGrams: KotlinDouble(value: parsed),
                                    carbsGrams: nil,
                                    mealType: nil
                                )
                            }
                        }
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
                        .onChange(of: carbsText) { newValue in
                            if let parsed = NumberFormatting.parseDecimal(newValue),
                               parsed >= 0,
                               abs(parsed - draft.carbsGrams) > 0.01 {
                                host.viewModel.updateDraftFields(
                                    dishName: nil,
                                    totalCalories: nil,
                                    proteinGrams: nil,
                                    fatGrams: nil,
                                    carbsGrams: KotlinDouble(value: parsed),
                                    mealType: nil
                                )
                            }
                        }
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }
            }

            Section(header: Text(AppLocaleSupport.localizedString("meal_confirm_ingredients_section", language: language))) {
                if draft.ingredients.isEmpty {
                    Text(AppLocaleSupport.localizedString("meal_confirm_no_ingredients", language: language))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(Array(draft.ingredients.enumerated()), id: \.offset) { index, ingredient in
                        Button {
                            ingredientEditorContext = IngredientEditorContext(
                                index: index,
                                existing: ingredient
                            )
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(ingredient.name)
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(.primary)
                                    Text(
                                        AppLocaleSupport.localizedFormat(
                                            "meal_macros_inline_format",
                                            language: language,
                                            NumberFormatting.grams(ingredient.proteinGrams),
                                            NumberFormatting.grams(ingredient.fatGrams),
                                            NumberFormatting.grams(ingredient.carbsGrams)
                                        )
                                    )
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                }
                                Spacer()
                                VStack(alignment: .trailing, spacing: 2) {
                                    Text("\(ingredient.calories) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                                        .font(.subheadline.bold())
                                        .foregroundStyle(Color.accentColor)
                                        .monospacedDigit()
                                    Text("\(ingredient.weightGrams) \(AppLocaleSupport.localizedString("unit_g", language: language))")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                            }
                        }
                        .buttonStyle(.plain)
                        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                            Button(role: .destructive) {
                                host.viewModel.removeIngredient(index: Int32(index))
                            } label: {
                                Label(
                                    AppLocaleSupport.localizedString("action_delete", language: language),
                                    systemImage: "trash"
                                )
                            }
                        }
                    }
                }

                Button {
                    ingredientEditorContext = IngredientEditorContext(index: nil, existing: nil)
                } label: {
                    Label(
                        AppLocaleSupport.localizedString("meal_confirm_add_ingredient", language: language),
                        systemImage: "plus.circle"
                    )
                }
            }

            Section {
                Button {
                    _ = host.viewModel.saveCurrentDraft()
                } label: {
                    HStack {
                        Spacer()
                        if state.isSaving {
                            ProgressView()
                                .tint(.white)
                        } else {
                            Text(AppLocaleSupport.localizedString("meal_confirm_save_button", language: language))
                                .font(.headline)
                        }
                        Spacer()
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.borderedProminent)
                .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                .listRowBackground(Color.clear)
                .disabled(
                    draft.dishName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || state.isSaving
                )
            }
        }
        .onChange(of: draftTotalsSignature) { _ in
            syncFieldsFromDraft()
        }
        .task(id: draft.existingPhotoLocalPath ?? "bytes:\(draft.compressedJpegBytes?.size ?? 0)") {
            loadPreviewImage()
        }
        .sheet(item: $ingredientEditorContext) { context in
            IngredientEditorSheet(existing: context.existing) { updated in
                if let index = context.index {
                    host.viewModel.updateIngredient(index: Int32(index), ingredient: updated)
                } else {
                    host.viewModel.addIngredient(ingredient: updated)
                }
            }
            .environment(\.appLanguage, language)
            .environment(\.locale, AppLocaleSupport.locale(for: language))
        }
    }

    private func syncFieldsFromDraft() {
        if dishNameText != draft.dishName {
            dishNameText = draft.dishName
        }
        if Int32(caloriesText.trimmingCharacters(in: .whitespaces)) != draft.totalCalories {
            caloriesText = "\(draft.totalCalories)"
        }
        if abs((NumberFormatting.parseDecimal(proteinText) ?? -1) - draft.proteinGrams) > 0.05 {
            proteinText = NumberFormatting.grams(draft.proteinGrams)
        }
        if abs((NumberFormatting.parseDecimal(fatText) ?? -1) - draft.fatGrams) > 0.05 {
            fatText = NumberFormatting.grams(draft.fatGrams)
        }
        if abs((NumberFormatting.parseDecimal(carbsText) ?? -1) - draft.carbsGrams) > 0.05 {
            carbsText = NumberFormatting.grams(draft.carbsGrams)
        }
    }

    private func loadPreviewImage() {
        if let bytes = draft.compressedJpegBytes {
            previewImage = UIImage(data: bytes.toData())
        } else if let path = draft.existingPhotoLocalPath {
            previewImage = LocalMealPhotoLoader.loadImage(relativePath: path)
        } else {
            previewImage = nil
        }
    }
}

private struct IngredientEditorContext: Identifiable {
    let id = UUID()
    let index: Int?
    let existing: MealIngredientDraft?
}

private struct IngredientEditorSheet: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss

    let existing: MealIngredientDraft?
    let onSave: (MealIngredientDraft) -> Void

    @State private var name: String
    @State private var weightText: String
    @State private var caloriesText: String
    @State private var proteinText: String
    @State private var fatText: String
    @State private var carbsText: String

    init(existing: MealIngredientDraft?, onSave: @escaping (MealIngredientDraft) -> Void) {
        self.existing = existing
        self.onSave = onSave
        _name = State(initialValue: existing?.name ?? "")
        _weightText = State(initialValue: existing.map { "\($0.weightGrams)" } ?? "100")
        _caloriesText = State(initialValue: existing.map { "\($0.calories)" } ?? "0")
        _proteinText = State(initialValue: existing.map { NumberFormatting.grams($0.proteinGrams) } ?? "0")
        _fatText = State(initialValue: existing.map { NumberFormatting.grams($0.fatGrams) } ?? "0")
        _carbsText = State(initialValue: existing.map { NumberFormatting.grams($0.carbsGrams) } ?? "0")
    }

    private var canSave: Bool {
        !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            Form {
                TextField(
                    AppLocaleSupport.localizedString("ingredient_name_placeholder", language: language),
                    text: $name
                )

                HStack {
                    Text(AppLocaleSupport.localizedString("barcode_weight_label", language: language))
                    Spacer()
                    TextField("100", text: $weightText)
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
            .navigationTitle(
                AppLocaleSupport.localizedString(
                    existing == nil ? "meal_confirm_add_ingredient" : "ingredient_edit_title",
                    language: language
                )
            )
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(AppLocaleSupport.localizedString("action_save", language: language)) {
                        let ingredient = MealIngredientDraft(
                            id: existing?.id,
                            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
                            weightGrams: max(1, Int32(weightText.trimmingCharacters(in: .whitespaces)) ?? 100),
                            calories: max(0, Int32(caloriesText.trimmingCharacters(in: .whitespaces)) ?? 0),
                            proteinGrams: max(0, NumberFormatting.parseDecimal(proteinText) ?? 0),
                            fatGrams: max(0, NumberFormatting.parseDecimal(fatText) ?? 0),
                            carbsGrams: max(0, NumberFormatting.parseDecimal(carbsText) ?? 0)
                        )
                        onSave(ingredient)
                        dismiss()
                    }
                    .disabled(!canSave)
                }
            }
        }
    }
}
