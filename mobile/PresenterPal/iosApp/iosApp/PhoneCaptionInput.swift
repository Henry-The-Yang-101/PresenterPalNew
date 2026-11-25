import AVFoundation
import Shared
import Speech
import UIKit

/// Owns microphone capture for the foreground slideshow. Only transcript text crosses into Shared.
final class PhoneCaptionInput: NSObject, CaptionSource {
    private let volumeButtons: VolumeButtonInput
    private var listener: CaptionListener?
    private var recognition: Task<Void, Never>?
    private var engine: AVAudioEngine?
    private var endAnalysis: (() -> Void)?
    private var restoreAudioSession: (() -> Void)?
    private var generation = 0
    private var notifications: [NSObjectProtocol] = []

    init(volumeButtons: VolumeButtonInput) {
        self.volumeButtons = volumeButtons
        super.init()
        let center = NotificationCenter.default
        notifications.append(center.addObserver(forName: UIApplication.willResignActiveNotification,
                                                object: nil, queue: .main) { [weak self] _ in
            // The permission prompt can resign active before capture begins.
            guard let self, self.engine != nil else { return }
            self.fail("Captions stopped. Start them again when you return.")
        })
        notifications.append(center.addObserver(forName: UIApplication.didEnterBackgroundNotification,
                                                object: nil, queue: .main) { [weak self] _ in
            self?.fail("Captions stopped. Start them again when you return.")
        })
        notifications.append(center.addObserver(forName: AVAudioSession.interruptionNotification,
                                                object: nil, queue: .main) { [weak self] note in
            guard note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt ==
                AVAudioSession.InterruptionType.began.rawValue else { return }
            self?.fail("The microphone was interrupted. Start captions again when ready.")
        })
    }

    func isAvailable() -> Bool {
        if #available(iOS 26.0, *) { return SpeechTranscriber.isAvailable }
        return false
    }

    func start(listener: CaptionListener) {
        stop()
        self.listener = listener
        guard #available(iOS 26.0, *), SpeechTranscriber.isAvailable else {
            fail("Live captions are unavailable on this iPhone.")
            return
        }
        let token = generation
        recognition = Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                try await self.transcribe(token: token)
            } catch is CancellationError {
                // A stop or a slideshow change already cleaned up the microphone.
            } catch {
                if token == self.generation {
                    self.fail("Captions could not start or continue. Check your microphone and try again.")
                }
            }
        }
    }

    func stop() {
        generation += 1
        listener = nil
        recognition?.cancel()
        recognition = nil
        if let engine {
            engine.stop()
            engine.inputNode.removeTap(onBus: 0)
            self.engine = nil
        }
        endAnalysis?()
        endAnalysis = nil
        restoreAudioSession?()
        restoreAudioSession = nil
    }

    private func fail(_ message: String) {
        guard let listener else { return }
        stop()
        listener.onError(message: message)
    }

    @available(iOS 26.0, *)
    @MainActor
    private func transcribe(token: Int) async throws {
        let granted = await AVAudioApplication.requestRecordPermission()
        try Task.checkCancellation()
        guard granted else {
            fail("Allow microphone access in Settings to use live captions.")
            return
        }
        guard let locale = await SpeechTranscriber.supportedLocale(equivalentTo: Locale.current) else {
            try Task.checkCancellation()
            fail("Live captions are unavailable for this iPhone language.")
            return
        }
        let transcriber = SpeechTranscriber(locale: locale, transcriptionOptions: [],
                                            reportingOptions: [.volatileResults], attributeOptions: [])
        if let request = try await AssetInventory.assetInstallationRequest(supporting: [transcriber]) {
            try await request.downloadAndInstall()
        }
        guard let format = await SpeechAnalyzer.bestAvailableAudioFormat(compatibleWith: [transcriber]) else {
            throw CaptureError.unavailable
        }
        try Task.checkCancellation()

        try configureAudioSession()
        let analyzer = SpeechAnalyzer(modules: [transcriber])
        let (inputs, continuation) = AsyncStream.makeStream(of: AnalyzerInput.self, bufferingPolicy: .bufferingNewest(24))
        endAnalysis = {
            continuation.finish()
            Task { await analyzer.cancelAndFinishNow() }
        }

        let engine = AVAudioEngine()
        let input = engine.inputNode
        let sourceFormat = input.outputFormat(forBus: 0)
        guard sourceFormat.sampleRate > 0, sourceFormat.channelCount > 0,
              let converter = AVAudioConverter(from: sourceFormat, to: format) else {
            throw CaptureError.unavailable
        }
        Self.installTap(on: input, sourceFormat: sourceFormat, format: format,
                        converter: converter, continuation: continuation)
        self.engine = engine
        try engine.start()
        try await analyzer.start(inputSequence: inputs)
        try Task.checkCancellation()
        listener?.onListening()
        for try await result in transcriber.results {
            guard token == generation, !Task.isCancelled else { return }
            let text = String(result.text.characters)
            if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                listener?.onText(text: text)
            }
        }
        if token == generation { fail("Captions stopped. Start them again when ready.") }
    }

    @available(iOS 26.0, *)
    private static func installTap(on input: AVAudioInputNode, sourceFormat: AVAudioFormat,
                                   format: AVAudioFormat, converter: AVAudioConverter,
                                   continuation: AsyncStream<AnalyzerInput>.Continuation) {
        input.installTap(onBus: 0, bufferSize: 2048, format: sourceFormat) { buffer, _ in
            let frames = ceil(Double(buffer.frameLength) * format.sampleRate / sourceFormat.sampleRate)
            guard frames > 0, let converted = AVAudioPCMBuffer(pcmFormat: format,
                                                                frameCapacity: AVAudioFrameCount(frames)) else { return }
            var supplied = false
            var error: NSError?
            let status = converter.convert(to: converted, error: &error) { _, inputStatus in
                inputStatus.pointee = supplied ? .noDataNow : .haveData
                defer { supplied = true }
                return supplied ? nil : buffer
            }
            if status != .error && converted.frameLength > 0 {
                continuation.yield(AnalyzerInput(buffer: converted))
            }
        }
    }

    private func configureAudioSession() throws {
        volumeButtons.setCaptionCaptureActive(true)
        let session = AVAudioSession.sharedInstance()
        let (category, mode, options) = (session.category, session.mode, session.categoryOptions)
        restoreAudioSession = { [volumeButtons] in
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
            try? session.setCategory(category, mode: mode, options: options)
            volumeButtons.setCaptionCaptureActive(false)
        }
        try session.setCategory(.record, mode: .measurement)
        try session.setActive(true)
    }

    deinit {
        notifications.forEach(NotificationCenter.default.removeObserver)
    }

    private enum CaptureError: Error { case unavailable }
}
