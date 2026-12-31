// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation
import NIOCore
import NIOSSH
import DuoShellShared

internal let oobDefaultStderrLimitBytes = 32 * 1024
internal let oobObserveDetachByte: UInt8 = 0x1C

internal final class NoOpOobStreamHandle: IosOutOfBandStreamHandle {
    func cancel() {}
}

/// Bounded UTF-8-safe byte buffer that drops bytes past `limitBytes` without failing the stream.
internal struct BoundedByteAccumulator {
    let limitBytes: Int
    private(set) var data = Data()
    private(set) var truncated = false

    var isEmpty: Bool { data.isEmpty }
    var count: Int { data.count }

    init(limitBytes: Int) {
        self.limitBytes = max(0, limitBytes)
    }

    mutating func append(_ bytes: [UInt8]) {
        guard !bytes.isEmpty else { return }
        let remaining = limitBytes - data.count
        if remaining <= 0 {
            truncated = true
            return
        }
        if bytes.count > remaining {
            data.append(contentsOf: bytes.prefix(remaining))
            truncated = true
        } else {
            data.append(contentsOf: bytes)
        }
    }

    func utf8String() -> String {
        String(decoding: data, as: UTF8.self)
    }
}

/// Pure, unit-testable state machine for bounded one-shot SSH `exec` subchannels.
internal struct SshOutOfBandExecStateMachine {
    private(set) var stdout: BoundedByteAccumulator
    private(set) var stderr: BoundedByteAccumulator
    private(set) var execAccepted = false
    private(set) var exitStatus: Int?
    private(set) var exitSignal: String?
    private(set) var failureMessage: String?

    init(maxStdoutBytes: Int, maxStderrBytes: Int = oobDefaultStderrLimitBytes) {
        self.stdout = BoundedByteAccumulator(limitBytes: max(1024, maxStdoutBytes))
        self.stderr = BoundedByteAccumulator(limitBytes: max(1024, maxStderrBytes))
    }

    mutating func onExecSuccess() {
        execAccepted = true
    }

    mutating func onExecRejected() {
        failureMessage = "Remote SSH server rejected out-of-band exec request."
    }

    mutating func onStdout(_ bytes: [UInt8]) {
        stdout.append(bytes)
    }

    mutating func onStderr(_ bytes: [UInt8]) {
        stderr.append(bytes)
    }

    mutating func onExitStatus(_ code: Int) {
        exitStatus = code
    }

    mutating func onExitSignal(_ signalName: String) {
        exitSignal = signalName
    }

    mutating func onError(_ message: String) {
        if failureMessage == nil {
            failureMessage = message
        }
    }

    func makeResult(timedOut: Bool, timeoutMs: Int64) -> IosOutOfBandExecResult {
        if timedOut {
            return IosOutOfBandExecResult(
                output: nil,
                errorMessage: "Out-of-band SSH command timed out after \(timeoutMs)ms",
                timedOut: true
            )
        }
        if let failureMessage {
            return IosOutOfBandExecResult(output: nil, errorMessage: failureMessage, timedOut: false)
        }
        if let signal = exitSignal {
            let trimmedErr = stderr.utf8String().trimmingCharacters(in: .whitespacesAndNewlines)
            let detail = trimmedErr.isEmpty ? "Remote command terminated by signal \(signal)" : trimmedErr
            return IosOutOfBandExecResult(output: nil, errorMessage: detail, timedOut: false)
        }
        let code = exitStatus ?? -1
        if code == 0 {
            return IosOutOfBandExecResult(output: stdout.utf8String(), errorMessage: nil, timedOut: false)
        }
        let trimmedErr = stderr.utf8String().trimmingCharacters(in: .whitespacesAndNewlines)
        let detail = trimmedErr.isEmpty ? "Remote command exited with status \(code)" : trimmedErr
        return IosOutOfBandExecResult(output: nil, errorMessage: detail, timedOut: false)
    }
}

