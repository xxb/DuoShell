// MIT License
// Copyright (c) 2026 DuoShell Contributors

import Foundation
import NIOCore
import NIOPosix
import NIOSSH
import DuoShellShared

/// Native SwiftNIO SSH implementation of Kotlin's `IosSshTransportFactory`.
/// Owns a dedicated background `MultiThreadedEventLoopGroup`, validates server host keys through
/// `TofuHostKeyStore`, supports password and CryptoKit Ed25519 key authentication, and opens an
/// interactive `xterm-256color` PTY shell channel with live `WindowChangeRequest` resizes.
final class SwiftNioSshTransportFactory: IosSshTransportFactory {
    private let eventLoopGroup: MultiThreadedEventLoopGroup
    private let tofuStore: TofuHostKeyStore

    init(tofuStore: TofuHostKeyStore = TofuHostKeyStore()) {
        self.eventLoopGroup = MultiThreadedEventLoopGroup(numberOfThreads: 1)
        self.tofuStore = tofuStore
    }

    deinit {
        eventLoopGroup.shutdownGracefully { _ in }
    }

    func connect(
        profile: HostProfile,
        secret: HostSecret?,
        initialCols: Int32,
        initialRows: Int32,
        onBytesReceived: @escaping (KotlinByteArray) -> Void,
        onStateChanged: @escaping (IosSshConnectionState, String?) -> Void
    ) -> any IosSshConnectionHandle {
        let handle = SwiftNioSshConnectionHandle(
            eventLoopGroup: eventLoopGroup,
            tofuStore: tofuStore,
            profile: profile,
            secret: secret,
            initialCols: max(1, Int(initialCols)),
            initialRows: max(1, Int(initialRows)),
            onBytesReceived: onBytesReceived,
            onStateChanged: onStateChanged
        )
        handle.start()
        return handle
    }
}

private enum SwiftNioSshAuthError: Error, LocalizedError {
    case missingSecret(String)
    case authenticationRejected

    var errorDescription: String? {
        switch self {
        case .missingSecret(let detail):
            return detail
        case .authenticationRejected:
            return "SSH authentication rejected by remote host."
        }
    }
}

private final class SingleAttemptUserAuthDelegate: NIOSSHClientUserAuthenticationDelegate {
    private let username: String
    private let offer: NIOSSHUserAuthenticationOffer.Offer?
    private let prepError: Error?
    private var attempted = false

    init(profile: HostProfile, secret: HostSecret?) {
        self.username = profile.username
        if profile.authMethod == .privateKey {
            let pem = secret?.privateKeyPem.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if pem.isEmpty {
                self.offer = nil
                self.prepError = SwiftNioSshAuthError.missingSecret("No SSH private key saved in Keychain for \(profile.displayTitle).")
            } else {
                do {
                    let privateKey = try CryptoKitEd25519KeyGenerator.parseNioSshPrivateKey(fromOpenSshPem: pem)
                    self.offer = .privateKey(.init(privateKey: privateKey))
                    self.prepError = nil
                } catch {
                    self.offer = nil
                    self.prepError = error
                }
            }
        } else {
            let password = secret?.password ?? ""
            if password.isEmpty {
                self.offer = nil
                self.prepError = SwiftNioSshAuthError.missingSecret("No SSH password saved in Keychain for \(profile.displayTitle).")
            } else {
                self.offer = .password(.init(password: password))
                self.prepError = nil
            }
        }
    }

    func nextAuthenticationType(
        availableMethods: NIOSSHAvailableUserAuthenticationMethods,
        nextChallengePromise: EventLoopPromise<NIOSSHUserAuthenticationOffer?>
    ) {
        if let prepError {
            nextChallengePromise.fail(prepError)
            return
        }
        guard !attempted, let offer else {
            nextChallengePromise.succeed(nil)
            return
        }
        attempted = true

        switch offer {
        case .password:
            guard availableMethods.contains(.password) else {
                nextChallengePromise.succeed(nil)
                return
            }
        case .privateKey:
            guard availableMethods.contains(.publicKey) else {
                nextChallengePromise.succeed(nil)
                return
            }
        default:
            break
        }

        nextChallengePromise.succeed(
            NIOSSHUserAuthenticationOffer(username: username, serviceName: "", offer: offer)
        )
    }
}

private final class TofuServerAuthDelegate: NIOSSHClientServerAuthenticationDelegate {
    private let host: String
    private let port: Int
    private let tofuStore: TofuHostKeyStore

    init(host: String, port: Int, tofuStore: TofuHostKeyStore) {
        self.host = host
        self.port = port
        self.tofuStore = tofuStore
    }

