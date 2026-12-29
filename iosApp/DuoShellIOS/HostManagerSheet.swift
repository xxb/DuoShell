// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Security
import DuoShellShared
import SwiftUI
import UIKit

private struct HostEditorContext: Identifiable {
    let id = UUID()
    let profile: HostProfile?
    let secret: HostSecret?
}

/// Native SwiftUI Host Manager sheet for adding, editing, deleting, connecting, and managing
/// Keychain secrets, CryptoKit Ed25519 keys, and TOFU host key fingerprints.
struct HostManagerSheet: View {
    let sessionController: IosDuoShellSessionController
    let credentialStore: KeychainCredentialStore
    let tofuStore: TofuHostKeyStore
    let onDismiss: () -> Void

    @State private var profiles: [HostProfile] = []
    @State private var activeProfileId: String?
    @State private var connectionState: IosSshConnectionState = .disconnected
    @State private var editorContext: HostEditorContext?
    @State private var showingImporter = false
    @State private var trustedHosts: [String: String] = [:]
    @State private var subscription: (any IosBridgeSubscription)?

    var body: some View {
        NavigationStack {
            List {
                Section("Saved SSH Hosts") {
                    if profiles.isEmpty {
                        Text("No saved hosts yet. Tap + to add an SSH server or import ~/.ssh/config.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(profiles, id: \.id) { profile in
                            hostRow(profile)
                        }
                        .onDelete(perform: deleteProfiles)
                    }
                }

                if !trustedHosts.isEmpty {
                    Section("Trusted SSH Host Keys (TOFU)") {
                        ForEach(trustedHosts.keys.sorted(), id: \.self) { hostPort in
                            if let fp = trustedHosts[hostPort] {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(hostPort)
                                            .font(.footnote.monospaced())
                                            .fontWeight(.medium)
                                        Text(fp)
                                            .font(.caption2.monospaced())
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                            .truncationMode(.middle)
                                    }
                                    Spacer()
                                    Button("Reset", role: .destructive) {
                                        resetTrustedHost(canonicalKey: hostPort)
                                    }
                                    .buttonStyle(.bordered)
                                    .controlSize(.small)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("SSH Hosts")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Done", action: onDismiss)
                }
                ToolbarItemGroup(placement: .primaryAction) {
                    Button {
                        showingImporter = true
                    } label: {
                        Image(systemName: "square.and.arrow.down")
                    }
                    .accessibilityLabel("Import SSH Config")

                    Button {
                        editorContext = HostEditorContext(profile: nil, secret: nil)
                    } label: {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel("Add Host")
                }
            }
            .onAppear {
                reloadProfiles()
                reloadConnection()
                reloadTrustedHosts()
                subscription?.cancel()
                subscription = IosSshBridgesKt.observeSessionController(
                    controller: sessionController,
                    onProfilesChanged: { reloadProfiles() },
                    onConnectionChanged: { reloadConnection() }
                )
            }
            .onDisappear {
                subscription?.cancel()
                subscription = nil
            }
            .onReceive(NotificationCenter.default.publisher(for: TofuHostKeyStore.didChangeNotification, object: tofuStore)) { _ in
                reloadTrustedHosts()
            }
            .sheet(isPresented: $showingImporter, onDismiss: reloadProfiles) {
                OpenSshImportSheet(
                    sessionController: sessionController,
                    onImported: { reloadProfiles() }
                )
            }
            .sheet(item: $editorContext, onDismiss: reloadProfiles) { context in
                HostEditorSheet(
                    existingProfile: context.profile,
                    existingSecret: context.secret,
                    onSave: { profile, secret in
                        let status = credentialStore.saveSecretWithStatus(profileId: profile.id, secret: secret)
                        guard status == errSecSuccess else {
                            return "Failed to save credentials in Apple Keychain (OSStatus \(status))."
                        }
                        sessionController.upsertProfile(profile: profile, secret: nil)
                        reloadProfiles()
                        return nil
                    }
                )
            }
        }
    }

    @ViewBuilder
    private func hostRow(_ profile: HostProfile) -> some View {
        let isActive = activeProfileId == profile.id &&
            (connectionState == .connected || connectionState == .connecting)
        HStack {
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(profile.displayTitle)
                        .font(.headline)
                    if isActive {
                        Text(connectionState == .connected ? "Connected" : "Connecting")
                            .font(.caption2)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Color.green.opacity(0.2))
                            .foregroundStyle(.green)
                            .clipShape(Capsule())
                    }
                }
                Text("\(profile.username)@\(profile.host):\(profile.port) · \(profile.authMethod == .privateKey ? "Ed25519 Key" : "Password")")
                    .font(.caption.monospaced())
                    .foregroundStyle(.secondary)
            }
            Spacer()
            Button(isActive ? "Disconnect" : "Connect") {
                if isActive {
                    sessionController.disconnect()
                    reloadConnection()
                } else {
                    sessionController.connect(profile: profile)
                    onDismiss()
                }
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.small)
        }
        .contentShape(Rectangle())
        .onTapGesture {
            editorContext = HostEditorContext(
                profile: profile,
                secret: credentialStore.loadSecret(profileId: profile.id)
            )
        }
    }

