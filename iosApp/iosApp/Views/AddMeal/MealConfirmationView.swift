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
    @State private var totalGramsText: String
    @State private var ingredientGramsTexts: [String]
    @State private var previewImage: UIImage?
    @State private var ingredientEditorContext: IngredientEditorContext?
    @FocusState private var focusedField: Field?

    private enum Field: Hashable {
        case dishName
        case totalGrams
        case calories
        case protein
        case fat
        case carbs
        case ingredientGrams(Int)
    }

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
        if let grams = host.state.totalGrams?.int32Value ?? draft.effectiveTotalGrams?.int32Value, grams > 0 {
            _totalGramsText = State(initialValue: "\(grams)")
        } else {
            _totalGramsText = State(initialValue: "")
        }
        _ingredientGramsTexts = State(initialValue: draft.ingredients.map { "\($0.weightGrams)" })
    }

    private var state: AddMealUiState { host.state }
    private var currentDraft: MealDraft { host.state.draft ?? draft }

    private var activeTotalGrams: Int32? {
        if let grams = state.totalGrams?.int32Value, grams > 0 {
            return grams
        }
        if let grams = currentDraft.effectiveTotalGrams?.int32Value, grams > 0 {
            return grams
        }
        return nil
    }

    private var mealTypeBinding: Binding<MealType> {
        Binding(
            get: { currentDraft.mealType },
            set: { host.viewModel.selectMealType(mealType: $0) }
        )
    }

    private var draftTotalsSignature: String {
        let active = currentDraft
        let gramsVal = activeTotalGrams ?? -1
        let ingredientsSig = active.ingredients
            .map { "\($0.name):\($0.weightGrams):\($0.calories):\($0.proteinGrams):\($0.fatGrams):\($0.carbsGrams)" }
            .joined(separator: ",")
        return "\(active.totalCalories)|\(active.proteinGrams)|\(active.fatGrams)|\(active.carbsGrams)|\(state.portionMultiplier)|\(gramsVal)|\(ingredientsSig)"
    }

    private var formattedMultiplier: String {
        let value = state.portionMultiplier
        if abs(value * 10 - (value * 10).rounded()) < 0.05 {
            return String(format: "%.1f", value)
        }
        return String(format: "%.2f", value)
    }

    private var dishNameBinding: Binding<String> {
        _ = dishNameText
        return Binding(
            get: { dishNameText },
            set: { newName in
                guard newName != dishNameText else { return }
                dishNameText = newName
                if newName != currentDraft.dishName {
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
        )
    }

    private var totalGramsBinding: Binding<String> {
        _ = totalGramsText
        return Binding(
            get: { totalGramsText },
            set: { newValue in
                guard newValue != totalGramsText else { return }
                totalGramsText = newValue
                let trimmed = newValue.trimmingCharacters(in: .whitespaces)
                if let parsed = Int32(trimmed),
                   parsed > 0,
                   parsed != activeTotalGrams {
                    host.viewModel.updateTotalGrams(newTotalGrams: parsed)
                }
            }
        )
    }

    private var caloriesBinding: Binding<String> {
        _ = caloriesText
        return Binding(
            get: { caloriesText },
            set: { newValue in
                guard newValue != caloriesText else { return }
                caloriesText = newValue
                if let parsed = Int32(newValue.trimmingCharacters(in: .whitespaces)),
                   parsed >= 0,
                   parsed != currentDraft.totalCalories {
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
        )
    }

    private var proteinBinding: Binding<String> {
        _ = proteinText
        return Binding(
            get: { proteinText },
            set: { newValue in
                guard newValue != proteinText else { return }
                proteinText = newValue
                if let parsed = NumberFormatting.parseDecimal(newValue),
                   parsed >= 0,
                   abs(parsed - currentDraft.proteinGrams) > 0.01 {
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
        )
    }

    private var fatBinding: Binding<String> {
        _ = fatText
        return Binding(
            get: { fatText },
            set: { newValue in
                guard newValue != fatText else { return }
                fatText = newValue
                if let parsed = NumberFormatting.parseDecimal(newValue),
                   parsed >= 0,
                   abs(parsed - currentDraft.fatGrams) > 0.01 {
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
        )
    }

    private var carbsBinding: Binding<String> {
        _ = carbsText
        return Binding(
            get: { carbsText },
            set: { newValue in
                guard newValue != carbsText else { return }
                carbsText = newValue
                if let parsed = NumberFormatting.parseDecimal(newValue),
                   parsed >= 0,
                   abs(parsed - currentDraft.carbsGrams) > 0.01 {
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
        )
    }

    private func ingredientGramsBinding(for index: Int) -> Binding<String> {
        let currentText: String = {
            if index < ingredientGramsTexts.count {
                return ingredientGramsTexts[index]
            }
            if index < currentDraft.ingredients.count {
                return "\(currentDraft.ingredients[index].weightGrams)"
            }
            return ""
        }()

        return Binding(
            get: {
                if index < ingredientGramsTexts.count {
                    return ingredientGramsTexts[index]
                }
                if index < currentDraft.ingredients.count {
                    return "\(currentDraft.ingredients[index].weightGrams)"
                }
                return currentText
            },
            set: { newValue in
                let existingText = index < ingredientGramsTexts.count
                    ? ingredientGramsTexts[index]
                    : currentText
                guard newValue != existingText else { return }

                let ingredients = currentDraft.ingredients
                var updated = ingredientGramsTexts
                if updated.count != ingredients.count {
                    updated = ingredients.map { "\($0.weightGrams)" }
                }
                guard index < updated.count else { return }
                updated[index] = newValue
                ingredientGramsTexts = updated

                let trimmed = newValue.trimmingCharacters(in: .whitespaces)
                if let parsed = Int32(trimmed),
                   parsed >= 0,
                   index < ingredients.count,
                   parsed != ingredients[index].weightGrams {
                    host.viewModel.updateIngredientGrams(index: Int32(index), newGrams: parsed)
                }
            }
        )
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

            if previewImage != nil || currentDraft.aiNotes != nil || currentDraft.confidenceScore != nil {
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

                    if let confidence = currentDraft.confidenceScore?.doubleValue {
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

                    if let notes = currentDraft.aiNotes, !notes.isEmpty {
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
                    Text(
                        AppLocaleSupport.localizedFormat(
                            "meal_confirm_portion_scale_format",
                            language: language,
                            formattedMultiplier
                        )
                    )
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()

                    HStack(spacing: 8) {
                        ForEach(portionMultipliers, id: \.self) { multiplier in
                            let isSelected = abs(state.portionMultiplier - multiplier) < 0.01
                            Button {
                                focusedField = nil
                                KeyboardDismiss.dismiss()
                                host.viewModel.applyPortionMultiplier(multiplier: multiplier)
                            } label: {
                                Text(String(format: "%.1fx", multiplier))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(isSelected ? Color.white : Color.primary)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 8)
                                    .background(
                                        isSelected ? Color.accentColor : Color.secondary.opacity(0.14),
                                        in: RoundedRectangle(cornerRadius: 8)
                                    )
                                    .contentShape(RoundedRectangle(cornerRadius: 8))
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    let atMaxMultiplier = state.portionMultiplier >= AddMealViewModel.Companion.shared.MAX_PORTION_MULTIPLIER - 0.001
                    HStack(spacing: 8) {
                        Button {
                            focusedField = nil
                            KeyboardDismiss.dismiss()
                            host.viewModel.addPortion(delta: 0.5)
                        } label: {
                            Text(AppLocaleSupport.localizedString("meal_confirm_portion_add_half", language: language))
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(atMaxMultiplier ? Color.secondary : Color.accentColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background(
                                    Color.accentColor.opacity(atMaxMultiplier ? 0.06 : 0.14),
                                    in: RoundedRectangle(cornerRadius: 8)
                                )
                                .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                        .disabled(atMaxMultiplier)

                        Button {
                            focusedField = nil
                            KeyboardDismiss.dismiss()
                            host.viewModel.addPortion(delta: 1.0)
                        } label: {
                            Text(AppLocaleSupport.localizedString("meal_confirm_portion_add_one", language: language))
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(atMaxMultiplier ? Color.secondary : Color.accentColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background(
                                    Color.accentColor.opacity(atMaxMultiplier ? 0.06 : 0.14),
                                    in: RoundedRectangle(cornerRadius: 8)
                                )
                                .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                        .disabled(atMaxMultiplier)
                    }
                }
                .padding(.vertical, 2)

                if activeTotalGrams != nil {
                    HStack {
                        Text(AppLocaleSupport.localizedString("meal_confirm_total_weight_label", language: language))
                        Spacer()
                        TextField("0", text: totalGramsBinding)
                            .keyboardType(.numberPad)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 80)
                            .monospacedDigit()
                            .focused($focusedField, equals: .totalGrams)
                        Text(AppLocaleSupport.localizedString("unit_g", language: language))
                            .foregroundStyle(.secondary)
                    }
                }
            }

            Section(header: Text(AppLocaleSupport.localizedString("meal_confirm_nutrition_section", language: language))) {
                TextField(
                    AppLocaleSupport.localizedString("meal_dish_name_placeholder", language: language),
                    text: dishNameBinding
                )
                .focused($focusedField, equals: .dishName)

                HStack {
                    Text(AppLocaleSupport.localizedString("meal_calories_label", language: language))
                    Spacer()
                    TextField("0", text: caloriesBinding)
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                        .focused($focusedField, equals: .calories)
                    Text(AppLocaleSupport.localizedString("unit_kcal", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("macro_protein", language: language))
                    Spacer()
                    TextField("0", text: proteinBinding)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                        .focused($focusedField, equals: .protein)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("macro_fat", language: language))
                    Spacer()
                    TextField("0", text: fatBinding)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                        .focused($focusedField, equals: .fat)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }

                HStack {
                    Text(AppLocaleSupport.localizedString("macro_carbs", language: language))
                    Spacer()
                    TextField("0", text: carbsBinding)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 80)
                        .focused($focusedField, equals: .carbs)
                    Text(AppLocaleSupport.localizedString("unit_g", language: language))
                        .foregroundStyle(.secondary)
                }
            }

            Section(header: Text(AppLocaleSupport.localizedString("meal_confirm_ingredients_section", language: language))) {
                if currentDraft.ingredients.isEmpty {
                    Text(AppLocaleSupport.localizedString("meal_confirm_no_ingredients", language: language))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(Array(currentDraft.ingredients.enumerated()), id: \.offset) { index, ingredient in
                        HStack(spacing: 10) {
                            Button {
                                focusedField = nil
                                KeyboardDismiss.dismiss()
                                ingredientEditorContext = IngredientEditorContext(
                                    index: index,
                                    existing: ingredient
                                )
                            } label: {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(ingredient.name)
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(.primary)
                                        .lineLimit(2)
                                    Text(
                                        AppLocaleSupport.localizedFormat(
                                            "meal_confirm_ingredient_kcal_macros_format",
                                            language: language,
                                            Int(ingredient.calories),
                                            AppLocaleSupport.localizedString("unit_kcal", language: language),
                                            NumberFormatting.grams(ingredient.proteinGrams),
                                            NumberFormatting.grams(ingredient.fatGrams),
                                            NumberFormatting.grams(ingredient.carbsGrams)
                                        )
                                    )
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)

                            HStack(spacing: 4) {
                                TextField("0", text: ingredientGramsBinding(for: index))
                                    .keyboardType(.numberPad)
                                    .multilineTextAlignment(.trailing)
                                    .font(.subheadline.weight(.semibold))
                                    .monospacedDigit()
                                    .frame(width: 54)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 5)
                                    .background(Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: 6))
                                    .focused($focusedField, equals: .ingredientGrams(index))

                                Text(AppLocaleSupport.localizedString("unit_g", language: language))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }

                            Button {
                                focusedField = nil
                                KeyboardDismiss.dismiss()
                                ingredientEditorContext = IngredientEditorContext(
                                    index: index,
                                    existing: ingredient
                                )
                            } label: {
                                Image(systemName: "pencil")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                    .frame(width: 28, height: 28)
                                    .background(Color.secondary.opacity(0.10), in: RoundedRectangle(cornerRadius: 7))
                                    .contentShape(RoundedRectangle(cornerRadius: 7))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(AppLocaleSupport.localizedString("ingredient_edit_title", language: language))
                        }
                        .padding(.vertical, 2)
                        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                            Button(role: .destructive) {
                                focusedField = nil
                                KeyboardDismiss.dismiss()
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
                    focusedField = nil
                    KeyboardDismiss.dismiss()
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
                    focusedField = nil
                    KeyboardDismiss.dismiss()
                    _ = host.viewModel.saveCurrentDraft()
                } label: {
                    HStack {
                        Spacer()
                        if state.isSaving {
                            ProgressView()
                                .tint(.white)
                        } else {
                            Text(
                                AppLocaleSupport.localizedString(
                                    state.isEditingExistingMeal ? "edit_meal_save_button" : "meal_confirm_save_button",
                                    language: language
                                )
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
                .disabled(
                    currentDraft.dishName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || state.isSaving
                )
            }
        }
        .keyboardDismissSupport()
        .onChange(of: draftTotalsSignature) { _ in
            syncFieldsFromDraft()
        }
        .onChange(of: focusedField) { newFocus in
            if newFocus == nil {
                restoreEmptyNumericFields()
            }
        }
        .task(id: currentDraft.existingPhotoLocalPath ?? "bytes:\(currentDraft.compressedJpegBytes?.size ?? 0)") {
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
        let active = currentDraft
        if focusedField != .dishName {
            dishNameText = active.dishName
        }
        if focusedField != .totalGrams {
            if let grams = activeTotalGrams, grams > 0 {
                totalGramsText = "\(grams)"
            } else {
                totalGramsText = ""
            }
        }
        if focusedField != .calories {
            caloriesText = "\(active.totalCalories)"
        }
        if focusedField != .protein {
            proteinText = NumberFormatting.grams(active.proteinGrams)
        }
        if focusedField != .fat {
            fatText = NumberFormatting.grams(active.fatGrams)
        }
        if focusedField != .carbs {
            carbsText = NumberFormatting.grams(active.carbsGrams)
        }

        let activeIngredients = active.ingredients
        var syncedGrams = ingredientGramsTexts
        if syncedGrams.count != activeIngredients.count {
            syncedGrams = activeIngredients.map { "\($0.weightGrams)" }
        } else {
            for index in activeIngredients.indices {
                if focusedField != .ingredientGrams(index) {
                    syncedGrams[index] = "\(activeIngredients[index].weightGrams)"
                }
            }
        }
        ingredientGramsTexts = syncedGrams
    }

    private func restoreEmptyNumericFields() {
        let active = currentDraft
        if let grams = activeTotalGrams, grams > 0 {
            let parsed = Int32(totalGramsText.trimmingCharacters(in: .whitespaces))
            if parsed == nil || (parsed ?? 0) <= 0 {
                totalGramsText = "\(grams)"
            }
        }
        if Int32(caloriesText.trimmingCharacters(in: .whitespaces)) == nil {
            caloriesText = "\(active.totalCalories)"
        }
        if NumberFormatting.parseDecimal(proteinText) == nil {
            proteinText = NumberFormatting.grams(active.proteinGrams)
        }
        if NumberFormatting.parseDecimal(fatText) == nil {
            fatText = NumberFormatting.grams(active.fatGrams)
        }
        if NumberFormatting.parseDecimal(carbsText) == nil {
            carbsText = NumberFormatting.grams(active.carbsGrams)
        }
        if ingredientGramsTexts.count == active.ingredients.count {
            var restored = ingredientGramsTexts
            for index in active.ingredients.indices {
                if Int32(restored[index].trimmingCharacters(in: .whitespaces)) == nil {
                    restored[index] = "\(active.ingredients[index].weightGrams)"
                }
            }
            ingredientGramsTexts = restored
        }
    }

    private func loadPreviewImage() {
        let active = currentDraft
        if let bytes = active.compressedJpegBytes {
            previewImage = UIImage(data: bytes.toData())
        } else if let path = active.existingPhotoLocalPath {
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
            .keyboardDismissSupport()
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
