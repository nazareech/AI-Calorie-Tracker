import Shared
import SwiftUI

struct DashboardView: View {
    @Environment(\.appLanguage) private var language
    @StateObject private var host: SharedViewModelHost<DashboardViewModel, DashboardUiState>

    let onAddMeal: (MealInputSource, String) -> Void
    let onEditMeal: (MealEntry) -> Void
    let onOpenWeeklyReport: () -> Void

    @State private var showDatePickerSheet = false
    @State private var isRequestingHealthPermission = false

    init(
        onAddMeal: @escaping (MealInputSource, String) -> Void,
        onEditMeal: @escaping (MealEntry) -> Void,
        onOpenWeeklyReport: @escaping () -> Void
    ) {
        self.onAddMeal = onAddMeal
        self.onEditMeal = onEditMeal
        self.onOpenWeeklyReport = onOpenWeeklyReport
        let vm = KoinHelper.shared.createDashboardViewModel()
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: DashboardUiState { host.state }

    private var selectedDateBinding: Binding<Date> {
        Binding(
            get: { IsoDateHelper.date(fromIso: state.selectedDate) ?? Date() },
            set: { newDate in
                host.viewModel.selectDate(isoDate: IsoDateHelper.isoString(from: newDate))
            }
        )
    }

    private var errorAlertPresented: Binding<Bool> {
        Binding(
            get: { state.errorMessage != nil },
            set: { presented in
                if !presented {
                    host.viewModel.clearError()
                }
            }
        )
    }

    var body: some View {
        NavigationStack {
            List {
                dateSwitcherSection

                if state.showMondayWeeklyReportBanner {
                    mondayWeeklyReportBannerSection
                }

                if let summary = state.summary {
                    Section(header: Text(AppLocaleSupport.localizedString("dashboard_section_nutrition", language: language))) {
                        CalorieProgressCardView(summary: summary)
                    }

                    hydrationSection(summary: summary)
                    activitySection(summary: summary)
                } else if state.isLoading {
                    Section {
                        HStack {
                            Spacer()
                            ProgressView()
                            Spacer()
                        }
                        .padding(.vertical, 24)
                    }
                }

                mealsSection
            }
            .listStyle(.insetGrouped)
            .keyboardDismissSupport(includeToolbar: false)
            .navigationTitle(AppLocaleSupport.localizedString("tab_dashboard", language: language))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    addMealMenuButton
                }
            }
            .refreshable {
                _ = host.viewModel.syncActivity()
            }
            .task {
                _ = host.viewModel.syncActivity()
            }
            .sheet(isPresented: $showDatePickerSheet) {
                datePickerSheet
            }
            .alert(
                AppLocaleSupport.localizedString("error_title", language: language),
                isPresented: errorAlertPresented
            ) {
                Button(AppLocaleSupport.localizedString("action_ok", language: language)) {
                    host.viewModel.clearError()
                }
            } message: {
                Text(state.errorMessage ?? "")
            }
        }
    }

    private var addMealMenuButton: some View {
        Menu {
            ForEach(MealInputSource.allCases, id: \.self) { mode in
                Button {
                    onAddMeal(mode, state.selectedDate)
                } label: {
                    Label(mode.localizedTitle(language: language), systemImage: mode.systemImageName)
                }
            }
        } label: {
            Image(systemName: "plus.circle.fill")
                .font(.title3)
        }
        .accessibilityLabel(AppLocaleSupport.localizedString("dashboard_add_meal", language: language))
    }

    private var dateSwitcherSection: some View {
        Section {
            HStack(spacing: 12) {
                Button {
                    host.viewModel.selectPreviousDay()
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.headline)
                        .frame(width: 34, height: 34)
                }
                .buttonStyle(.borderless)

                Spacer()

                Button {
                    showDatePickerSheet = true
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "calendar")
                            .foregroundStyle(Color.accentColor)
                        Text(
                            IsoDateHelper.displayLabel(
                                forIso: state.selectedDate,
                                isToday: state.isToday,
                                language: language
                            )
                        )
                        .font(.headline)
                        .foregroundStyle(.primary)
                    }
                }
                .buttonStyle(.borderless)

                Spacer()

                Button {
                    host.viewModel.selectNextDay()
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.headline)
                        .frame(width: 34, height: 34)
                }
                .buttonStyle(.borderless)
            }
            .padding(.vertical, 2)

            if !state.isToday {
                Button {
                    host.viewModel.selectToday()
                } label: {
                    HStack {
                        Spacer()
                        Label(
                            AppLocaleSupport.localizedString("dashboard_jump_today", language: language),
                            systemImage: "arrow.uturn.left.circle"
                        )
                        .font(.subheadline.weight(.medium))
                        Spacer()
                    }
                }
            }
        }
    }

    private var mondayWeeklyReportBannerSection: some View {
        Section {
            Button(action: onOpenWeeklyReport) {
                HStack(spacing: 12) {
                    Image(systemName: "sparkles.rectangle.stack.fill")
                        .font(.title2)
                        .foregroundStyle(.purple)

                    VStack(alignment: .leading, spacing: 4) {
                        Text(AppLocaleSupport.localizedString("dashboard_weekly_banner_title", language: language))
                            .font(.subheadline.bold())
                            .foregroundStyle(.primary)
                        Text(
                            AppLocaleSupport.localizedFormat(
                                "dashboard_weekly_banner_subtitle",
                                language: language,
                                IsoDateHelper.shortFormattedDate(
                                    forIso: state.previousCompletedWeekStartDate,
                                    language: language
                                )
                            )
                        )
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    }

                    Spacer()

                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                }
                .padding(.vertical, 4)
            }
            .listRowBackground(Color.purple.opacity(0.10))
        }
    }

    private func hydrationSection(summary: DailyNutritionSummary) -> some View {
        let progress = summary.waterTargetMl > 0
            ? min(max(Double(summary.waterConsumedMl) / Double(summary.waterTargetMl), 0), 1)
            : 0.0

        return Section(header: Text(AppLocaleSupport.localizedString("dashboard_section_water", language: language))) {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Label(
                        "\(summary.waterConsumedMl) / \(summary.waterTargetMl) \(AppLocaleSupport.localizedString("unit_ml", language: language))",
                        systemImage: "drop.fill"
                    )
                    .font(.headline)
                    .foregroundStyle(.cyan)
                    .monospacedDigit()

                    Spacer()

                    if state.isLoggingWater {
                        ProgressView()
                            .controlSize(.small)
                    }
                }

                ProgressView(value: progress)
                    .tint(.cyan)

                HStack(spacing: 8) {
                    quickWaterButton(amountMl: 150, prominent: false)
                    quickWaterButton(amountMl: 250, prominent: true)
                    quickWaterButton(amountMl: 500, prominent: false)

                    Button {
                        _ = host.viewModel.undoLastWater()
                    } label: {
                        Image(systemName: "arrow.uturn.backward")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(
                                (state.isLoggingWater || summary.waterConsumedMl == 0)
                                    ? Color.secondary.opacity(0.5)
                                    : Color.accentColor
                            )
                            .frame(minWidth: 40)
                            .padding(.vertical, 8)
                            .background(Color.secondary.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))
                            .contentShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                    .disabled(state.isLoggingWater || summary.waterConsumedMl == 0)
                    .accessibilityLabel(AppLocaleSupport.localizedString("action_undo", language: language))
                }
            }
            .padding(.vertical, 4)
        }
    }

    private func quickWaterButton(amountMl: Int32, prominent: Bool) -> some View {
        Button {
            _ = host.viewModel.addQuickWater(amountMl: amountMl)
        } label: {
            Text("+\(amountMl) \(AppLocaleSupport.localizedString("unit_ml", language: language))")
                .font(.caption.weight(.semibold))
                .foregroundStyle(prominent ? Color.cyan : Color.primary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(
                    prominent ? Color.cyan.opacity(0.16) : Color.secondary.opacity(0.14),
                    in: RoundedRectangle(cornerRadius: 8)
                )
                .contentShape(RoundedRectangle(cornerRadius: 8))
        }
        .buttonStyle(.plain)
        .disabled(state.isLoggingWater)
    }

    private func activitySection(summary: DailyNutritionSummary) -> some View {
        Section(header: Text(AppLocaleSupport.localizedString("dashboard_section_activity", language: language))) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 16) {
                    HStack(spacing: 8) {
                        Image(systemName: "figure.walk")
                            .font(.title3)
                            .foregroundStyle(.green)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(AppLocaleSupport.localizedString("dashboard_steps_label", language: language))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text("\(summary.stepsCount)")
                                .font(.headline)
                                .monospacedDigit()
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    HStack(spacing: 8) {
                        Image(systemName: "flame.fill")
                            .font(.title3)
                            .foregroundStyle(.orange)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(AppLocaleSupport.localizedString("dashboard_burned_label", language: language))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text("\(summary.activeCaloriesBurned) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                                .font(.headline)
                                .monospacedDigit()
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Button {
                        _ = host.viewModel.syncActivity()
                    } label: {
                        if state.isSyncingActivity {
                            ProgressView()
                                .controlSize(.small)
                        } else {
                            Image(systemName: "arrow.clockwise")
                        }
                    }
                    .buttonStyle(.borderless)
                    .disabled(state.isSyncingActivity)
                }

                if state.showActivityPermissionBanner || state.activityPermissionStatus == .permissionRequired {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(AppLocaleSupport.localizedString("dashboard_healthkit_banner", language: language))
                            .font(.caption)
                            .foregroundStyle(.secondary)

                        Button {
                            requestHealthKitAndSync()
                        } label: {
                            HStack(spacing: 6) {
                                if isRequestingHealthPermission {
                                    ProgressView()
                                        .controlSize(.small)
                                } else {
                                    Image(systemName: "heart.text.square.fill")
                                }
                                Text(AppLocaleSupport.localizedString("dashboard_healthkit_connect", language: language))
                                    .font(.caption.weight(.semibold))
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(.pink)
                        .disabled(isRequestingHealthPermission || !HealthKitPermissionRequester.isHealthDataAvailable)
                    }
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color.pink.opacity(0.08), in: RoundedRectangle(cornerRadius: 10))
                }
            }
            .padding(.vertical, 4)
        }
    }

    private var mealsSection: some View {
        Section(
            header: HStack {
                Text(AppLocaleSupport.localizedString("dashboard_section_meals", language: language))
                Spacer()
                Text("\(state.meals.count)")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
        ) {
            if state.meals.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "fork.knife.circle")
                        .font(.system(size: 36))
                        .foregroundStyle(.secondary)

                    Text(AppLocaleSupport.localizedString("dashboard_meals_empty_title", language: language))
                        .font(.subheadline.weight(.medium))

                    Text(AppLocaleSupport.localizedString("dashboard_meals_empty_subtitle", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)

                    HStack(spacing: 8) {
                        Button {
                            onAddMeal(.photoAi, state.selectedDate)
                        } label: {
                            Label(
                                MealInputSource.photoAi.localizedTitle(language: language),
                                systemImage: MealInputSource.photoAi.systemImageName
                            )
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Color.white)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 8))
                            .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)

                        Button {
                            onAddMeal(.manual, state.selectedDate)
                        } label: {
                            Label(
                                MealInputSource.manual.localizedTitle(language: language),
                                systemImage: MealInputSource.manual.systemImageName
                            )
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(Color.accentColor)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(Color.accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))
                            .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 16)
            } else {
                ForEach(state.meals, id: \.id) { meal in
                    HStack(alignment: .center, spacing: 8) {
                        Button {
                            onEditMeal(meal)
                        } label: {
                            MealRowView(meal: meal)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        Button {
                            onEditMeal(meal)
                        } label: {
                            Image(systemName: "pencil")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.secondary)
                                .frame(width: 30, height: 30)
                                .background(Color.secondary.opacity(0.10), in: RoundedRectangle(cornerRadius: 8))
                                .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(AppLocaleSupport.localizedString("action_edit", language: language))
                    }
                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                        Button(role: .destructive) {
                            _ = host.viewModel.deleteMeal(mealId: meal.id)
                        } label: {
                            Label(
                                AppLocaleSupport.localizedString("action_delete", language: language),
                                systemImage: "trash"
                            )
                        }

                        Button {
                            onEditMeal(meal)
                        } label: {
                            Label(
                                AppLocaleSupport.localizedString("action_edit", language: language),
                                systemImage: "pencil"
                            )
                        }
                        .tint(.accentColor)
                    }
                    .contextMenu {
                        Button {
                            onEditMeal(meal)
                        } label: {
                            Label(
                                AppLocaleSupport.localizedString("action_edit", language: language),
                                systemImage: "pencil"
                            )
                        }

                        Button(role: .destructive) {
                            _ = host.viewModel.deleteMeal(mealId: meal.id)
                        } label: {
                            Label(
                                AppLocaleSupport.localizedString("action_delete", language: language),
                                systemImage: "trash"
                            )
                        }
                    }
                }
            }
        }
    }

    private var datePickerSheet: some View {
        NavigationStack {
            VStack {
                DatePicker(
                    AppLocaleSupport.localizedString("dashboard_pick_date", language: language),
                    selection: selectedDateBinding,
                    displayedComponents: .date
                )
                .datePickerStyle(.graphical)
                .padding()
                Spacer()
            }
            .navigationTitle(AppLocaleSupport.localizedString("dashboard_pick_date", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(AppLocaleSupport.localizedString("action_done", language: language)) {
                        showDatePickerSheet = false
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .environment(\.appLanguage, language)
        .environment(\.locale, AppLocaleSupport.locale(for: language))
    }

    private func requestHealthKitAndSync() {
        isRequestingHealthPermission = true
        Task {
            _ = await HealthKitPermissionRequester.requestReadAuthorization()
            isRequestingHealthPermission = false
            _ = host.viewModel.syncActivity()
        }
    }
}

private struct MealRowView: View {
    @Environment(\.appLanguage) private var language

    let meal: MealEntry

    @State private var thumbnail: UIImage?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 12) {
                mealPhotoView

                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(meal.dishName)
                            .font(.headline)
                            .foregroundStyle(.primary)
                            .lineLimit(2)

                        Spacer()

                        Text("\(meal.totalCalories) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                            .font(.subheadline.bold())
                            .foregroundStyle(Color.accentColor)
                            .monospacedDigit()
                    }

                    HStack(spacing: 8) {
                        Label(
                            meal.mealType.localizedTitle(language: language),
                            systemImage: meal.mealType.systemImageName
                        )
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(.secondary)

                        Label(
                            meal.inputSource.localizedTitle(language: language),
                            systemImage: meal.inputSource.systemImageName
                        )
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    }

                    Text(
                        AppLocaleSupport.localizedFormat(
                            "meal_macros_inline_format",
                            language: language,
                            NumberFormatting.grams(meal.proteinGrams),
                            NumberFormatting.grams(meal.fatGrams),
                            NumberFormatting.grams(meal.carbsGrams)
                        )
                    )
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
                }
            }

            if !meal.ingredients.isEmpty {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(Array(meal.ingredients.prefix(3)), id: \.id) { ingredient in
                        HStack {
                            Text("• \(ingredient.name)")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                            Spacer()
                            Text("\(ingredient.weightGrams)\(AppLocaleSupport.localizedString("unit_g", language: language)) · \(ingredient.calories) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                                .font(.caption2)
                                .foregroundStyle(.tertiary)
                                .monospacedDigit()
                        }
                    }
                    if meal.ingredients.count > 3 {
                        Text(
                            AppLocaleSupport.localizedFormat(
                                "meal_more_ingredients_format",
                                language: language,
                                meal.ingredients.count - 3
                            )
                        )
                        .font(.caption2)
                        .foregroundStyle(.tertiary)
                    }
                }
                .padding(.leading, 64)
            }
        }
        .padding(.vertical, 4)
        .task(id: meal.photoLocalPath) {
            thumbnail = LocalMealPhotoLoader.loadImage(relativePath: meal.photoLocalPath)
        }
    }

    @ViewBuilder
    private var mealPhotoView: some View {
        if let thumbnail {
            Image(uiImage: thumbnail)
                .resizable()
                .scaledToFill()
                .frame(width: 52, height: 52)
                .clipShape(RoundedRectangle(cornerRadius: 10))
        } else {
            ZStack {
                RoundedRectangle(cornerRadius: 10)
                    .fill(Color.accentColor.opacity(0.12))
                Image(systemName: meal.mealType.systemImageName)
                    .font(.title3)
                    .foregroundStyle(Color.accentColor)
            }
            .frame(width: 52, height: 52)
        }
    }
}
