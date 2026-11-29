import Shared
import SwiftUI

struct OnboardingView: View {
    @StateObject private var host: SharedViewModelHost<OnboardingViewModel, OnboardingUiState>

    @State private var weightText: String
    @State private var useTargetWeight: Bool = false
    @State private var targetWeightText: String = ""
    @FocusState private var focusedField: Field?

    private enum Field {
        case nickname
        case weight
        case targetWeight
    }

    init() {
        let vm = KoinHelper.shared.createOnboardingViewModel()
        let initialWeight = vm.uiState.value.weightKg
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
        _weightText = State(initialValue: NumberFormatting.grams(initialWeight))
    }

    private var state: OnboardingUiState { host.state }
    private var language: AppLanguage { state.selectedLanguage }

    private var birthDateRange: ClosedRange<Date> {
        let minDate = IsoDateHelper.date(fromIso: "1920-01-01") ?? Date(timeIntervalSince1970: 0)
        return minDate...Date()
    }

    private var birthDateBinding: Binding<Date> {
        Binding(
            get: {
                IsoDateHelper.date(fromIso: state.birthDate)
                    ?? IsoDateHelper.date(fromIso: OnboardingUiState.companion.DEFAULT_BIRTH_DATE)
                    ?? Date()
            },
            set: { newDate in
                host.viewModel.updateBirthDate(isoDate: IsoDateHelper.isoString(from: newDate))
            }
        )
    }

    private var languageBinding: Binding<AppLanguage> {
        Binding(
            get: { state.selectedLanguage },
            set: { newLanguage in
                _ = host.viewModel.updateLanguage(language: newLanguage)
            }
        )
    }

    private var nicknameBinding: Binding<String> {
        Binding(
            get: { state.nickname },
            set: { host.viewModel.updateNickname(value: $0) }
        )
    }

    private var genderBinding: Binding<Gender> {
        Binding(
            get: { state.gender },
            set: { host.viewModel.updateGender(gender: $0) }
        )
    }

    private var heightBinding: Binding<Int> {
        Binding(
            get: { Int(state.heightCm) },
            set: { host.viewModel.updateHeightCm(heightCm: Int32($0)) }
        )
    }

    private var activityLevelBinding: Binding<ActivityLevel> {
        Binding(
            get: { state.activityLevel },
            set: { host.viewModel.updateActivityLevel(activityLevel: $0) }
        )
    }

    private var goalTypeBinding: Binding<GoalType> {
        Binding(
            get: { state.goalType },
            set: { host.viewModel.updateGoalType(goalType: $0) }
        )
    }

    private var disclaimerBinding: Binding<Bool> {
        Binding(
            get: { state.medicalDisclaimerAccepted },
            set: { host.viewModel.setMedicalDisclaimerAccepted(accepted: $0) }
        )
    }

