import SwiftUI
import Shared

@main
struct NutriKeyApp: App {
    @State private var lastDeepLink: URL?

    init() {
        KoinHelper.shared.start()
    }

    var body: some Scene {
        WindowGroup {
            ContentView(lastDeepLink: lastDeepLink)
                .onOpenURL { url in
                    guard url.scheme == AppConfig.shared.DEEP_LINK_SCHEME else { return }
                    lastDeepLink = url
                }
        }
    }
}