/// Pure, unit-testable state machine for streaming PTY `exec` observers (e.g. `hc attach --observe`).
internal struct SshOutOfBandObserveStateMachine {
    enum Stage: Equatable {
        case awaitingPtyReply
        case awaitingExecReply
        case streaming
        case closed
    }

    enum Action: Equatable {
        case none
        case sendExecRequest
        case enterStreaming
        case sendDetachAndClose
        case closeWithError(String)
        case closeClean(exitCode: Int32)
    }

    private(set) var stage: Stage = .awaitingPtyReply
    private(set) var exitStatus: Int?
    private(set) var cancelled = false

    mutating func onChannelSuccess() -> Action {
        switch stage {
        case .awaitingPtyReply:
            stage = .awaitingExecReply
            return .sendExecRequest
        case .awaitingExecReply:
            stage = .streaming
            return .enterStreaming
        case .streaming, .closed:
            return .none
        }
    }

    mutating func onChannelFailure() -> Action {
        switch stage {
        case .awaitingPtyReply:
            stage = .closed
            return .closeWithError("Remote SSH server rejected PTY allocation for observer.")
        case .awaitingExecReply:
            stage = .closed
            return .closeWithError("Remote SSH server rejected observer exec request.")
        case .streaming, .closed:
            return .none
        }
    }

    mutating func onExitStatus(_ code: Int) {
        exitStatus = code
    }

    mutating func requestCancel() -> Action {
        guard stage != .closed else { return .none }
        let wasStreaming = stage == .streaming
        cancelled = true
        stage = .closed
        return wasStreaming ? .sendDetachAndClose : .closeClean(exitCode: 0)
    }

    mutating func makeCloseResult(error: String?) -> IosOutOfBandStreamClose {
        stage = .closed
        if cancelled {
            return IosOutOfBandStreamClose(exitCode: 0, errorMessage: nil)
        }
        if let error {
            return IosOutOfBandStreamClose(exitCode: -1, errorMessage: error)
        }
        let code = exitStatus ?? -1
        if code == 0 {
            return IosOutOfBandStreamClose(exitCode: 0, errorMessage: nil)
        }
        return IosOutOfBandStreamClose(exitCode: Int32(clamping: code), errorMessage: "Observe stream exited with status \(code)")
    }
}

/// Thread-safe registry tracking active out-of-band subchannels so parent `disconnect()` cancels all cleanly.
internal final class OobSubchannelRegistry {
    private let lock = NSLock()
    private var nextId: UInt64 = 1
    private var handles: [UInt64: IosOutOfBandStreamHandle] = [:]

    func register(_ handle: IosOutOfBandStreamHandle) -> UInt64 {
        lock.lock()
        defer { lock.unlock() }
        let id = nextId
        nextId += 1
        handles[id] = handle
        return id
    }

    func remove(_ id: UInt64) {
        lock.lock()
        handles.removeValue(forKey: id)
        lock.unlock()
    }

    func cancelAll() {
        lock.lock()
        let snapshot = Array(handles.values)
        handles.removeAll()
        lock.unlock()
        for handle in snapshot {
            handle.cancel()
        }
    }
}

private final class CallbackOnceGuard<T> {
    private let lock = NSLock()
    private var fired = false
    private let onFire: (T) -> Void

    init(onFire: @escaping (T) -> Void) {
        self.onFire = onFire
    }

    func fire(_ value: T) {
        lock.lock()
        let shouldFire = !fired
        fired = true
        lock.unlock()
        if shouldFire {
            onFire(value)
        }
    }
}

private final class SshExecChildHandler: ChannelInboundHandler {
    typealias InboundIn = SSHChannelData

    private let command: String
    private let timeoutMs: Int64
    private var machine: SshOutOfBandExecStateMachine
    private let onFinished: (IosOutOfBandExecResult) -> Void
    private var finished = false
    private var timedOut = false
    private var inputClosed = false