    func validateHostKey(hostKey: NIOSSHPublicKey, validationCompletePromise: EventLoopPromise<Void>) {
        let decision = tofuStore.verifyOrTrust(host: host, port: port, hostKey: hostKey)
        switch decision {
        case .trustedFirstUse, .verified:
            validationCompletePromise.succeed(())
        case .mismatch(let expected, let actual):
            let hostPort = TofuHostKeyStore.canonicalHostPort(host: host, port: port)
            validationCompletePromise.fail(
                TofuHostKeyError.hostKeyMismatch(hostPort: hostPort, expected: expected, actual: actual)
            )
        }
    }
}

private final class ParentErrorHandler: ChannelInboundHandler {
    typealias InboundIn = Any
    private let onError: (Error) -> Void

    init(onError: @escaping (Error) -> Void) {
        self.onError = onError
    }

    func errorCaught(context: ChannelHandlerContext, error: Error) {
        onError(error)
        context.close(promise: nil)
    }
}

private enum SshChannelSetupError: Error, LocalizedError {
    case ptyRejected
    case shellRejected

    var errorDescription: String? {
        switch self {
        case .ptyRejected:
            return "Remote SSH server rejected PTY allocation."
        case .shellRejected:
            return "Remote SSH server rejected interactive shell request."
        }
    }
}

private final class SshTerminalChildHandler: ChannelDuplexHandler {
    typealias InboundIn = SSHChannelData
    typealias InboundOut = ByteBuffer
    typealias OutboundIn = ByteBuffer
    typealias OutboundOut = SSHChannelData

    private enum RequestStage {
        case awaitingPtyReply
        case awaitingShellReply
        case ready
    }

    private let initialCols: Int
    private let initialRows: Int
    private let onReady: (Channel) -> Void
    private let onBytes: (Data) -> Void
    private let onClosed: (Error?) -> Void
    private var stage: RequestStage = .awaitingPtyReply
    private var didClose = false

    init(
        initialCols: Int,
        initialRows: Int,
        onReady: @escaping (Channel) -> Void,
        onBytes: @escaping (Data) -> Void,
        onClosed: @escaping (Error?) -> Void
    ) {
        self.initialCols = initialCols
        self.initialRows = initialRows
        self.onReady = onReady
        self.onBytes = onBytes
        self.onClosed = onClosed
    }

    func handlerAdded(context: ChannelHandlerContext) {
        context.channel.setOption(ChannelOptions.allowRemoteHalfClosure, value: true).whenFailure { error in
            context.fireErrorCaught(error)
        }
    }

    func channelActive(context: ChannelHandlerContext) {
        stage = .awaitingPtyReply
        let ptyReq = SSHChannelRequestEvent.PseudoTerminalRequest(
            wantReply: true,
            term: "xterm-256color",
            terminalCharacterWidth: initialCols,
            terminalRowHeight: initialRows,
            terminalPixelWidth: 0,
            terminalPixelHeight: 0,
            terminalModes: SSHTerminalModes([:])
        )
        let writePromise = context.eventLoop.makePromise(of: Void.self)
        context.triggerUserOutboundEvent(ptyReq, promise: writePromise)
        let channel = context.channel
        writePromise.futureResult.whenFailure { [weak self] error in
            self?.notifyClosedOnce(error: error)
            channel.close(promise: nil)
        }
    }

    func channelRead(context: ChannelHandlerContext, data: NIOAny) {
        let sshData = unwrapInboundIn(data)
        guard case .byteBuffer(var buffer) = sshData.data else { return }
        if let bytes = buffer.readBytes(length: buffer.readableBytes), !bytes.isEmpty {
            onBytes(Data(bytes))
        }
    }

    func userInboundEventTriggered(context: ChannelHandlerContext, event: Any) {
        if event is ChannelSuccessEvent {
            switch stage {
            case .awaitingPtyReply:
                stage = .awaitingShellReply
                let shellWritePromise = context.eventLoop.makePromise(of: Void.self)
                context.triggerUserOutboundEvent(
                    SSHChannelRequestEvent.ShellRequest(wantReply: true),
                    promise: shellWritePromise
                )
                let channel = context.channel
                shellWritePromise.futureResult.whenFailure { [weak self] error in
                    self?.notifyClosedOnce(error: error)
                    channel.close(promise: nil)
                }
            case .awaitingShellReply:
                stage = .ready
                onReady(context.channel)
            case .ready:
                break
            }
            return
        }
        if event is ChannelFailureEvent {
            switch stage {
            case .awaitingPtyReply:
                notifyClosedOnce(error: SshChannelSetupError.ptyRejected)
                context.close(promise: nil)
            case .awaitingShellReply:
                notifyClosedOnce(error: SshChannelSetupError.shellRejected)
                context.close(promise: nil)
            case .ready:
                break
            }
            return
        }
        if let channelEvent = event as? ChannelEvent, channelEvent == .inputClosed {
            notifyClosedOnce(error: nil)
            context.close(promise: nil)
            return
        }
        context.fireUserInboundEventTriggered(event)
    }

