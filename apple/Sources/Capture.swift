import AVFoundation
import Speech
import SwiftUI

struct CaptureIssue: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

/// All session configuration, audio buffers and recognition state live on one
/// serial queue. Only the preview layer and UI callbacks run on the main queue.
final class Capture: NSObject, AVCaptureFileOutputRecordingDelegate, AVCaptureAudioDataOutputSampleBufferDelegate {
    enum Event {
        case started
        case transcript(String)
        case speechEnded
        case finished(String)
        case interrupted(String)
    }

    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "com.beamprompter.capture")
    private let movie = AVCaptureMovieFileOutput()
    private let samples = AVCaptureAudioDataOutput()
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var recognition: SFSpeechRecognitionTask?
    private var recognizer: SFSpeechRecognizer?
    private var started = false
    private var stopping = false
    private let report: (Event) -> Void

    init(report: @escaping (Event) -> Void) {
        self.report = report
        super.init()
        for name in [AVCaptureSession.wasInterruptedNotification, AVCaptureSession.runtimeErrorNotification] {
            NotificationCenter.default.addObserver(self, selector: #selector(interrupted), name: name, object: session)
        }
    }

    @objc private func interrupted() {
        emit(.interrupted("Capture interrupted. Check camera and microphone access and try again."))
    }

    private func emit(_ event: Event) {
        DispatchQueue.main.async { self.report(event) }
    }

    static func authorize(camera: Bool, voice: Bool) async throws {
        if camera, !(await AVCaptureDevice.requestAccess(for: .video)) {
            throw CaptureIssue("Allow Camera in Settings to preview and record yourself.")
        }
        if !(await AVCaptureDevice.requestAccess(for: .audio)) {
            throw CaptureIssue("Allow Microphone in Settings for video or voice sync.")
        }
        if voice {
            let status = await withCheckedContinuation { continuation in
                SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0) }
            }
            guard status == .authorized else {
                throw CaptureIssue("Allow Speech Recognition in Settings or use fixed speed.")
            }
        }
    }

    func prepare(camera: Bool) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            queue.async {
                do {
                    try self.configure(camera: camera)
                    self.session.startRunning()
                    guard self.session.isRunning else { throw CaptureIssue("Could not start capture.") }
                    continuation.resume()
                } catch { continuation.resume(throwing: error) }
            }
        }
    }

    private func configure(camera: Bool) throws {
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        func add(_ device: AVCaptureDevice?) throws {
            guard let device else { throw CaptureIssue("This device has no suitable camera or microphone.") }
            let input = try AVCaptureDeviceInput(device: device)
            guard session.canAddInput(input) else { throw CaptureIssue("Could not connect \(device.localizedName).") }
            session.addInput(input)
        }

        try add(AVCaptureDevice.default(for: .audio))
        if camera {
            guard let front = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .front) else {
                throw CaptureIssue("Front camera unavailable. You can still use the prompter.")
            }
            try add(front)
            rotation = AVCaptureDevice.RotationCoordinator(device: front, previewLayer: nil)
            if session.canSetSessionPreset(.hd1920x1080) { session.sessionPreset = .hd1920x1080 }
            guard session.canAddOutput(movie) else { throw CaptureIssue("Video recording is unavailable.") }
            session.addOutput(movie)
            guard movie.connection(with: .audio) != nil, movie.connection(with: .video) != nil else {
                throw CaptureIssue("Could not connect both video and audio.")
            }
        }
        // iOS 16+ can supply the same microphone stream to both outputs.
        if session.canAddOutput(samples) {
            session.addOutput(samples)
            samples.setSampleBufferDelegate(self, queue: queue)
        }
    }

    func start(url: URL?, voice: Bool, locale: String) {
        queue.async {
            guard self.session.isRunning, !self.stopping else {
                self.emit(.interrupted("Capture is unavailable. Try opening the prompter again."))
                return
            }
            if voice {
                guard self.samples.connection(with: .audio)?.isEnabled == true,
                      let speech = SFSpeechRecognizer(locale: Locale(identifier: locale)),
                      speech.isAvailable, speech.supportsOnDeviceRecognition else {
                    self.emit(.interrupted("On-device voice sync is unavailable for this language. Choose another language or use fixed speed."))
                    return
                }
                self.recognizer = speech
            }
            self.started = true
            if let url {
                if let connection = self.movie.connection(with: .video),
                   let angle = self.rotation?.videoRotationAngleForHorizonLevelCapture,
                   connection.isVideoRotationAngleSupported(angle) {
                    connection.videoRotationAngle = angle
                }
                self.movie.startRecording(to: url, recordingDelegate: self)
            } else {
                self.listen()
                self.emit(.started)
            }
        }
    }

    func fileOutput(_ output: AVCaptureFileOutput, didStartRecordingTo fileURL: URL,
                    from connections: [AVCaptureConnection]) {
        queue.async {
            if self.stopping { self.movie.stopRecording(); return }
            self.listen()
            self.emit(.started)
        }
    }

    func fileOutput(_ output: AVCaptureFileOutput, didFinishRecordingTo outputFileURL: URL,
                    from connections: [AVCaptureConnection], error: Error?) {
        queue.async {
            self.close()
            let completed = (error as NSError?)?.userInfo[AVErrorRecordingSuccessfullyFinishedKey] as? Bool
            if let error, completed != true {
                self.emit(.finished("Recording failed. \(error.localizedDescription)"))
            } else {
                self.emit(.finished("Saved to Takes"))
            }
        }
    }

    private func listen() {
        guard let recognizer else { return }
        let buffer = SFSpeechAudioBufferRecognitionRequest()
        buffer.requiresOnDeviceRecognition = true
        buffer.shouldReportPartialResults = true
        buffer.taskHint = .dictation
        request = buffer
        recognition = recognizer.recognitionTask(with: buffer) { [weak self, weak buffer] result, error in
            guard let self else { return }
            self.queue.async {
                guard let buffer, self.request === buffer, !self.stopping else { return }
                if let result { self.emit(.transcript(result.bestTranscription.formattedString)) }
                if error != nil || result?.isFinal == true {
                    self.endSpeech()
                    if error == nil {
                        self.listen()
                    } else {
                        // A recognition error must never throw away the camera take.
                        self.emit(.speechEnded)
                    }
                }
            }
        }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer,
                       from connection: AVCaptureConnection) {
        request?.appendAudioSampleBuffer(sampleBuffer)
    }

    private func endSpeech() {
        request?.endAudio()
        request = nil
        recognition?.cancel()
        recognition = nil
    }

    func stop() {
        queue.async {
            self.stopping = true
            self.endSpeech()
            if self.movie.isRecording {
                self.movie.stopRecording()
            } else if !self.started || self.rotation == nil {
                self.close()
            }
            // If startRecording is pending, didStartRecordingTo stops it.
        }
    }

    private func close() {
        stopping = true
        endSpeech()
        if session.isRunning { session.stopRunning() }
    }
}

struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession
    func makeUIView(context: Context) -> Preview {
        let view = Preview()
        view.connect(session)
        return view
    }

    func updateUIView(_ uiView: Preview, context: Context) {}

    final class Preview: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        private var rotation: AVCaptureDevice.RotationCoordinator?
        private var observation: NSKeyValueObservation?

        func connect(_ session: AVCaptureSession) {
            let preview = layer as! AVCaptureVideoPreviewLayer
            preview.session = session
            preview.videoGravity = .resizeAspectFill
            guard let camera = session.inputs.compactMap({ ($0 as? AVCaptureDeviceInput)?.device })
                .first(where: { $0.position == .front }) else { return }
            rotation = AVCaptureDevice.RotationCoordinator(device: camera, previewLayer: preview)
            observation = rotation?.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.initial, .new]) {
                [weak preview] coordinator, _ in
                let angle = coordinator.videoRotationAngleForHorizonLevelPreview
                guard let connection = preview?.connection, connection.isVideoRotationAngleSupported(angle) else { return }
                connection.videoRotationAngle = angle
            }
        }
    }
}
