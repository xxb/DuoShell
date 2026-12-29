// MIT License
// Copyright (c) 2026 DuoShell Contributors

import AudioToolbox
import DuoShellShared
import UIKit

/// Native iOS implementation of Kotlin's `IosHostFeedbackBridge` dispatching UIKit haptics
/// safely on the main thread with optional lightweight keyboard click audio.
final class IosHostFeedbackAdapter: IosHostFeedbackBridge {
    private let enableKeyClickAudio: Bool
    private var lightImpact: UIImpactFeedbackGenerator?
    private var mediumImpact: UIImpactFeedbackGenerator?

    init(enableKeyClickAudio: Bool = false) {
        self.enableKeyClickAudio = enableKeyClickAudio
    }

    func performKeyHaptic(strong: Bool) {
        let playAudio = enableKeyClickAudio
        runOnMain { [weak self] in
            guard let self else { return }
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
            if playAudio {
                AudioServicesPlaySystemSound(1104)
            }
        }
    }

    func performLongPressHaptic() {
        runOnMain { [weak self] in
            guard let self else { return }
            let med = self.mediumImpact ?? UIImpactFeedbackGenerator(style: .medium)
            self.mediumImpact = med
            med.prepare()
            med.impactOccurred()
        }
    }

    private func runOnMain(_ work: @escaping () -> Void) {
        if Thread.isMainThread {
            work()
        } else {
            DispatchQueue.main.async(execute: work)
        }
    }
}
