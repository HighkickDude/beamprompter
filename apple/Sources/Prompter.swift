import Speech
import SwiftUI

struct Prompter: View {
    let passage: Passage
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scene
    @StateObject private var take = Take()
    @State private var tuning = false
    @AppStorage("voice") private var voice = false
    @AppStorage("speed") private var speed = 140.0
    @AppStorage("delay") private var delay = 3
    @AppStorage("language") private var language = Locale.current.identifier
    @AppStorage("retakeLookback") private var retakeLookbackRaw = RetakeLookback.twoSentences.rawValue
    @AppStorage("retakeSensitivity") private var retakeSensitivityRaw = RetakeSensitivity.balanced.rawValue
    @AppStorage("fontSize") private var fontSize = UIDevice.current.userInterfaceIdiom == .pad ? 52.0 : 32.0
    @AppStorage("margin") private var margin = 22.0
    @AppStorage("cueScale") private var cueScale = 0.6
    @AppStorage("mirror") private var mirror = false
    @AppStorage("eyeLine") private var eyeLine = 0.34
    @AppStorage("shade") private var shade = 0.5

    var body: some View {
        VStack(spacing: 0) {
            header
            ZStack {
                ReadingSurface(passage: passage, cursor: take.cursor, fontSize: fontSize,
                               cueScale: cueScale, margin: margin, eyeLine: eyeLine,
                               onDrag: { take.dragging = $0 }, onJump: take.jump)
                    .scaleEffect(x: mirror ? -1 : 1, y: 1)
                GeometryReader { geo in
                    HStack {
                        Image(systemName: "arrowtriangle.right.fill")
                        Spacer()
                        Image(systemName: "arrowtriangle.left.fill")
                    }
                    .font(.caption).foregroundStyle(Color.rose).padding(.horizontal, 4)
                    .position(x: geo.size.width / 2, y: geo.size.height * eyeLine)
                }.allowsHitTesting(false)
                if take.phase == .counting {
                    Text("\(take.countdown)")
                        .font(.system(size: 88, weight: .bold, design: .rounded))
                        .padding(44).background(.black.opacity(0.85), in: Circle())
                }
            }
            .clipped()
            if let note = take.note {
                Text(note).font(.footnote.weight(.medium)).padding(8)
                    .background(.black.opacity(0.8), in: Capsule())
            }
            controls
        }
        .background {
            if take.camera, let capture = take.capture {
                CameraPreview(session: capture.session)
                    .overlay(Color.black.opacity(shade))
                    .ignoresSafeArea()
            } else {
                Color.black.ignoresSafeArea()
            }
        }
        .onAppear { UIApplication.shared.isIdleTimerDisabled = true }
        .onDisappear {
            take.releaseSession()
            UIApplication.shared.isIdleTimerDisabled = false
        }
        .onChange(of: scene) { _, phase in
            if phase == .background { take.stop() }
        }
        .sheet(isPresented: $tuning) { settings }
        .alert("BeamPrompter", isPresented: Binding(get: { take.issue != nil }, set: { if !$0 { take.issue = nil } })) {
            Button("OK") {}
        } message: { Text(take.issue ?? "") }
    }

    private var header: some View {
        HStack {
            Button { dismiss() } label: { Label("Close", systemImage: "xmark").frame(width: 44, height: 44) }
                .disabled(take.phase != .idle)
            Spacer()
            if take.phase == .running {
                HStack {
                    if take.camera {
                        Circle().fill(.red).frame(width: 9, height: 9)
                        Text("REC").foregroundStyle(.red)
                    }
                    Text(take.started, style: .timer).monospacedDigit().fixedSize()
                }
            } else {
                Text(voice ? "Voice sync" : "\(Int(speed)) wpm")
            }
            Spacer()
            Button { tuning = true } label: {
                Label("Settings", systemImage: "slider.horizontal.3").frame(width: 44, height: 44)
            }.disabled(take.phase != .idle)
        }
        .font(.headline)
        .labelStyle(.iconOnly)
        .padding(.horizontal)
        .background(.black.opacity(0.55))
    }

