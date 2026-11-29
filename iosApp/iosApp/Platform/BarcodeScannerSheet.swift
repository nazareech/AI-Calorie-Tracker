import Shared
import SwiftUI
import Vision
import VisionKit

struct BarcodeScannerRepresentable: UIViewControllerRepresentable {
    static var isScannerAvailable: Bool {
        DataScannerViewController.isSupported && DataScannerViewController.isAvailable
    }

    let onBarcodeScanned: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onBarcodeScanned: onBarcodeScanned)
    }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [
                .barcode(symbologies: [.ean13, .ean8, .upce, .code128, .itf14])
            ],
            qualityLevel: .balanced,
            recognizesMultipleItems: false,
            isHighFrameRateTrackingEnabled: false,
            isPinchToZoomEnabled: true,
            isGuidanceEnabled: true,
            isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        try? scanner.startScanning()
        return scanner
    }

    func updateUIViewController(_ uiViewController: DataScannerViewController, context: Context) {}

    static func dismantleUIViewController(_ uiViewController: DataScannerViewController, coordinator: Coordinator) {
        uiViewController.stopScanning()
    }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        private let onBarcodeScanned: (String) -> Void
        private var hasDeliveredBarcode = false

        init(onBarcodeScanned: @escaping (String) -> Void) {
            self.onBarcodeScanned = onBarcodeScanned
        }

        func dataScanner(
            _ dataScanner: DataScannerViewController,
            didAdd addedItems: [RecognizedItem],
            allItems: [RecognizedItem]
        ) {
            deliverFirstBarcode(from: addedItems, scanner: dataScanner)
        }

        func dataScanner(
            _ dataScanner: DataScannerViewController,
            didTapOn item: RecognizedItem
        ) {
            deliverFirstBarcode(from: [item], scanner: dataScanner)
        }

        private func deliverFirstBarcode(from items: [RecognizedItem], scanner: DataScannerViewController) {
            guard !hasDeliveredBarcode else { return }
            for item in items {
                if case .barcode(let barcode) = item,
                   let payload = barcode.payloadStringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !payload.isEmpty {
                    hasDeliveredBarcode = true
                    scanner.stopScanning()
                    onBarcodeScanned(payload)
                    return
                }
            }
        }
    }
}

struct BarcodeScannerSheet: View {
    @Environment(\.appLanguage) private var language
    @Environment(\.dismiss) private var dismiss

    let onBarcodeScanned: (String) -> Void

    var body: some View {
        NavigationStack {
            ZStack {
                if BarcodeScannerRepresentable.isScannerAvailable {
                    BarcodeScannerRepresentable { code in
                        onBarcodeScanned(code)
                        dismiss()
                    }
                    .ignoresSafeArea(edges: .bottom)
                } else {
                    VStack(spacing: 12) {
                        Image(systemName: "barcode.viewfinder")
                            .font(.system(size: 48))
                            .foregroundStyle(.secondary)
                        Text(AppLocaleSupport.localizedString("barcode_scanner_unavailable_title", language: language))
                            .font(.headline)
                        Text(AppLocaleSupport.localizedString("barcode_scanner_unavailable_subtitle", language: language))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .padding(24)
                }
            }
            .navigationTitle(AppLocaleSupport.localizedString("barcode_scan_button", language: language))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(AppLocaleSupport.localizedString("action_cancel", language: language)) {
                        dismiss()
                    }
                }
            }
        }
    }
}
