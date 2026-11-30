import Shared
import SwiftUI
import UniformTypeIdentifiers

struct SettingsView: View {
    @Environment(\.appLanguage) private var language
    @StateObject private var host: SharedViewModelHost<SettingsViewModel, SettingsUiState>

    @State private var showDeleteKeyConfirm = false
    @State private var showFileExporter = false
    @State private var showFileImporter = false
    @State private var exportDocument = JsonBackupDocument()
    @State private var exportFileName = "nutrikey_backup.json"
    @State private var pendingImportRawJson: String?
    @State private var selectedImportMode: BackupImportMode = .replaceAll
    @State private var localFileError: String?

    init() {
        let vm = KoinHelper.shared.createSettingsViewModel()
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: SettingsUiState { host.state }

    private var recommendedModels: [AiModelSpec] {
        AiProviderDefaults.shared.recommendedModels(providerType: state.selectedProviderType)
    }

    private var defaultBaseUrl: String {
        AiProviderDefaults.shared.defaultBaseUrl(providerType: state.selectedProviderType)
    }

    private var providerPickerBinding: Binding<AiProviderType> {
        Binding(
            get: { state.selectedProviderType },
            set: { host.viewModel.selectProvider(providerType: $0) }
        )
    }

    private var modelIdBinding: Binding<String> {
        Binding(
            get: { state.draftModelId },
            set: { host.viewModel.updateDraftModelId(modelId: $0) }
        )
    }

    private var customBaseUrlBinding: Binding<String> {
        Binding(
            get: { state.draftCustomBaseUrl },
            set: { host.viewModel.updateDraftCustomBaseUrl(baseUrl: $0) }
        )
    }

    private var supportsVisionBinding: Binding<Bool> {
        Binding(
            get: { state.draftSupportsVision },
            set: { host.viewModel.updateDraftSupportsVision(supportsVision: $0) }
        )
    }

    private var apiKeyInputBinding: Binding<String> {
        Binding(
            get: { state.draftApiKeyInput },
            set: { host.viewModel.updateDraftApiKeyInput(rawKeyInput: $0) }
        )
    }

    private var burnedCaloriesBinding: Binding<Bool> {
        Binding(
            get: { state.addBurnedCaloriesToTarget },
            set: { _ = host.viewModel.setAddBurnedCaloriesToTarget(enabled: $0) }
        )
    }

    private var progressTrackingBinding: Binding<Bool> {
        Binding(
            get: { state.progressTrackingEnabled },
            set: { _ = host.viewModel.setProgressTrackingEnabled(enabled: $0) }
        )
    }

    private var weeklyReminderEnabledBinding: Binding<Bool> {
        Binding(
            get: { state.weeklyReminderEnabled },
            set: { enabled in
                if enabled {
                    Task { _ = await NotificationPermissionRequester.requestAuthorizationIfNeeded() }
                }
                _ = host.viewModel.setWeeklyReminder(
                    enabled: enabled,
                    dayOfWeek: state.weeklyReminderDayOfWeek,
                    time: state.weeklyReminderTime
                )
            }
        )
    }

    private var weeklyReminderDayBinding: Binding<Int32> {
        Binding(
            get: { state.weeklyReminderDayOfWeek },
            set: { day in
                _ = host.viewModel.setWeeklyReminder(
                    enabled: state.weeklyReminderEnabled,
                    dayOfWeek: day,
                    time: state.weeklyReminderTime
                )
            }
        )
    }

    private var weeklyReminderTimeBinding: Binding<Date> {
        Binding(
            get: { IsoDateHelper.timeDate(fromHHmm: state.weeklyReminderTime) },
            set: { newDate in
                _ = host.viewModel.setWeeklyReminder(
                    enabled: state.weeklyReminderEnabled,
                    dayOfWeek: state.weeklyReminderDayOfWeek,
                    time: IsoDateHelper.hhmmString(from: newDate)
                )
            }
        )
    }

    private var weeklyReportPromptEnabledBinding: Binding<Bool> {
        Binding(
            get: { state.weeklyReportPromptEnabled },
            set: { enabled in
                if enabled {
                    Task { _ = await NotificationPermissionRequester.requestAuthorizationIfNeeded() }
                }
                _ = host.viewModel.setWeeklyReportPrompt(
                    enabled: enabled,
                    time: state.weeklyReportPromptTime
                )
            }
        )
    }

    private var weeklyReportPromptTimeBinding: Binding<Date> {
        Binding(
            get: { IsoDateHelper.timeDate(fromHHmm: state.weeklyReportPromptTime) },
            set: { newDate in
                _ = host.viewModel.setWeeklyReportPrompt(
                    enabled: state.weeklyReportPromptEnabled,
                    time: IsoDateHelper.hhmmString(from: newDate)
                )
            }
        )
    }

    private var languageBinding: Binding<AppLanguage> {
        Binding(
            get: { state.activeLanguage },
            set: { _ = host.viewModel.setLanguage(language: $0) }
        )
    }

    private var backupExportTrigger: String {
        if case .exportReady(let payload) = onEnum(of: state.backupState) {
            return "\(payload.suggestedFileName):\(payload.jsonContent.count)"
        }
        return ""
    }

    private var alertMessage: String? {
        localFileError ?? state.errorMessage
    }

    private var errorAlertPresented: Binding<Bool> {
        Binding(
            get: { alertMessage != nil },
            set: { presented in
                if !presented {
                    localFileError = nil
                    host.viewModel.clearError()
                }
            }
        )
    }

    private var appVersionLabel: String {
        let shortVersion = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"
        let buildNumber = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "\(shortVersion) (\(buildNumber))"
    }

    var body: some View {
        NavigationStack {
            Form {
                if let profile = state.profile {
                    profileSummarySection(profile: profile)
                }
                aiProviderSection
                nutritionAndNotificationsSection
                languageSection
                backupSection
                aboutAndDisclaimerSection
            }
            .navigationTitle(AppLocaleSupport.localizedString("tab_settings", language: language))
            .keyboardDismissSupport()
            .onChange(of: backupExportTrigger) { _ in
                if case .exportReady(let payload) = onEnum(of: state.backupState) {
                    exportDocument = JsonBackupDocument(jsonText: payload.jsonContent)
                    exportFileName = payload.suggestedFileName
                    showFileExporter = true
                }
            }
            .fileExporter(
                isPresented: $showFileExporter,
                document: exportDocument,
                contentType: .json,
                defaultFilename: exportFileName
            ) { result in
                if case .failure(let error) = result {
                    localFileError = error.localizedDescription
                }
                host.viewModel.resetBackupState()
            }
            .fileImporter(
                isPresented: $showFileImporter,
                allowedContentTypes: [.json],
                allowsMultipleSelection: false
            ) { result in
                handleImportedFile(result)
            }
            .alert(
                AppLocaleSupport.localizedString("settings_ai_delete_key_confirm_title", language: language),
                isPresented: $showDeleteKeyConfirm
            ) {
                Button(AppLocaleSupport.localizedString("action_cancel", language: language), role: .cancel) {}
                Button(AppLocaleSupport.localizedString("action_delete", language: language), role: .destructive) {
                    _ = host.viewModel.deleteSelectedProviderApiKey()
                }
            } message: {
                Text(
                    AppLocaleSupport.localizedFormat(
                        "settings_ai_delete_key_confirm_message",
                        language: language,
                        state.selectedProviderType.displayName
                    )
                )
            }
            .alert(
                AppLocaleSupport.localizedString("error_title", language: language),
                isPresented: errorAlertPresented
            ) {
                Button(AppLocaleSupport.localizedString("action_ok", language: language)) {
                    localFileError = nil
                    host.viewModel.clearError()
                }
            } message: {
                Text(alertMessage ?? "")
            }
        }
    }

    private func profileSummarySection(profile: UserProfile) -> some View {
        Section(header: Text(AppLocaleSupport.localizedString("settings_profile_section", language: language))) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(profile.nickname)
                        .font(.headline)
                    Text(
                        "\(profile.goalType.localizedTitle(language: language)) · \(NumberFormatting.grams(profile.currentWeightKg)) \(AppLocaleSupport.localizedString("unit_kg", language: language)) · \(profile.heightCm) \(AppLocaleSupport.localizedString("unit_cm", language: language))"
                    )
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }
                Spacer()
                Text("\(profile.dailyCalorieTarget) \(AppLocaleSupport.localizedString("unit_kcal", language: language))")
                    .font(.subheadline.bold())
                    .foregroundStyle(Color.accentColor)
                    .monospacedDigit()
            }
            .padding(.vertical, 2)