    private var controls: some View {
        HStack {
            Button { take.jump(0) } label: {
                Label("Restart", systemImage: "backward.end.fill").labelStyle(.iconOnly).frame(width: 44, height: 44)
            }
            Spacer()
            Button {
                if take.phase == .idle {
                    take.play(
                        passage,
                        voice: voice,
                        locale: language,
                        speed: Int(speed),
                        delay: delay,
                        retakeLookback: RetakeLookback(rawValue: retakeLookbackRaw) ?? .twoSentences,
                        retakeSensitivity: RetakeSensitivity(rawValue: retakeSensitivityRaw) ?? .balanced
                    )
                } else {
                    take.stop()
                }
            } label: {
                switch take.phase {
                case .idle:
                    Label(take.camera ? "Record" : "Start", systemImage: take.camera ? "record.circle" : "play.fill")
                case .running: Label(take.camera ? "Stop" : "Pause", systemImage: take.camera ? "stop.fill" : "pause.fill")
                case .finishing: Text("Saving…")
                default: Text("Cancel")
                }
            }
            .disabled(take.phase == .finishing)
            .buttonStyle(.borderedProminent)
            .tint(take.camera || take.phase == .running ? Color.red : Color.rose)
            .foregroundStyle(.white)
            .controlSize(.large).fontWeight(.bold)
            Spacer()
            Button { take.enableCamera() } label: {
                Image(systemName: take.camera ? "video.fill" : "video.slash")
                    .frame(width: 44, height: 44)
                    .background(take.camera ? Color.rose.opacity(0.25) : .clear, in: Circle())
            }
            .accessibilityLabel(take.camera ? "Disable camera" : "Enable camera")
            .disabled(take.phase != .idle)
        }
        .font(.headline)
        .padding(.horizontal)
        .padding(.vertical, 8)
        .background(.black.opacity(0.65))
    }

    private var settings: some View {
        NavigationStack {
            Form {
                Section("Playback") {
                    Picker("Follow", selection: $voice) {
                        Text("Fixed speed").tag(false)
                        Text("Voice sync").tag(true)
                    }.pickerStyle(.segmented)
                    if voice {
                        Picker("Language", selection: $language) {
                            ForEach(speechLanguages, id: \.self) { code in
                                Text(Locale.current.localizedString(forIdentifier: code) ?? code).tag(code)
                            }
                        }
                        Picker("Retake lookback", selection: $retakeLookbackRaw) {
                            ForEach(RetakeLookback.allCases) { option in
                                Text(option.label).tag(option.rawValue)
                            }
                        }
                        if (RetakeLookback(rawValue: retakeLookbackRaw) ?? .twoSentences) != .off {
                            Picker("Retake sensitivity", selection: $retakeSensitivityRaw) {
                                ForEach(RetakeSensitivity.allCases) { option in
                                    Text(option.label).tag(option.rawValue)
                                }
                            }
                        }
                        Text("Voice sync needs on-device recognition for your language. If it stops during a take, scrolling continues at the speed below.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    setting("Words per minute", "\(Int(speed))", $speed, 50...300, 5)
                    Stepper(delay == 0 ? "No countdown" : "Countdown · \(delay)s", value: $delay, in: 0...10)
                }
                Section("Script") {
                    setting("Text size", "\(Int(fontSize)) pt", $fontSize, 18...88, 1)
                    setting("Cue size", "\(Int((cueScale * 100).rounded()))%", $cueScale, 0.3...1, 0.05)
                    setting("Side margins", "\(Int(margin)) pt", $margin, 14...280, 2)
                    setting("Eye-line", "\(Int((eyeLine * 100).rounded()))%", $eyeLine, 0.12...0.85, 0.01)
                    Toggle("Mirror for glass", isOn: $mirror)
                }
                Section("Front camera") {
                    setting("Dim preview", "\(Int((shade * 100).rounded()))%", $shade, 0...0.95, 0.05)
                    Text("Tap the camera to frame your shot, then Record. The script and dimming stay off the video. Open Takes in your library to play, share or save to Photos.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Prompter")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { tuning = false } }
        }
    }

    private var speechLanguages: [String] {
        Set(SFSpeechRecognizer.supportedLocales().map(\.identifier) + [language]).sorted()
    }

    private func setting(_ name: String, _ label: String, _ selection: Binding<Double>,
                         _ range: ClosedRange<Double>, _ step: Double) -> some View {
        VStack {
            LabeledContent(name, value: label)
            Slider(value: selection, in: range, step: step).accessibilityLabel(name)
        }
    }
}
