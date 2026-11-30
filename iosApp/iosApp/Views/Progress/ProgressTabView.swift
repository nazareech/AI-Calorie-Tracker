import Charts
import Shared
import SwiftUI

struct ProgressTabView: View {
    @Environment(\.appLanguage) private var language
    @StateObject private var host: SharedViewModelHost<ProgressViewModel, ProgressUiState>

    let weightLogTrigger: Int
    let onOpenSettings: () -> Void
    let onOpenWeeklyReport: (String?) -> Void

    @State private var showLogWeightSheet = false

    init(
        weightLogTrigger: Int,
        onOpenSettings: @escaping () -> Void,
        onOpenWeeklyReport: @escaping (String?) -> Void
    ) {
        self.weightLogTrigger = weightLogTrigger
        self.onOpenSettings = onOpenSettings
        self.onOpenWeeklyReport = onOpenWeeklyReport
        let vm = KoinHelper.shared.createProgressViewModel()
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: ProgressUiState { host.state }

    private var periodBinding: Binding<ProgressPeriod> {
        Binding(
            get: { state.selectedPeriod },
            set: { host.viewModel.selectPeriod(period: $0) }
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
            Group {
                if !state.progressTrackingEnabled {
                    disabledTrackingStateView
                } else {
                    activeProgressList
                }
            }
            .navigationTitle(AppLocaleSupport.localizedString("tab_progress", language: language))
            .toolbar {
                if state.progressTrackingEnabled {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            showLogWeightSheet = true
                        } label: {
                            Image(systemName: "plus.circle.fill")
                                .font(.title3)
                        }
                        .accessibilityLabel(AppLocaleSupport.localizedString("progress_log_weight_button", language: language))
                    }
                }
            }
            .sheet(isPresented: $showLogWeightSheet) {
                LogWeightSheet(
                    initialWeightKg: state.currentWeightKg?.doubleValue ?? 75.0,
                    isSaving: state.isLoggingWeight
                ) { weightKg, isoDate, note in
                    _ = host.viewModel.logWeight(weightKg: weightKg, date: isoDate, note: note)
                }
                .environment(\.appLanguage, language)
                .environment(\.locale, AppLocaleSupport.locale(for: language))
            }
            .onChange(of: weightLogTrigger) { newTrigger in
                if newTrigger > 0 && state.progressTrackingEnabled {
                    showLogWeightSheet = true
                }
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

    private var disabledTrackingStateView: some View {
        VStack(spacing: 18) {
            Spacer()

            Image(systemName: "chart.line.uptrend.xyaxis.circle")
                .font(.system(size: 56))
                .foregroundStyle(.secondary)

            Text(AppLocaleSupport.localizedString("progress_disabled_title", language: language))
                .font(.title3.bold())
                .multilineTextAlignment(.center)

            Text(AppLocaleSupport.localizedString("progress_disabled_subtitle", language: language))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 28)

            VStack(spacing: 10) {
                Button(action: onOpenSettings) {
                    Text(AppLocaleSupport.localizedString("progress_open_settings_button", language: language))
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)

                Button {
                    _ = host.viewModel.enableProgressTracking()
                } label: {
                    Text(AppLocaleSupport.localizedString("progress_enable_now_button", language: language))
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
            }
            .padding(.horizontal, 36)

            Spacer()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }

    private var activeProgressList: some View {
        List {
            weightSummaryAndChartSection
            weeklyReportsSection
            weightHistorySection
        }
        .listStyle(.insetGrouped)
        .keyboardDismissSupport(includeToolbar: false)
    }

    private var weightSummaryAndChartSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("progress_section_weight", language: language))) {
            Picker(
                AppLocaleSupport.localizedString("progress_period_label", language: language),
                selection: periodBinding
            ) {
                ForEach(ProgressPeriod.allCases, id: \.self) { period in
                    Text(period.localizedTitle(language: language)).tag(period)
                }
            }
            .pickerStyle(.segmented)

            HStack(spacing: 12) {
                weightMetricCard(
                    titleKey: "progress_current_weight",
                    valueText: state.currentWeightKg.map {
                        "\(NumberFormatting.grams($0.doubleValue)) \(AppLocaleSupport.localizedString("unit_kg", language: language))"
                    } ?? "—",
                    tint: .primary
                )

                weightMetricCard(
                    titleKey: "progress_target_weight",
                    valueText: state.targetWeightKg.map {
                        "\(NumberFormatting.grams($0.doubleValue)) \(AppLocaleSupport.localizedString("unit_kg", language: language))"
                    } ?? "—",
                    tint: .accentColor
                )

                weightMetricCard(
                    titleKey: "progress_period_delta",
                    valueText: formattedDelta(state.weightDeltaKg?.doubleValue),
                    tint: deltaColor(state.weightDeltaKg?.doubleValue)
                )
            }
            .padding(.vertical, 4)

            WeightTrendChartView(
                entries: state.weightEntries,
                targetWeightKg: state.targetWeightKg?.doubleValue
            )

            Button {
                showLogWeightSheet = true
            } label: {
                HStack {
                    Spacer()
                    Label(
                        AppLocaleSupport.localizedString("progress_log_weight_button", language: language),
                        systemImage: "scalemass.fill"
                    )
                    .font(.subheadline.weight(.semibold))
                    Spacer()
                }
            }
            .buttonStyle(.borderedProminent)
        }
    }

