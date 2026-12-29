// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import Foundation
import SwiftUI
import UniformTypeIdentifiers

enum OpenSshConfigFileError: Error, LocalizedError, Equatable {
    case fileTooLarge(maxBytes: Int)
    case unreadableEncoding
    case accessDenied

    var errorDescription: String? {
        switch self {
        case .fileTooLarge(let maxBytes):
            return "SSH config file exceeds the \(maxBytes / 1024) KiB safety limit."
        case .unreadableEncoding:
            return "Selected SSH config file is not valid UTF-8 text."
        case .accessDenied:
            return "Unable to access the selected file."
        }
    }
}

/// Safe file reader enforcing security-scoped URL cleanup and a 256 KiB read cap before
/// loading contents into memory so oversized files cannot OOM the Host Manager sheet.
enum OpenSshConfigFileLoader {
    static let maxConfigBytes = 256 * 1024

    static func readConfigText(from url: URL, maxBytes: Int = maxConfigBytes) throws -> String {
        let scoped = url.startAccessingSecurityScopedResource()
        defer {
            if scoped {
                url.stopAccessingSecurityScopedResource()
            }
        }

        if let values = try? url.resourceValues(forKeys: [.fileSizeKey]),
           let size = values.fileSize,
           size > maxBytes {
            throw OpenSshConfigFileError.fileTooLarge(maxBytes: maxBytes)
        }

        let handle: FileHandle
        do {
            handle = try FileHandle(forReadingFrom: url)
        } catch {
            throw OpenSshConfigFileError.accessDenied
        }
        defer { try? handle.close() }

        let data: Data
        do {
            data = try handle.read(upToCount: maxBytes + 1) ?? Data()
        } catch {
            throw OpenSshConfigFileError.accessDenied
        }
        if data.count > maxBytes {
            throw OpenSshConfigFileError.fileTooLarge(maxBytes: maxBytes)
        }
        guard let text = String(data: data, encoding: .utf8) else {
            throw OpenSshConfigFileError.unreadableEncoding
        }
        return text
    }
}

/// Native SwiftUI sheet importing `~/.ssh/config` via paste or `.fileImporter`, backed strictly
/// by `:shared`'s single-source `OpenSshConfigParser` (`IosOpenSshImportBridgeKt`).
struct OpenSshImportSheet: View {
    let sessionController: IosDuoShellSessionController
    let onImported: () -> Void

    @Environment(\.dismiss) private var dismiss

    @State private var configText: String = ""
    @State private var parsedProfiles: [HostProfile] = []
    @State private var selectedProfileIds: Set<String> = []
    @State private var warnings: [String] = []
    @State private var statusBanner: String?
    @State private var errorMessage: String?
    @State private var showingFileImporter = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Import Source") {
                    Button {
                        showingFileImporter = true
                    } label: {
                        Label("Choose ~/.ssh/config File", systemImage: "doc.badge.plus")
                    }

                    Text("Or paste OpenSSH config text below (up to 256 KiB):")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    TextEditor(text: $configText)
                        .font(.caption.monospaced())
                        .frame(minHeight: 140)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)

                    Button("Parse & Preview Hosts") {
                        parseCurrentText()
                    }
                    .disabled(configText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
                }

                if let statusBanner {
                    Section {
                        Text(statusBanner)
                            .font(.footnote)
                            .foregroundStyle(.green)
                    }
                }

                if !warnings.isEmpty {
                    Section("Parser Notes") {
                        ForEach(Array(warnings.enumerated()), id: \.offset) { _, warning in
                            Text(warning)
                                .font(.caption)
                                .foregroundStyle(.orange)
                        }
                    }
                }

                if !parsedProfiles.isEmpty {
                    Section("Preview (\(selectedProfileIds.count) of \(parsedProfiles.count) selected)") {
                        ForEach(parsedProfiles, id: \.id) { profile in
                            let isSelected = selectedProfileIds.contains(profile.id)
                            Button {
                                if isSelected {
                                    selectedProfileIds.remove(profile.id)
                                } else {
                                    selectedProfileIds.insert(profile.id)
                                }
                            } label: {
                                HStack {
                                    Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(isSelected ? Color.accentColor : .secondary)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(profile.displayTitle)
                                            .foregroundStyle(.primary)
                                            .font(.subheadline.weight(.medium))
                                        Text("\(profile.username)@\(profile.host):\(profile.port) · \(profile.authMethod == .privateKey ? "Key" : "Password")")
                                            .font(.caption.monospaced())
                                            .foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Import ~/.ssh/config")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Import") {
                        importSelected()
                    }
                    .disabled(selectedProfileIds.isEmpty)
                }
            }
            .fileImporter(
                isPresented: $showingFileImporter,
                allowedContentTypes: [.data, .plainText, .text],
                allowsMultipleSelection: false
            ) { result in
                handleFileSelection(result)
            }
        }
    }

    private func handleFileSelection(_ result: Result<[URL], Error>) {
        errorMessage = nil
        statusBanner = nil
        switch result {
        case .failure(let error):
            errorMessage = error.localizedDescription
        case .success(let urls):
            guard let url = urls.first else { return }
            do {
                configText = try OpenSshConfigFileLoader.readConfigText(from: url)
                parseCurrentText()
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    private func parseCurrentText() {
        errorMessage = nil
        statusBanner = nil
        if configText.utf8.count > OpenSshConfigFileLoader.maxConfigBytes {
            parsedProfiles = []
            selectedProfileIds = []
            warnings = []
            errorMessage = OpenSshConfigFileError.fileTooLarge(
                maxBytes: OpenSshConfigFileLoader.maxConfigBytes
            ).localizedDescription
            return
        }
        let result = IosOpenSshImportBridgeKt.parseIosOpenSshConfig(configText: configText)
        parsedProfiles = result.profiles
        selectedProfileIds = Set(result.profiles.map(\.id))
        warnings = result.warnings
    }

    private func importSelected() {
        let chosen = parsedProfiles.filter { selectedProfileIds.contains($0.id) }
        guard !chosen.isEmpty else { return }
        let summary = IosOpenSshImportBridgeKt.importIosProfilesDeduplicated(
            controller: sessionController,
            candidates: chosen
        )
        onImported()
        if summary.skippedDuplicateCount > 0 && summary.importedCount == 0 {
            statusBanner = "All \(summary.skippedDuplicateCount) selected host(s) already exist."
        } else {
            dismiss()
        }
    }
}
