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
        let bridge = GamepadControllerBridge(sink: sink)

        // Normal cursor mode arrows
        bridge.handleButton(.dpadUp, pressed: true)
        bridge.handleButton(.dpadUp, pressed: false)
        XCTAssertEqual(sink.sentPayloads.last, Data("\u{1B}[A".utf8))

        // DECCKM application cursor mode arrows
        sink.isApplicationCursorKeys = true
        bridge.handleButton(.dpadDown, pressed: true)
        bridge.handleButton(.dpadDown, pressed: false)
        XCTAssertEqual(sink.sentPayloads.last, Data("\u{1B}OB".utf8))

        // Face buttons & R1 tmux prefix
        bridge.handleButton(.buttonA, pressed: true)
        XCTAssertEqual(sink.sentPayloads.last, Data([0x0D]))
        bridge.handleButton(.buttonR1, pressed: true)
        XCTAssertEqual(sink.sentPayloads.last, Data([0x02]))

        // L1 chord layer -> Ctrl+C on B, Home on Left (DECCKM -> ESC O H)
        bridge.handleButton(.buttonL1, pressed: true)
        bridge.handleButton(.buttonB, pressed: true)
        XCTAssertEqual(sink.sentPayloads.last, Data([0x03]))
        bridge.handleButton(.dpadLeft, pressed: true)
        XCTAssertEqual(sink.sentPayloads.last, Data("\u{1B}OH".utf8))
        bridge.handleButton(.buttonL1, pressed: false)

        // Start button toggles quick menu
        bridge.handleButton(.buttonStart, pressed: true)
        XCTAssertEqual(sink.quickMenuCount, 1)
    }

    func testAnalogStickDeadzoneScrollRampRightStickZoomAndTriggers() {
        let sink = MockGamepadActionSink()
        let bridge = GamepadControllerBridge(sink: sink)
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

    func testModalAndInactivePauseGatingDropsEventsAndResetsHeldState() {
        let sink = MockGamepadActionSink()
        let bridge = GamepadControllerBridge(sink: sink)
        defer { bridge.stopObservingControllers() }

        // Hold L1 + deflect stick, then pause bridge (modal presented or scene loses focus)
        bridge.handleButton(.buttonL1, pressed: true)
        bridge.handleAnalogSample(leftX: 0.0, leftY: 0.95, nowMs: 10)
        let scrollCountBeforePause = sink.scrollDeltas.count
        bridge.setEnabled(false)
        XCTAssertFalse(bridge.isEnabled)

        // Events and ticks while paused are ignored completely
        bridge.handleButton(.buttonA, pressed: true)
        bridge.handleAnalogSample(leftX: 0.0, leftY: 0.95, nowMs: 20)
        bridge.tick(dtSeconds: 0.10)
        bridge.tick(dtSeconds: 0.10)
        XCTAssertTrue(sink.sentPayloads.isEmpty)
        XCTAssertEqual(sink.scrollDeltas.count, scrollCountBeforePause)

        // Re-enabling starts with clean modifier & stick state (no stuck scroll, A sends Enter 0x0D)
        bridge.setEnabled(true)
        bridge.tick(dtSeconds: 0.10)
        XCTAssertEqual(sink.scrollDeltas.count, scrollCountBeforePause)
        bridge.handleButton(.buttonA, pressed: true)
        XCTAssertEqual(sink.sentPayloads, [Data([0x0D])])
    }
}
