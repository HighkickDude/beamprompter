import SwiftUI

@MainActor
final class Take: ObservableObject {
    enum Phase { case idle, preparing, counting, starting, running, finishing }

    @Published var phase = Phase.idle
    @Published var camera = false
    @Published var countdown = 0
    @Published var cursor = 0
    @Published var note: String?
    @Published var issue: String?
    @Published var started = Date()
    private(set) var capture: Capture?
    private var preparation: Task<Void, Never>?
    private var ticker: Task<Void, Never>?
    private var generation = UUID()
    private var speed = 140
    private var voice = false
    private var retakeLookback: RetakeLookback = .twoSentences
    private var retakeSensitivity: RetakeSensitivity = .balanced
    private var passage = Passage("")
    private var lastTranscript = ""
    private var ignoredPrefix = ""
    var dragging = false

    func enableCamera() {
        guard phase == .idle else { return }
        if camera {
            releaseSession()
            return
        }
        note = nil
        phase = .preparing
        preparation = Task {
            do {
                try await Capture.authorize(camera: true, voice: false)
                try Task.checkCancellation()
                let source = newSession()
                try await source.prepare(camera: true)
                try Task.checkCancellation()
                camera = true
                phase = .idle
            } catch { failure(error) }
        }
    }

    private func newSession() -> Capture {
        let id = UUID()
        generation = id
        let source = Capture { [weak self] event in
            guard let self, self.generation == id else { return }
            self.handle(event)
        }
        capture = source
        return source
    }

    func play(
        _ passage: Passage,
        voice: Bool,
        locale: String,
        speed: Int,
        delay: Int,
        retakeLookback: RetakeLookback = .twoSentences,
        retakeSensitivity: RetakeSensitivity = .balanced
    ) {
        guard phase == .idle else { return }
        self.passage = passage
        self.speed = speed
        self.voice = voice
        self.retakeLookback = retakeLookback
        self.retakeSensitivity = retakeSensitivity
        note = nil
        phase = .preparing
        lastTranscript = ""
        ignoredPrefix = ""
        preparation = Task {
            do {
                if voice {
                    try await Capture.authorize(camera: false, voice: true)
                    try Task.checkCancellation()
                    if !camera { try await newSession().prepare(camera: false) }
                }
                try Task.checkCancellation()
                phase = .counting
                countdown = delay
                while countdown > 0 {
                    try await Task.sleep(for: .seconds(1))
                    countdown -= 1
                }
                try Task.checkCancellation()
                phase = .starting
                if let capture {
                    capture.start(url: camera ? Takes.newURL() : nil, voice: voice, locale: locale)
                } else {
                    handle(.started)
                }
            } catch { failure(error) }
        }
    }

    private func failure(_ error: Error) {
        guard !Task.isCancelled else { return }
        releaseSession()
        issue = error.localizedDescription
    }

    private func handle(_ event: Capture.Event) {
        switch event {
        case .started:
            guard phase == .starting else { return }
            phase = .running
            started = Date()
            if !voice { scroll() }
        case .transcript(let text):
            guard phase == .running else { return }
            lastTranscript = text
            if !text.hasPrefix(ignoredPrefix) { ignoredPrefix = "" }
            if !dragging {
                cursor = passage.follow(
                    String(text.dropFirst(ignoredPrefix.count)),
                    from: cursor,
                    lookback: retakeLookback,
                    sensitivity: retakeSensitivity
                )
            }
        case .speechEnded:
            guard phase == .running else { return }
            note = "Voice sync stopped · Using \(speed) wpm"
            scroll()
        case .finished(let result):
            releaseSession()
            note = result
        case .interrupted(let reason):
            releaseSession()
            issue = reason
        }
    }

    private func scroll() {
        ticker?.cancel()
        ticker = Task {
            while !Task.isCancelled {
                do { try await Task.sleep(for: .seconds(60.0 / Double(speed))) }
                catch { return }
                if !dragging && cursor + 1 < passage.words.count { cursor += 1 }
            }
        }
    }

    func jump(_ index: Int) {
        cursor = index
        ignoredPrefix = lastTranscript
    }

    func stop() {
        if camera && (phase == .starting || phase == .running) {
            phase = .finishing
            ticker?.cancel()
            capture?.stop()
        } else if phase != .finishing {
            releaseSession()
        }
    }

    func releaseSession() {
        generation = UUID()
        preparation?.cancel()
        ticker?.cancel()
        capture?.stop()
        capture = nil
        camera = false
        phase = .idle
    }
}
