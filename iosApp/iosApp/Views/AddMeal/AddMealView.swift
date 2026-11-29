import Shared
import SwiftUI

struct AddMealView: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss
    @StateObject private var host: SharedViewModelHost<AddMealViewModel, AddMealUiState>

    private let isEditingExistingMeal: Bool

    init(
        initialMode: MealInputSource = .photoAi,
        initialDate: String? = nil,
        editingMeal: MealEntry? = nil
    ) {
        self.isEditingExistingMeal = editingMeal != nil
        let vm = KoinHelper.shared.createAddMealViewModel()
        if let editingMeal {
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

    private var navigationTitleText: String {
        if isEditingExistingMeal {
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
                switch state.step {
                case .input:
                    AddMealInputContainerView(host: host)
                case .confirmation:
                    if let draft = state.draft {
                        MealConfirmationView(
                            host: host,
                            draft: draft,
                            canReturnToInput: !isEditingExistingMeal
                        )
                    } else {
                        AddMealInputContainerView(host: host)
                    }
                case .saved:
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
            .navigationTitle(navigationTitleText)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if state.step == .confirmation && !isEditingExistingMeal {
                        Button(AppLocaleSupport.localizedString("action_back", language: language)) {
                            host.viewModel.backToInput()
                        }
                    } else {
                        Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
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
    }
}
