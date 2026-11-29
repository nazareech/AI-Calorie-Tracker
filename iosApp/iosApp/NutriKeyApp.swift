import Shared
import SwiftUI
import UserNotifications
import WidgetKit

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
    @StateObject private var launchHost: SharedViewModelHost<AppLaunchViewModel, AppLaunchUiState>

    init() {
        KoinHelper.shared.start()
        IosWidgetReloadBridge.shared.registerReloadHandler {
            WidgetCenter.shared.reloadAllTimelines()
        }
        UNUserNotificationCenter.current().delegate = NotificationDeepLinkDelegate.shared

        let viewModel = KoinHelper.shared.createAppLaunchViewModel()
        _launchHost = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: viewModel,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    var body: some Scene {
        WindowGroup {
            RootView(launchHost: launchHost)
                .onAppear {
                    NotificationDeepLinkDelegate.shared.onDeepLink = { url in
                        _ = launchHost.viewModel.handleDeepLinkUri(rawUri: url.absoluteString)
                    }
                }
                .onChange(of: scenePhase) { newPhase in
                    if newPhase == .active {
                        _ = launchHost.viewModel.onAppForegrounded()
                    }
                }
                .onOpenURL { url in
                    _ = launchHost.viewModel.handleDeepLinkUri(rawUri: url.absoluteString)
                }
        }
    }
}
