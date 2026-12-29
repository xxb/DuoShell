// MIT License
// Copyright (c) 2026 DuoShell Contributors

@testable import DuoShell
import DuoShellShared
import XCTest

private final class MockGamepadActionSink: GamepadActionSink {
    var isApplicationCursorKeys: Bool = false
    var isRemoteWheelActive: Bool = false
    var sentPayloads: [Data] = []
    var scrollDeltas: [Int] = []
    var fontDeltas: [Float] = []
    var quickMenuCount: Int = 0

    func sendBytes(_ data: Data) {
        sentPayloads.append(data)
    }

    func scrollLines(_ deltaLines: Int) {
        scrollDeltas.append(deltaLines)
    }

    func adjustFontSize(deltaSp: Float) {
        fontDeltas.append(deltaSp)
    }

    func onToggleQuickMenu() {
        quickMenuCount += 1
    }
}

final class GamepadControllerBridgeTests: XCTestCase {
    func testDirectButtonsDecckmArrowsL1ChordsAndQuickMenu() {
        let sink = MockGamepadActionSink()
        let bridge = GamepadControllerBridge(sink: sink, requireDangerConfirm: false)

        // Normal cursor mode arrows
        bridge.handleButton(.dpadUp, pressed: true, nowMs: 10)
        bridge.handleButton(.dpadUp, pressed: false, nowMs: 20)
        XCTAssertEqual(sink.sentPayloads.last, Data("\u{1B}[A".utf8))

        // DECCKM application cursor mode arrows
        sink.isApplicationCursorKeys = true
        bridge.handleButton(.dpadDown, pressed: true, nowMs: 30)
        bridge.handleButton(.dpadDown, pressed: false, nowMs: 40)
        XCTAssertEqual(sink.sentPayloads.last, Data("\u{1B}OB".utf8))

        // Face buttons & R1 tmux prefix
        bridge.handleButton(.buttonA, pressed: true, nowMs: 50)
        XCTAssertEqual(sink.sentPayloads.last, Data([0x0D]))
        bridge.handleButton(.buttonR1, pressed: true, nowMs: 60)
        XCTAssertEqual(sink.sentPayloads.last, Data([0x02]))

        // L1 chord layer -> Ctrl+C on B, Home on Left (DECCKM -> ESC O H)
        bridge.handleButton(.buttonL1, pressed: true, nowMs: 70)
        bridge.handleButton(.buttonB, pressed: true, nowMs: 80)
        XCTAssertEqual(sink.sentPayloads.last, Data([0x03]))
        bridge.handleButton(.dpadLeft, pressed: true, nowMs: 90)
        XCTAssertEqual(sink.sentPayloads.last, Data("\u{1B}OH".utf8))
        bridge.handleButton(.buttonL1, pressed: false, nowMs: 100)

        // Start button toggles quick menu
        bridge.handleButton(.buttonStart, pressed: true, nowMs: 110)
        XCTAssertEqual(sink.quickMenuCount, 1)
    }

    func testAnalogStickDeadzoneScrollRampRightStickZoomAndTriggers() {
        let sink = MockGamepadActionSink()
        let bridge = GamepadControllerBridge(sink: sink, requireDangerConfirm: false)
        defer { bridge.stopObservingControllers() }

        // Inside deadzone -> zero scroll
        bridge.handleAnalogSample(leftX: 0.05, leftY: 0.12, nowMs: 10)
        XCTAssertTrue(sink.scrollDeltas.isEmpty)

        // Apple GCController +Y = up -> positive scrollLines (into scrollback history)
        bridge.handleAnalogSample(leftX: 0.0, leftY: 0.95, nowMs: 20)
        XCTAssertEqual(sink.scrollDeltas.first, 1)

        // Advance past initial hold delay -> continuous quadratic ramp emits positive scroll burst
        bridge.tick(dtSeconds: 0.06)
        bridge.tick(dtSeconds: 0.08)
        XCTAssertTrue(sink.scrollDeltas.count >= 2)
        XCTAssertTrue((sink.scrollDeltas.last ?? 0) > 0)

        // Recenter left stick and test right-stick +Y zoom in
        bridge.handleAnalogSample(leftX: 0.0, leftY: 0.0, rightX: 0.0, rightY: 0.85, nowMs: 200)
        bridge.tick(dtSeconds: 0.07)
        XCTAssertEqual(sink.fontDeltas.last, 1.0)

        // Analog L2 trigger scrolls up
        let prevCount = sink.scrollDeltas.count
        bridge.handleAnalogSample(leftX: 0.0, leftY: 0.0, rightX: 0.0, rightY: 0.0, lTrigger: 0.85, nowMs: 300)
        XCTAssertEqual(sink.scrollDeltas.count, prevCount + 1)
        XCTAssertTrue((sink.scrollDeltas.last ?? 0) > 0)
    }

    func testModalPauseGatingDropsEventsAndResetsHeldModifiers() {
        let sink = MockGamepadActionSink()
        let bridge = GamepadControllerBridge(sink: sink, requireDangerConfirm: false)

        // Hold L1, then pause bridge for modal sheet presentation
        bridge.handleButton(.buttonL1, pressed: true, nowMs: 10)
        bridge.setEnabled(false)
        XCTAssertFalse(bridge.isEnabled)

        // Events while paused are ignored completely
        bridge.handleButton(.buttonA, pressed: true, nowMs: 20)
        bridge.handleAnalogSample(leftX: 0.0, leftY: 0.95, nowMs: 30)
        bridge.tick(dtSeconds: 0.10)
        XCTAssertTrue(sink.sentPayloads.isEmpty)
        XCTAssertTrue(sink.scrollDeltas.isEmpty)

        // Re-enabling starts with clean modifier state (A sends Enter 0x0D, NOT L1+A Ctrl+D 0x04)
        bridge.setEnabled(true)
        bridge.handleButton(.buttonA, pressed: true, nowMs: 40)
        XCTAssertEqual(sink.sentPayloads, [Data([0x0D])])
    }
}
