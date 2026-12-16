import SwiftUI
import UniformTypeIdentifiers

@main
struct BeamPrompter: App {
    var body: some Scene {
        WindowGroup {
            Library()
                .tint(.rose)
                .preferredColorScheme(.dark)
        }
    }
}

extension Color {
    static let rose = Color(red: 0.984, green: 0.443, blue: 0.522)
}

private struct Library: View {
    private static let store = URL.applicationSupportDirectory.appending(path: "Scripts.json")
    @State private var scripts: [Script] = []
    @State private var path: [UUID] = []
    @State private var importing = false
    @State private var issue: String?
    @State private var loaded = false
    @State private var pendingDelete: Script?

    var body: some View {
        NavigationStack(path: $path) {
            List {
                ForEach(scripts) { script in
                    NavigationLink(value: script.id) {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(script.name).font(.headline).lineLimit(1)
                            Text(script.text.isEmpty ? "Blank script" : script.text)
                                .lineLimit(2).foregroundStyle(.secondary).font(.subheadline)
                        }
                        .padding(.vertical, 6)
                    }
                    .swipeActions {
                        Button("Delete", role: .destructive) { pendingDelete = script }
                        Button("Duplicate") { add(Script(title: script.name + " copy", text: script.text)) }
                            .tint(.indigo)
                    }
                }
            }
            .overlay {
                if scripts.isEmpty {
                    ContentUnavailableView("No scripts", systemImage: "doc.text",
                                           description: Text("Write a script or import a text file."))
                }
            }
            .navigationTitle("BeamPrompter")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    NavigationLink { Takes() } label: { Label("Takes", systemImage: "film.stack") }
                        .accessibilityLabel("Your takes")
                }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { importing = true } label: { Label("Import", systemImage: "square.and.arrow.down") }
                    Button { add(Script()) } label: { Label("New script", systemImage: "square.and.pencil") }
                }
            }
            .navigationDestination(for: UUID.self) { id in
                if let index = scripts.firstIndex(where: { $0.id == id }) {
                    Editor(script: $scripts[index])
                }
            }
            .fileImporter(isPresented: $importing, allowedContentTypes: [.plainText]) { result in
                do {
                    let url = try result.get()
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    add(Script(title: url.deletingPathExtension().lastPathComponent,
                               text: try String(contentsOf: url, encoding: .utf8)))
                } catch { issue = error.localizedDescription }
            }
            .confirmationDialog("Delete this script?", isPresented: Binding(
                get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } }
            ), presenting: pendingDelete) { script in
                Button("Delete \(script.name)", role: .destructive) { scripts.removeAll { $0.id == script.id } }
            }
            .alert("Scripts", isPresented: Binding(get: { issue != nil }, set: { if !$0 { issue = nil } })) {
                Button("OK") {}
            } message: { Text(issue ?? "") }
        }
        .onAppear {
            guard !loaded else { return }
            do {
                try FileManager.default.createDirectory(at: .applicationSupportDirectory, withIntermediateDirectories: true)
                scripts = FileManager.default.fileExists(atPath: Self.store.path)
                    ? try JSONDecoder().decode([Script].self, from: Data(contentsOf: Self.store)) : [.sample]
                loaded = true
            } catch { issue = "Could not load scripts. Changes will not be saved. \(error.localizedDescription)" }
        }
        .onChange(of: scripts) {
            guard loaded else { return }
            do { try JSONEncoder().encode(scripts).write(to: Self.store, options: .atomic) }
            catch { issue = error.localizedDescription }
        }
    }

    private func add(_ script: Script) {
        scripts.insert(script, at: 0)
        path.append(script.id)
    }
}

private struct Editor: View {
    @Binding var script: Script
    @State private var showing = false
    @FocusState private var editing: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            TextField("Script title", text: $script.title)
                .font(.title2.bold()).focused($editing)
            TextEditor(text: $script.text)
                .font(.title3)
                .lineSpacing(5)
                .padding(10)
                .scrollContentBackground(.hidden)
                .background(Color(uiColor: .secondarySystemBackground), in: RoundedRectangle(cornerRadius: 16))
                .scrollDismissesKeyboard(.interactively)
                .focused($editing)
            HStack {
                let count = Passage(script.text).words.count
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(count) words").font(.subheadline.weight(.medium))
                    Text("[Cues] are silent").font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Button { editing = false; showing = true } label: {
                    Label("Prompt", systemImage: "play.fill").fontWeight(.semibold)
                }
                .buttonStyle(.borderedProminent).controlSize(.large).foregroundStyle(.black)
                .disabled(count == 0)
            }
        }
        .padding()
        .frame(maxWidth: 850)
        .contentShape(Rectangle())
        .onTapGesture { editing = false }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if editing {
                Button("Done") { editing = false }
            } else {
                ShareLink(item: script.text)
            }
        }
        .fullScreenCover(isPresented: $showing) { Prompter(passage: Passage(script.text)) }
    }
}
