import Shared
import SwiftUI
import UIKit

enum KeyboardDismiss {
    static func dismiss() {
        UIApplication.shared.sendAction(
            #selector(UIResponder.resignFirstResponder),
            to: nil,
            from: nil,
            for: nil
        )
    }
}

private struct KeyboardDismissModifier: ViewModifier {
    @Environment(\.appLanguage) private var language
    let includeToolbar: Bool

    func body(content: Content) -> some View {
        if includeToolbar {
            content
                .scrollDismissesKeyboard(.interactively)
                .toolbar {
                    ToolbarItemGroup(placement: .keyboard) {
                        Spacer()
                        Button(AppLocaleSupport.localizedString("action_done", language: language)) {
                            KeyboardDismiss.dismiss()
                        }
                    }
                }
        } else {
            content
                .scrollDismissesKeyboard(.interactively)
        }
    }
}

extension View {
    func keyboardDismissSupport(includeToolbar: Bool = true) -> some View {
        modifier(KeyboardDismissModifier(includeToolbar: includeToolbar))
    }
}
