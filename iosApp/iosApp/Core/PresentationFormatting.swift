import Foundation
import Shared
import SwiftUI
import UIKit

extension Data {
    func toKotlinByteArray() -> KotlinByteArray {
        let byteArray = KotlinByteArray(size: Int32(count))
        withUnsafeBytes { rawBuffer in
            guard let pointer = rawBuffer.bindMemory(to: Int8.self).baseAddress else { return }
            for index in 0..<count {
                byteArray.set(index: Int32(index), value: pointer[index])
            }
        }
        return byteArray
    }
}

extension KotlinByteArray {
    func toData() -> Data {
        let count = Int(size)
        guard count > 0 else { return Data() }
        var bytes = [UInt8](repeating: 0, count: count)
        for index in 0..<count {
            bytes[index] = UInt8(bitPattern: get(index: Int32(index)))
        }
        return Data(bytes)
    }
}

enum IsoDateHelper {
    private static func makeFormatter() -> DateFormatter {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter
    }

    static func date(fromIso isoString: String) -> Date? {
        makeFormatter().date(from: isoString.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    static func isoString(from date: Date) -> String {
        makeFormatter().string(from: date)
    }

    static func displayLabel(forIso isoString: String, isToday: Bool, language: AppLanguage) -> String {
        if isToday {
            return AppLocaleSupport.localizedString("date_today", language: language)
        }
        guard let date = date(fromIso: isoString) else { return isoString }
        if Calendar.current.isDateInYesterday(date) {
            return AppLocaleSupport.localizedString("date_yesterday", language: language)
        }
        if Calendar.current.isDateInTomorrow(date) {
            return AppLocaleSupport.localizedString("date_tomorrow", language: language)
        }
        let formatter = DateFormatter()
        formatter.locale = AppLocaleSupport.locale(for: language)
        formatter.dateStyle = .medium
        formatter.timeStyle = .none
        return formatter.string(from: date)
    }

    static func shortFormattedDate(forIso isoString: String, language: AppLanguage) -> String {
        guard let date = date(fromIso: isoString) else { return isoString }
        let formatter = DateFormatter()
        formatter.locale = AppLocaleSupport.locale(for: language)
        formatter.dateFormat = "d MMM"
        return formatter.string(from: date)
    }

    static func shortWeekday(forIso isoString: String, language: AppLanguage) -> String {
        guard let date = date(fromIso: isoString) else { return isoString }
        let formatter = DateFormatter()
        formatter.locale = AppLocaleSupport.locale(for: language)
        formatter.dateFormat = "EEE"
        return formatter.string(from: date)
    }

    static func timeDate(fromHHmm hhmm: String) -> Date {
        let parts = hhmm.split(separator: ":")
        let hour = parts.first.flatMap { Int($0) } ?? 9
        let minute = parts.count > 1 ? (Int(parts[1]) ?? 0) : 0
        var components = Calendar.current.dateComponents([.year, .month, .day], from: Date())
        components.hour = min(max(hour, 0), 23)
        components.minute = min(max(minute, 0), 59)
        return Calendar.current.date(from: components) ?? Date()
    }

    static func hhmmString(from date: Date) -> String {
        let components = Calendar.current.dateComponents([.hour, .minute], from: date)
        let hour = components.hour ?? 9
        let minute = components.minute ?? 0
        return String(format: "%02d:%02d", hour, minute)
    }

    static func weekdayName(isoDayOfWeek: Int32, language: AppLanguage) -> String {
        let key: String
        switch isoDayOfWeek {
        case 1: key = "weekday_monday"
        case 2: key = "weekday_tuesday"
        case 3: key = "weekday_wednesday"
        case 4: key = "weekday_thursday"
        case 5: key = "weekday_friday"
        case 6: key = "weekday_saturday"
        default: key = "weekday_sunday"
        }
        return AppLocaleSupport.localizedString(key, language: language)
    }
}

enum LocalMealPhotoLoader {
    static func loadImage(relativePath: String?) -> UIImage? {
        guard let relativePath, !relativePath.isEmpty else { return nil }
        guard let documentsURL = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return nil
        }
        let fileURL = documentsURL.appendingPathComponent(relativePath)
        guard FileManager.default.fileExists(atPath: fileURL.path) else { return nil }
        return UIImage(contentsOfFile: fileURL.path)
    }
}

enum NumberFormatting {
    static func grams(_ value: Double) -> String {
        if abs(value.rounded() - value) < 0.05 {
            return "\(Int(value.rounded()))"
        }
        return String(format: "%.1f", value)
    }