    init(
        command: String,
        timeoutMs: Int64,
        maxOutputBytes: Int,
        onFinished: @escaping (IosOutOfBandExecResult) -> Void
    ) {
        self.command = command
        self.timeoutMs = timeoutMs
        self.machine = SshOutOfBandExecStateMachine(maxStdoutBytes: maxOutputBytes)
        self.onFinished = onFinished
    }

    func handlerAdded(context: ChannelHandlerContext) {
        context.channel.setOption(ChannelOptions.allowRemoteHalfClosure, value: true).whenFailure { error in
            context.fireErrorCaught(error)
        }
    }

    func channelActive(context: ChannelHandlerContext) {
        let req = SSHChannelRequestEvent.ExecRequest(command: command, wantReply: true)
        let promise = context.eventLoop.makePromise(of: Void.self)
        context.triggerUserOutboundEvent(req, promise: promise)
        let channel = context.channel
        promise.futureResult.whenFailure { [weak self] error in
            self?.finishOnce(errorMessage: describeSshError(error))
            channel.close(promise: nil)
        }
    }

    func channelRead(context: ChannelHandlerContext, data: NIOAny) {
        let sshData = unwrapInboundIn(data)
        guard case .byteBuffer(var buffer) = sshData.data else { return }
        guard let bytes = buffer.readBytes(length: buffer.readableBytes), !bytes.isEmpty else { return }
        if sshData.type == .channel {
            machine.onStdout(bytes)
        } else if sshData.type == .stdErr {
            machine.onStderr(bytes)
        }
    }

    func userInboundEventTriggered(context: ChannelHandlerContext, event: Any) {
        if event is ChannelSuccessEvent {
            machine.onExecSuccess()
            context.close(mode: .output, promise: nil)
            return
        }
        if event is ChannelFailureEvent {
            machine.onExecRejected()
            finishOnce()
            context.close(promise: nil)
            return
        }
        if let status = event as? SSHChannelRequestEvent.ExitStatus {
            machine.onExitStatus(status.exitStatus)
            if inputClosed {
                context.close(promise: nil)
            }
            return
        }
        if let signal = event as? SSHChannelRequestEvent.ExitSignal {
            machine.onExitSignal(signal.signalName)
            if inputClosed {
                context.close(promise: nil)
            }
            return
        }
        if let channelEvent = event as? ChannelEvent, channelEvent == .inputClosed {
            inputClosed = true
            if machine.exitStatus != nil || machine.exitSignal != nil {
                context.close(promise: nil)
            }
            return
        }
        context.fireUserInboundEventTriggered(event)
    }

    func errorCaught(context: ChannelHandlerContext, error: Error) {
        finishOnce(errorMessage: describeSshError(error))
        context.close(promise: nil)
    }

    func channelInactive(context: ChannelHandlerContext) {
        finishOnce()
        context.fireChannelInactive()
    }

    func markTimedOut() {
        timedOut = true
        finishOnce()
    }

    private func finishOnce(errorMessage: String? = nil) {
        guard !finished else { return }
        finished = true
        if let errorMessage {
            machine.onError(errorMessage)
        }
        onFinished(machine.makeResult(timedOut: timedOut, timeoutMs: timeoutMs))
    }
}

private final class SshObservePtyChildHandler: ChannelInboundHandler {
    typealias InboundIn = SSHChannelData

    private let command: String
    private let cols: Int
    private let rows: Int
    private let onStreamingStarted: () -> Void
    private let onBytes: (Data) -> Void
    private let onFinished: (IosOutOfBandStreamClose) -> Void
    private var machine = SshOutOfBandObserveStateMachine()
    private var finished = false
    private var inputClosed = false

    init(
        command: String,
        cols: Int,
        rows: Int,
        onStreamingStarted: @escaping () -> Void,
        onBytes: @escaping (Data) -> Void,
        onFinished: @escaping (IosOutOfBandStreamClose) -> Void
    ) {
        self.command = command
        self.cols = cols
        self.rows = rows
        self.onStreamingStarted = onStreamingStarted
        self.onBytes = onBytes
        self.onFinished = onFinished
    }