    func write(context: ChannelHandlerContext, data: NIOAny, promise: EventLoopPromise<Void>?) {
        let buffer = unwrapOutboundIn(data)
        context.write(wrapOutboundOut(SSHChannelData(type: .channel, data: .byteBuffer(buffer))), promise: promise)
    }

    func errorCaught(context: ChannelHandlerContext, error: Error) {
        notifyClosedOnce(error: error)
        context.close(promise: nil)
    }

    func channelInactive(context: ChannelHandlerContext) {
        notifyClosedOnce(error: nil)
        context.fireChannelInactive()
    }

    private func notifyClosedOnce(error: Error?) {
        guard !didClose else { return }
        didClose = true
        onClosed(error)
    }
}

private final class SwiftNioSshConnectionHandle: IosSshConnectionHandle {
    private let eventLoopGroup: MultiThreadedEventLoopGroup
    private let tofuStore: TofuHostKeyStore
    private let profile: HostProfile
    private let secret: HostSecret?
    private let onBytesReceived: (KotlinByteArray) -> Void
    private let onStateChanged: (IosSshConnectionState, String?) -> Void

    private let lock = NSLock()
    private var latestCols: Int
    private var latestRows: Int
    private var parentChannel: Channel?
    private var childChannel: Channel?
    private var disconnected = false
    private var terminalStateReported = false

    init(
        eventLoopGroup: MultiThreadedEventLoopGroup,
        tofuStore: TofuHostKeyStore,
        profile: HostProfile,
        secret: HostSecret?,
        initialCols: Int,
        initialRows: Int,
        onBytesReceived: @escaping (KotlinByteArray) -> Void,
        onStateChanged: @escaping (IosSshConnectionState, String?) -> Void
    ) {
        self.eventLoopGroup = eventLoopGroup
        self.tofuStore = tofuStore
        self.profile = profile
        self.secret = secret
        self.latestCols = initialCols
        self.latestRows = initialRows
        self.onBytesReceived = onBytesReceived
        self.onStateChanged = onStateChanged
    }

    func start() {
        let userAuth = SingleAttemptUserAuthDelegate(profile: profile, secret: secret)
        let serverAuth = TofuServerAuthDelegate(
            host: profile.host,
            port: Int(profile.port),
            tofuStore: tofuStore
        )

        let bootstrap = ClientBootstrap(group: eventLoopGroup)
            .connectTimeout(.seconds(15))
            .channelOption(ChannelOptions.socketOption(.so_reuseaddr), value: 1)
            .channelOption(ChannelOptions.socketOption(.tcp_nodelay), value: 1)
            .channelOption(ChannelOptions.socketOption(.so_keepalive), value: 1)
            .channelInitializer { [weak self] channel in
                channel.eventLoop.makeCompletedFuture {
                    let sshHandler = NIOSSHHandler(
                        role: .client(
                            SSHClientConfiguration(
                                userAuthDelegate: userAuth,
                                serverAuthDelegate: serverAuth
                            )
                        ),
                        allocator: channel.allocator,
                        inboundChildChannelInitializer: nil
                    )
                    let sync = channel.pipeline.syncOperations
                    try sync.addHandler(sshHandler)
                    try sync.addHandler(
                        ParentErrorHandler { [weak self] error in
                            self?.reportTerminalState(.error, message: error.localizedDescription)
                        }
                    )
                }
            }

        bootstrap.connect(host: profile.host, port: Int(profile.port)).whenComplete { [weak self] result in
            guard let self else { return }
            switch result {
            case .failure(let error):
                self.reportTerminalState(.error, message: error.localizedDescription)
            case .success(let channel):
                let alreadyClosed: Bool = self.withLock {
                    if self.disconnected {
                        return true
                    }
                    self.parentChannel = channel
                    return false
                }
                if alreadyClosed {
                    channel.close(promise: nil)
                    return
                }
                channel.closeFuture.whenComplete { [weak self] _ in
                    self?.reportTerminalState(.disconnected, message: "Connection closed")
                }
                self.openShellChannel(on: channel)
            }
        }
    }

    func sendBytes(bytes: KotlinByteArray) {
        let data: Data = IosSshBridgesKt.byteArrayToNSData(bytes: bytes)
        guard !data.isEmpty else { return }
        let channel: Channel? = withLock { disconnected ? nil : childChannel }
        guard let channel else { return }
        channel.eventLoop.execute {
            var buffer = channel.allocator.buffer(capacity: data.count)
            buffer.writeBytes(data)
            channel.writeAndFlush(buffer, promise: nil)
        }
    }