    static func parseDecimal(_ raw: String) -> Double? {
        let normalized = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: ".")
        return Double(normalized)
    }
}

extension Gender {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .male:
            return AppLocaleSupport.localizedString("gender_male", language: language)
        case .female:
            return AppLocaleSupport.localizedString("gender_female", language: language)
        }
    }
}

extension ActivityLevel {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .sedentary:
            return AppLocaleSupport.localizedString("activity_sedentary", language: language)
        case .light:
            return AppLocaleSupport.localizedString("activity_light", language: language)
        case .moderate:
            return AppLocaleSupport.localizedString("activity_moderate", language: language)
        case .active:
            return AppLocaleSupport.localizedString("activity_active", language: language)
        case .veryActive:
            return AppLocaleSupport.localizedString("activity_very_active", language: language)
        }
    }
}

extension GoalType {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .lose:
            return AppLocaleSupport.localizedString("goal_lose", language: language)
        case .maintain:
            return AppLocaleSupport.localizedString("goal_maintain", language: language)
        case .gain:
            return AppLocaleSupport.localizedString("goal_gain", language: language)
        }
    }
}

extension MealType {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .breakfast:
            return AppLocaleSupport.localizedString("meal_type_breakfast", language: language)
        case .lunch:
            return AppLocaleSupport.localizedString("meal_type_lunch", language: language)
        case .dinner:
            return AppLocaleSupport.localizedString("meal_type_dinner", language: language)
        case .snack:
            return AppLocaleSupport.localizedString("meal_type_snack", language: language)
        }
    }

    var systemImageName: String {
        switch self {
        case .breakfast: return "sunrise.fill"
        case .lunch: return "sun.max.fill"
        case .dinner: return "moon.stars.fill"
        case .snack: return "leaf.fill"
        }
    }
}

extension MealInputSource {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .photoAi:
            return AppLocaleSupport.localizedString("meal_mode_photo", language: language)
        case .textAi:
            return AppLocaleSupport.localizedString("meal_mode_text", language: language)
        case .barcode:
            return AppLocaleSupport.localizedString("meal_mode_barcode", language: language)
        case .manual:
            return AppLocaleSupport.localizedString("meal_mode_manual", language: language)
        }
    }

    var systemImageName: String {
        switch self {
        case .photoAi: return "camera.fill"
        case .textAi: return "text.bubble.fill"
        case .barcode: return "barcode.viewfinder"
        case .manual: return "square.and.pencil"
        }
    }
}

extension AiProviderType {
    var displayName: String {
        switch self {
        case .openai: return "OpenAI"
        case .gemini: return "Gemini"
        case .claude: return "Claude"
        case .kimi: return "Kimi"
        case .deepseek: return "DeepSeek"
        case .qwen: return "Qwen"
        case .groq: return "Groq"
        }
    }
}