    func handlerAdded(context: ChannelHandlerContext) {
        context.channel.setOption(ChannelOptions.allowRemoteHalfClosure, value: true).whenFailure { error in
            context.fireErrorCaught(error)
        }
    }

    func channelActive(context: ChannelHandlerContext) {
        let ptyReq = SSHChannelRequestEvent.PseudoTerminalRequest(
            wantReply: true,
            term: "xterm-256color",
            terminalCharacterWidth: cols,
            terminalRowHeight: rows,
            terminalPixelWidth: 0,
            terminalPixelHeight: 0,
            terminalModes: SSHTerminalModes([:])
        )
        let promise = context.eventLoop.makePromise(of: Void.self)
        context.triggerUserOutboundEvent(ptyReq, promise: promise)
        let channel = context.channel
        promise.futureResult.whenFailure { [weak self] error in
            self?.finishOnce(error: describeSshError(error))
            channel.close(promise: nil)
        }
    }

    func channelRead(context: ChannelHandlerContext, data: NIOAny) {
        let sshData = unwrapInboundIn(data)
        guard sshData.type == .channel, case .byteBuffer(var buffer) = sshData.data else { return }
        if let bytes = buffer.readBytes(length: buffer.readableBytes), !bytes.isEmpty {
            onBytes(Data(bytes))
        }
    }

    func userInboundEventTriggered(context: ChannelHandlerContext, event: Any) {
        if event is ChannelSuccessEvent {
            switch machine.onChannelSuccess() {
            case .sendExecRequest:
                let req = SSHChannelRequestEvent.ExecRequest(command: command, wantReply: true)
                let promise = context.eventLoop.makePromise(of: Void.self)
                context.triggerUserOutboundEvent(req, promise: promise)
                let channel = context.channel
                promise.futureResult.whenFailure { [weak self] error in
                    self?.finishOnce(error: describeSshError(error))
                    channel.close(promise: nil)
                }
            case .enterStreaming:
                onStreamingStarted()
            default:
                break
            }
            return
        }
        if event is ChannelFailureEvent {
            if case .closeWithError(let message) = machine.onChannelFailure() {
                finishOnce(error: message)
                context.close(promise: nil)
            }
            return
        }
        if let status = event as? SSHChannelRequestEvent.ExitStatus {
            machine.onExitStatus(status.exitStatus)
            if inputClosed {
                context.close(promise: nil)
            }
            return
        }
        if let channelEvent = event as? ChannelEvent, channelEvent == .inputClosed {
            inputClosed = true
            if machine.exitStatus != nil {
                context.close(promise: nil)
            }
            return
        }
        context.fireUserInboundEventTriggered(event)
    }

    func errorCaught(context: ChannelHandlerContext, error: Error) {
        finishOnce(error: describeSshError(error))
        context.close(promise: nil)
    }

    func channelInactive(context: ChannelHandlerContext) {
        finishOnce(error: nil)
        context.fireChannelInactive()
    }

    func cancelAndClose(on channel: Channel) {
        switch machine.requestCancel() {
        case .sendDetachAndClose:
            var buf = channel.allocator.buffer(capacity: 1)
            buf.writeInteger(oobObserveDetachByte)
            let payload = SSHChannelData(type: .channel, data: .byteBuffer(buf))
            channel.writeAndFlush(payload).whenComplete { _ in
                channel.close(promise: nil)
            }
        case .closeClean:
            channel.close(promise: nil)
        default:
            break
        }
        finishOnce(error: nil)
    }

    private func finishOnce(error: String?) {
        guard !finished else { return }
        finished = true
        onFinished(machine.makeCloseResult(error: error))
    }
}

private final class ManagedOobStreamHandle: IosOutOfBandStreamHandle {
    private let onCancel: () -> Void
    private let lock = NSLock()
    private var cancelled = false

    init(onCancel: @escaping () -> Void) {
        self.onCancel = onCancel
    }

    func cancel() {
        lock.lock()
        let shouldCancel = !cancelled
        cancelled = true
        lock.unlock()
        if shouldCancel {
            onCancel()
        }
    }
}