    func resizePty(cols: Int32, rows: Int32) {
        let safeCols = max(1, Int(cols))
        let safeRows = max(1, Int(rows))
        let channel: Channel? = withLock {
            latestCols = safeCols
            latestRows = safeRows
            return disconnected ? nil : childChannel
        }
        guard let channel else { return }
        channel.eventLoop.execute {
            let event = SSHChannelRequestEvent.WindowChangeRequest(
                terminalCharacterWidth: safeCols,
                terminalRowHeight: safeRows,
                terminalPixelWidth: 0,
                terminalPixelHeight: 0
            )
            channel.triggerUserOutboundEvent(event, promise: nil)
        }
    }

    func disconnect() {
        let (child, parent): (Channel?, Channel?) = withLock {
            disconnected = true
            terminalStateReported = true
            let c = childChannel
            let p = parentChannel
            childChannel = nil
            parentChannel = nil
            return (c, p)
        }
        child?.close(promise: nil)
        parent?.close(promise: nil)
    }

    private func openShellChannel(on parent: Channel) {
        parent.pipeline.handler(type: NIOSSHHandler.self).whenComplete { [weak self] result in
            guard let self else { return }
            switch result {
            case .failure(let error):
                self.reportTerminalState(.error, message: error.localizedDescription)
                parent.close(promise: nil)
            case .success(let sshHandler):
                let promise = parent.eventLoop.makePromise(of: Channel.self)
                let (cols, rows) = self.withLock { (self.latestCols, self.latestRows) }
                sshHandler.createChannel(promise, channelType: .session) { [weak self] child, channelType in
                    guard let self else {
                        return child.eventLoop.makeSucceededVoidFuture()
                    }
                    guard channelType == .session else {
                        return child.eventLoop.makeFailedFuture(SwiftNioSshAuthError.authenticationRejected)
                    }
                    return child.eventLoop.makeCompletedFuture {
                        let handler = SshTerminalChildHandler(
                            initialCols: cols,
                            initialRows: rows,
                            onReady: { [weak self] activeChild in
                                self?.adoptChildChannel(activeChild, initialCols: cols, initialRows: rows)
                            },
                            onBytes: { [weak self] data in
                                guard let self else { return }
                                let isActive = self.withLock { !self.disconnected }
                                guard isActive else { return }
                                self.onBytesReceived(IosSshBridgesKt.nsDataToByteArray(data: data))
                            },
                            onClosed: { [weak self] error in
                                if let error {
                                    self?.reportTerminalState(.error, message: error.localizedDescription)
                                } else {
                                    self?.reportTerminalState(.disconnected, message: "Session ended")
                                }
                                parent.close(promise: nil)
                            }
                        )
                        try child.pipeline.syncOperations.addHandler(handler)
                    }
                }
                promise.futureResult.whenFailure { [weak self] error in
                    self?.reportTerminalState(.error, message: error.localizedDescription)
                    parent.close(promise: nil)
                }
            }
        }
    }

    private func adoptChildChannel(_ child: Channel, initialCols: Int, initialRows: Int) {
        let (shouldClose, replayResize): (Bool, (Int, Int)?) = withLock {
            if disconnected {
                return (true, nil)
            }
            childChannel = child
            if latestCols != initialCols || latestRows != initialRows {
                return (false, (latestCols, latestRows))
            }
            return (false, nil)
        }
        if shouldClose {
            child.close(promise: nil)
            return
        }
        if let (cols, rows) = replayResize {
            let event = SSHChannelRequestEvent.WindowChangeRequest(
                terminalCharacterWidth: cols,
                terminalRowHeight: rows,
                terminalPixelWidth: 0,
                terminalPixelHeight: 0
            )
            child.triggerUserOutboundEvent(event, promise: nil)
        }
        let startup = profile.startupCommand.trimmingCharacters(in: .whitespacesAndNewlines)
        if !startup.isEmpty {
            let cmdData = Data("\(startup)\n".utf8)
            var buffer = child.allocator.buffer(capacity: cmdData.count)
            buffer.writeBytes(cmdData)
            child.writeAndFlush(buffer, promise: nil)
        }
        onStateChanged(.connected, profile.displayTitle)
    }

    private func reportTerminalState(_ state: IosSshConnectionState, message: String?) {
        let (shouldNotify, child, parent): (Bool, Channel?, Channel?) = withLock {
            if terminalStateReported || disconnected {
                return (false, nil, nil)
            }
            terminalStateReported = true
            disconnected = true
            let c = childChannel
            let p = parentChannel
            childChannel = nil
            parentChannel = nil
            return (true, c, p)
        }
        child?.close(promise: nil)
        parent?.close(promise: nil)
        if shouldNotify {
            onStateChanged(state, message)
        }
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
