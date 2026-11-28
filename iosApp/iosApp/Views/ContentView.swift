import SwiftUI
import Shared

struct ContentView: View {
    let lastDeepLink: URL?

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                Text("app_name")
                    .font(.largeTitle.bold())
                    .foregroundStyle(Color.accentColor)

                Text("bootstrap_subtitle")
                    .font(.body)
                    .multilineTextAlignment(.center)

                Text(
                    String(
                        format: NSLocalizedString("bootstrap_platform_label", comment: ""),
                        PlatformInfo.shared.name()
                    )
                )
                .font(.footnote)
                .foregroundStyle(.secondary)
            }
            .padding(24)
        }
    }
}
