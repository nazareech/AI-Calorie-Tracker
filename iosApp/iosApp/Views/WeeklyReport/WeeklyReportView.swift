import Charts
import Shared
import SwiftUI

struct WeeklyReportView: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss
    @StateObject private var host: SharedViewModelHost<WeeklyReportViewModel, WeeklyReportUiState>

    private let initialWeekStartDate: String?
    @State private var quickWeightText: String = ""

    init(initialWeekStartDate: String? = nil) {
        self.initialWeekStartDate = initialWeekStartDate
        let vm = KoinHelper.shared.createWeeklyReportViewModel()
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: WeeklyReportUiState { host.state }

    private var parsedQuickWeight: Double? {
        guard let value = NumberFormatting.parseDecimal(quickWeightText),
              value >= 30.0, value <= 300.0 else {
            return nil
        }
        return value
    }

    var body: some View {
        NavigationStack {
            List {
                weekHeaderSection

                if let error = state.error {
                    errorBannerSection(error: error)
                }

                if state.isLoadingLocalStats && state.localStats == nil {
                    Section {
                        HStack {
                            Spacer()
                            ProgressView()
                            Spacer()
                        }
                        .padding(.vertical, 24)
                    }
                }

                if let stats = state.localStats {
                    calorieChartSection(stats: stats)
                    localMetricsSection(stats: stats)
                }

                if state.showQuickWeightPrompt {
                    quickWeightPromptSection
                }

                aiDigestSection

                if !state.archiveItems.isEmpty {
                    archiveSection
                }
            }
            .listStyle(.insetGrouped)
            .keyboardDismissSupport()
            .navigationTitle(AppLocaleSupport.localizedString("weekly_report_title", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(AppLocaleSupport.localizedString("action_done", language: language)) {
                        dismiss()
                    }
                }
            }
            .task {
                if let initialWeekStartDate {
                    _ = host.viewModel.selectWeek(weekStartDate: initialWeekStartDate)
                } else {
                    _ = host.viewModel.loadPreviousCompletedWeek()
                }
            }
        }
    }

    private var weekHeaderSection: some View {
        Section {
            HStack(spacing: 12) {
                Image(systemName: "calendar.badge.clock")
                    .font(.title2)
                    .foregroundStyle(Color.accentColor)

                VStack(alignment: .leading, spacing: 2) {
                    Text(
                        "\(IsoDateHelper.shortFormattedDate(forIso: state.selectedWeekStartDate, language: language)) – \(IsoDateHelper.shortFormattedDate(forIso: state.selectedWeekEndDate, language: language))"
                    )
                    .font(.headline)

                    Text(AppLocaleSupport.localizedString("weekly_report_offline_subtitle", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Spacer()
            }
            .padding(.vertical, 2)
        }
    }

    private func errorBannerSection(error: WeeklyReportError) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundStyle(.red)
                    Text(WeeklyReportErrorFormatter.message(for: error, language: language))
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

                Button {
                    _ = host.viewModel.retryGenerateAiReport()
                } label: {
                    Label(
                        AppLocaleSupport.localizedString("action_retry", language: language),
                        systemImage: "arrow.clockwise"
                    )
                    .font(.subheadline.weight(.semibold))
                }
                .buttonStyle(.borderedProminent)
                .tint(.red)
                .disabled(state.isGeneratingAiReport)
            }
            .padding(.vertical, 4)
        }
    }

    private func calorieChartSection(stats: WeeklyLocalStats) -> some View {
        let barPoints = stats.days.map { day in
            WeeklyCalorieBarPoint(
                id: day.date,
                dayLabel: IsoDateHelper.shortWeekday(forIso: day.date, language: language),
                calories: Int(day.caloriesConsumed),
                isWithinTarget: day.isWithinCalorieTarget,
                hasMeals: day.hasMeals
            )
        }

        return Section(header: Text(AppLocaleSupport.localizedString("weekly_chart_title", language: language))) {
            Chart {
                ForEach(barPoints) { point in
                    BarMark(
                        x: .value("Day", point.dayLabel),
                        y: .value("Calories", point.calories)
                    )
                    .foregroundStyle(barColor(for: point))
                    .cornerRadius(6)
                }

                if stats.averageCalorieTarget > 0 {
                    RuleMark(y: .value("Target", Int(stats.averageCalorieTarget)))
                        .foregroundStyle(.secondary)
                        .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                        .annotation(position: .top, alignment: .trailing) {
                            Text("\(stats.averageCalorieTarget) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(.secondary)
                        }
                }
            }
            .frame(height: 195)
            .padding(.vertical, 6)
        }
    }

    private func barColor(for point: WeeklyCalorieBarPoint) -> Color {
        guard point.hasMeals else { return Color.secondary.opacity(0.25) }
        return point.isWithinTarget ? .green : .orange
    }

    private func localMetricsSection(stats: WeeklyLocalStats) -> some View {
        Section(header: Text(AppLocaleSupport.localizedString("weekly_local_stats_section", language: language))) {
            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                weeklyStatTile(
                    titleKey: "weekly_stat_logged_days",
                    value: "\(stats.loggedDaysCount) / 7",
                    tint: .accentColor
                )
                weeklyStatTile(
                    titleKey: "weekly_stat_days_on_target",
                    value: "\(stats.daysWithinTargetCount) / \(max(1, stats.loggedDaysCount))",
                    tint: .green
                )
                weeklyStatTile(
                    titleKey: "weekly_stat_avg_calories",
                    value: "\(stats.averageCalories) \(AppLocaleSupport.localizedString("unit_kcal", language: language))",
                    subtitle: formattedDeviation(stats.averageCalorieDeviationPercent),
                    tint: .primary
                )
                weeklyStatTile(
                    titleKey: "weekly_stat_avg_steps",
                    value: "\(stats.averageSteps)",
                    tint: .orange
                )
                weeklyStatTile(
                    titleKey: "weekly_stat_avg_water",
                    value: "\(stats.averageWaterMl) \(AppLocaleSupport.localizedString("unit_ml", language: language))",
                    tint: .cyan
                )
                if let trend = stats.weightTrend {
                    weeklyStatTile(
                        titleKey: "weekly_stat_weight_delta",
                        value: formattedWeightDelta(trend.deltaKg),
                        subtitle: "\(NumberFormatting.grams(trend.startWeightKg)) → \(NumberFormatting.grams(trend.endWeightKg)) \(AppLocaleSupport.localizedString("unit_kg", language: language))",
                        tint: .purple
                    )
                }
            }
            .padding(.vertical, 4)

            HStack(spacing: 8) {
                macroMiniPill(
                    titleKey: "macro_protein",
                    grams: stats.averageProteinGrams,
                    tint: .blue
                )
                macroMiniPill(
                    titleKey: "macro_fat",
                    grams: stats.averageFatGrams,
                    tint: .orange
                )
                macroMiniPill(
                    titleKey: "macro_carbs",
                    grams: stats.averageCarbsGrams,
                    tint: .green
                )
            }
            .padding(.vertical, 2)
        }
    }

    private var quickWeightPromptSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("weekly_quick_weight_title", language: language))) {
            Text(AppLocaleSupport.localizedString("weekly_quick_weight_subtitle", language: language))
                .font(.footnote)
                .foregroundStyle(.secondary)

            HStack {
                TextField(
                    AppLocaleSupport.localizedString("onboarding_weight_label", language: language),
                    text: $quickWeightText
                )
                .keyboardType(.decimalPad)

                Text(AppLocaleSupport.localizedString("unit_kg", language: language))
                    .foregroundStyle(.secondary)

                let saveDisabled = parsedQuickWeight == nil || state.isSubmittingWeight
                Button {
                    guard let weight = parsedQuickWeight else { return }
                    KeyboardDismiss.dismiss()
                    _ = host.viewModel.submitQuickWeight(weightKg: weight, note: nil)
                    quickWeightText = ""
                } label: {
                    Group {
                        if state.isSubmittingWeight {
                            ProgressView()
                                .controlSize(.small)
                                .tint(.white)
                        } else {
                            Text(AppLocaleSupport.localizedString("action_save", language: language))
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(
                        saveDisabled ? Color.accentColor.opacity(0.45) : Color.accentColor,
                        in: RoundedRectangle(cornerRadius: 8)
                    )
                    .contentShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)
                .disabled(saveDisabled)
            }
        }
    }

    private var aiDigestSection: some View {
        Section(
            header: Text(AppLocaleSupport.localizedString("weekly_ai_digest_section", language: language)),
            footer: Text(AppLocaleSupport.localizedString("weekly_ai_foreground_note", language: language))
        ) {
            if let provider = state.activeProviderType, let modelId = state.activeModelId {
                HStack {
                    Text(AppLocaleSupport.localizedString("weekly_active_provider_label", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Spacer()
                    Text("\(provider.displayName) · \(modelId)")
                        .font(.caption.weight(.semibold))
                }
            }

            Button {
                _ = host.viewModel.generateAiReport(forceRegenerate: state.report != nil)
            } label: {
                HStack {
                    Spacer()
                    if state.isGeneratingAiReport {
                        ProgressView()
                            .tint(.white)
                        Text(AppLocaleSupport.localizedString("weekly_generating_ai", language: language))
                            .font(.headline)
                    } else {
                        Label(
                            AppLocaleSupport.localizedString(
                                state.report == nil ? "weekly_generate_ai_button" : "weekly_regenerate_ai_button",
                                language: language
                            ),
                            systemImage: "sparkles"
                        )
                        .font(.headline)
                    }
                    Spacer()
                }
                .padding(.vertical, 4)
            }
            .buttonStyle(.borderedProminent)
            .tint(.purple)
            .disabled(state.isGeneratingAiReport || state.localStats == nil)

            if let report = state.report {
                MarkdownBlocksView(markdown: report.markdownReport)
                    .padding(.vertical, 4)
            }
        }
    }

    private var archiveSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("weekly_archive_section", language: language))) {
            ForEach(state.archiveItems, id: \.id) { item in
                Button {
                    _ = host.viewModel.selectWeek(weekStartDate: item.weekStartDate)
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(
                                "\(IsoDateHelper.shortFormattedDate(forIso: item.weekStartDate, language: language)) – \(IsoDateHelper.shortFormattedDate(forIso: item.weekEndDate, language: language))"
                            )
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.primary)
                            Text(item.providerType.displayName)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if item.weekStartDate == state.selectedWeekStartDate {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(Color.accentColor)
                        }
                    }
                }
            }
        }
    }

    private func weeklyStatTile(
        titleKey: String,
        value: String,
        subtitle: String? = nil,
        tint: Color
    ) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(AppLocaleSupport.localizedString(titleKey, language: language))
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(value)
                .font(.headline)
                .foregroundStyle(tint)
                .monospacedDigit()
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            if let subtitle {
                Text(subtitle)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10))
    }

    private func macroMiniPill(titleKey: String, grams: Double, tint: Color) -> some View {
        VStack(spacing: 2) {
            Text(AppLocaleSupport.localizedString(titleKey, language: language))
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text("\(NumberFormatting.grams(grams)) \(AppLocaleSupport.localizedString("unit_g", language: language))")
                .font(.subheadline.bold())
                .foregroundStyle(tint)
                .monospacedDigit()
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(tint.opacity(0.10), in: RoundedRectangle(cornerRadius: 10))
    }

    private func formattedDeviation(_ percent: Double) -> String {
        let rounded = Int(percent.rounded())
        return rounded >= 0 ? "+\(rounded)%" : "\(rounded)%"
    }

    private func formattedWeightDelta(_ delta: Double) -> String {
        let unit = AppLocaleSupport.localizedString("unit_kg", language: language)
        if delta > 0 {
            return "+\(NumberFormatting.grams(delta)) \(unit)"
        }
        return "\(NumberFormatting.grams(delta)) \(unit)"
    }
}