    private var weeklyReportsSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("progress_section_weekly_reports", language: language))) {
            Button {
                onOpenWeeklyReport(nil)
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "sparkles.rectangle.stack.fill")
                        .font(.title3)
                        .foregroundStyle(.purple)

                    VStack(alignment: .leading, spacing: 2) {
                        Text(AppLocaleSupport.localizedString("progress_latest_weekly_report_title", language: language))
                            .font(.subheadline.bold())
                            .foregroundStyle(.primary)
                        Text(AppLocaleSupport.localizedString("progress_latest_weekly_report_subtitle", language: language))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }

                    Spacer()

                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                }
                .padding(.vertical, 2)
            }

            if state.recentReports.isEmpty {
                Text(AppLocaleSupport.localizedString("progress_reports_archive_empty", language: language))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(state.recentReports, id: \.id) { reportItem in
                    Button {
                        onOpenWeeklyReport(reportItem.weekStartDate)
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(
                                    "\(IsoDateHelper.shortFormattedDate(forIso: reportItem.weekStartDate, language: language)) – \(IsoDateHelper.shortFormattedDate(forIso: reportItem.weekEndDate, language: language))"
                                )
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)

                                Text(reportItem.providerType.displayName)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
    }

    private var weightHistorySection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("progress_section_weight_history", language: language))) {
            if state.weightEntries.isEmpty {
                Text(AppLocaleSupport.localizedString("progress_weight_empty", language: language))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(Array(state.weightEntries.reversed()), id: \.id) { entry in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(IsoDateHelper.displayLabel(forIso: entry.date, isToday: false, language: language))
                                .font(.subheadline.weight(.medium))
                            if let note = entry.note, !note.isEmpty {
                                Text(note)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(2)
                            }
                        }
                        Spacer()
                        Text("\(NumberFormatting.grams(entry.weightKg)) \(AppLocaleSupport.localizedString("unit_kg", language: language))")
                            .font(.headline)
                            .monospacedDigit()
                    }
                    .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                        Button(role: .destructive) {
                            _ = host.viewModel.deleteWeightLog(logId: entry.id)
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

    private func weightMetricCard(titleKey: String, valueText: String, tint: Color) -> some View {
        VStack(spacing: 4) {
            Text(AppLocaleSupport.localizedString(titleKey, language: language))
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(valueText)
                .font(.subheadline.bold())
                .foregroundStyle(tint)
                .monospacedDigit()
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10))
    }

    private func formattedDelta(_ delta: Double?) -> String {
        guard let delta else { return "—" }
        let unit = AppLocaleSupport.localizedString("unit_kg", language: language)
        if delta > 0 {
            return "+\(NumberFormatting.grams(delta)) \(unit)"
        }
        return "\(NumberFormatting.grams(delta)) \(unit)"
    }

    private func deltaColor(_ delta: Double?) -> Color {
        guard let delta else { return .secondary }
        if delta < 0 { return .green }
        if delta > 0 { return .orange }
        return .secondary
    }
}

private struct WeightChartPoint: Identifiable {
    let id: String
    let date: Date
    let weightKg: Double
}

private struct WeightTrendChartView: View {
    @Environment(\.appLanguage) private var language

    let entries: [WeightLogEntry]
    let targetWeightKg: Double?

    private var points: [WeightChartPoint] {
        entries.compactMap { entry in
            guard let parsedDate = IsoDateHelper.date(fromIso: entry.date) else { return nil }
            return WeightChartPoint(id: entry.id, date: parsedDate, weightKg: entry.weightKg)
        }
    }