enum PresentationErrorFormatter {
    static func message(for error: PresentationAiError, language: AppLanguage) -> String {
        switch onEnum(of: error) {
        case .missingApiKey:
            return AppLocaleSupport.localizedString("error_missing_api_key", language: language)
        case .invalidApiKey(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_invalid_api_key",
                language: language,
                payload.provider.displayName
            )
        case .quotaOrBalanceExceeded(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_quota_exceeded",
                language: language,
                payload.provider.displayName
            )
        case .visionNotSupported(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_vision_not_supported",
                language: language,
                payload.modelId,
                payload.provider.displayName
            )
        case .networkUnavailable:
            return AppLocaleSupport.localizedString("error_network_unavailable", language: language)
        case .timeout:
            return AppLocaleSupport.localizedString("error_timeout", language: language)
        case .providerServerError(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_provider_server",
                language: language,
                payload.provider.displayName,
                Int(payload.httpStatus)
            )
        case .invalidAiResponse:
            return AppLocaleSupport.localizedString("error_invalid_ai_response", language: language)
        case .barcodeNotFound(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_barcode_not_found",
                language: language,
                payload.barcode
            )
        case .invalidBarcode:
            return AppLocaleSupport.localizedString("error_invalid_barcode", language: language)
        case .validationError(let payload):
            return payload.message.isEmpty
                ? AppLocaleSupport.localizedString("error_validation_generic", language: language)
                : payload.message
        case .unexpected(let payload):
            return payload.message.isEmpty
                ? AppLocaleSupport.localizedString("error_unexpected", language: language)
                : payload.message
        }
    }
}

extension ChatToolActionType {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .logMeal:
            return AppLocaleSupport.localizedString("chat_action_log_meal", language: language)
        case .logWater:
            return AppLocaleSupport.localizedString("chat_action_log_water", language: language)
        case .logWeight:
            return AppLocaleSupport.localizedString("chat_action_log_weight", language: language)
        }
    }

    var systemImageName: String {
        switch self {
        case .logMeal: return "fork.knife"
        case .logWater: return "drop.fill"
        case .logWeight: return "scalemass.fill"
        }
    }

    var tintColor: Color {
        switch self {
        case .logMeal: return .green
        case .logWater: return .cyan
        case .logWeight: return .purple
        }
    }
}

extension ProgressPeriod {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .days7:
            return AppLocaleSupport.localizedString("progress_period_7d", language: language)
        case .days30:
            return AppLocaleSupport.localizedString("progress_period_30d", language: language)
        case .days90:
            return AppLocaleSupport.localizedString("progress_period_90d", language: language)
        case .all:
            return AppLocaleSupport.localizedString("progress_period_all", language: language)
        }
    }
}

extension BackupImportMode {
    func localizedTitle(language: AppLanguage) -> String {
        switch self {
        case .replaceAll:
            return AppLocaleSupport.localizedString("settings_backup_mode_replace", language: language)
        case .merge:
            return AppLocaleSupport.localizedString("settings_backup_mode_merge", language: language)
        }
    }
}

enum WeeklyReportErrorFormatter {
    static func message(for error: WeeklyReportError, language: AppLanguage) -> String {
        switch onEnum(of: error) {
        case .missingApiKey:
            return AppLocaleSupport.localizedString("error_missing_api_key", language: language)
        case .invalidApiKey(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_invalid_api_key",
                language: language,
                payload.provider.displayName
            )
        case .quotaOrBalanceExceeded(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_quota_exceeded",
                language: language,
                payload.provider.displayName
            )
        case .networkUnavailable:
            return AppLocaleSupport.localizedString("error_network_unavailable", language: language)
        case .timeout:
            return AppLocaleSupport.localizedString("error_timeout", language: language)
        case .providerServerError(let payload):
            return AppLocaleSupport.localizedFormat(
                "error_provider_server",
                language: language,
                payload.provider.displayName,
                Int(payload.httpStatus)
            )
        case .invalidAiResponse:
            return AppLocaleSupport.localizedString("error_invalid_ai_response", language: language)
        case .validationError(let payload):
            return payload.message.isEmpty
                ? AppLocaleSupport.localizedString("error_validation_generic", language: language)
                : payload.message
        case .unexpected(let payload):
            return payload.message.isEmpty
                ? AppLocaleSupport.localizedString("error_unexpected", language: language)
                : payload.message
        }
    }
}
