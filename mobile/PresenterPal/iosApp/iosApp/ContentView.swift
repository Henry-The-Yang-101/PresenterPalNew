import UIKit
import SwiftUI
import Shared

final class FileCredentialStore: NSObject, CredentialStore {
    private let fileURL = try? FileManager.default.url(
        for: .applicationSupportDirectory, in: .userDomainMask,
        appropriateFor: nil, create: true
    ).appendingPathComponent("presenter-pal-phone.json")

    func read() -> String? {
        guard let fileURL else { return nil }
        return try? String(contentsOf: fileURL, encoding: .utf8)
    }

    func write(value: String) -> Bool {
        guard let fileURL else { return false }
        do {
            try Data(value.utf8).write(to: fileURL, options: .atomic)
            var savedURL = fileURL
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try savedURL.setResourceValues(values)
            return true
        } catch {
            return false
        }
    }

    func clear() -> Bool {
        guard let fileURL else { return false }
        guard FileManager.default.fileExists(atPath: fileURL.path) else { return true }
        do {
            try FileManager.default.removeItem(at: fileURL)
            return true
        } catch {
            return false
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    final class Coordinator {
        let volumeButtons = VolumeButtonInput()
        lazy var captions = PhoneCaptionInput(volumeButtons: volumeButtons)
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Self.Context) -> UIViewController {
        let controller = MainViewControllerKt.MainViewController(
            store: FileCredentialStore(), volumeButtons: context.coordinator.volumeButtons,
            captionSource: context.coordinator.captions)
        context.coordinator.volumeButtons.attach(to: controller.view)
        return controller
    }

    static func dismantleUIViewController(_ uiViewController: UIViewController, coordinator: Coordinator) {
        coordinator.captions.stop()
        coordinator.volumeButtons.stop()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea()
    }
}