    private func reloadProfiles() {
        profiles = IosSshBridgesKt.profilesSnapshot(controller: sessionController)
    }

    private func reloadConnection() {
        activeProfileId = IosSshBridgesKt.activeProfileSnapshot(controller: sessionController)?.id
        connectionState = IosSshBridgesKt.connectionStateSnapshot(controller: sessionController)
    }

    private func reloadTrustedHosts() {
        trustedHosts = tofuStore.allTrustedHosts()
    }

    private func deleteProfiles(at offsets: IndexSet) {
        for idx in offsets where idx < profiles.count {
            sessionController.deleteProfile(profileId: profiles[idx].id)
        }
        reloadProfiles()
    }

    private func resetTrustedHost(canonicalKey: String) {
        // Parse "[host]:port" back to host & port for canonical removal.
        guard canonicalKey.hasPrefix("["),
              let closeBracket = canonicalKey.lastIndex(of: "]"),
              let colon = canonicalKey[closeBracket...].firstIndex(of: ":"),
              let port = Int(canonicalKey[canonicalKey.index(after: colon)...])
        else {
            return
        }
        let host = String(canonicalKey[canonicalKey.index(after: canonicalKey.startIndex)..<closeBracket])
        tofuStore.resetFingerprint(host: host, port: port)
    }
}

private struct HostEditorSheet: View {
    let existingProfile: HostProfile?
    let existingSecret: HostSecret?
    let onSave: (HostProfile, HostSecret) -> String?

    @Environment(\.dismiss) private var dismiss

    @State private var alias: String = ""
    @State private var host: String = ""
    @State private var portText: String = "22"
    @State private var username: String = ""
    @State private var usePrivateKey: Bool = false
    @State private var password: String = ""
    @State private var showPassword: Bool = false
    @State private var privateKeyPem: String = ""
    @State private var generatedPublicKey: String = ""
    @State private var copiedNotice: Bool = false
    @State private var validationError: String?
    @State private var didPopulate: Bool = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Connection") {
                    TextField("Alias (optional)", text: $alias)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField("Hostname or IP", text: $host)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                    TextField("Port", text: $portText)
                        .keyboardType(.numberPad)
                    TextField("Username", text: $username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }

