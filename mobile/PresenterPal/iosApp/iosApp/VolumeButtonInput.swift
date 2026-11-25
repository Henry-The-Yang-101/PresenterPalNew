import AVFoundation
import MediaPlayer
import Shared
import UIKit

/// Volume changes are a best-effort proxy for buttons, not hardware key events.
/// Only active while the shared presentation controls and this app are active.
final class VolumeButtonInput: NSObject, VolumeButtonSource {
    private weak var container: UIView?
    private var volumeView: MPVolumeView?
    private var observation: NSKeyValueObservation?
    private var notifications: [NSObjectProtocol] = []
    private var onUp: (() -> Void)?
    private var onDown: (() -> Void)?
    private var originalVolume: Float?
    private var originalCategory: AVAudioSession.Category?
    private var originalMode: AVAudioSession.Mode?
    private var originalOptions: AVAudioSession.CategoryOptions = []
    private var generation = 0
    private var tracker = VolumeButtonTracker()
    private var resetWork: DispatchWorkItem?
    private var interrupted = false
    private var captionCaptureActive = false

    func attach(to view: UIView) { container = view }

    override init() {
        super.init()
        let center = NotificationCenter.default
        notifications.append(center.addObserver(forName: UIApplication.willResignActiveNotification,
                                                object: nil, queue: .main) { [weak self] _ in self?.suspend() })
        notifications.append(center.addObserver(forName: UIApplication.didBecomeActiveNotification,
                                                object: nil, queue: .main) { [weak self] _ in self?.activate() })
        notifications.append(center.addObserver(forName: AVAudioSession.interruptionNotification,
                                                object: nil, queue: .main) { [weak self] note in
            guard let self, let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
            self.interrupted = raw == AVAudioSession.InterruptionType.began.rawValue
            if self.interrupted { self.suspend() } else { self.activate() }
        })
        notifications.append(center.addObserver(forName: AVAudioSession.routeChangeNotification,
                                                object: nil, queue: .main) { [weak self] note in
            guard let raw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  raw != AVAudioSession.RouteChangeReason.categoryChange.rawValue else { return }
            // A new route's volume must never be interpreted as a slide command.
            self?.suspend(restoreVolume: false)
            self?.activate()
        })
    }

    func start(onUp: @escaping () -> Void, onDown: @escaping () -> Void) {
        self.onUp = onUp
        self.onDown = onDown
        activate()
    }

    func stop() {
        onUp = nil
        onDown = nil
        suspend()
    }

    func beginCaptionCapture() throws {
        let session = AVAudioSession.sharedInstance()
        rememberAudioSession(session)
        captionCaptureActive = true
        suspend()
        do {
            try session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .mixWithOthers])
            try session.setActive(true)
            activate()
        } catch {
            endCaptionCapture()
            throw error
        }
    }

    func endCaptionCapture() {
        guard captionCaptureActive else { return }
        captionCaptureActive = false
        suspend()
        activate()
    }

    private func rememberAudioSession(_ session: AVAudioSession) {
        guard originalCategory == nil else { return }
        originalCategory = session.category
        originalMode = session.mode
        originalOptions = session.categoryOptions
    }

    private func activate() {
        guard onUp != nil, observation == nil, originalVolume == nil, !interrupted,
              UIApplication.shared.applicationState == .active, let container else { return }
        let session = AVAudioSession.sharedInstance()
        originalVolume = session.outputVolume
        if !captionCaptureActive {
            rememberAudioSession(session)
            do {
                try session.setCategory(.playback, options: [.mixWithOthers])
                try session.setActive(true)
            } catch {
                NSLog("Volume slide controls unavailable: %@", String(describing: error))
                suspend()
                return
            }
        }
        let view = MPVolumeView(frame: CGRect(x: -100, y: -100, width: 100, height: 40))
        view.alpha = 0.01
        container.addSubview(view)
        volumeView = view
        generation += 1
        let token = generation
        // Give MPVolumeView time to connect to the current audio route.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) { [weak self] in
            guard let self, token == self.generation else { return }
            guard self.slider != nil else { self.suspend(); return }
            self.observation = session.observe(\.outputVolume, options: [.old, .new]) { [weak self] _, change in
                guard let old = change.oldValue, let new = change.newValue else { return }
                DispatchQueue.main.async {
                    guard let self, token == self.generation else { return }
                    self.changed(from: old, to: new)
                }
            }
            self.scheduleReset()
        }
    }

    private var slider: UISlider? { volumeView?.subviews.compactMap { $0 as? UISlider }.first }

    private func setVolume(_ value: Float) {
        guard let slider else { return }
        slider.value = value
        slider.sendActions(for: .touchUpInside)
    }

    private func changed(from old: Float, to new: Float) {
        guard UIApplication.shared.applicationState == .active, !interrupted else { return }
        if let direction = tracker.changed(from: old, to: new) {
            // Send the command immediately; only the volume write is deferred.
            switch direction {
            case .up: onUp?()
            case .down: onDown?()
            }
        }
        // A reset acknowledgement can arrive after a newer button change. Check
        // the current output volume again rather than issuing overlapping writes.
        scheduleReset()
    }

    private func scheduleReset() {
        // Keep the first deadline even during a continuous burst of button events.
        // The work reads the latest volume, so it doesn't need to be rescheduled.
        guard resetWork == nil else { return }
        let token = generation
        let work = DispatchWorkItem { [weak self] in
            guard let self, token == self.generation, self.observation != nil else { return }
            self.resetWork = nil
            let volume = AVAudioSession.sharedInstance().outputVolume
            if self.tracker.beginReset(from: volume) {
                self.setVolume(self.tracker.baseline)
            }
        }
        resetWork = work
        // MPVolumeView also processes the hardware change. Writing inside that
        // update can be overwritten by its slider update, leaving volume off-center.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.01, execute: work)
    }

    private func suspend(restoreVolume: Bool = true) {
        generation += 1 // Invalidate delayed setup and queued observations.
        resetWork?.cancel()
        resetWork = nil
        tracker = VolumeButtonTracker()
        observation = nil
        if restoreVolume, let originalVolume { setVolume(originalVolume) }
        volumeView?.removeFromSuperview()
        volumeView = nil
        originalVolume = nil
        // Layout menus can suspend navigation while the microphone still owns the session.
        if !captionCaptureActive, let originalCategory, let originalMode {
            let session = AVAudioSession.sharedInstance()
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
            try? session.setCategory(originalCategory, mode: originalMode, options: originalOptions)
            self.originalCategory = nil
            self.originalMode = nil
        }
    }

    deinit {
        stop()
        notifications.forEach(NotificationCenter.default.removeObserver)
    }
}
