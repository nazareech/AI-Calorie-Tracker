import Shared
import SwiftUI
import Vision
import VisionKit

enum VisionScannerMode {
    case barcode
    case qrCode

    var symbologies: [VNBarcodeSymbology] {
        switch self {
        case .barcode:
            return [.ean13, .ean8, .upce, .code128, .itf14]
        case .qrCode:
            return [.qr]
        }
    }

    var titleKey: String {
        switch self {
        case .barcode:
            return "barcode_scan_button"
        case .qrCode:
            return "friends_scan_qr_button"
        }
    }

    var unavailableTitleKey: String {
        switch self {
        case .barcode:
            return "barcode_scanner_unavailable_title"
        case .qrCode:
            return "friends_qr_scanner_unavailable_title"
        }
    }

    var unavailableSubtitleKey: String {
        switch self {
        case .barcode:
            return "barcode_scanner_unavailable_subtitle"
        case .qrCode:
            return "friends_qr_scanner_unavailable_subtitle"
        }
    }

    var systemImageName: String {
        switch self {
        case .barcode:
            return "barcode.viewfinder"
        case .qrCode:
            return "qrcode.viewfinder"
        }
    }
}

struct BarcodeScannerRepresentable: UIViewControllerRepresentable {
    static var isScannerSupported: Bool {
        DataScannerViewController.isSupported
    }

    static var isScannerAvailable: Bool {
        DataScannerViewController.isSupported && DataScannerViewController.isAvailable
    }

    let mode: VisionScannerMode
    let onBarcodeScanned: (String) -> Void

    init(mode: VisionScannerMode = .barcode, onBarcodeScanned: @escaping (String) -> Void) {
        self.mode = mode
        self.onBarcodeScanned = onBarcodeScanned
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(onBarcodeScanned: onBarcodeScanned)
    }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [
                .barcode(symbologies: mode.symbologies)
            ],
            qualityLevel: .balanced,
            recognizesMultipleItems: false,
            isHighFrameRateTrackingEnabled: false,
            isPinchToZoomEnabled: true,
            isGuidanceEnabled: true,
            isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        DispatchQueue.main.async {
            if !scanner.isScanning {
                try? scanner.startScanning()
            }
        }
        return scanner
    }

    func updateUIViewController(_ uiViewController: DataScannerViewController, context: Context) {
        if !uiViewController.isScanning && DataScannerViewController.isAvailable {
            try? uiViewController.startScanning()
        }
    }

    static func dismantleUIViewController(_ uiViewController: DataScannerViewController, coordinator: Coordinator) {
        uiViewController.stopScanning()
    }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        private let onBarcodeScanned: (String) -> Void
        private var hasDeliveredCode = false

        init(onBarcodeScanned: @escaping (String) -> Void) {
            self.onBarcodeScanned = onBarcodeScanned
        }

        func dataScanner(
            _ dataScanner: DataScannerViewController,
            didAdd addedItems: [RecognizedItem],
            allItems: [RecognizedItem]
        ) {
            deliverFirstCode(from: addedItems, scanner: dataScanner)
        }

        func dataScanner(
            _ dataScanner: DataScannerViewController,
            didTapOn item: RecognizedItem
        ) {
            deliverFirstCode(from: [item], scanner: dataScanner)
        }

        private func deliverFirstCode(from items: [RecognizedItem], scanner: DataScannerViewController) {
            guard !hasDeliveredCode else { return }
            for item in items {
                if case .barcode(let barcode) = item,
                   let payload = barcode.payloadStringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !payload.isEmpty {
                    hasDeliveredCode = true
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

    let mode: VisionScannerMode
    let onBarcodeScanned: (String) -> Void

    init(mode: VisionScannerMode = .barcode, onBarcodeScanned: @escaping (String) -> Void) {
        self.mode = mode
        self.onBarcodeScanned = onBarcodeScanned
    }

    var body: some View {
        NavigationStack {
            ZStack {
                if BarcodeScannerRepresentable.isScannerAvailable {
                    BarcodeScannerRepresentable(mode: mode) { code in
                        onBarcodeScanned(code)
                        dismiss()
                    }
                    .ignoresSafeArea(edges: .bottom)
                } else {
                    VStack(spacing: 12) {
                        Image(systemName: mode.systemImageName)
                            .font(.system(size: 48))
                            .foregroundStyle(.secondary)
                        Text(AppLocaleSupport.localizedString(mode.unavailableTitleKey, language: language))
                            .font(.headline)
                        Text(AppLocaleSupport.localizedString(mode.unavailableSubtitleKey, language: language))
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .padding(24)
                }
            }
            .navigationTitle(AppLocaleSupport.localizedString(mode.titleKey, language: language))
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
