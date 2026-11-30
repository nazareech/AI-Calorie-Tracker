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
    let editingMealId: String?
    let editingMeal: MealEntry?

    init(
        mode: MealInputSource,
        selectedDate: String? = nil,
        editingMealId: String? = nil,
        editingMeal: MealEntry? = nil
    ) {
        self.mode = mode
        self.selectedDate = selectedDate
        self.editingMealId = editingMealId
        self.editingMeal = editingMeal
    }
}

struct WeeklyReportSheetRequest: Identifiable {
    let id = UUID()
    let weekStartDate: String?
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
    @State private var weeklyReportSheetRequest: WeeklyReportSheetRequest?
    @State private var weightLogTrigger: Int = 0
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
                        editingMealId: meal.id
                    )
                },
                onOpenWeeklyReport: {
                    weeklyReportSheetRequest = WeeklyReportSheetRequest(weekStartDate: nil)
                }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_dashboard", language: language),
                    systemImage: "chart.pie.fill"
                )
            }
            .tag(MainTab.dashboard)

            ChatView(
                onOpenWeeklyReport: {
                    weeklyReportSheetRequest = WeeklyReportSheetRequest(weekStartDate: nil)
                },
                onOpenSettings: {
                    selectedTab = .settings
                }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_assistant", language: language),
                    systemImage: "bubble.left.and.bubble.right.fill"
                )
            }
            .tag(MainTab.assistant)

            ProgressTabView(
                weightLogTrigger: weightLogTrigger,
                onOpenSettings: {
                    selectedTab = .settings
                },
                onOpenWeeklyReport: { weekStartDate in
                    weeklyReportSheetRequest = WeeklyReportSheetRequest(weekStartDate: weekStartDate)
                }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_progress", language: language),
                    systemImage: "chart.line.uptrend.xyaxis"
                )
            }
            .tag(MainTab.progress)

            FriendsView(
                pendingInvite: pendingFriendInvite,
                onConsumePendingInvite: {
                    pendingFriendInvite = nil
                }
            )
            .tabItem {
                Label(
                    AppLocaleSupport.localizedString("tab_friends", language: language),
                    systemImage: "person.2.fill"
                )
            }
            .tag(MainTab.friends)

            SettingsView()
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
                editingMealId: request.editingMealId,
                editingMeal: request.editingMeal
            )
            .environment(\.appLanguage, language)
            .environment(\.locale, AppLocaleSupport.locale(for: language))
        }
        .sheet(item: $weeklyReportSheetRequest) { request in
            WeeklyReportView(initialWeekStartDate: request.weekStartDate)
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
            selectedTab = .progress
            weightLogTrigger += 1
        case .weeklyReportGenerate:
            selectedTab = .assistant
            weeklyReportSheetRequest = WeeklyReportSheetRequest(weekStartDate: nil)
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