internal func startSwiftNioOutOfBandExec(
    parent: Channel,
    registry: OobSubchannelRegistry,
    command: String,
    timeoutMs: Int64,
    maxOutputBytes: Int,
    onComplete: @escaping (IosOutOfBandExecResult) -> Void
) -> IosOutOfBandStreamHandle {
    let safeTimeoutMs = max(250, timeoutMs)
    let safeMaxBytes = min(max(1024, maxOutputBytes), 1024 * 1024)
    let lock = NSLock()
    var activeChild: Channel?
    var activeHandler: SshExecChildHandler?
    var timeoutTask: Scheduled<Void>?
    var cancelled = false
    var registryId: UInt64 = 0

    let completeOnce = CallbackOnceGuard<IosOutOfBandExecResult> { result in
        lock.lock()
        let task = timeoutTask
        timeoutTask = nil
        let id = registryId
        lock.unlock()
        task?.cancel()
        if id != 0 {
            registry.remove(id)
        }
        onComplete(result)
    }

    let handle = ManagedOobStreamHandle {
        lock.lock()
        cancelled = true
        let child = activeChild
        let task = timeoutTask
        timeoutTask = nil
        lock.unlock()
        task?.cancel()
        if let child {
            child.eventLoop.execute {
                child.close(promise: nil)
            }
        }
        completeOnce.fire(IosOutOfBandExecResult(output: nil, errorMessage: "Cancelled", timedOut: false))
    }
    registryId = registry.register(handle)

    parent.eventLoop.execute {
        let scheduled = parent.eventLoop.scheduleTask(in: .milliseconds(safeTimeoutMs)) {
            lock.lock()
            let child = activeChild
            let handler = activeHandler
            lock.unlock()
            handler?.markTimedOut()
            child?.close(promise: nil)
            completeOnce.fire(
                IosOutOfBandExecResult(
                    output: nil,
                    errorMessage: "Out-of-band SSH command timed out after \(safeTimeoutMs)ms",
                    timedOut: true
                )
            )
        }
        lock.lock()
        if cancelled {
            lock.unlock()
            scheduled.cancel()
            return
        }
        timeoutTask = scheduled
        lock.unlock()

        parent.pipeline.handler(type: NIOSSHHandler.self).whenComplete { result in
            switch result {
            case .failure(let error):
                completeOnce.fire(IosOutOfBandExecResult(output: nil, errorMessage: describeSshError(error), timedOut: false))
            case .success(let sshHandler):
                let promise = parent.eventLoop.makePromise(of: Channel.self)
                sshHandler.createChannel(promise, channelType: .session) { child, channelType in
                    guard channelType == .session else {
                        return child.eventLoop.makeFailedFuture(SwiftNioSshAuthError.authenticationRejected)
                    }
                    return child.eventLoop.makeCompletedFuture {
                        let handler = SshExecChildHandler(
                            command: command,
                            timeoutMs: safeTimeoutMs,
                            maxOutputBytes: safeMaxBytes,
                            onFinished: { execResult in
                                completeOnce.fire(execResult)
                            }
                        )
                        lock.lock()
                        let alreadyCancelled = cancelled
                        if !alreadyCancelled {
                            activeChild = child
                            activeHandler = handler
                        }
                        lock.unlock()
                        if alreadyCancelled {
                            child.close(promise: nil)
                            return
                        }
                        try child.pipeline.syncOperations.addHandler(handler)
                    }
                }
                promise.futureResult.whenFailure { error in
                    completeOnce.fire(IosOutOfBandExecResult(output: nil, errorMessage: describeSshError(error), timedOut: false))
                }
            }
        }
    }
    return handle
}

