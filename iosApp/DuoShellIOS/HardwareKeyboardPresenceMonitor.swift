// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation
import GameController

/// Protocol abstracting Apple `GCKeyboard` connection status and notifications so
/// `HardwareKeyboardPresenceMonitor` is deterministically unit-testable without physical hardware.
protocol HardwareKeyboardBackend: AnyObject {
    var isKeyboardConnected: Bool { get }
    func observeConnectionChanges(onChanged: @escaping (Bool) -> Void) -> [NSObjectProtocol]
    func removeObservers(_ observers: [NSObjectProtocol])
}

final class SystemHardwareKeyboardBackend: HardwareKeyboardBackend {
    var isKeyboardConnected: Bool {
        GCKeyboard.coalesced != nil
    }

    func observeConnectionChanges(onChanged: @escaping (Bool) -> Void) -> [NSObjectProtocol] {
        let center = NotificationCenter.default
        let connectObs = center.addObserver(
            forName: .GCKeyboardDidConnect,
            object: nil,
            queue: .main
        ) { _ in
            onChanged(GCKeyboard.coalesced != nil)
        }
        let disconnectObs = center.addObserver(
            forName: .GCKeyboardDidDisconnect,
            object: nil,
            queue: .main
        ) { _ in
            onChanged(GCKeyboard.coalesced != nil)
        }
        return [connectObs, disconnectObs]
    }

    func removeObservers(_ observers: [NSObjectProtocol]) {
        let center = NotificationCenter.default
        for observer in observers {
            center.removeObserver(observer)
        }
    }
}

/// Tracks physical iPad Magic Keyboard / Bluetooth keyboard attachment alongside the user's
/// `"Auto-hide on-screen deck when hardware keyboard attached"` preference and emits
/// edge-triggered `onAutoHideChanged` transitions (only when effective state changes, preserving
/// 1-tap manual DuoIME summon while a physical keyboard remains connected).
final class HardwareKeyboardPresenceMonitor {
    private let lock = NSLock()
    private let backend: any HardwareKeyboardBackend
    private let onAutoHideChanged: (Bool) -> Void

    private var keyboardConnected: Bool
    private var autoHidePreferenceEnabled: Bool
    private var lastEmittedAutoHide: Bool?
    private var observers: [NSObjectProtocol] = []
    private var started: Bool = false

    init(
        backend: any HardwareKeyboardBackend = SystemHardwareKeyboardBackend(),
        autoHidePreferenceEnabled: Bool = true,
        onAutoHideChanged: @escaping (Bool) -> Void
    ) {
        self.backend = backend
        self.keyboardConnected = backend.isKeyboardConnected
        self.autoHidePreferenceEnabled = autoHidePreferenceEnabled
        self.onAutoHideChanged = onAutoHideChanged
    }

    deinit {
        stop()
    }

    var isHardwareKeyboardConnected: Bool {
        withLock { keyboardConnected }
    }

    var isAutoHidePreferenceEnabled: Bool {
        withLock { autoHidePreferenceEnabled }
    }

    var shouldAutoHideDeck: Bool {
        withLock { keyboardConnected && autoHidePreferenceEnabled }
    }

    func start() {
        let (shouldStart, initialAutoHide): (Bool, Bool) = withLock {
            if started { return (false, keyboardConnected && autoHidePreferenceEnabled) }
            started = true
            keyboardConnected = backend.isKeyboardConnected
            let effective = keyboardConnected && autoHidePreferenceEnabled
            lastEmittedAutoHide = effective
            return (true, effective)
        }
        guard shouldStart else { return }

        let tokens = backend.observeConnectionChanges { [weak self] connected in
            self?.setHardwareKeyboardConnected(connected)
        }
        let shouldCleanUpImmediately: Bool = withLock {
            if started {
                observers = tokens
                return false
            }
            return true
        }
        if shouldCleanUpImmediately {
            backend.removeObservers(tokens)
            return
        }
        onAutoHideChanged(initialAutoHide)
    }

    func stop() {
        let existing: [NSObjectProtocol] = withLock {
            started = false
            let tokens = observers
            observers = []
            return tokens
        }
        if !existing.isEmpty {
            backend.removeObservers(existing)
        }
    }

    func setHardwareKeyboardConnected(_ connected: Bool) {
        let nextEmit: Bool? = withLock {
            keyboardConnected = connected
            return computeTransitionLocked()
        }
        if let nextEmit {
            onAutoHideChanged(nextEmit)
        }
    }

    func setAutoHidePreferenceEnabled(_ enabled: Bool) {
        let nextEmit: Bool? = withLock {
            autoHidePreferenceEnabled = enabled
            return computeTransitionLocked()
        }
        if let nextEmit {
            onAutoHideChanged(nextEmit)
        }
    }

    private func computeTransitionLocked() -> Bool? {
        let effective = keyboardConnected && autoHidePreferenceEnabled
        if lastEmittedAutoHide == effective {
            return nil
        }
        lastEmittedAutoHide = effective
        return effective
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
