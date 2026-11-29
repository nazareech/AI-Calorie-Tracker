import SwiftUI
import UserNotifications
import WidgetKit
import Shared

private final class NotificationDeepLinkDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationDeepLinkDelegate()
    var onDeepLink: ((URL) -> Void)?

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        if let rawUri = response.notification.request.content.userInfo["deep_link"] as? String,
           let url = URL(string: rawUri),
           url.scheme == AppConfig.shared.DEEP_LINK_SCHEME {
            DispatchQueue.main.async { [weak self] in
                self?.onDeepLink?(url)
            }
        }
        completionHandler()
    }
}

@main
struct NutriKeyApp: App {
    @Environment(\.scenePhase) private var scenePhase
    @State private var lastDeepLink: URL?

    init() {
        KoinHelper.shared.start()
        IosWidgetReloadBridge.shared.registerReloadHandler {
            WidgetCenter.shared.reloadAllTimelines()
        }
        UNUserNotificationCenter.current().delegate = NotificationDeepLinkDelegate.shared
    }

    var body: some Scene {
        WindowGroup {
            ContentView(lastDeepLink: lastDeepLink)
                .onAppear {
                    NotificationDeepLinkDelegate.shared.onDeepLink = { url in
                        lastDeepLink = url
                    }
                    syncWidgetAndNotifications()
                }
                .onChange(of: scenePhase) { newPhase in
                    if newPhase == .active {
                        syncWidgetAndNotifications()
                    }
                }
                .onOpenURL { url in
                    guard url.scheme == AppConfig.shared.DEEP_LINK_SCHEME else { return }
                    lastDeepLink = url
                }
        }
    }

    private func syncWidgetAndNotifications() {
        Task {
            _ = try? await KoinHelper.shared.syncPendingWidgetActions()
            try? await KoinHelper.shared.rescheduleNotifications()
        }
    }
}
