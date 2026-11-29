import Foundation
import Shared
import SwiftUI

private struct AppLanguageEnvironmentKey: EnvironmentKey {
    static let defaultValue: AppLanguage = .en
}

extension EnvironmentValues {
    var appLanguage: AppLanguage {
        get { self[AppLanguageEnvironmentKey.self] }
        set { self[AppLanguageEnvironmentKey.self] = newValue }
    }
}

enum AppLocaleSupport {
    static func locale(for language: AppLanguage) -> Locale {
        Locale(identifier: language.code)
    }

    static func localizedBundle(for language: AppLanguage) -> Bundle {
        guard let path = Bundle.main.path(forResource: language.code, ofType: "lproj"),
              let bundle = Bundle(path: path) else {
            return .main
        }
        return bundle
    }

    static func localizedString(_ key: String, language: AppLanguage) -> String {
        localizedBundle(for: language).localizedString(forKey: key, value: nil, table: nil)
    }

    static func localizedFormat(_ key: String, language: AppLanguage, _ args: CVarArg...) -> String {
        let format = localizedString(key, language: language)
        return String(format: format, locale: locale(for: language), arguments: args)
    }
}
