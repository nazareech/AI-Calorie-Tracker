import Shared
import SwiftUI
import UIKit

struct FriendsView: View {
    @Environment(\.appLanguage) private var language
    @StateObject private var host: SharedViewModelHost<FriendsViewModel, FriendsUiState>

    let pendingInvite: FriendInviteBannerPayload?
    let onConsumePendingInvite: () -> Void

    @State private var showAddFriendSheet = false
    @State private var showLargeQrSheet = false
    @State private var copiedNpub = false
    @State private var prefilledInvite: FriendInviteBannerPayload?

    init(
        pendingInvite: FriendInviteBannerPayload?,
        onConsumePendingInvite: @escaping () -> Void
    ) {
        self.pendingInvite = pendingInvite
        self.onConsumePendingInvite = onConsumePendingInvite
        let vm = KoinHelper.shared.createFriendsViewModel()
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: FriendsUiState { host.state }

    private var errorAlertPresented: Binding<Bool> {
        Binding(
            get: { state.errorMessage != nil },
            set: { presented in
                if !presented {
                    host.viewModel.clearError()
                }
            }
        )
    }

    var body: some View {
        NavigationStack {
            List {
                myProfileQrSection

                if let summary = state.lastSyncSummary {
                    syncSummarySection(summary: summary)
                }

                friendsListSection
            }
            .listStyle(.insetGrouped)
            .keyboardDismissSupport(includeToolbar: false)
            .navigationTitle(AppLocaleSupport.localizedString("tab_friends", language: language))
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        _ = host.viewModel.syncNow()
                    } label: {
                        if state.isSyncing {
                            ProgressView()
                                .controlSize(.small)
                        } else {
                            Image(systemName: "arrow.triangle.2.circlepath")
                        }
                    }
                    .disabled(state.isSyncing)
                    .accessibilityLabel(AppLocaleSupport.localizedString("friends_sync_button", language: language))
                }

                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        prefilledInvite = nil
                        showAddFriendSheet = true
                    } label: {
                        Image(systemName: "person.badge.plus")
                            .font(.title3)
                    }
                    .accessibilityLabel(AppLocaleSupport.localizedString("friends_add_button", language: language))
                }
            }
            .refreshable {
                _ = host.viewModel.syncNow()
            }
            .sheet(isPresented: $showAddFriendSheet, onDismiss: {
                prefilledInvite = nil
            }) {
                AddFriendSheet(
                    prefilledInvite: prefilledInvite,
                    isAdding: state.isAddingFriend,
                    onAddInviteLink: { uri, shareExact in
                        _ = host.viewModel.addFriendFromInviteLink(
                            inviteUri: uri,
                            shareExactNumbers: shareExact
                        )
                    },
                    onAddByPublicKey: { pubkey, name, shareExact in
                        _ = host.viewModel.addFriendByPublicKey(
                            publicKeyOrNpub: pubkey,
                            displayName: name,
                            shareExactNumbers: shareExact
                        )
                    }
                )
                .environment(\.appLanguage, language)
                .environment(\.locale, AppLocaleSupport.locale(for: language))
            }
            .sheet(isPresented: $showLargeQrSheet) {
                if let inviteLink = state.myInviteLink {
                    MyQrFullScreenSheet(inviteLink: inviteLink, npub: state.myNpub)
                        .environment(\.appLanguage, language)
                        .environment(\.locale, AppLocaleSupport.locale(for: language))
                }
            }
            .onChange(of: pendingInvite) { newInvite in
                presentInviteIfNeeded(newInvite)
            }
            .onAppear {
                presentInviteIfNeeded(pendingInvite)
            }
            .alert(
                AppLocaleSupport.localizedString("error_title", language: language),
                isPresented: errorAlertPresented
            ) {
                Button(AppLocaleSupport.localizedString("action_ok", language: language)) {
                    host.viewModel.clearError()
                }
            } message: {
                Text(state.errorMessage ?? "")
            }
        }
    }

    private func presentInviteIfNeeded(_ invite: FriendInviteBannerPayload?) {
        guard let invite else { return }
        prefilledInvite = invite
        showAddFriendSheet = true
        onConsumePendingInvite()
    }

    private var myProfileQrSection: some View {
        Section(
            header: Text(AppLocaleSupport.localizedString("friends_my_profile_section", language: language)),
            footer: Text(AppLocaleSupport.localizedString("friends_e2ee_privacy_note", language: language))
        ) {
            if state.isLoadingIdentity && state.myInviteLink == nil {
                HStack {
                    Spacer()
                    ProgressView()
                    Spacer()
                }
                .padding(.vertical, 16)
            } else {
                HStack(alignment: .center, spacing: 14) {
                    if let inviteLink = state.myInviteLink,
                       let qrImage = QrCodeGenerator.generateImage(from: inviteLink, scale: 8) {
                        Button {
                            showLargeQrSheet = true
                        } label: {
                            Image(uiImage: qrImage)
                                .interpolation(.none)
                                .resizable()
                                .scaledToFit()
                                .frame(width: 96, height: 96)
                                .padding(6)
                                .background(Color.white, in: RoundedRectangle(cornerRadius: 12))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12)
                                        .stroke(Color.secondary.opacity(0.25), lineWidth: 1)
                                )
                        }
                        .buttonStyle(.plain)
                    } else {
                        RoundedRectangle(cornerRadius: 12)
                            .fill(Color.secondary.opacity(0.12))
                            .frame(width: 108, height: 108)
                            .overlay(
                                Image(systemName: "qrcode")
                                    .font(.largeTitle)
                                    .foregroundStyle(.secondary)
                            )
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Text(AppLocaleSupport.localizedString("friends_my_qr_title", language: language))
                            .font(.headline)

                        if let npub = state.myNpub {
                            Text(abbreviatedKey(npub))
                                .font(.caption.monospaced())
                                .foregroundStyle(.secondary)
                                .lineLimit(1)

                            HStack(spacing: 8) {
                                Button {
                                    UIPasteboard.general.string = npub
                                    copiedNpub = true
                                    Task {
                                        try? await Task.sleep(nanoseconds: 2_000_000_000)
                                        await MainActor.run { copiedNpub = false }
                                    }
                                } label: {
                                    Label(
                                        AppLocaleSupport.localizedString(
                                            copiedNpub ? "friends_copied" : "friends_copy_npub",
                                            language: language
                                        ),
                                        systemImage: copiedNpub ? "checkmark" : "doc.on.doc"
                                    )
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(Color.accentColor)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(Color.accentColor.opacity(0.12), in: RoundedRectangle(cornerRadius: 8))
                                }
                                .buttonStyle(.plain)

                                if let inviteLink = state.myInviteLink {
                                    ShareLink(item: inviteLink) {
                                        Label(
                                            AppLocaleSupport.localizedString("friends_share_invite", language: language),
                                            systemImage: "square.and.arrow.up"
                                        )
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(Color.white)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 8))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.vertical, 4)
            }
        }
    }

    private func syncSummarySection(summary: FriendSyncSummary) -> some View {
        Section {
            HStack(spacing: 10) {
                Image(systemName: "lock.shield.fill")
                    .foregroundStyle(.green)
                Text(
                    AppLocaleSupport.localizedFormat(
                        "friends_sync_summary_format",
                        language: language,
                        Int(summary.publishedFriendsCount),
                        Int(summary.fetchedUpdatesCount),
                        summary.succeededRelays.count
                    )
                )
                .font(.caption)
                .foregroundStyle(.secondary)
            }
        }
    }

    private var friendsListSection: some View {
        Section(
            header: HStack {
                Text(AppLocaleSupport.localizedString("friends_list_section", language: language))
                Spacer()
                Text("\(state.friendsWithProgress.count)")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }
        ) {
            if state.friendsWithProgress.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "person.2.circle")
                        .font(.system(size: 40))
                        .foregroundStyle(.secondary)

                    Text(AppLocaleSupport.localizedString("friends_empty_title", language: language))
                        .font(.subheadline.weight(.medium))

                    Text(AppLocaleSupport.localizedString("friends_empty_subtitle", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)

                    Button {
                        prefilledInvite = nil
                        showAddFriendSheet = true
                    } label: {
                        Label(
                            AppLocaleSupport.localizedString("friends_add_button", language: language),
                            systemImage: "person.badge.plus"
                        )
                        .font(.subheadline.weight(.semibold))
                    }
                    .buttonStyle(.borderedProminent)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 16)
            } else {
                ForEach(state.friendsWithProgress, id: \.friend.publicKey) { item in
                    FriendProgressRowView(
                        friend: item.friend,
                        progress: item.progress,
                        onToggleExactNumbers: { shareExact in
                            _ = host.viewModel.updateFriendPrivacy(
                                publicKey: item.friend.publicKey,
                                shareExactNumbers: shareExact
                            )
                        }
                    )
                    .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                        Button(role: .destructive) {
                            _ = host.viewModel.removeFriend(publicKey: item.friend.publicKey)
                        } label: {
                            Label(
                                AppLocaleSupport.localizedString("action_delete", language: language),
                                systemImage: "trash"
                            )
                        }
                    }
                }
            }
        }
    }

    private func abbreviatedKey(_ key: String) -> String {
        guard key.count > 20 else { return key }
        return "\(key.prefix(12))…\(key.suffix(6))"
    }
}

