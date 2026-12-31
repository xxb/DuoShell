// MIT License
// Copyright (c) 2026 DuoShell Contributors

import DuoShellShared
import Foundation
import GameController

/// Sink protocol abstracting terminal input, scrollback, and font-size actions so
/// `GamepadControllerBridge` can be unit-tested deterministically without physical hardware.
protocol GamepadActionSink: AnyObject {
    var isApplicationCursorKeys: Bool { get }
    var isRemoteWheelActive: Bool { get }
    func encodeActionBytes(_ action: GamepadTerminalAction) -> KotlinByteArray?
    func sendBytes(_ data: Data)
    func sendKotlinBytes(_ bytes: KotlinByteArray)
    func scrollLines(_ deltaLines: Int)
    func adjustFontSize(deltaSp: Float)
    func onToggleQuickMenu()
    func notifyHardwareInteraction() -> Bool
}

extension GamepadActionSink {
    func notifyHardwareInteraction() -> Bool { false }

    func encodeActionBytes(_ action: GamepadTerminalAction) -> KotlinByteArray? {
        GamepadTerminalMapperKt.encodeGamepadActionBytes(
            action: action,
            applicationCursorKeys: isApplicationCursorKeys
        )
    }

    func sendKotlinBytes(_ bytes: KotlinByteArray) {
        let data: Data = IosSshBridgesKt.byteArrayToNSData(bytes: bytes)
        sendBytes(data)
    }
}

/// Production `GamepadActionSink` forwarding actions directly into `IosDuoShellSessionController`
/// and shared `AppSettingsRepository`, routing special keys through `TerminalEmulator.encodeSpecialKey`
/// so Kitty keyboard disambiguation (`ESC[>1u`) and DECCKM modes match Android & touchscreen parity.
final class IosSessionGamepadSink: GamepadActionSink {
    private let sessionController: IosDuoShellSessionController
    private let settingsRepo: AppSettingsRepository
    private let onQuickMenu: () -> Void
    private let onHardwareInteraction: () -> Bool
    private let onAdjustFontSize: ((Float) -> Void)?

    init(
        sessionController: IosDuoShellSessionController,
        settingsRepo: AppSettingsRepository,
        onQuickMenu: @escaping () -> Void,
        onHardwareInteraction: @escaping () -> Bool = { false },
        onAdjustFontSize: ((Float) -> Void)? = nil
    ) {
        self.sessionController = sessionController
        self.settingsRepo = settingsRepo
        self.onQuickMenu = onQuickMenu
        self.onHardwareInteraction = onHardwareInteraction
        self.onAdjustFontSize = onAdjustFontSize
    }

    var isApplicationCursorKeys: Bool {
        sessionController.emulator.applicationCursorKeys
    }

    var isRemoteWheelActive: Bool {
        IosSshBridgesKt.isRemoteWheelActive(controller: sessionController)
    }

    func encodeActionBytes(_ action: GamepadTerminalAction) -> KotlinByteArray? {
        GamepadTerminalMapperKt.encodeGamepadActionBytes(
            action: action,
            emulator: sessionController.emulator
        )
    }

    func sendBytes(_ data: Data) {
        guard !data.isEmpty else { return }
        IosSshBridgesKt.sendInputData(controller: sessionController, data: data)
    }

    func sendKotlinBytes(_ bytes: KotlinByteArray) {
        guard bytes.size > 0 else { return }
        sessionController.sendInputBytes(bytes: bytes)
    }

    func scrollLines(_ deltaLines: Int) {
        IosSshBridgesKt.scrollTerminalLines(controller: sessionController, deltaLines: Int32(deltaLines))
    }

    func adjustFontSize(deltaSp: Float) {
        if let onAdjustFontSize {
            onAdjustFontSize(deltaSp)
        } else {
            let current = IosSettingsBridgeKt.currentAppSettings(repo: settingsRepo).terminalFontSizeSp
            IosSettingsBridgeKt.setIosTerminalFontSizeSp(repo: settingsRepo, fontSizeSp: current + deltaSp)
        }
    }

    func onToggleQuickMenu() {
        DispatchQueue.main.async(execute: onQuickMenu)
    }

    func notifyHardwareInteraction() -> Bool {
        onHardwareInteraction()
    }
}