            NavigationLink {
                EditProfileView()
            } label: {
                Label(
                    AppLocaleSupport.localizedString("settings_edit_profile_button", language: language),
                    systemImage: "person.text.rectangle"
                )
            }
        }
    }

    private var aiProviderSection: some View {
        Section(
            header: Text(AppLocaleSupport.localizedString("settings_ai_section", language: language)),
            footer: Text(AppLocaleSupport.localizedString("settings_ai_byok_footer", language: language))
        ) {
            Picker(
                AppLocaleSupport.localizedString("settings_ai_provider_label", language: language),
                selection: providerPickerBinding
            ) {
                ForEach(AiProviderType.allCases, id: \.self) { provider in
                    let item = state.providers.first { $0.providerType == provider }
                    Text(providerOptionLabel(provider: provider, item: item))
                        .tag(provider)
                }
            }

            if !recommendedModels.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(recommendedModels, id: \.id) { spec in
                            let isSelected = state.draftModelId == spec.id
                            let badgeKey = spec.supportsVision
                                ? "settings_ai_badge_vision"
                                : "settings_ai_badge_text_only"
                            Button {
                                host.viewModel.updateDraftModelId(modelId: spec.id)
                            } label: {
                                HStack(spacing: 5) {
                                    Text(spec.displayName)
                                        .font(.caption.weight(.semibold))
                                    HStack(spacing: 3) {
                                        Image(systemName: spec.supportsVision ? "eye.fill" : "text.alignleft")
                                            .font(.caption2)
                                        Text(AppLocaleSupport.localizedString(badgeKey, language: language))
                                            .font(.caption2.weight(.medium))
                                    }
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(
                                        isSelected
                                            ? Color.white.opacity(0.22)
                                            : (spec.supportsVision ? Color.blue.opacity(0.14) : Color.secondary.opacity(0.18)),
                                        in: Capsule()
                                    )
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(
                                    isSelected ? Color.accentColor : Color.secondary.opacity(0.14),
                                    in: Capsule()
                                )
                                .foregroundStyle(isSelected ? Color.white : Color.primary)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 2)
                }
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(AppLocaleSupport.localizedString("settings_ai_model_label", language: language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                TextField(
                    AppLocaleSupport.localizedString("settings_ai_model_placeholder", language: language),
                    text: modelIdBinding
                )
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(AppLocaleSupport.localizedString("settings_ai_base_url_label", language: language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                TextField(defaultBaseUrl, text: customBaseUrlBinding)
                    .textInputAutocapitalization(.never)
                    .keyboardType(.URL)
                    .autocorrectionDisabled()
            }

            Toggle(
                AppLocaleSupport.localizedString("settings_ai_supports_vision", language: language),
                isOn: supportsVisionBinding
            )

            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(AppLocaleSupport.localizedString("settings_ai_api_key_label", language: language))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Spacer()
                    if state.selectedProviderHasApiKey {
                        Label(
                            AppLocaleSupport.localizedString("settings_ai_key_saved_badge", language: language),
                            systemImage: "checkmark.shield.fill"
                        )
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.green)
                    } else {
                        Text(AppLocaleSupport.localizedString("settings_ai_key_not_set_badge", language: language))
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }

                SecureField(
                    AppLocaleSupport.localizedString(
                        state.selectedProviderHasApiKey
                            ? "settings_ai_key_replace_placeholder"
                            : "settings_ai_key_enter_placeholder",
                        language: language
                    ),
                    text: apiKeyInputBinding
                )
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            }

            connectionStatusRow

            HStack(spacing: 10) {
                let saveDisabled = state.isSavingProvider || state.draftModelId.trimmingCharacters(in: .whitespaces).isEmpty

                Button {
                    KeyboardDismiss.dismiss()
                    _ = host.viewModel.validateDraftConnection()
                } label: {
                    Text(AppLocaleSupport.localizedString("settings_ai_test_connection", language: language))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(isTestingConnection ? Color.secondary : Color.accentColor)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(
                            Color.accentColor.opacity(isTestingConnection ? 0.06 : 0.14),
                            in: RoundedRectangle(cornerRadius: 8)
                        )
                        .contentShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)
                .disabled(isTestingConnection)

                Button {
                    KeyboardDismiss.dismiss()
                    _ = host.viewModel.saveProviderSettings(activate: true)
                } label: {
                    Group {
                        if state.isSavingProvider {
                            ProgressView()
                                .tint(.white)
                        } else {
                            Text(AppLocaleSupport.localizedString("settings_ai_save_activate", language: language))
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 9)
                    .background(
                        saveDisabled ? Color.accentColor.opacity(0.45) : Color.accentColor,
                        in: RoundedRectangle(cornerRadius: 8)
                    )
                    .contentShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)
                .disabled(saveDisabled)
            }

            if state.selectedProviderHasApiKey {
                Button(role: .destructive) {
                    showDeleteKeyConfirm = true
                } label: {
                    Label(
                        AppLocaleSupport.localizedString("settings_ai_delete_key_button", language: language),
                        systemImage: "trash"
                    )
                }
            }
        }
    }

    private var isTestingConnection: Bool {
        if case .testing = onEnum(of: state.connectionTestState) {
            return true
        }
        return false
    }

    @ViewBuilder
    private var connectionStatusRow: some View {
        switch onEnum(of: state.connectionTestState) {
        case .idle:
            EmptyView()
        case .testing:
            HStack(spacing: 8) {
                ProgressView()
                    .controlSize(.small)
                Text(AppLocaleSupport.localizedString("settings_ai_testing", language: language))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        case .success:
            Label(
                AppLocaleSupport.localizedString("settings_ai_test_success", language: language),
                systemImage: "checkmark.circle.fill"
            )
            .font(.caption.weight(.semibold))
            .foregroundStyle(.green)
        case .failed(let payload):
            Label(
                PresentationErrorFormatter.message(for: payload.error, language: language),
                systemImage: "exclamationmark.triangle.fill"
            )
            .font(.caption)
            .foregroundStyle(.red)
        }
    }

    private var nutritionAndNotificationsSection: some View {
        Section(
            header: Text(AppLocaleSupport.localizedString("settings_tracking_notifications_section", language: language)),
            footer: Text(AppLocaleSupport.localizedString("settings_progress_tracking_footer", language: language))
        ) {
            Toggle(
                AppLocaleSupport.localizedString("settings_add_burned_calories", language: language),
                isOn: burnedCaloriesBinding
            )

            Toggle(
                AppLocaleSupport.localizedString("settings_progress_tracking_enabled", language: language),
                isOn: progressTrackingBinding
            )

            if state.progressTrackingEnabled {
                Toggle(
                    AppLocaleSupport.localizedString("settings_weekly_reminder_toggle", language: language),
                    isOn: weeklyReminderEnabledBinding
                )

                if state.weeklyReminderEnabled {
                    Picker(
                        AppLocaleSupport.localizedString("settings_reminder_day_label", language: language),
                        selection: weeklyReminderDayBinding
                    ) {
                        ForEach(Int32(1)...Int32(7), id: \.self) { isoDay in
                            Text(IsoDateHelper.weekdayName(isoDayOfWeek: isoDay, language: language))
                                .tag(isoDay)
                        }
                    }

                    DatePicker(
                        AppLocaleSupport.localizedString("settings_reminder_time_label", language: language),
                        selection: weeklyReminderTimeBinding,
                        displayedComponents: .hourAndMinute
                    )
                }

                Toggle(
                    AppLocaleSupport.localizedString("settings_weekly_report_prompt_toggle", language: language),
                    isOn: weeklyReportPromptEnabledBinding
                )

                if state.weeklyReportPromptEnabled {
                    DatePicker(
                        AppLocaleSupport.localizedString("settings_weekly_report_time_label", language: language),
                        selection: weeklyReportPromptTimeBinding,
                        displayedComponents: .hourAndMinute
                    )
                }
            }
        }
    }

    private var languageSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("settings_language_title", language: language))) {
            Picker(
                AppLocaleSupport.localizedString("settings_language_title", language: language),
                selection: languageBinding
            ) {
                ForEach(AppLanguage.allCases, id: \.self) { lang in
                    Text(lang.nativeDisplayName).tag(lang)
                }
            }
            .pickerStyle(.segmented)
        }
    }

    private var backupSection: some View {
        Section(
            header: Text(AppLocaleSupport.localizedString("settings_backup_section", language: language)),
            footer: Text(AppLocaleSupport.localizedString("settings_backup_no_keys_note", language: language))
        ) {
            Button {
                _ = host.viewModel.exportBackup()
            } label: {
                HStack {
                    Label(
                        AppLocaleSupport.localizedString("settings_backup_export_button", language: language),
                        systemImage: "square.and.arrow.up"
                    )
                    Spacer()
                    if case .exporting = onEnum(of: state.backupState) {
                        ProgressView()
                            .controlSize(.small)
                    }
                }
            }
            .disabled(isBackupBusy)

            Button {
                showFileImporter = true
            } label: {
                HStack {
                    Label(
                        AppLocaleSupport.localizedString("settings_backup_import_button", language: language),
                        systemImage: "square.and.arrow.down"
                    )
                    Spacer()
                    if case .importing = onEnum(of: state.backupState) {
                        ProgressView()
                            .controlSize(.small)
                    }
                }
            }
            .disabled(isBackupBusy)

            if let preview = state.backupPreview, let rawJson = pendingImportRawJson {
                backupPreviewCard(preview: preview, rawJson: rawJson)
            }

            backupStatusRow
        }
    }

    private var isBackupBusy: Bool {
        switch onEnum(of: state.backupState) {
        case .exporting, .importing:
            return true
        default:
            return false
        }
    }

    private func backupPreviewCard(preview: BackupSummary, rawJson: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(AppLocaleSupport.localizedString("settings_backup_preview_title", language: language))
                .font(.subheadline.bold())

            Text(
                AppLocaleSupport.localizedFormat(
                    "settings_backup_preview_counts",
                    language: language,
                    Int(preview.mealsCount),
                    Int(preview.waterLogsCount),
                    Int(preview.weightLogsCount),
                    Int(preview.weeklyReportsCount),
                    Int(preview.friendsCount)
                )
            )
            .font(.caption)
            .foregroundStyle(.secondary)

            Text(
                AppLocaleSupport.localizedFormat(
                    "settings_backup_schema_version",
                    language: language,
                    Int(preview.schemaVersion),
                    preview.appVersion
                )
            )
            .font(.caption2)
            .foregroundStyle(.secondary)

            Picker(
                AppLocaleSupport.localizedString("settings_backup_mode_label", language: language),
                selection: $selectedImportMode
            ) {
                ForEach(BackupImportMode.allCases, id: \.self) { mode in
                    Text(mode.localizedTitle(language: language)).tag(mode)
                }
            }
            .pickerStyle(.segmented)

            HStack(spacing: 10) {
                Button {
                    KeyboardDismiss.dismiss()
                    pendingImportRawJson = nil
                    host.viewModel.resetBackupState()
                } label: {
                    Text(AppLocaleSupport.localizedString("action_cancel", language: language))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.accentColor)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(Color.accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: 8))
                        .contentShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)

                Button {
                    KeyboardDismiss.dismiss()
                    _ = host.viewModel.importBackupJson(rawJson: rawJson, mode: selectedImportMode)
                    pendingImportRawJson = nil
                } label: {
                    Text(AppLocaleSupport.localizedString("settings_backup_confirm_import", language: language))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(Color.accentColor, in: RoundedRectangle(cornerRadius: 8))
                        .contentShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.vertical, 6)
    }

    @ViewBuilder
    private var backupStatusRow: some View {
        switch onEnum(of: state.backupState) {
        case .importSuccess(let payload):
            Label(
                AppLocaleSupport.localizedFormat(
                    "settings_backup_import_success",
                    language: language,
                    Int(payload.summary.mealsCount),
                    Int(payload.summary.weightLogsCount)
                ),
                systemImage: "checkmark.circle.fill"
            )
            .font(.caption.weight(.semibold))
            .foregroundStyle(.green)
        case .failed(let payload):
            Label(payload.message, systemImage: "exclamationmark.triangle.fill")
                .font(.caption)
                .foregroundStyle(.red)
        default:
            EmptyView()
        }
    }

    private var aboutAndDisclaimerSection: some View {
        Section(header: Text(AppLocaleSupport.localizedString("settings_about_section", language: language))) {
            HStack {
                Text(AppLocaleSupport.localizedString("settings_app_version_label", language: language))
                Spacer()
                Text(appVersionLabel)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }

            Text(AppLocaleSupport.localizedString("settings_local_first_note", language: language))
                .font(.footnote)
                .foregroundStyle(.secondary)

            Text(AppLocaleSupport.localizedString("onboarding_disclaimer_body", language: language))
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }

    private func providerOptionLabel(provider: AiProviderType, item: AiProviderSettingsItem?) -> String {
        var suffixes: [String] = []
        if item?.isActive == true {
            suffixes.append(AppLocaleSupport.localizedString("settings_ai_active_tag", language: language))
        }
        if item?.hasApiKey == true {
            suffixes.append("✓")
        }
        if suffixes.isEmpty {
            return provider.displayName
        }
        return "\(provider.displayName) (\(suffixes.joined(separator: " ")))"
    }

    private func handleImportedFile(_ result: Result<[URL], Error>) {
        switch result {
        case .success(let urls):
            guard let url = urls.first else { return }
            let accessed = url.startAccessingSecurityScopedResource()
            defer {
                if accessed {
                    url.stopAccessingSecurityScopedResource()
                }
            }
            do {
                let rawJson = try String(contentsOf: url, encoding: .utf8)
                pendingImportRawJson = rawJson
                host.viewModel.inspectBackupJson(rawJson: rawJson)
            } catch {
                localFileError = error.localizedDescription
            }
        case .failure(let error):
            localFileError = error.localizedDescription
        }
    }
}