private struct FriendProgressRowView: View {
    @Environment(\.appLanguage) private var language

    let friend: Friend
    let progress: FriendDailyProgress?
    let onToggleExactNumbers: (Bool) -> Void

    private var shareExactBinding: Binding<Bool> {
        Binding(
            get: { friend.shareExactNumbers },
            set: { onToggleExactNumbers($0) }
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(friend.displayName)
                        .font(.headline)
                    Text("\(friend.publicKey.prefix(12))…")
                        .font(.caption2.monospaced())
                        .foregroundStyle(.secondary)
                }

                Spacer()

                if let progress {
                    goalStatusBadge(caloriesPercent: progress.caloriesPercent)
                }
            }

            if let progress {
                HStack(spacing: 8) {
                    friendMetricPill(
                        titleKey: "friends_metric_calories",
                        value: "\(Int(progress.caloriesPercent.rounded()))%",
                        tint: .accentColor
                    )
                    friendMetricPill(
                        titleKey: "macro_protein",
                        value: "\(Int(progress.proteinPercent.rounded()))%",
                        tint: .blue
                    )
                    friendMetricPill(
                        titleKey: "friends_metric_water",
                        value: "\(Int(progress.waterPercent.rounded()))%",
                        tint: .cyan
                    )
                }

                HStack(spacing: 14) {
                    Label("\(progress.stepsCount)", systemImage: "figure.walk")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()

                    Label(
                        AppLocaleSupport.localizedFormat(
                            "friends_streak_format",
                            language: language,
                            Int(progress.streakDays)
                        ),
                        systemImage: "flame.fill"
                    )
                    .font(.caption)
                    .foregroundStyle(.orange)

                    if let consumed = progress.caloriesConsumed?.int32Value,
                       let target = progress.calorieTarget?.int32Value {
                        Spacer()
                        Text("\(consumed) / \(target) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }
                }
            } else {
                Text(AppLocaleSupport.localizedString("friends_no_progress_today", language: language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Toggle(
                AppLocaleSupport.localizedString("friends_share_exact_numbers", language: language),
                isOn: shareExactBinding
            )
            .font(.caption)
        }
        .padding(.vertical, 4)
    }

    private func goalStatusBadge(caloriesPercent: Double) -> some View {
        let onTarget = caloriesPercent >= 85 && caloriesPercent <= 110
        let overTarget = caloriesPercent > 110
        let labelKey: String
        let tint: Color
        if onTarget {
            labelKey = "friends_goal_on_track"
            tint = .green
        } else if overTarget {
            labelKey = "dashboard_over_target"
            tint = .orange
        } else {
            labelKey = "friends_goal_in_progress"
            tint = .accentColor
        }
        return Text(AppLocaleSupport.localizedString(labelKey, language: language))
            .font(.caption2.weight(.semibold))
            .foregroundStyle(tint)
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(tint.opacity(0.14), in: Capsule())
    }

    private func friendMetricPill(titleKey: String, value: String, tint: Color) -> some View {
        VStack(spacing: 2) {
            Text(AppLocaleSupport.localizedString(titleKey, language: language))
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Text(value)
                .font(.subheadline.bold())
                .foregroundStyle(tint)
                .monospacedDigit()
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 6)
        .background(tint.opacity(0.10), in: RoundedRectangle(cornerRadius: 8))
    }
}

private struct AddFriendSheet: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss

    let prefilledInvite: FriendInviteBannerPayload?
    let isAdding: Bool
    let onAddInviteLink: (String, Bool) -> Void
    let onAddByPublicKey: (String, String, Bool) -> Void

    @State private var inviteLinkInput: String = ""
    @State private var publicKeyInput: String
    @State private var displayNameInput: String
    @State private var shareExactNumbers: Bool = true
    @State private var showQrScanner = false
    @State private var showCameraPermissionAlert = false

    init(
        prefilledInvite: FriendInviteBannerPayload?,
        isAdding: Bool,
        onAddInviteLink: @escaping (String, Bool) -> Void,
        onAddByPublicKey: @escaping (String, String, Bool) -> Void
    ) {
        self.prefilledInvite = prefilledInvite
        self.isAdding = isAdding
        self.onAddInviteLink = onAddInviteLink
        self.onAddByPublicKey = onAddByPublicKey
        _publicKeyInput = State(initialValue: prefilledInvite?.publicKeyHex ?? "")
        _displayNameInput = State(initialValue: prefilledInvite?.displayName ?? "")
    }

    private var canAddViaLink: Bool {
        !inviteLinkInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isAdding
    }

    private var canAddViaKey: Bool {
        !publicKeyInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !displayNameInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !isAdding
    }

    var body: some View {
        NavigationStack {
            Form {
                if prefilledInvite != nil {
                    Section {
                        Label(
                            AppLocaleSupport.localizedString("friends_invite_prefilled_notice", language: language),
                            systemImage: "link.circle.fill"
                        )
                        .font(.footnote)
                        .foregroundStyle(Color.accentColor)
                    }
                }

                Section(header: Text(AppLocaleSupport.localizedString("friends_add_qr_or_link_section", language: language))) {
                    if BarcodeScannerRepresentable.isScannerSupported {
                        Button {
                            requestQrScanner()
                        } label: {
                            HStack {
                                Spacer()
                                Label(
                                    AppLocaleSupport.localizedString("friends_scan_qr_button", language: language),
                                    systemImage: "qrcode.viewfinder"
                                )
                                .font(.headline)
                                Spacer()
                            }
                            .padding(.vertical, 4)
                        }
                        .buttonStyle(.borderedProminent)
                    } else {
                        Label(
                            AppLocaleSupport.localizedString("friends_qr_scanner_fallback_hint", language: language),
                            systemImage: "keyboard"
                        )
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    }

                    TextField(
                        AppLocaleSupport.localizedString("friends_invite_link_placeholder", language: language),
                        text: $inviteLinkInput
                    )
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()

                    Button {
                        onAddInviteLink(
                            inviteLinkInput.trimmingCharacters(in: .whitespacesAndNewlines),
                            shareExactNumbers
                        )
                        dismiss()
                    } label: {
                        Text(AppLocaleSupport.localizedString("friends_add_by_link_button", language: language))
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(!canAddViaLink)
                }

                Section(header: Text(AppLocaleSupport.localizedString("friends_add_manual_section", language: language))) {
                    TextField(
                        AppLocaleSupport.localizedString("friends_name_placeholder", language: language),
                        text: $displayNameInput
                    )

                    TextField(
                        AppLocaleSupport.localizedString("friends_pubkey_placeholder", language: language),
                        text: $publicKeyInput
                    )
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()

                    Toggle(
                        AppLocaleSupport.localizedString("friends_share_exact_numbers", language: language),
                        isOn: $shareExactNumbers
                    )

                    Button {
                        onAddByPublicKey(
                            publicKeyInput.trimmingCharacters(in: .whitespacesAndNewlines),
                            displayNameInput.trimmingCharacters(in: .whitespacesAndNewlines),
                            shareExactNumbers
                        )
                        dismiss()
                    } label: {
                        Text(AppLocaleSupport.localizedString("friends_add_confirm_button", language: language))
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(!canAddViaKey)
                }
            }
            .navigationTitle(AppLocaleSupport.localizedString("friends_add_button", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .keyboardDismissSupport()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
                        dismiss()
                    }
                }
            }
        }
        .fullScreenCover(isPresented: $showQrScanner) {
            BarcodeScannerSheet(mode: .qrCode) { scannedUri in
                inviteLinkInput = scannedUri
                onAddInviteLink(scannedUri, shareExactNumbers)
                dismiss()
            }
            .environment(\.appLanguage, language)
            .environment(\.locale, AppLocaleSupport.locale(for: language))
        }
        .alert(
            AppLocaleSupport.localizedString("camera_permission_denied_title", language: language),
            isPresented: $showCameraPermissionAlert
        ) {
            Button(AppLocaleSupport.localizedString("camera_permission_open_settings", language: language)) {
                CameraPermissionHelper.openAppSettings()
            }
            Button(AppLocaleSupport.localizedString("action_cancel", language: language), role: .cancel) {}
        } message: {
            Text(AppLocaleSupport.localizedString("camera_permission_denied_message", language: language))
        }
    }

    private func requestQrScanner() {
        guard BarcodeScannerRepresentable.isScannerSupported else { return }
        KeyboardDismiss.dismiss()
        Task { @MainActor in
            let status = await CameraPermissionHelper.requestAccessIfNeeded()
            guard status == .authorized else {
                showCameraPermissionAlert = true
                return
            }
            await Task.yield()
            showQrScanner = true
        }
    }
}

private struct MyQrFullScreenSheet: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss

    let inviteLink: String
    let npub: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 20) {
                Spacer()

                if let qrImage = QrCodeGenerator.generateImage(from: inviteLink, scale: 12) {
                    Image(uiImage: qrImage)
                        .interpolation(.none)
                        .resizable()
                        .scaledToFit()
                        .frame(width: 240, height: 240)
                        .padding(16)
                        .background(Color.white, in: RoundedRectangle(cornerRadius: 20))
                        .shadow(color: .black.opacity(0.08), radius: 10, y: 4)
                }

                if let npub {
                    Text(npub)
                        .font(.caption.monospaced())
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                        .textSelection(.enabled)
                }

                ShareLink(item: inviteLink) {
                    Label(
                        AppLocaleSupport.localizedString("friends_share_invite", language: language),
                        systemImage: "square.and.arrow.up"
                    )
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .padding(.horizontal, 36)

                Spacer()
            }
            .navigationTitle(AppLocaleSupport.localizedString("friends_my_qr_title", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(AppLocaleSupport.localizedString("action_done", language: language)) {
                        dismiss()
                    }
                }
            }
        }
    }
}