private final class WeakGamepadBridgeBox {
    let ownerId: ObjectIdentifier
    weak var bridge: GamepadControllerBridge?
    init(_ bridge: GamepadControllerBridge) {
        self.ownerId = ObjectIdentifier(bridge)
        self.bridge = bridge
    }
}

/// Thread-safe Apple `GCController` bridge powered by `:shared`'s single-source
/// `GamepadTerminalMapper` (`mapGamepadButton`, `encodeGamepadActionBytes`) and
/// `GamepadLeftStickScrollState` / `GamepadRightStickZoomState`.
final class GamepadControllerBridge {
    private static let fastPageScrollLines = 12
    private static let standardTriggerScrollLines = 4
    private static let tickIntervalSec: TimeInterval = 1.0 / 60.0

    // Weak ownership table keyed by singleton GCController identity; dead entries are pruned
    // automatically so deallocated bridges never leak or falsely match reused object addresses.
    private static let ownershipLock = NSLock()
    private static var ownerByControllerId: [ObjectIdentifier: WeakGamepadBridgeBox] = [:]

    private let lock = NSLock()
    private let sink: any GamepadActionSink
    private let modifierState = GamepadModifierState()
    private let leftStickState = GamepadLeftStickScrollState()
    private let rightStickState = GamepadRightStickZoomState()

    private var enabled: Bool
    private var observingSystemControllers: Bool = false
    private var tickTimer: Timer?
    private var connectedObservers: [NSObjectProtocol] = []

    init(sink: any GamepadActionSink, initiallyEnabled: Bool = true) {
        self.sink = sink
        self.enabled = initiallyEnabled
    }

    deinit {
        stopObservingControllers()
    }

    func startObservingControllers() {
        let shouldRegister: Bool = withLock {
            guard !observingSystemControllers else { return false }
            observingSystemControllers = true
            return true
        }
        guard shouldRegister else { return }

        let center = NotificationCenter.default
        let connectObs = center.addObserver(
            forName: .GCControllerDidConnect,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard let controller = notification.object as? GCController else { return }
            self?.attachIfEnabled(controller: controller)
        }
        let disconnectObs = center.addObserver(
            forName: .GCControllerDidDisconnect,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard let controller = notification.object as? GCController else { return }
            self?.detachIfOwned(controller: controller)
        }
        withLock {
            connectedObservers = [connectObs, disconnectObs]
        }
        rebindConnectedControllers()
    }

    func stopObservingControllers() {
        let observers: [NSObjectProtocol] = withLock {
            observingSystemControllers = false
            let existing = connectedObservers
            connectedObservers = []
            resetStateLocked()
            return existing
        }
        for obs in observers {
            NotificationCenter.default.removeObserver(obs)
        }
        for controller in GCController.controllers() {
            clearHandlersIfOwned(controller: controller)
        }
        pruneDeadOwnershipEntries()
        stopTickTimer(force: true)
    }

    /// Pauses or resumes gamepad terminal injection (e.g. while a modal sheet is presented or
    /// the scene loses active focus). Pausing resets held modifiers & stick accumulators and
    /// stops the analog tick timer; resuming re-binds connected `GCController` handlers.
    func setEnabled(_ isEnabled: Bool) {
        let (didDisable, shouldRebind): (Bool, Bool) = withLock {
            if enabled == isEnabled { return (false, false) }
            enabled = isEnabled
            if !isEnabled {
                resetStateLocked()
                return (true, false)
            }
            return (false, observingSystemControllers)
        }
        if didDisable {
            stopTickTimer(force: true)
        } else if shouldRebind {
            rebindConnectedControllers()
        }
    }

    /// Re-attaches `GCController` callbacks to this window when active and enabled.
    func rebindConnectedControllers() {
        let shouldAttach: Bool = withLock { enabled && observingSystemControllers }
        guard shouldAttach else { return }
        for controller in GCController.controllers() {
            attach(controller: controller)
        }
    }

    var isEnabled: Bool {
        withLock { enabled }
    }

