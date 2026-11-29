import Shared
import SwiftUI

struct TabPlaceholderView: View {
    @Environment(\.appLanguage) private var language

    let titleKey: String
    let subtitleKey: String
    let systemImage: String
    let deepLinkBannerText: String?
    let onDismissDeepLinkBanner: () -> Void

    var body: some View {
        NavigationStack {
            VStack(spacing: 20) {
                if let deepLinkBannerText {
                    HStack(alignment: .top, spacing: 12) {
                        Image(systemName: "link.circle.fill")
                            .font(.title3)
                            .foregroundStyle(Color.accentColor)
                        Text(deepLinkBannerText)
                            .font(.subheadline)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Button(action: onDismissDeepLinkBanner) {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(14)
                    .background(Color.accentColor.opacity(0.12), in: RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal)
                }

                Spacer()

                Image(systemName: systemImage)
                    .font(.system(size: 52))
                    .foregroundStyle(Color.accentColor)

                Text(AppLocaleSupport.localizedString(titleKey, language: language))
                    .font(.title2.bold())

                Text(AppLocaleSupport.localizedString(subtitleKey, language: language))
                    .font(.body)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)

                Text(AppLocaleSupport.localizedString("placeholder_coming_next", language: language))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Color.accentColor)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.accentColor.opacity(0.12), in: Capsule())

                Spacer()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color(.systemGroupedBackground))
            .navigationTitle(AppLocaleSupport.localizedString(titleKey, language: language))
        }
    }
}
