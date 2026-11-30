import AVFoundation
import SwiftUI
import UIKit

enum CameraPermissionStatus {
    case authorized
    case denied
}

enum CameraPermissionHelper {
    @MainActor
    static func requestAccessIfNeeded() async -> CameraPermissionStatus {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            return .authorized
        case .notDetermined:
            let granted = await AVCaptureDevice.requestAccess(for: .video)
            return granted ? .authorized : .denied
        case .denied, .restricted:
            return .denied
        @unknown default:
            return .denied
        }
    }

    @MainActor
    static func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString),
              UIApplication.shared.canOpenURL(url) else {
            return
        }
        UIApplication.shared.open(url)
    }
}

extension UIImage {
    /// Redraws the image with `.up` orientation when EXIF metadata indicates rotation,
    /// preventing 90-degree rotated meal photos when raw JPEG bytes are persisted or sent to AI.
    func normalizedUpOrientation() -> UIImage {
        guard imageOrientation != .up else { return self }
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = false
        let renderer = UIGraphicsImageRenderer(size: size, format: format)
        return renderer.image { _ in
            draw(in: CGRect(origin: .zero, size: size))
        }
    }

    func normalizedJpegData(compressionQuality: CGFloat = 0.9) -> (data: Data, image: UIImage)? {
        let upright = normalizedUpOrientation()
        guard let data = upright.jpegData(compressionQuality: compressionQuality) else {
            return nil
        }
        return (data, upright)
    }
}

struct CameraImagePicker: UIViewControllerRepresentable {
    static var isCameraAvailable: Bool {
        UIImagePickerController.isSourceTypeAvailable(.camera)
    }

    let onImageCaptured: (Data, UIImage) -> Void
    let onCancel: () -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onImageCaptured: onImageCaptured, onCancel: onCancel)
    }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.cameraCaptureMode = .photo
        picker.allowsEditing = false
        picker.modalPresentationStyle = .fullScreen
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {
        context.coordinator.onImageCaptured = onImageCaptured
        context.coordinator.onCancel = onCancel
    }

    final class Coordinator: NSObject, UINavigationControllerDelegate, UIImagePickerControllerDelegate {
        var onImageCaptured: (Data, UIImage) -> Void
        var onCancel: () -> Void
        private var hasCompleted = false

        init(
            onImageCaptured: @escaping (Data, UIImage) -> Void,
            onCancel: @escaping () -> Void
        ) {
            self.onImageCaptured = onImageCaptured
            self.onCancel = onCancel
        }

        func imagePickerController(
            _ picker: UIImagePickerController,
            didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]
        ) {
            guard !hasCompleted else { return }
            hasCompleted = true

            let capturedImage = (info[.editedImage] as? UIImage) ?? (info[.originalImage] as? UIImage)
            if let capturedImage,
               let normalized = capturedImage.normalizedJpegData(compressionQuality: 0.9) {
                let callback = onImageCaptured
                DispatchQueue.main.async {
                    callback(normalized.data, normalized.image)
                }
            } else {
                let cancelCallback = onCancel
                DispatchQueue.main.async {
                    cancelCallback()
                }
            }
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            guard !hasCompleted else { return }
            hasCompleted = true
            let cancelCallback = onCancel
            DispatchQueue.main.async {
                cancelCallback()
            }
        }
    }
}