    /// Deterministic button entrypoint shared by `GCController` callbacks and unit tests.
    func handleButton(_ button: GamepadButton, pressed: Bool, repeatCount: Int32 = 0) {
        guard withLock({ enabled }) else { return }
        if pressed && sink.notifyHardwareInteraction() {
            return
        }
        let action: GamepadTerminalAction? = withLock {
            guard enabled else { return nil }
            return GamepadTerminalMapperKt.mapGamepadButton(
                button: button,
                isKeyDown: pressed,
                repeatCount: repeatCount,
                modifierState: modifierState
            )
        }
        guard let action else { return }
        dispatch(action: action)
    }

    /// Deterministic analog thumbstick & trigger entrypoint.
    /// Note: `leftY` / `rightY` use Apple `GCController` convention (`+1` = up, `-1` = down)
    /// and are inverted into `:shared`'s convention (`-1` = up, `+1` = down).
    func handleAnalogSample(
        leftX: Float = 0,
        leftY: Float = 0,
        rightX: Float = 0,
        rightY: Float = 0,
        lTrigger: Float = 0,
        rTrigger: Float = 0,
        nowMs: Int64 = GamepadControllerBridge.monotonicNowMs()
    ) {
        let (triggerTrans, l1Held, leftResult, hasMotion): (AnalogTriggerTransition?, Bool, LeftStickSampleResult?, Bool) = withLock {
            guard enabled else { return (nil, false, nil, false) }
            let trig = modifierState.updateAnalogTriggers(lTrigger: lTrigger, rTrigger: rTrigger)
            let leftSample = LeftStickSample(axisX: leftX, axisY: -leftY, hatX: 0, hatY: 0, flatX: 0, flatY: 0)
            let rightSample = RightStickSample(axisX: rightX, axisY: -rightY, hatX: 0, hatY: 0, flatX: 0, flatY: 0)
            let lRes = leftStickState.onSample(
                sample: leftSample,
                enabled: true,
                nowMs: nowMs,
                imeCandidateMode: false,
                horizontalCandidateNav: false
            )
            _ = rightStickState.onSample(
                sample: rightSample,
                enabled: true,
                allowHorizontalModuleSwitch: false,
                nowMs: nowMs
            )
            let active = leftStickState.hasActiveMotion || rightStickState.hasActiveMotion
            return (trig, modifierState.l1Held, lRes, active)
        }

        let hasTriggerEdge = triggerTrans?.scrollUp == true || triggerTrans?.scrollDown == true
        let hasAnalogActivity = hasTriggerEdge || leftResult?.immediateStep != nil || hasMotion
        if hasAnalogActivity && sink.notifyHardwareInteraction() {
            return
        }
        if let triggerTrans {
            if triggerTrans.scrollUp {
                let lines = l1Held ? Self.fastPageScrollLines : Self.standardTriggerScrollLines
                sink.scrollLines(lines)
            }
            if triggerTrans.scrollDown {
                let lines = l1Held ? Self.fastPageScrollLines : Self.standardTriggerScrollLines
                sink.scrollLines(-lines)
            }
        }
        if let immediate = leftResult?.immediateStep {
            applyAnalogScroll(immediate)
        }
        if hasMotion {
            ensureTickTimerRunning()
        } else {
            stopTickTimer(force: false)
        }
    }

    /// Advances smooth analog scrollback, tmux window dwell, and right-stick font zoom by `dtSeconds`.
    func tick(dtSeconds: Float) {
        let remoteWheel = sink.isRemoteWheelActive
        let (scrollStep, tmuxDir, zoomDelta, stillActive): (AnalogScrollStep?, LeftStickTmuxWindowDirection?, Int32, Bool) = withLock {
            guard enabled else { return (nil, nil, 0, false) }
            let scroll = leftStickState.advance(
                dtSeconds: dtSeconds,
                remoteWheelActive: remoteWheel,
                l1Turbo: modifierState.l1Held
            )
            let tmux = leftStickState.advanceHorizontalTmux(dtSeconds: dtSeconds)
            let zoom = rightStickState.advance(dtSeconds: dtSeconds)
            let active = leftStickState.hasActiveMotion || rightStickState.hasActiveMotion
            return (scroll, tmux, zoom, active)
        }

        let hasTickOutput = scrollStep != nil || tmuxDir != nil || zoomDelta != 0
        if hasTickOutput && sink.notifyHardwareInteraction() {
            return
        }
        if let scrollStep {
            applyAnalogScroll(scrollStep)
        }
        if let tmuxDir {
            let seq = tmuxDir == .previous ? "\u{02}p" : "\u{02}n"
            sink.sendBytes(Data(seq.utf8))
        }
        if zoomDelta != 0 {
            sink.adjustFontSize(deltaSp: Float(zoomDelta))
        }
        if !stillActive {
            stopTickTimer(force: false)
        }
    }

