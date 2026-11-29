import Shared
import SwiftUI

struct RootView: View {
    @ObservedObject var launchHost: SharedViewModelHost<AppLaunchViewModel, AppLaunchUiState>

    private var activeLanguage: AppLanguage {
        launchHost.state.activeLanguage
    }

    var body: some View {
        Group {
            switch launchHost.state.destination {
            case .loading:
                LaunchLoadingView()
            case .onboarding:
                OnboardingView()
            case .main:
                MainTabView(
                    pendingDeepLink: launchHost.state.pendingDeepLink,
                    onConsumeDeepLink: { launchHost.viewModel.consumePendingDeepLink() }
                )
            }
        }
        .environment(\.appLanguage, activeLanguage)
        .environment(\.locale, AppLocaleSupport.locale(for: activeLanguage))
    }
}

private struct LaunchLoadingView: View {
    @Environment(\.appLanguage) private var language

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "leaf.circle.fill")
                .font(.system(size: 56))
                .foregroundStyle(Color.accentColor)

            Text(AppLocaleSupport.localizedString("app_name", language: language))
                .font(.largeTitle.bold())

            ProgressView()
                .controlSize(.regular)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(.systemGroupedBackground))
    }
}
