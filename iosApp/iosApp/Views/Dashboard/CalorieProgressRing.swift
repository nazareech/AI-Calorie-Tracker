import Shared
import SwiftUI

struct CalorieProgressCardView: View {
    @Environment(\.appLanguage) private var language

    let summary: DailyNutritionSummary

    private var isOverTarget: Bool {
        summary.caloriesRemaining < 0
    }

    private var calorieProgress: Double {
        guard summary.effectiveCalorieTarget > 0 else { return 0 }
        return min(max(Double(summary.caloriesConsumed) / Double(summary.effectiveCalorieTarget), 0), 1)
    }

    private var ringColor: Color {
        isOverTarget ? .red : .accentColor
    }

    var body: some View {
        VStack(spacing: 18) {
            HStack(spacing: 20) {
                ZStack {
                    Circle()
                        .stroke(ringColor.opacity(0.16), lineWidth: 14)

                    Circle()
                        .trim(from: 0, to: calorieProgress)
                        .stroke(
                            ringColor,
                            style: StrokeStyle(lineWidth: 14, lineCap: .round)
                        )
                        .rotationEffect(.degrees(-90))
                        .animation(.easeInOut(duration: 0.35), value: calorieProgress)

                    VStack(spacing: 2) {
                        Text(isOverTarget ? "+\(abs(summary.caloriesRemaining))" : "\(summary.caloriesRemaining)")
                            .font(.system(size: 24, weight: .bold, design: .rounded))
                            .foregroundStyle(isOverTarget ? .red : .primary)
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)

                        Text(
                            AppLocaleSupport.localizedString(
                                isOverTarget ? "dashboard_over_target" : "dashboard_remaining",
                                language: language
                            )
                        )
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(isOverTarget ? .red : .secondary)
                        .lineLimit(1)
                    }
                    .padding(.horizontal, 12)
                }
                .frame(width: 122, height: 122)

                VStack(alignment: .leading, spacing: 10) {
                    CalorieStatRow(
                        label: AppLocaleSupport.localizedString("dashboard_consumed", language: language),
                        value: "\(summary.caloriesConsumed) \(AppLocaleSupport.localizedString("unit_kcal", language: language))",
                        tint: .primary
                    )

                    CalorieStatRow(
                        label: AppLocaleSupport.localizedString("dashboard_target", language: language),
                        value: "\(summary.effectiveCalorieTarget) \(AppLocaleSupport.localizedString("unit_kcal", language: language))",
                        tint: .secondary
                    )

                    if summary.addBurnedCaloriesToTarget && summary.activeCaloriesBurned > 0 {
                        Label(
                            AppLocaleSupport.localizedFormat(
                                "dashboard_burned_bonus_format",
                                language: language,
                                Int(summary.activeCaloriesBurned)
                            ),
                            systemImage: "flame.fill"
                        )
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.orange)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(Color.orange.opacity(0.14), in: Capsule())
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }

            Divider()

            VStack(spacing: 10) {
                MacroProgressBarRow(
                    title: AppLocaleSupport.localizedString("macro_protein", language: language),
                    consumed: summary.proteinConsumedG,
                    target: summary.proteinTargetG,
                    unit: AppLocaleSupport.localizedString("unit_g", language: language),
                    tint: .blue
                )
                MacroProgressBarRow(
                    title: AppLocaleSupport.localizedString("macro_fat", language: language),
                    consumed: summary.fatConsumedG,
                    target: summary.fatTargetG,
                    unit: AppLocaleSupport.localizedString("unit_g", language: language),
                    tint: .orange
                )
                MacroProgressBarRow(
                    title: AppLocaleSupport.localizedString("macro_carbs", language: language),
                    consumed: summary.carbsConsumedG,
                    target: summary.carbsTargetG,
                    unit: AppLocaleSupport.localizedString("unit_g", language: language),
                    tint: .green
                )
            }
        }
        .padding(.vertical, 6)
    }
}

private struct CalorieStatRow: View {
    let label: String
    let value: String
    let tint: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.headline)
                .foregroundStyle(tint)
                .monospacedDigit()
        }
    }
}

private struct MacroProgressBarRow: View {
    let title: String
    let consumed: Double
    let target: Double
    let unit: String
    let tint: Color

    private var progress: Double {
        guard target > 0 else { return 0 }
        return min(max(consumed / target, 0), 1)
    }

    private var isOver: Bool {
        target > 0 && consumed > target
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title)
                    .font(.subheadline.weight(.medium))
                Spacer()
                Text("\(NumberFormatting.grams(consumed)) / \(NumberFormatting.grams(target)) \(unit)")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(isOver ? .red : .secondary)
                    .monospacedDigit()
            }
            ProgressView(value: progress)
                .tint(isOver ? .red : tint)
        }
    }
}