                Section("Authentication (Apple Keychain)") {
                    Picker("Method", selection: $usePrivateKey) {
                        Text("Password").tag(false)
                        Text("Ed25519 Private Key").tag(true)
                    }
                    .pickerStyle(.segmented)

                    if usePrivateKey {
                        Button("Generate New CryptoKit Ed25519 Keypair") {
                            let pair = CryptoKitEd25519KeyGenerator.generate(
                                comment: alias.isEmpty ? "duoshell-ios" : alias
                            )
                            privateKeyPem = pair.privateKeyOpenSshPem
                            generatedPublicKey = pair.publicKeyAuthorizedLine
                            copiedNotice = false
                        }

                        if !generatedPublicKey.isEmpty {
                            VStack(alignment: .leading, spacing: 6) {
                                Text("Public Key (add to ~/.ssh/authorized_keys)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                Text(generatedPublicKey)
                                    .font(.caption2.monospaced())
                                    .textSelection(.enabled)
                                Button(copiedNotice ? "Copied Public Key" : "Copy Public Key") {
                                    UIPasteboard.general.string = generatedPublicKey
                                    copiedNotice = true
                                }
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                            }
                        }

                        TextEditor(text: $privateKeyPem)
                            .font(.caption2.monospaced())
                            .frame(minHeight: 110)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    } else {
                        HStack(spacing: 8) {
                            if showPassword {
                                TextField("Password", text: $password)
                                    .textInputAutocapitalization(.never)
                                    .autocorrectionDisabled()
                            } else {
                                SecureField("Password", text: $password)
                            }
                            Button {
                                showPassword.toggle()
                            } label: {
                                Image(systemName: showPassword ? "eye.slash" : "eye")
                                    .foregroundStyle(.secondary)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(showPassword ? "Hide password" : "Show password")
                        }
                    }
                }

                if let validationError {
                    Section {
                        Text(validationError)
                            .foregroundStyle(.red)
                            .font(.footnote)
                    }
                }
            }
            .navigationTitle(existingProfile == nil ? "Add SSH Host" : "Edit SSH Host")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save", action: saveAndDismiss)
                }
            }
            .onAppear(perform: populateFields)
        }
    }

    private func populateFields() {
        guard !didPopulate else { return }
        didPopulate = true
        guard let existingProfile else { return }
        alias = existingProfile.alias
        host = existingProfile.host
        portText = String(existingProfile.port)
        username = existingProfile.username
        usePrivateKey = existingProfile.authMethod == .privateKey
        password = existingSecret?.password ?? ""
        privateKeyPem = existingSecret?.privateKeyPem ?? ""
    }

    private func saveAndDismiss() {
        let trimmedHost = host.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedUser = username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedHost.isEmpty else {
            validationError = "Hostname is required."
            return
        }
        guard !trimmedUser.isEmpty else {
            validationError = "Username is required."
            return
        }
        guard let port = Int(portText.trimmingCharacters(in: .whitespacesAndNewlines)),
              (1...65535).contains(port)
        else {
            validationError = "Port must be between 1 and 65535."
            return
        }

        let trimmedPem = privateKeyPem.trimmingCharacters(in: .whitespacesAndNewlines)
        if usePrivateKey {
            guard !trimmedPem.isEmpty else {
                validationError = "Paste an OpenSSH Ed25519 private key or generate a new keypair."
                return
            }
            do {
                _ = try CryptoKitEd25519KeyGenerator.parseCurve25519PrivateKey(fromOpenSshPem: trimmedPem)
            } catch {
                validationError = error.localizedDescription
                return
            }
        } else if password.isEmpty {
            validationError = "Password is required for password authentication."
            return
        }

        let profile = HostProfile(
            id: existingProfile?.id ?? UUID().uuidString,
            alias: alias.trimmingCharacters(in: .whitespacesAndNewlines),
            host: trimmedHost,
            port: Int32(port),
            username: trimmedUser,
            authMethod: usePrivateKey ? .privateKey : .password,
            startupCommand: existingProfile?.startupCommand ?? "",
            fallbackHosts: existingProfile?.fallbackHosts ?? [],
            vaultKeyPath: existingProfile?.vaultKeyPath
        )
        let secret = HostSecret(
            password: usePrivateKey ? "" : password,
            privateKeyPem: usePrivateKey ? trimmedPem : "",
            passphrase: ""
        )
        if let saveError = onSave(profile, secret) {
            validationError = saveError
            return
        }
        dismiss()
    }
}