    private func dispatch(action: GamepadTerminalAction) {
        if let encoded = sink.encodeActionBytes(action) {
            sink.sendKotlinBytes(encoded)
            return
        }

        let scrollDelta = GamepadTerminalMapperKt.resolveGamepadScrollDeltaLines(
            action: action,
            fastPageLines: Int32(Self.fastPageScrollLines),
            normalLines: Int32(Self.standardTriggerScrollLines)
        )
        if scrollDelta != 0 {
            sink.scrollLines(Int(scrollDelta))
        } else if GamepadTerminalMapperKt.isGamepadToggleQuickMenu(action: action) {
            sink.onToggleQuickMenu()
        }
    }

    private func applyAnalogScroll(_ step: AnalogScrollStep) {
        let count = Int(step.steps)
        guard count > 0 else { return }
        sink.scrollLines(step.scrollUp ? count : -count)
    }

    private func attachIfEnabled(controller: GCController) {
        guard withLock({ enabled && observingSystemControllers }) else { return }
        attach(controller: controller)
    }

    private func attach(controller: GCController) {
        let controllerId = ObjectIdentifier(controller)
        Self.ownershipLock.lock()
        Self.ownerByControllerId = Self.ownerByControllerId.filter { $0.value.bridge != nil }
        Self.ownerByControllerId[controllerId] = WeakGamepadBridgeBox(self)
        Self.ownershipLock.unlock()

        if let ext = controller.extendedGamepad {
            wireDpad(ext.dpad)
            wireButton(ext.buttonA, mapped: .buttonA)
            wireButton(ext.buttonB, mapped: .buttonB)
            wireButton(ext.buttonX, mapped: .buttonX)
            wireButton(ext.buttonY, mapped: .buttonY)
            wireButton(ext.leftShoulder, mapped: .buttonL1)
            wireButton(ext.rightShoulder, mapped: .buttonR1)
            wireButton(ext.buttonMenu, mapped: .buttonStart)
            if let options = ext.buttonOptions {
                wireButton(options, mapped: .buttonSelect)
            }
            let sampleAnalog: () -> Void = { [weak self, weak ext] in
                guard let self, let ext else { return }
                self.handleAnalogSample(
                    leftX: ext.leftThumbstick.xAxis.value,
                    leftY: ext.leftThumbstick.yAxis.value,
                    rightX: ext.rightThumbstick.xAxis.value,
                    rightY: ext.rightThumbstick.yAxis.value,
                    lTrigger: ext.leftTrigger.value,
                    rTrigger: ext.rightTrigger.value
                )
            }
            ext.leftThumbstick.valueChangedHandler = { _, _, _ in sampleAnalog() }
            ext.rightThumbstick.valueChangedHandler = { _, _, _ in sampleAnalog() }
            ext.leftTrigger.valueChangedHandler = { _, _, _ in sampleAnalog() }
            ext.rightTrigger.valueChangedHandler = { _, _, _ in sampleAnalog() }
        } else if let micro = controller.microGamepad {
            wireDpad(micro.dpad)
            wireButton(micro.buttonA, mapped: .buttonA)
            wireButton(micro.buttonX, mapped: .buttonX)
            wireButton(micro.buttonMenu, mapped: .buttonStart)
        }
    }

    private func detachIfOwned(controller: GCController) {
        clearHandlersIfOwned(controller: controller)
        withLock { resetStateLocked() }
        stopTickTimer(force: true)
    }

