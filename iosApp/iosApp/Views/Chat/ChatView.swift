import Shared
import SwiftUI

struct ChatView: View {
    @Environment(\.appLanguage) private var language
    @StateObject private var host: SharedViewModelHost<ChatViewModel, ChatUiState>

    let onOpenWeeklyReport: () -> Void
    let onOpenSettings: () -> Void

    @State private var composerText: String = ""
    @State private var pendingSubmissionText: String?
    @State private var showClearConfirmAlert = false
    @FocusState private var isInputFocused: Bool

    init(
        onOpenWeeklyReport: @escaping () -> Void,
        onOpenSettings: @escaping () -> Void
    ) {
        self.onOpenWeeklyReport = onOpenWeeklyReport
        self.onOpenSettings = onOpenSettings
        let vm = KoinHelper.shared.createChatViewModel()
        _host = StateObject(
            wrappedValue: SharedViewModelHost(
                viewModel: vm,
                stateFlow: \.uiState,
                onClear: { $0.clear() }
            )
        )
    }

    private var state: ChatUiState { host.state }

    private var trimmedComposer: String {
        composerText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var canSend: Bool {
        !trimmedComposer.isEmpty && !state.isSending
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if !state.hasActiveApiKey {
                    missingKeyBanner
                }

                if let error = state.error {
                    errorBanner(error: error)
                }

                messageListArea

                Divider()

                composerBar
            }
            .background(Color(.systemGroupedBackground))
            .keyboardDismissSupport()
            .navigationTitle(AppLocaleSupport.localizedString("tab_assistant", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(action: onOpenWeeklyReport) {
                        Label(
                            AppLocaleSupport.localizedString("chat_weekly_digest_button", language: language),
                            systemImage: "chart.bar.doc.horizontal"
                        )
                    }
                }

                ToolbarItem(placement: .topBarTrailing) {
                    if !state.messages.isEmpty {
                        Button(role: .destructive) {
                            showClearConfirmAlert = true
                        } label: {
                            Image(systemName: "trash")
                        }
                        .accessibilityLabel(AppLocaleSupport.localizedString("chat_clear_history", language: language))
                    }
                }
            }
            .alert(
                AppLocaleSupport.localizedString("chat_clear_confirm_title", language: language),
                isPresented: $showClearConfirmAlert
            ) {
                Button(AppLocaleSupport.localizedString("action_cancel", language: language), role: .cancel) {}
                Button(AppLocaleSupport.localizedString("action_delete", language: language), role: .destructive) {
                    _ = host.viewModel.clearHistory()
                }
            } message: {
                Text(AppLocaleSupport.localizedString("chat_clear_confirm_message", language: language))
            }
            .onChange(of: state.isSending) { sending in
                if !sending, pendingSubmissionText != nil {
                    if state.error == nil {
                        composerText = ""
                    }
                    pendingSubmissionText = nil
                }
            }
        }
    }

    private var missingKeyBanner: some View {
        HStack(spacing: 10) {
            Image(systemName: "key.fill")
                .foregroundStyle(.orange)
            Text(AppLocaleSupport.localizedString("chat_missing_key_banner", language: language))
                .font(.caption)
                .foregroundStyle(.primary)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(AppLocaleSupport.localizedString("chat_open_settings", language: language), action: onOpenSettings)
                .font(.caption.weight(.semibold))
                .buttonStyle(.borderedProminent)
                .tint(.orange)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Color.orange.opacity(0.12))
    }

    private func errorBanner(error: PresentationAiError) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundStyle(.red)
            VStack(alignment: .leading, spacing: 4) {
                Text(PresentationErrorFormatter.message(for: error, language: language))
                    .font(.caption)
                    .foregroundStyle(.primary)
                if !trimmedComposer.isEmpty {
                    Button(AppLocaleSupport.localizedString("action_retry", language: language)) {
                        sendCurrentMessage()
                    }
                    .font(.caption.weight(.semibold))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                host.viewModel.clearError()
            } label: {
                Image(systemName: "xmark.circle.fill")
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Color.red.opacity(0.10))
    }

    private var messageListArea: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 12) {
                    if state.messages.isEmpty && !state.isSending {
                        emptyChatPlaceholder
                    } else {
                        ForEach(state.messages, id: \.id) { message in
                            ChatBubbleRow(
                                message: message,
                                undoingActionIds: state.undoingActionIds,
                                onUndo: { actionId in
                                    _ = host.viewModel.undoAction(messageId: message.id, actionId: actionId)
                                }
                            )
                            .id(message.id)
                        }

                        if state.isSending {
                            thinkingIndicatorRow
                                .id("chat_thinking_indicator")
                        }
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
            }
            .scrollDismissesKeyboard(.interactively)
            .onTapGesture {
                isInputFocused = false
                KeyboardDismiss.dismiss()
            }
            .onChange(of: state.messages.last?.id) { lastId in
                scrollToBottom(proxy: proxy, targetId: state.isSending ? "chat_thinking_indicator" : lastId)
            }
            .onChange(of: state.isSending) { sending in
                let targetId = sending ? "chat_thinking_indicator" : state.messages.last?.id
                scrollToBottom(proxy: proxy, targetId: targetId)
            }
        }
    }

    private var emptyChatPlaceholder: some View {
        VStack(spacing: 16) {
            Image(systemName: "bubble.left.and.bubble.right.fill")
                .font(.system(size: 46))
                .foregroundStyle(Color.accentColor)

            Text(AppLocaleSupport.localizedString("chat_empty_title", language: language))
                .font(.title3.bold())
                .multilineTextAlignment(.center)

            Text(AppLocaleSupport.localizedString("chat_empty_subtitle", language: language))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)

            VStack(spacing: 8) {
                suggestionChip(key: "chat_suggestion_meal")
                suggestionChip(key: "chat_suggestion_water")
                suggestionChip(key: "chat_suggestion_advice")
            }

            Button(action: onOpenWeeklyReport) {
                Label(
                    AppLocaleSupport.localizedString("chat_open_weekly_digest", language: language),
                    systemImage: "sparkles.rectangle.stack.fill"
                )
                .font(.subheadline.weight(.semibold))
            }
            .buttonStyle(.bordered)
            .padding(.top, 4)
        }
        .padding(.vertical, 36)
        .padding(.horizontal, 16)
    }

    private func suggestionChip(key: String) -> some View {
        let promptText = AppLocaleSupport.localizedString(key, language: language)
        return Button {
            composerText = promptText
            sendCurrentMessage()
        } label: {
            Text(promptText)
                .font(.caption.weight(.medium))
                .foregroundStyle(.primary)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .disabled(state.isSending)
    }

    private var thinkingIndicatorRow: some View {
        HStack {
            HStack(spacing: 8) {
                ProgressView()
                    .controlSize(.small)
                Text(AppLocaleSupport.localizedString("chat_thinking", language: language))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
            Spacer(minLength: 48)
        }
    }

    private var composerBar: some View {
        VStack(spacing: 4) {
            if let provider = state.activeProviderType, let modelId = state.activeModelId {
                HStack {
                    Text("\(provider.displayName) · \(modelId)")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    Spacer()
                }
                .padding(.horizontal, 16)
                .padding(.top, 6)
            }

            HStack(alignment: .bottom, spacing: 10) {
                TextField(
                    AppLocaleSupport.localizedString("chat_input_placeholder", language: language),
                    text: $composerText,
                    axis: .vertical
                )
                .lineLimit(1...5)
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18))
                .focused($isInputFocused)
                .disabled(state.isSending)

                Button {
                    sendCurrentMessage()
                } label: {
                    Image(systemName: state.isSending ? "hourglass" : "arrow.up.circle.fill")
                        .font(.system(size: 32))
                        .foregroundStyle(canSend ? Color.accentColor : Color.secondary)
                }
                .disabled(!canSend)
                .accessibilityLabel(AppLocaleSupport.localizedString("chat_send_button", language: language))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
        }
        .background(Color(.systemBackground))
    }

    private func sendCurrentMessage() {
        let payload = trimmedComposer
        guard !payload.isEmpty, !state.isSending else { return }
        host.viewModel.clearError()
        pendingSubmissionText = payload
        _ = host.viewModel.sendMessage(overrideText: payload)
    }

    private func scrollToBottom(proxy: ScrollViewProxy, targetId: String?) {
        guard let targetId else { return }
        withAnimation(.easeOut(duration: 0.25)) {
            proxy.scrollTo(targetId, anchor: .bottom)
        }
    }
}