    var body: some View {
        NavigationStack {
            Form {
                headerSection
                languageSection
                biometricsSection
                activityAndGoalSection
                liveTargetsPreviewSection
                disclaimerSection
                submitSection
            }
            .navigationTitle(AppLocaleSupport.localizedString("onboarding_title", language: language))
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button(AppLocaleSupport.localizedString("action_done", language: language)) {
                        focusedField = nil
                    }
                }
            }
        }
        .environment(\.appLanguage, language)
        .environment(\.locale, AppLocaleSupport.locale(for: language))
    }

    private var headerSection: some View {
        Section {
            HStack(spacing: 14) {
                Image(systemName: "leaf.circle.fill")
                    .font(.system(size: 44))
                    .foregroundStyle(Color.accentColor)

                VStack(alignment: .leading, spacing: 4) {
                    Text(AppLocaleSupport.localizedString("app_name", language: language))
                        .font(.title3.bold())
                    Text(AppLocaleSupport.localizedString("onboarding_subtitle", language: language))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            }
            .padding(.vertical, 4)
        }
    }

    private var languageSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("settings_language_title", language: language))) {
            Picker(
                AppLocaleSupport.localizedString("settings_language_title", language: language),
                selection: languageBinding
            ) {
                ForEach(AppLanguage.allCases, id: \.self) { lang in
                    Text(lang.nativeDisplayName).tag(lang)
                }
            }
            .pickerStyle(.segmented)
        }
    }

    private var biometricsSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("onboarding_section_biometrics", language: language))) {
            TextField(
                AppLocaleSupport.localizedString("onboarding_nickname_placeholder", language: language),
                text: nicknameBinding
            )
            .textInputAutocapitalization(.words)
            .autocorrectionDisabled()
            .focused($focusedField, equals: .nickname)

            Picker(
                AppLocaleSupport.localizedString("onboarding_gender_label", language: language),
                selection: genderBinding
            ) {
                ForEach(Gender.allCases, id: \.self) { gender in
                    Text(gender.localizedTitle(language: language)).tag(gender)
                }
            }
            .pickerStyle(.segmented)

            DatePicker(
                AppLocaleSupport.localizedString("onboarding_birth_date_label", language: language),
                selection: birthDateBinding,
                in: birthDateRange,
                displayedComponents: .date
            )

            Stepper(value: heightBinding, in: 100...250) {
                HStack {
                    Text(AppLocaleSupport.localizedString("onboarding_height_label", language: language))
                    Spacer()
                    Text("\(state.heightCm) \(AppLocaleSupport.localizedString("unit_cm", language: language))")
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }
            }

            HStack {
                Text(AppLocaleSupport.localizedString("onboarding_weight_label", language: language))
                Spacer()
                TextField("75.0", text: $weightText)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .frame(width: 72)
                    .focused($focusedField, equals: .weight)
                    .onChange(of: weightText) { newValue in
                        if let parsed = NumberFormatting.parseDecimal(newValue) {
                            host.viewModel.updateWeightKg(weightKg: parsed)
                        }
                    }
                Text(AppLocaleSupport.localizedString("unit_kg", language: language))
                    .foregroundStyle(.secondary)

                Stepper("", onIncrement: {
                    let next = min(300.0, (state.weightKg * 2.0).rounded() / 2.0 + 0.5)
                    weightText = NumberFormatting.grams(next)
                    host.viewModel.updateWeightKg(weightKg: next)
                }, onDecrement: {
                    let next = max(30.0, (state.weightKg * 2.0).rounded() / 2.0 - 0.5)
                    weightText = NumberFormatting.grams(next)
                    host.viewModel.updateWeightKg(weightKg: next)
                })
                .labelsHidden()
            }

            Toggle(
                AppLocaleSupport.localizedString("onboarding_target_weight_toggle", language: language),
                isOn: $useTargetWeight
            )
            .onChange(of: useTargetWeight) { enabled in
                if !enabled {
                    targetWeightText = ""
                    host.viewModel.updateTargetWeightKg(targetWeightKg: nil)
                } else {
                    let suggested = max(30.0, state.weightKg)
                    targetWeightText = NumberFormatting.grams(suggested)
                    host.viewModel.updateTargetWeightKg(targetWeightKg: KotlinDouble(value: suggested))
                }
            }

            if useTargetWeight {
                HStack {
                    Text(AppLocaleSupport.localizedString("onboarding_target_weight_label", language: language))
                    Spacer()
                    TextField("70.0", text: $targetWeightText)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 72)
                        .focused($focusedField, equals: .targetWeight)
                        .onChange(of: targetWeightText) { newValue in
                            let trimmed = newValue.trimmingCharacters(in: .whitespacesAndNewlines)
                            if trimmed.isEmpty {
                                host.viewModel.updateTargetWeightKg(targetWeightKg: nil)
                            } else if let parsed = NumberFormatting.parseDecimal(trimmed) {
                                host.viewModel.updateTargetWeightKg(targetWeightKg: KotlinDouble(value: parsed))
                            }
                        }
                    Text(AppLocaleSupport.localizedString("unit_kg", language: language))
                        .foregroundStyle(.secondary)
                }
            }
        }
    }

    private var activityAndGoalSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("onboarding_section_activity_goal", language: language))) {
            Picker(
                AppLocaleSupport.localizedString("onboarding_activity_label", language: language),
                selection: activityLevelBinding
            ) {
                ForEach(ActivityLevel.allCases, id: \.self) { level in
                    Text(level.localizedTitle(language: language)).tag(level)
                }
            }

            Picker(
                AppLocaleSupport.localizedString("onboarding_goal_label", language: language),
                selection: goalTypeBinding
            ) {
                ForEach(GoalType.allCases, id: \.self) { goal in
                    Text(goal.localizedTitle(language: language)).tag(goal)
                }
            }
            .pickerStyle(.segmented)
        }
    }

    private var liveTargetsPreviewSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("onboarding_preview_title", language: language))) {
            if let targets = state.livePreviewTargets {
                VStack(alignment: .leading, spacing: 14) {
                    HStack(alignment: .firstTextBaseline) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(AppLocaleSupport.localizedString("onboarding_daily_calories", language: language))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            HStack(alignment: .firstTextBaseline, spacing: 4) {
                                Text("\(targets.dailyCalorieTarget)")
                                    .font(.system(size: 32, weight: .bold, design: .rounded))
                                    .foregroundStyle(Color.accentColor)
                                    .monospacedDigit()
                                Text(AppLocaleSupport.localizedString("unit_kcal", language: language))
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.secondary)
                            }
                        }

                        Spacer()

                        VStack(alignment: .trailing, spacing: 2) {
                            Text(
                                AppLocaleSupport.localizedFormat(
                                    "onboarding_bmr_format",
                                    language: language,
                                    Int(targets.bmrKcal.rounded())
                                )
                            )
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            Text(
                                AppLocaleSupport.localizedFormat(
                                    "onboarding_tdee_format",
                                    language: language,
                                    Int(targets.tdeeKcal.rounded())
                                )
                            )
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        }
                    }

                    if targets.wasClampedToSafeMinimum {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: "shield.lefthalf.filled")
                                .foregroundStyle(.orange)
                            Text(AppLocaleSupport.localizedString("onboarding_safe_minimum_notice", language: language))
                                .font(.caption)
                                .foregroundStyle(.primary)
                        }
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.orange.opacity(0.14), in: RoundedRectangle(cornerRadius: 10))
                    }

                    HStack(spacing: 8) {
                        OnboardingMacroChip(
                            title: AppLocaleSupport.localizedString("macro_protein", language: language),
                            value: "\(NumberFormatting.grams(targets.macros.proteinGrams)) \(AppLocaleSupport.localizedString("unit_g", language: language))",
                            tint: .blue
                        )
                        OnboardingMacroChip(
                            title: AppLocaleSupport.localizedString("macro_fat", language: language),
                            value: "\(NumberFormatting.grams(targets.macros.fatGrams)) \(AppLocaleSupport.localizedString("unit_g", language: language))",
                            tint: .orange
                        )
                        OnboardingMacroChip(
                            title: AppLocaleSupport.localizedString("macro_carbs", language: language),
                            value: "\(NumberFormatting.grams(targets.macros.carbsGrams)) \(AppLocaleSupport.localizedString("unit_g", language: language))",
                            tint: .green
                        )
                    }

                    HStack(spacing: 8) {
                        Image(systemName: "drop.fill")
                            .foregroundStyle(.cyan)
                        Text(AppLocaleSupport.localizedString("onboarding_water_target", language: language))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Spacer()
                        Text("\(targets.waterTargetMl) \(AppLocaleSupport.localizedString("unit_ml", language: language))")
                            .font(.subheadline.weight(.semibold))
                            .monospacedDigit()
                    }
                }
                .padding(.vertical, 4)
            } else if let previewError = state.previewError {
                Label(previewError, systemImage: "exclamationmark.triangle.fill")
                    .font(.subheadline)
                    .foregroundStyle(.orange)
            }
        }
    }

    private var disclaimerSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("onboarding_disclaimer_title", language: language))) {
            Text(AppLocaleSupport.localizedString("onboarding_disclaimer_body", language: language))
                .font(.footnote)
                .foregroundStyle(.secondary)

            Toggle(
                AppLocaleSupport.localizedString("onboarding_disclaimer_accept", language: language),
                isOn: disclaimerBinding
            )
        }
    }

    private var submitSection: some View {
        Section {
            if let submissionError = state.submissionError {
                Label(submissionError, systemImage: "exclamationmark.octagon.fill")
                    .font(.subheadline)
                    .foregroundStyle(.red)
            }

            Button {
                focusedField = nil
                _ = host.viewModel.completeOnboarding()
            } label: {
                HStack {
                    Spacer()
                    if state.isSaving {
                        ProgressView()
                            .tint(.white)
                    } else {
                        Text(AppLocaleSupport.localizedString("onboarding_complete_button", language: language))
                            .font(.headline)
                    }
                    Spacer()
                }
                .padding(.vertical, 4)
            }
            .buttonStyle(.borderedProminent)
            .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
            .listRowBackground(Color.clear)
            .disabled(!state.canSubmit)
        }
    }
}

private struct OnboardingMacroChip: View {
    let title: String
    let value: String
    let tint: Color

    var body: some View {
        VStack(spacing: 4) {
            Text(title)
                .font(.caption2.weight(.medium))
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(value)
                .font(.subheadline.bold())
                .foregroundStyle(tint)
                .monospacedDigit()
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(tint.opacity(0.10), in: RoundedRectangle(cornerRadius: 10))
    }
}