internal func startSwiftNioOutOfBandObservePty(
    parent: Channel,
    registry: OobSubchannelRegistry,
    command: String,
    cols: Int,
    rows: Int,
    connectTimeoutMs: Int,
    onChunk: @escaping (KotlinByteArray) -> Void,
    onClosed: @escaping (IosOutOfBandStreamClose) -> Void
) -> IosOutOfBandStreamHandle {
    let safeCols = min(max(20, cols), 400)
    let safeRows = min(max(6, rows), 200)
    let safeTimeoutMs = Int64(min(max(500, connectTimeoutMs), 15_000))
    let lock = NSLock()
    var activeChild: Channel?
    var activeHandler: SshObservePtyChildHandler?
    var connectTimeoutTask: Scheduled<Void>?
    var cancelled = false
    var registryId: UInt64 = 0

    let closeOnce = CallbackOnceGuard<IosOutOfBandStreamClose> { closeInfo in
        lock.lock()
        let task = connectTimeoutTask
        connectTimeoutTask = nil
        let id = registryId
        lock.unlock()
        task?.cancel()
        if id != 0 {
            registry.remove(id)
        }
        onClosed(closeInfo)
    }

    let handle = ManagedOobStreamHandle {
        lock.lock()
        cancelled = true
        let child = activeChild
        let handler = activeHandler
        let task = connectTimeoutTask
        connectTimeoutTask = nil
        lock.unlock()
        task?.cancel()
        if let child, let handler {
            child.eventLoop.execute {
                handler.cancelAndClose(on: child)
            }
        } else if let child {
            child.eventLoop.execute {
                child.close(promise: nil)
            }
        }
        closeOnce.fire(IosOutOfBandStreamClose(exitCode: 0, errorMessage: nil))
    }
    registryId = registry.register(handle)

    parent.eventLoop.execute {
        let scheduled = parent.eventLoop.scheduleTask(in: .milliseconds(safeTimeoutMs)) {
            lock.lock()
            let child = activeChild
            lock.unlock()
            child?.close(promise: nil)
            closeOnce.fire(
                IosOutOfBandStreamClose(
                    exitCode: -1,
                    errorMessage: "Out-of-band PTY stream timed out after \(safeTimeoutMs)ms"
                )
            )
        }
        lock.lock()
        if cancelled {
            lock.unlock()
            scheduled.cancel()
            return
        }
        connectTimeoutTask = scheduled
        lock.unlock()

        parent.pipeline.handler(type: NIOSSHHandler.self).whenComplete { result in
            switch result {
            case .failure(let error):
                closeOnce.fire(IosOutOfBandStreamClose(exitCode: -1, errorMessage: describeSshError(error)))
            case .success(let sshHandler):
                let promise = parent.eventLoop.makePromise(of: Channel.self)
                sshHandler.createChannel(promise, channelType: .session) { child, channelType in
                    guard channelType == .session else {
                        return child.eventLoop.makeFailedFuture(SwiftNioSshAuthError.authenticationRejected)
                    }
                    return child.eventLoop.makeCompletedFuture {
                        let handler = SshObservePtyChildHandler(
                            command: command,
                            cols: safeCols,
                            rows: safeRows,
                            onStreamingStarted: {
                                lock.lock()
                                let task = connectTimeoutTask
                                connectTimeoutTask = nil
                                lock.unlock()
                                task?.cancel()
                            },
                            onBytes: { data in
                                let isLive = {
                                    lock.lock()
                                    defer { lock.unlock() }
                                    return !cancelled
                                }()
                                if isLive {
                                    onChunk(IosSshBridgesKt.nsDataToByteArray(data: data))
                                }
                            },
                            onFinished: { closeInfo in
                                closeOnce.fire(closeInfo)
                            }
                        )
                        lock.lock()
                        let alreadyCancelled = cancelled
                        if !alreadyCancelled {
                            activeChild = child
                            activeHandler = handler
                        }
                        lock.unlock()
                        if alreadyCancelled {
                            child.close(promise: nil)
                            return
                        }
                        try child.pipeline.syncOperations.addHandler(handler)
                    }
                }
                promise.futureResult.whenFailure { error in
                    closeOnce.fire(IosOutOfBandStreamClose(exitCode: -1, errorMessage: describeSshError(error)))
                }
            }
        }
    }
    return handle
}
