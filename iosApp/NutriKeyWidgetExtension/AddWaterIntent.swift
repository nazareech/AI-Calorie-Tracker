import AppIntents
import Foundation
import WidgetKit

struct WidgetLocalizedLabelsDTO: Codable {
    let remainingLabel: String
    let overTargetLabel: String
    let proteinLabel: String
    let carbsLabel: String
    let fatLabel: String
    let waterLabel: String
    let addWater250Label: String
    let addMealLabel: String

    enum CodingKeys: String, CodingKey {
        case remainingLabel
        case overTargetLabel
        case proteinLabel
        case carbsLabel
        case fatLabel
        case waterLabel
        case addWater250Label
        case addMealLabel
    }

    init(
        remainingLabel: String,
        overTargetLabel: String,
        proteinLabel: String,
        carbsLabel: String,
        fatLabel: String,
        waterLabel: String,
        addWater250Label: String,
        addMealLabel: String
    ) {
        self.remainingLabel = remainingLabel
        self.overTargetLabel = overTargetLabel
        self.proteinLabel = proteinLabel
        self.carbsLabel = carbsLabel
        self.fatLabel = fatLabel
        self.waterLabel = waterLabel
        self.addWater250Label = addWater250Label
        self.addMealLabel = addMealLabel
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        remainingLabel = try container.decode(String.self, forKey: .remainingLabel)
        overTargetLabel = try container.decode(String.self, forKey: .overTargetLabel)
        proteinLabel = try container.decode(String.self, forKey: .proteinLabel)
        carbsLabel = try container.decode(String.self, forKey: .carbsLabel)
        fatLabel = try container.decodeIfPresent(String.self, forKey: .fatLabel) ?? "Fat"
        waterLabel = try container.decode(String.self, forKey: .waterLabel)
        addWater250Label = try container.decode(String.self, forKey: .addWater250Label)
        addMealLabel = try container.decode(String.self, forKey: .addMealLabel)
    }

    static func fallback(forLanguageCode code: String) -> WidgetLocalizedLabelsDTO {
        switch code.lowercased() {
        case let lang where lang.hasPrefix("uk"):
            return WidgetLocalizedLabelsDTO(
                remainingLabel: "Залишилось",
                overTargetLabel: "Понад норму",
                proteinLabel: "Білки",
                carbsLabel: "Вуглеводи",
                fatLabel: "Жири",
                waterLabel: "Вода",
                addWater250Label: "+250 мл",
                addMealLabel: "+ Їжа"
            )
        case let lang where lang.hasPrefix("pl"):
            return WidgetLocalizedLabelsDTO(
                remainingLabel: "Pozostało",
                overTargetLabel: "Ponad normę",
                proteinLabel: "Białko",
                carbsLabel: "Węglowodany",
                fatLabel: "Tłuszcze",
                waterLabel: "Woda",
                addWater250Label: "+250 ml",
                addMealLabel: "+ Posiłek"
            )
        default:
            return WidgetLocalizedLabelsDTO(
                remainingLabel: "Remaining",
                overTargetLabel: "Over target",
                proteinLabel: "Protein",
                carbsLabel: "Carbs",
                fatLabel: "Fat",
                waterLabel: "Water",
                addWater250Label: "+250 ml",
                addMealLabel: "+ Meal"
            )
        }
    }
}

struct WidgetDailySnapshotDTO: Codable {
    let date: String
    let caloriesConsumed: Int
    let caloriesTarget: Int
    let caloriesRemaining: Int
    let proteinConsumedG: Int
    let proteinTargetG: Int
    let carbsConsumedG: Int
    let carbsTargetG: Int
    let fatConsumedG: Int
    let fatTargetG: Int
    let waterConsumedMl: Int
    let waterTargetMl: Int
    let languageCode: String
    let labels: WidgetLocalizedLabelsDTO
    let updatedAtEpochMillis: Int64

    func forDate(_ todayIsoDate: String, nowEpochMillis: Int64) -> WidgetDailySnapshotDTO {
        if date == todayIsoDate {
            return self
        }
        return WidgetDailySnapshotDTO(
            date: todayIsoDate,
            caloriesConsumed: 0,
            caloriesTarget: caloriesTarget,
            caloriesRemaining: caloriesTarget,
            proteinConsumedG: 0,
            proteinTargetG: proteinTargetG,
            carbsConsumedG: 0,
            carbsTargetG: carbsTargetG,
            fatConsumedG: 0,
            fatTargetG: fatTargetG,
            waterConsumedMl: 0,
            waterTargetMl: waterTargetMl,
            languageCode: languageCode,
            labels: labels,
            updatedAtEpochMillis: nowEpochMillis
        )
    }

    func addingWater(_ amountMl: Int, nowEpochMillis: Int64) -> WidgetDailySnapshotDTO {
        WidgetDailySnapshotDTO(
            date: date,
            caloriesConsumed: caloriesConsumed,
            caloriesTarget: caloriesTarget,
            caloriesRemaining: caloriesRemaining,
            proteinConsumedG: proteinConsumedG,
            proteinTargetG: proteinTargetG,
            carbsConsumedG: carbsConsumedG,
            carbsTargetG: carbsTargetG,
            fatConsumedG: fatConsumedG,
            fatTargetG: fatTargetG,
            waterConsumedMl: max(0, waterConsumedMl + amountMl),
            waterTargetMl: waterTargetMl,
            languageCode: languageCode,
            labels: labels,
            updatedAtEpochMillis: nowEpochMillis
        )
    }

