import AVKit
import Photos
import SwiftUI

struct Takes: View {
    @State private var clips: [URL] = []
    @State private var pendingDelete: URL?
    @State private var message: String?

    static func newURL() -> URL {
        let stamp = Date().ISO8601Format().replacingOccurrences(of: ":", with: "-")
        return URL.documentsDirectory.appending(path: "Beam-\(stamp)-\(UUID().uuidString.prefix(6)).mov")
    }

    var body: some View {
        List(clips, id: \.self) { url in
            NavigationLink {
                ClipPlayer(url: url)
            } label: {
                Label(url.deletingPathExtension().lastPathComponent, systemImage: "play.rectangle")
                    .font(.subheadline)
            }
            .swipeActions {
                Button("Delete", role: .destructive) { pendingDelete = url }
            }
        }
        .overlay {
            if clips.isEmpty {
                ContentUnavailableView("No takes yet", systemImage: "video",
                                       description: Text("Open a script and enable the camera in Prompt."))
            }
        }
        .navigationTitle("Takes")
        .onAppear {
            do {
                clips = try FileManager.default.contentsOfDirectory(at: .documentsDirectory,
                                                                     includingPropertiesForKeys: nil)
                    .filter { $0.pathExtension == "mov" }.sorted { $0.lastPathComponent > $1.lastPathComponent }
            } catch { message = error.localizedDescription }
        }
        .confirmationDialog("Delete this take?", isPresented: Binding(
            get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } }
        ), presenting: pendingDelete) { clip in
            Button("Delete Take", role: .destructive) {
                do {
                    try FileManager.default.removeItem(at: clip)
                    clips.removeAll { $0 == clip }
                } catch { message = error.localizedDescription }
            }
        }
        .alert("Takes", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
            Button("OK") {}
        } message: { Text(message ?? "") }
    }
}

private struct ClipPlayer: View {
    let url: URL
    @State private var player: AVPlayer?
    @State private var saving = false
    @State private var message: String?

    var body: some View {
        VideoPlayer(player: player)
            .onAppear { player = AVPlayer(url: url) }
            .onDisappear { player?.pause(); player = nil }
            .toolbar {
                Button("Save to Photos") {
                    saving = true
                    Task {
                        defer { saving = false }
                        guard await PHPhotoLibrary.requestAuthorization(for: .addOnly) == .authorized else {
                            message = "Allow BeamPrompter to add photos in Settings, or share this take to Files."
                            return
                        }
                        do {
                            try await PHPhotoLibrary.shared().performChanges {
                                PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: url)
                            }
                            message = "Saved to Photos."
                        } catch { message = error.localizedDescription }
                    }
                }
                .disabled(saving)
                ShareLink(item: url)
            }
            .alert("Export", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("OK") {}
            } message: { Text(message ?? "") }
    }
}
