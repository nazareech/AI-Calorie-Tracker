import AppIntents
import SwiftUI
import WidgetKit

struct DailyProgressEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetDailySnapshotDTO
}

struct DailyProgressProvider: TimelineProvider {
    func placeholder(in context: Context) -> DailyProgressEntry {
        let now = Date()
        return DailyProgressEntry(
            date: now,
            snapshot: WidgetDailySnapshotDTO.empty(
                for: WidgetSnapshotStore.isoDateString(from: now),
                nowEpochMillis: WidgetSnapshotStore.epochMillis(from: now)
            )
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (DailyProgressEntry) -> Void) {
        let now = Date()
        completion(
            DailyProgressEntry(
                date: now,
                snapshot: WidgetSnapshotStore.loadSnapshot(for: now)
            )
        )
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<DailyProgressEntry>) -> Void) {
        let now = Date()
        let currentSnapshot = WidgetSnapshotStore.loadSnapshot(for: now)
        let nextMidnight = Calendar.current.startOfDay(
            for: Calendar.current.date(byAdding: .day, value: 1, to: now) ?? now
        )
        let tomorrowIso = WidgetSnapshotStore.isoDateString(from: nextMidnight)
        let midnightSnapshot = currentSnapshot.forDate(
            tomorrowIso,
            nowEpochMillis: WidgetSnapshotStore.epochMillis(from: nextMidnight)
        )

        let entries = [
            DailyProgressEntry(date: now, snapshot: currentSnapshot),
            DailyProgressEntry(date: nextMidnight, snapshot: midnightSnapshot)
        ]
        completion(Timeline(entries: entries, policy: .after(nextMidnight)))
    }
}

struct DailyProgressWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    let entry: DailyProgressEntry

    private var snapshot: WidgetDailySnapshotDTO { entry.snapshot }
    private var isOverTarget: Bool { snapshot.caloriesRemaining < 0 }

    private var remainingValueText: String {
        if isOverTarget {
            return "+\(abs(snapshot.caloriesRemaining)) kcal"
        }
        return "\(snapshot.caloriesRemaining) kcal"
    }

    private var remainingCaption: String {
        isOverTarget ? snapshot.labels.overTargetLabel : snapshot.labels.remainingLabel
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            // Header: Brand + Remaining / Over-target calories
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("NutriKey")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.tint)
                    Text("\(snapshot.caloriesConsumed) / \(snapshot.caloriesTarget) kcal")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 1) {
                    Text(remainingValueText)
                        .font(.headline.weight(.bold))
                        .foregroundStyle(isOverTarget ? Color.red : Color.primary)
                    Text(remainingCaption)
                        .font(.caption2)
                        .foregroundStyle(isOverTarget ? Color.red : Color.secondary)
                }
            }

            // Protein & Carbs
            HStack(spacing: 10) {
                MetricProgressView(
                    label: snapshot.labels.proteinLabel,
                    valueText: "\(snapshot.proteinConsumedG)/\(snapshot.proteinTargetG)g",
                    progress: computeProgress(snapshot.proteinConsumedG, snapshot.proteinTargetG)
                )
                MetricProgressView(
                    label: snapshot.labels.carbsLabel,
                    valueText: "\(snapshot.carbsConsumedG)/\(snapshot.carbsTargetG)g",
                    progress: computeProgress(snapshot.carbsConsumedG, snapshot.carbsTargetG)
                )
            }

            // Water (+ Fat in Large layout)
            HStack(spacing: 10) {
                MetricProgressView(
                    label: snapshot.labels.waterLabel,
                    valueText: "\(snapshot.waterConsumedMl)/\(snapshot.waterTargetMl) ml",
                    progress: computeProgress(snapshot.waterConsumedMl, snapshot.waterTargetMl)
                )
                if family == .systemLarge {
                    MetricProgressView(
                        label: snapshot.labels.fatLabel,
                        valueText: "\(snapshot.fatConsumedG)/\(snapshot.fatTargetG)g",
                        progress: computeProgress(snapshot.fatConsumedG, snapshot.fatTargetG)
                    )
                }
            }

            Spacer(minLength: 0)

            // Quick Actions: +250 ml (in-place AppIntent on iOS 17+) & + Meal photo deep link
            HStack(spacing: 8) {
                addWaterActionView
                if let addMealUrl = URL(string: "nutrikey://add-meal?mode=photo") {
                    Link(destination: addMealUrl) {
                        Text(snapshot.labels.addMealLabel)
                            .font(.caption.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                            .background(Color.accentColor.opacity(0.18), in: RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .widgetBackground()
        .widgetURL(URL(string: "nutrikey://dashboard"))
    }

    @ViewBuilder
    private var addWaterActionView: some View {
        if #available(iOS 17.0, *) {
            Button(intent: AddWaterIntent()) {
                Text(snapshot.labels.addWater250Label)
                    .font(.caption.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                    .background(Color.blue.opacity(0.16), in: RoundedRectangle(cornerRadius: 8))
            }
            .buttonStyle(.plain)
        } else if let dashboardUrl = URL(string: "nutrikey://dashboard") {
            Link(destination: dashboardUrl) {
                Text(snapshot.labels.addWater250Label)
                    .font(.caption.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                    .background(Color.blue.opacity(0.16), in: RoundedRectangle(cornerRadius: 8))
            }
            .buttonStyle(.plain)
        }
    }

    private func computeProgress(_ consumed: Int, _ target: Int) -> Double {
        guard target > 0 else { return 0.0 }
        return min(max(Double(consumed) / Double(target), 0.0), 1.0)
    }
}

private struct MetricProgressView: View {
    let label: String
    let valueText: String
    let progress: Double

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 4) {
                Text(label)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                Spacer(minLength: 2)
                Text(valueText)
                    .font(.caption2.weight(.medium))
                    .lineLimit(1)
            }
            ProgressView(value: progress)
                .progressViewStyle(.linear)
        }
    }
}

private extension View {
    @ViewBuilder
    func widgetBackground() -> some View {
        if #available(iOS 17.0, *) {
            containerBackground(.fill.tertiary, for: .widget)
        } else {
            padding(12)
                .background(Color(.systemBackground))
        }
    }
}

struct DailyProgressWidget: Widget {
    let kind: String = "DailyProgressWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: DailyProgressProvider()) { entry in
            DailyProgressWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("widget_display_name")
        .description("widget_description")
        .supportedFamilies([.systemMedium, .systemLarge])
    }
}

@main
struct NutriKeyWidgetBundle: WidgetBundle {
    var body: some Widget {
        DailyProgressWidget()
    }
}
