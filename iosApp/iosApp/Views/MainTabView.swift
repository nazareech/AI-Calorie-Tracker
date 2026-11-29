import Shared
import SwiftUI

enum MainTab: Hashable {
    case dashboard
    case assistant
    case progress
    case friends
    case settings
}

struct AddMealSheetRequest: Identifiable {
    let id = UUID()
    let mode: MealInputSource
    let selectedDate: String?
    let editingMeal: MealEntry?

    init(mode: MealInputSource, selectedDate: String? = nil, editingMeal: MealEntry? = nil) {
        self.mode = mode
        self.selectedDate = selectedDate
        self.editingMeal = editingMeal
    }
}

struct FriendInviteBannerPayload: Equatable {
    let displayName: String
    let publicKeyHex: String
}

struct MainTabView: View {
    @Environment(\.appLanguage) private var language

    let pendingDeepLink: (any AppDeepLink)?
    let onConsumeDeepLink: () -> Void

    @State private var selectedTab: MainTab = .dashboard
    @State private var addMealSheetRequest: AddMealSheetRequest?
    @State private var pendingWeeklyReportBanner = false
    @State private var pendingProgressUpdateBanner = false
    @State private var pendingFriendInvite: FriendInviteBannerPayload?

    private var deepLinkIdentity: String {
        guard let pendingDeepLink else { return "" }
        switch onEnum(of: pendingDeepLink) {
        case .dashboard:
            return "dashboard"
        case .addMeal(let payload):
            return "addMeal:\(payload.mode.name)"
        case .updateProgress:
            return "updateProgress"
        case .weeklyReportGenerate:
            return "weeklyReportGenerate"
        case .friendInvite(let payload):
            return "friendInvite:\(payload.publicKeyHex):\(payload.displayName)"
        }
    }

    var body: some View {
        TabView(selection: $selectedTab) {
            DashboardView(
                onAddMeal: { mode, date in
                    addMealSheetRequest = AddMealSheetRequest(mode: mode, selectedDate: date)
                },
                onEditMeal: { meal in
                    addMealSheetRequest = AddMealSheetRequest(
                        mode: meal.inputSource,
                        selectedDate: meal.date,
                        editingMeal: meal
                    )
                },
                onOpenWeeklyReport: {
                    pendingWeeklyReportBanner = true
                    selectedTab = .assistant
                }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_dashboard", language: language),
                    systemImage: "chart.pie.fill"
                )
            }
            .tag(MainTab.dashboard)

            TabPlaceholderView(
                titleKey: "tab_assistant",
                subtitleKey: "placeholder_assistant_subtitle",
                systemImage: "sparkles",
                deepLinkBannerText: pendingWeeklyReportBanner
                    ? AppLocaleSupport.localizedString("deeplink_weekly_report_banner", language: language)
                    : nil,
                onDismissDeepLinkBanner: { pendingWeeklyReportBanner = false }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_assistant", language: language),
                    systemImage: "bubble.left.and.sparkles.fill"
                )
            }
            .tag(MainTab.assistant)

            TabPlaceholderView(
                titleKey: "tab_progress",
                subtitleKey: "placeholder_progress_subtitle",
                systemImage: "chart.xyaxis.line",
                deepLinkBannerText: pendingProgressUpdateBanner
                    ? AppLocaleSupport.localizedString("deeplink_update_progress_banner", language: language)
                    : nil,
                onDismissDeepLinkBanner: { pendingProgressUpdateBanner = false }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_progress", language: language),
                    systemImage: "chart.line.uptrend.xyaxis"
                )
            }
            .tag(MainTab.progress)

            TabPlaceholderView(
                titleKey: "tab_friends",
                subtitleKey: "placeholder_friends_subtitle",
                systemImage: "person.2.fill",
                deepLinkBannerText: pendingFriendInvite.map { invite in
                    AppLocaleSupport.localizedFormat(
                        "deeplink_friend_invite_banner",
                        language: language,
                        invite.displayName,
                        String(invite.publicKeyHex.prefix(12))
                    )
                },
                onDismissDeepLinkBanner: { pendingFriendInvite = nil }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_friends", language: language),
                    systemImage: "person.2.fill"
                )
            }
            .tag(MainTab.friends)

            TabPlaceholderView(
                titleKey: "tab_settings",
                subtitleKey: "placeholder_settings_subtitle",
                systemImage: "gearshape.fill",
                deepLinkBannerText: nil,
                onDismissDeepLinkBanner: {}
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_settings", language: language),
                    systemImage: "gearshape.fill"
                )
            }
            .tag(MainTab.settings)
        }
        .sheet(item: $addMealSheetRequest) { request in
            AddMealView(
                initialMode: request.mode,
                initialDate: request.selectedDate,
                editingMeal: request.editingMeal
            )
            .environment(\.appLanguage, language)
            .environment(\.locale, AppLocaleSupport.locale(for: language))
        }
        .task(id: deepLinkIdentity) {
            handlePendingDeepLinkIfNeeded()
        }
    }

    private func handlePendingDeepLinkIfNeeded() {
        guard let pendingDeepLink else { return }
        switch onEnum(of: pendingDeepLink) {
        case .dashboard:
            selectedTab = .dashboard
        case .addMeal(let payload):
            selectedTab = .dashboard
            addMealSheetRequest = AddMealSheetRequest(mode: payload.mode.toMealInputSource())
        case .updateProgress:
            pendingProgressUpdateBanner = true
            selectedTab = .progress
        case .weeklyReportGenerate:
            pendingWeeklyReportBanner = true
            selectedTab = .assistant
        case .friendInvite(let payload):
            pendingFriendInvite = FriendInviteBannerPayload(
                displayName: payload.displayName,
                publicKeyHex: payload.publicKeyHex
            )
            selectedTab = .friends
        }
        onConsumeDeepLink()
    }
}