    static func empty(for isoDate: String, nowEpochMillis: Int64) -> WidgetDailySnapshotDTO {
        let code = Locale.preferredLanguages.first ?? "en"
        return WidgetDailySnapshotDTO(
            date: isoDate,
            caloriesConsumed: 0,
            caloriesTarget: 2000,
            caloriesRemaining: 2000,
            proteinConsumedG: 0,
            proteinTargetG: 150,
            carbsConsumedG: 0,
            carbsTargetG: 200,
            fatConsumedG: 0,
            fatTargetG: 65,
            waterConsumedMl: 0,
            waterTargetMl: 2000,
            languageCode: code,
            labels: WidgetLocalizedLabelsDTO.fallback(forLanguageCode: code),
            updatedAtEpochMillis: nowEpochMillis
        )
    }
}

struct PendingWidgetWaterDeltaDTO: Codable {
    let id: String
    let date: String
    let amountMl: Int
    let timestampEpochMillis: Int64
}

/// Pure App Group `UserDefaults` storage used by the WidgetKit extension.
/// Deliberately avoids opening Room SQLite inside the extension process (avoiding 0xdead10cc
/// termination and strict iOS extension memory limits).
enum WidgetSnapshotStore {
    static let appGroupId = "group.com.nazareech.nutrikey.shared"
    static let snapshotKey = "nutrikey_widget_snapshot_json"
    static let pendingWaterDeltasKey = "pending_widget_water_deltas"

    private static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroupId) ?? .standard
    }

    static func isoDateString(from date: Date) -> String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: date)
    }

    static func epochMillis(from date: Date) -> Int64 {
        Int64(date.timeIntervalSince1970 * 1000.0)
    }

    static func loadSnapshot(for date: Date = Date()) -> WidgetDailySnapshotDTO {
        let todayIso = isoDateString(from: date)
        let nowMs = epochMillis(from: date)
        guard
            let raw = defaults.string(forKey: snapshotKey),
            let data = raw.data(using: .utf8),
            let decoded = try? JSONDecoder().decode(WidgetDailySnapshotDTO.self, from: data)
        else {
            return WidgetDailySnapshotDTO.empty(for: todayIso, nowEpochMillis: nowMs)
        }
        return decoded.forDate(todayIso, nowEpochMillis: nowMs)
    }

    static func saveSnapshot(_ snapshot: WidgetDailySnapshotDTO) {
        guard
            let data = try? JSONEncoder().encode(snapshot),
            let encoded = String(data: data, encoding: .utf8)
        else { return }
        defaults.set(encoded, forKey: snapshotKey)
    }

    static func appendPendingWaterDelta(_ delta: PendingWidgetWaterDeltaDTO) {
        var queue = loadPendingWaterDeltas()
        queue.append(delta)
        guard
            let data = try? JSONEncoder().encode(queue),
            let encoded = String(data: data, encoding: .utf8)
        else { return }
        defaults.set(encoded, forKey: pendingWaterDeltasKey)
    }

    static func loadPendingWaterDeltas() -> [PendingWidgetWaterDeltaDTO] {
        guard
            let raw = defaults.string(forKey: pendingWaterDeltasKey),
            let data = raw.data(using: .utf8),
            let decoded = try? JSONDecoder().decode([PendingWidgetWaterDeltaDTO].self, from: data)
        else {
            return []
        }
        return decoded
    }
}

/// Interactive iOS 17+ WidgetKit AppIntent that optimistically increments water by `+250 ml`
/// in App Group `UserDefaults` and queues a durable delta for Room sync on next app launch,
/// without opening the main app or touching SQLite from the extension.
@available(iOS 17.0, *)
struct AddWaterIntent: AppIntent {
    static var title: LocalizedStringResource = "Add 250 ml Water"
    static var openAppWhenRun: Bool = false

    static let quickAddWaterMl: Int = 250

    func perform() async throws -> some IntentResult {
        let now = Date()
        let todayIso = WidgetSnapshotStore.isoDateString(from: now)
        let nowMs = WidgetSnapshotStore.epochMillis(from: now)

        let current = WidgetSnapshotStore.loadSnapshot(for: now)
        let optimistic = current.addingWater(Self.quickAddWaterMl, nowEpochMillis: nowMs)
        WidgetSnapshotStore.saveSnapshot(optimistic)

        let delta = PendingWidgetWaterDeltaDTO(
            id: UUID().uuidString,
            date: todayIso,
            amountMl: Self.quickAddWaterMl,
            timestampEpochMillis: nowMs
        )
        WidgetSnapshotStore.appendPendingWaterDelta(delta)

        WidgetCenter.shared.reloadAllTimelines()
        return .result()
    }
}
