import Foundation
import Shared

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
}