    private var yDomain: ClosedRange<Double> {
        var values = points.map(\.weightKg)
        if let targetWeightKg {
            values.append(targetWeightKg)
        }
        guard let minVal = values.min(), let maxVal = values.max() else {
            return 50...100
        }
        let padding = max(1.5, (maxVal - minVal) * 0.2)
        return max(20, minVal - padding)...(maxVal + padding)
    }

    var body: some View {
        if points.isEmpty {
            VStack(spacing: 8) {
                Image(systemName: "chart.xyaxis.line")
                    .font(.title2)
                    .foregroundStyle(.secondary)
                Text(AppLocaleSupport.localizedString("progress_chart_empty", language: language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .frame(height: 150)
        } else {
            Chart {
                ForEach(points) { point in
                    AreaMark(
                        x: .value("Date", point.date),
                        yStart: .value("Baseline", yDomain.lowerBound),
                        yEnd: .value("Weight", point.weightKg)
                    )
                    .foregroundStyle(
                        LinearGradient(
                            colors: [Color.accentColor.opacity(0.24), Color.accentColor.opacity(0.02)],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )

                    LineMark(
                        x: .value("Date", point.date),
                        y: .value("Weight", point.weightKg)
                    )
                    .foregroundStyle(Color.accentColor)
                    .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))

                    PointMark(
                        x: .value("Date", point.date),
                        y: .value("Weight", point.weightKg)
                    )
                    .foregroundStyle(Color.accentColor)
                    .symbolSize(36)
                }

                if let targetWeightKg {
                    RuleMark(y: .value("Target", targetWeightKg))
                        .foregroundStyle(.green.opacity(0.75))
                        .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                }
            }
            .chartYScale(domain: yDomain)
            .frame(height: 190)
            .padding(.vertical, 6)
        }
    }
}

private struct LogWeightSheet: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss

    let isSaving: Bool
    let onSubmit: (Double, String, String?) -> Void

    @State private var weightText: String
    @State private var selectedDate: Date = Date()
    @State private var noteText: String = ""

    init(
        initialWeightKg: Double,
        isSaving: Bool,
        onSubmit: @escaping (Double, String, String?) -> Void
    ) {
        self.isSaving = isSaving
        self.onSubmit = onSubmit
        _weightText = State(initialValue: NumberFormatting.grams(initialWeightKg))
    }

    private var parsedWeight: Double? {
        guard let value = NumberFormatting.parseDecimal(weightText),
              value >= 30.0, value <= 300.0 else {
            return nil
        }
        return value
    }

    var body: some View {
        NavigationStack {
            Form {
                Section(header: Text(AppLocaleSupport.localizedString("progress_log_weight_section", language: language))) {
                    HStack {
                        Text(AppLocaleSupport.localizedString("onboarding_weight_label", language: language))
                        Spacer()
                        TextField("75.0", text: $weightText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 86)
                        Text(AppLocaleSupport.localizedString("unit_kg", language: language))
                            .foregroundStyle(.secondary)
                    }

                    DatePicker(
                        AppLocaleSupport.localizedString("dashboard_pick_date", language: language),
                        selection: $selectedDate,
                        in: ...Date(),
                        displayedComponents: .date
                    )

                    TextField(
                        AppLocaleSupport.localizedString("progress_weight_note_placeholder", language: language),
                        text: $noteText,
                        axis: .vertical
                    )
                    .lineLimit(1...3)
                }

                Section {
                    Button {
                        guard let weight = parsedWeight else { return }
                        let trimmedNote = noteText.trimmingCharacters(in: .whitespacesAndNewlines)
                        onSubmit(
                            weight,
                            IsoDateHelper.isoString(from: selectedDate),
                            trimmedNote.isEmpty ? nil : trimmedNote
                        )
                        dismiss()
                    } label: {
                        HStack {
                            Spacer()
                            if isSaving {
                                ProgressView()
                                    .tint(.white)
                            } else {
                                Text(AppLocaleSupport.localizedString("action_save", language: language))
                                    .font(.headline)
                            }
                            Spacer()
                        }
                        .padding(.vertical, 4)
                    }
                    .buttonStyle(.borderedProminent)
                    .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                    .listRowBackground(Color.clear)
                    .disabled(parsedWeight == nil || isSaving)
                }
            }
            .navigationTitle(AppLocaleSupport.localizedString("progress_log_weight_button", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .keyboardDismissSupport()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium])
    }
}
