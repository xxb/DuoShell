// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation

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
/// loading contents into memory so oversized files cannot OOM the Host Manager dialog.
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
