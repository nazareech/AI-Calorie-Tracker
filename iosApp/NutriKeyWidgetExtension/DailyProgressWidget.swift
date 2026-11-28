import SwiftUI
import WidgetKit

struct DailyProgressEntry: TimelineEntry {
    let date: Date
}

struct DailyProgressProvider: TimelineProvider {
    func placeholder(in context: Context) -> DailyProgressEntry {
        DailyProgressEntry(date: Date())
    }

    func getSnapshot(in context: Context, completion: @escaping (DailyProgressEntry) -> Void) {
        completion(DailyProgressEntry(date: Date()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<DailyProgressEntry>) -> Void) {
        let now = Date()
        let nextMidnight = Calendar.current.startOfDay(
            for: Calendar.current.date(byAdding: .day, value: 1, to: now) ?? now
        )
        let entry = DailyProgressEntry(date: now)
        completion(Timeline(entries: [entry], policy: .after(nextMidnight)))
    }
}

struct DailyProgressWidgetEntryView: View {
    let entry: DailyProgressEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("app_name")
                .font(.headline)
            Text("widget_description")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .padding()
        .widgetBackground()
        .widgetURL(URL(string: "nutrikey://dashboard"))
    }
}

private extension View {
    @ViewBuilder
    func widgetBackground() -> some View {
        if #available(iOS 17.0, *) {
            containerBackground(.fill.tertiary, for: .widget)
        } else {
            background(Color(.systemBackground))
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