    private func clearHandlersIfOwned(controller: GCController) {
        let controllerId = ObjectIdentifier(controller)
        let selfId = ObjectIdentifier(self)
        Self.ownershipLock.lock()
        let isOwner = Self.ownerByControllerId[controllerId]?.ownerId == selfId
        if isOwner {
            Self.ownerByControllerId.removeValue(forKey: controllerId)
        }
        Self.ownershipLock.unlock()
        guard isOwner else { return }

        if let ext = controller.extendedGamepad {
            ext.dpad.up.pressedChangedHandler = nil
            ext.dpad.down.pressedChangedHandler = nil
            ext.dpad.left.pressedChangedHandler = nil
            ext.dpad.right.pressedChangedHandler = nil
            ext.buttonA.pressedChangedHandler = nil
            ext.buttonB.pressedChangedHandler = nil
            ext.buttonX.pressedChangedHandler = nil
            ext.buttonY.pressedChangedHandler = nil
            ext.leftShoulder.pressedChangedHandler = nil
            ext.rightShoulder.pressedChangedHandler = nil
            ext.buttonMenu.pressedChangedHandler = nil
            ext.buttonOptions?.pressedChangedHandler = nil
            ext.leftThumbstick.valueChangedHandler = nil
            ext.rightThumbstick.valueChangedHandler = nil
            ext.leftTrigger.valueChangedHandler = nil
            ext.rightTrigger.valueChangedHandler = nil
        }
        if let micro = controller.microGamepad {
            micro.dpad.up.pressedChangedHandler = nil
            micro.dpad.down.pressedChangedHandler = nil
            micro.dpad.left.pressedChangedHandler = nil
            micro.dpad.right.pressedChangedHandler = nil
            micro.buttonA.pressedChangedHandler = nil
            micro.buttonX.pressedChangedHandler = nil
            micro.buttonMenu.pressedChangedHandler = nil
        }
    }

    private func pruneDeadOwnershipEntries() {
        let selfId = ObjectIdentifier(self)
        Self.ownershipLock.lock()
        Self.ownerByControllerId = Self.ownerByControllerId.filter { $0.value.bridge != nil && $0.value.ownerId != selfId }
        Self.ownershipLock.unlock()
    }

    private func wireDpad(_ dpad: GCControllerDirectionPad) {
        wireButton(dpad.up, mapped: .dpadUp)
        wireButton(dpad.down, mapped: .dpadDown)
        wireButton(dpad.left, mapped: .dpadLeft)
        wireButton(dpad.right, mapped: .dpadRight)
    }

    private func wireButton(_ input: GCControllerButtonInput, mapped: GamepadButton) {
        input.pressedChangedHandler = { [weak self] _, _, pressed in
            self?.handleButton(mapped, pressed: pressed)
        }
    }

    private func ensureTickTimerRunning() {
        let shouldSchedule: Bool = withLock {
            enabled && tickTimer == nil && (leftStickState.hasActiveMotion || rightStickState.hasActiveMotion)
        }
        guard shouldSchedule else { return }

        let installTimer: () -> Void = { [weak self] in
            guard let self else { return }
            let needsTimer = self.withLock {
                self.enabled && self.tickTimer == nil && (self.leftStickState.hasActiveMotion || self.rightStickState.hasActiveMotion)
            }
            guard needsTimer else { return }
            let timer = Timer(timeInterval: Self.tickIntervalSec, repeats: true) { [weak self] _ in
                self?.tick(dtSeconds: Float(Self.tickIntervalSec))
            }
            let installed: Bool = self.withLock {
                if self.enabled && self.tickTimer == nil && (self.leftStickState.hasActiveMotion || self.rightStickState.hasActiveMotion) {
                    self.tickTimer = timer
                    return true
                }
                return false
            }
            if installed {
                RunLoop.main.add(timer, forMode: .common)
            } else {
                timer.invalidate()
            }
        }

        if Thread.isMainThread {
            installTimer()
        } else {
            DispatchQueue.main.async(execute: installTimer)
        }
    }

    private func stopTickTimer(force: Bool) {
        let timerToStop: Timer? = withLock {
            if !force && enabled && (leftStickState.hasActiveMotion || rightStickState.hasActiveMotion) {
                return nil
            }
            let t = tickTimer
            tickTimer = nil
            return t
        }
        guard let timerToStop else { return }
        if Thread.isMainThread {
            timerToStop.invalidate()
        } else {
            DispatchQueue.main.async { timerToStop.invalidate() }
        }
    }

    private func resetStateLocked() {
        modifierState.reset()
        leftStickState.reset()
        rightStickState.reset()
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }

    private static func monotonicNowMs() -> Int64 {
        Int64(ProcessInfo.processInfo.systemUptime * 1000.0)
    }
}
