// MIT License
// Copyright (c) 2026 DuoShell Contributors

import AudioToolbox
import DuoShellShared
import UIKit

/// Native iOS implementation of Kotlin's `IosHostFeedbackBridge` dispatching UIKit haptics
/// safely on the main thread with live-configurable haptic & key-click audio toggles.
final class IosHostFeedbackAdapter: IosHostFeedbackBridge {
    private let lock = NSLock()
    private var _hapticsEnabled: Bool
    private var _keyClickAudioEnabled: Bool
    private var lightImpact: UIImpactFeedbackGenerator?
    private var mediumImpact: UIImpactFeedbackGenerator?

    init(hapticsEnabled: Bool = true, enableKeyClickAudio: Bool = false) {
        self._hapticsEnabled = hapticsEnabled
        self._keyClickAudioEnabled = enableKeyClickAudio
    }

    var hapticsEnabled: Bool {
        lock.lock()
        defer { lock.unlock() }
        return _hapticsEnabled
    }

    var keyClickAudioEnabled: Bool {
        lock.lock()
        defer { lock.unlock() }
        return _keyClickAudioEnabled
    }

    func updatePreferences(hapticsEnabled: Bool, keyClickAudioEnabled: Bool) {
        lock.lock()
        _hapticsEnabled = hapticsEnabled
        _keyClickAudioEnabled = keyClickAudioEnabled
        lock.unlock()
    }

    func performKeyHaptic(strong: Bool) {
        let (playHaptic, playAudio) = snapshotPreferences()
        guard playHaptic || playAudio else { return }
        runOnMain { [weak self] in
            guard let self else { return }
            if playHaptic {
                let generator: UIImpactFeedbackGenerator
                if strong {
                    let med = self.mediumImpact ?? UIImpactFeedbackGenerator(style: .medium)
                    self.mediumImpact = med
                    generator = med
                } else {
                    let light = self.lightImpact ?? UIImpactFeedbackGenerator(style: .light)
                    self.lightImpact = light
                    generator = light
                }
                generator.prepare()
                generator.impactOccurred()
            }
            if playAudio {
                AudioServicesPlaySystemSound(1104)
            }
        }
    }

    func performLongPressHaptic() {
        let (playHaptic, _) = snapshotPreferences()
        guard playHaptic else { return }
        runOnMain { [weak self] in
            guard let self else { return }
            let med = self.mediumImpact ?? UIImpactFeedbackGenerator(style: .medium)
            self.mediumImpact = med
            med.prepare()
            med.impactOccurred()
        }
    }

    private func snapshotPreferences() -> (Bool, Bool) {
        lock.lock()
        defer { lock.unlock() }
        return (_hapticsEnabled, _keyClickAudioEnabled)
    }

    private func runOnMain(_ work: @escaping () -> Void) {
        if Thread.isMainThread {
            work()
        } else {
            DispatchQueue.main.async(execute: work)
        }
    }
}