private struct ChatBubbleRow: View {
    @Environment(\.appLanguage) private var language

    let message: ChatMessage
    let undoingActionIds: Set<String>
    let onUndo: (String) -> Void

    private var isUser: Bool {
        message.role == .user
    }

    var body: some View {
        HStack {
            if isUser {
                Spacer(minLength: 44)
            }

            VStack(alignment: isUser ? .trailing : .leading, spacing: 8) {
                if !message.content.isEmpty {
                    Group {
                        if isUser {
                            Text(message.content)
                                .font(.body)
                                .foregroundStyle(Color.white)
                                .textSelection(.enabled)
                        } else {
                            MarkdownTextView(
                                markdown: message.content,
                                baseFont: .body,
                                textColor: .primary
                            )
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(
                        isUser ? Color.accentColor : Color(.secondarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 16)
                    )
                }

                if !message.executedActions.isEmpty {
                    VStack(spacing: 6) {
                        ForEach(message.executedActions, id: \.actionId) { action in
                            ChatToolActionCard(
                                action: action,
                                isUndoing: undoingActionIds.contains(action.actionId),
                                onUndo: { onUndo(action.actionId) }
                            )
                        }
                    }
                }
            }

            if !isUser {
                Spacer(minLength: 36)
            }
        }
    }
}

private struct ChatToolActionCard: View {
    @Environment(\.appLanguage) private var language

    let action: ExecutedToolAction
    let isUndoing: Bool
    let onUndo: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: action.type.systemImageName)
                .font(.headline)
                .foregroundStyle(action.isUndone ? .secondary : action.type.tintColor)
                .frame(width: 28, height: 28)
                .background(
                    (action.isUndone ? Color.secondary : action.type.tintColor).opacity(0.14),
                    in: Circle()
                )

            VStack(alignment: .leading, spacing: 2) {
                Text(action.type.localizedTitle(language: language))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(action.isUndone ? .secondary : .primary)

                Text(action.summary)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .strikethrough(action.isUndone, color: .secondary)
                    .lineLimit(2)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if action.isUndone {
                Text(AppLocaleSupport.localizedString("chat_action_undone", language: language))
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(Color.secondary.opacity(0.14), in: Capsule())
            } else {
                Button(action: onUndo) {
                    if isUndoing {
                        ProgressView()
                            .controlSize(.mini)
                    } else {
                        Text(AppLocaleSupport.localizedString("action_undo", language: language))
                            .font(.caption.weight(.semibold))
                    }
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .disabled(isUndoing)
            }
        }
        .padding(10)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        .overlay(
            RoundedRectangle(cornerRadius: 12)
                .stroke(
                    action.isUndone ? Color.secondary.opacity(0.25) : action.type.tintColor.opacity(0.35),
                    lineWidth: 1
                )
        )
    }
}