private struct WeeklyCalorieBarPoint: Identifiable {
    let id: String
    let dayLabel: String
    let calories: Int
    let isWithinTarget: Bool
    let hasMeals: Bool
}

private struct MarkdownBlocksView: View {
    let markdown: String

    private var lines: [String] {
        markdown
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(lines.enumerated()), id: \.offset) { _, rawLine in
                renderedLine(rawLine)
            }
        }
        .textSelection(.enabled)
    }

    @ViewBuilder
    private func renderedLine(_ line: String) -> some View {
        if line.hasPrefix("### ") {
            inlineMarkdownText(String(line.dropFirst(4)))
                .font(.subheadline.bold())
                .padding(.top, 4)
        } else if line.hasPrefix("## ") {
            inlineMarkdownText(String(line.dropFirst(3)))
                .font(.headline)
                .padding(.top, 6)
        } else if line.hasPrefix("# ") {
            inlineMarkdownText(String(line.dropFirst(2)))
                .font(.title3.bold())
                .padding(.top, 6)
        } else if line.hasPrefix("- ") || line.hasPrefix("* ") {
            HStack(alignment: .top, spacing: 6) {
                Text("•")
                    .font(.body.bold())
                    .foregroundStyle(Color.accentColor)
                inlineMarkdownText(String(line.dropFirst(2)))
                    .font(.body)
            }
        } else {
            inlineMarkdownText(line)
                .font(.body)
        }
    }

    private func inlineMarkdownText(_ text: String) -> Text {
        if let attributed = try? AttributedString(markdown: text) {
            return Text(attributed)
        }
        return Text(text)
    }
}
