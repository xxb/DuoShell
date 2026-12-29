/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.content.Context
import dev.duoshell.terminal.TerminalEmulator
import dev.duoshell.terminal.WcWidth
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal const val LOCAL_SANDBOX_TITLE = "local"

internal fun safeFilesDir(context: Context?): File? = context?.let { runCatching { it.filesDir }.getOrNull() }

internal data class TerminalEnvProfile(
    val isEink: Boolean = false,
    val isKaleidoAccent: Boolean = false
) {
    internal fun toEnvVars(): Map<String, String> = when {
        !isEink -> emptyMap()
        isKaleidoAccent -> mapOf(
            "LC_TERMINAL_PROFILE" to "duoshell-eink-color",
            "DUOSHELL_EINK" to "1",
            "DUOSHELL_EINK_COLOR" to "1"
        )
        else -> mapOf(
            "LC_TERMINAL_PROFILE" to "duoshell-eink",
            "DUOSHELL_EINK" to "1",
            "DUOSHELL_EINK_COLOR" to "0"
        )
    }
}

internal object TerminalEnvProfileStore {
    @Volatile
    private var profile: TerminalEnvProfile = TerminalEnvProfile()

    fun update(isEink: Boolean, isKaleidoAccent: Boolean) {
        profile = TerminalEnvProfile(
            isEink = isEink,
            isKaleidoAccent = isEink && isKaleidoAccent
        )
    }

    fun current(): TerminalEnvProfile = profile
}

internal fun destroyLocalProcessWithDescendants(proc: Process) {
    LocalProcessLifecycle.destroyWithDescendants(proc)
}

internal sealed interface BuiltinCdOutcome {
    data object NotCd : BuiltinCdOutcome
    data class Handled(val output: String) : BuiltinCdOutcome
}

internal class LocalShellDirectoryState {
    private val lock = Any()
    private val fallbackInitialDir: File = LocalShellPathHelper.resolveDefaultLocalDir()
    private var boundFilesDir: File? = null
    private var homeDir: File? = null
    private var currentDir: File = fallbackInitialDir
    private var previousDir: File = fallbackInitialDir

    fun bindFilesDir(filesDir: File?) {
        if (filesDir == null) return
        synchronized(lock) {
            if (boundFilesDir != null) return
            val canonicalBase = runCatching { filesDir.canonicalFile }.getOrElse { filesDir.absoluteFile }
            val home = File(canonicalBase, "home")
            runCatching { home.mkdirs() }
            val canonicalHome = runCatching { home.canonicalFile }.getOrElse { home.absoluteFile }
            boundFilesDir = canonicalBase
            homeDir = canonicalHome
            currentDir = canonicalHome
            previousDir = canonicalHome
        }
    }

    fun snapshotHomeDir(): File? = synchronized(lock) { homeDir }

    fun snapshotCurrentDir(): File = synchronized(lock) { currentDir }

    fun formatPromptPath(): String = synchronized(lock) {
        val curPath = runCatching { currentDir.canonicalPath }.getOrElse { currentDir.absolutePath }
        val baseDir = homeDir ?: fallbackInitialDir
        val basePath = runCatching { baseDir.canonicalPath }.getOrElse { baseDir.absolutePath }
        when {
            curPath == basePath -> "~"
            basePath == "/" -> curPath
            curPath.startsWith("$basePath/") -> "~/${curPath.removePrefix("$basePath/")}"
            else -> curPath
        }
    }

    fun tryHandleBuiltinCd(cmd: String): BuiltinCdOutcome {
        val tokens = if (LocalShellPathHelper.isStandaloneCdCommand(cmd)) {
            SshCliParser.tokenizeShellWords(cmd)
        } else {
            emptyList()
        }
        return if (tokens.firstOrNull() != "cd") {
            BuiltinCdOutcome.NotCd
        } else {
            val rawArg = tokens.getOrNull(1).orEmpty()
            synchronized(lock) { resolveAndApplyCdLocked(rawArg) }
        }
    }

    fun prepareProcessBuilder(
        setsidBin: String?,
        shBin: String,
        cmd: String,
        sessionId: String
    ): Pair<ProcessBuilder, File?> {
        val snap = synchronized(lock) {
            LocalDirSnapshot(currentDir, homeDir, previousDir, boundFilesDir)
        }
        return LocalShellPathHelper.buildChildProcess(snap, setsidBin, shBin, cmd, sessionId)
    }

    fun applyCapturedCwdFile(cwdCaptureFile: File?) {
        val rawPath = cwdCaptureFile
            ?.takeIf { it.isFile }
            ?.let { file -> runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull() }
            .orEmpty()
        val candidate = if (rawPath.isNotEmpty()) {
            runCatching { File(rawPath).canonicalFile }.getOrNull()
        } else {
            null
        } ?: return
        synchronized(lock) {
            val isUsable = candidate.exists() &&
                candidate.isDirectory &&
                !LocalShellPathHelper.isBlockedEncryptedSshDir(homeDir, candidate)
            if (isUsable && candidate != currentDir) {
                previousDir = currentDir
                currentDir = candidate
            }
        }
    }

    private fun resolveAndApplyCdLocked(rawArg: String): BuiltinCdOutcome {
        val effectiveHome = homeDir ?: fallbackInitialDir
        return when {
            rawArg.isEmpty() || rawArg == "~" -> {
                previousDir = currentDir
                currentDir = effectiveHome
                BuiltinCdOutcome.Handled("")
            }
            rawArg == "-" -> applyPreviousDirLocked()
            else -> applyTargetDirLocked(rawArg, effectiveHome)
        }
    }

    private fun applyPreviousDirLocked(): BuiltinCdOutcome {
        val next = previousDir
        return if (!next.exists() || !next.isDirectory) {
            BuiltinCdOutcome.Handled("sh: cd: -: No such file or directory\r\n")
        } else {
            previousDir = currentDir
            currentDir = next
            BuiltinCdOutcome.Handled("${next.absolutePath}\r\n")
        }
    }

    private fun applyTargetDirLocked(rawArg: String, effectiveHome: File): BuiltinCdOutcome {
        val expanded = LocalShellPathHelper.expandHomeReference(rawArg, effectiveHome)
        val rawFile = if (expanded.startsWith('/')) File(expanded) else File(currentDir, expanded)
        val canonical = runCatching { rawFile.canonicalFile }.getOrElse { rawFile.absoluteFile }
        return when {
            LocalShellPathHelper.isBlockedEncryptedSshDir(homeDir, canonical) -> BuiltinCdOutcome.Handled(
                "\u001B[33mssh-vault: ~/.ssh is encrypted in DuoShell Vault " +
                    "(no plaintext on disk).\r\nRun 'ssh-vault ls' to inspect.\u001B[0m\r\n"
            )
            !canonical.exists() || !canonical.isDirectory ->
                BuiltinCdOutcome.Handled("sh: cd: $rawArg: No such file or directory\r\n")
            else -> {
                previousDir = currentDir
                currentDir = canonical
                BuiltinCdOutcome.Handled("")
            }
        }
    }
}

internal class ActiveLocalProcess(
    val process: Process,
    val isGroupLeader: Boolean,
    val killedBySignal: AtomicBoolean = AtomicBoolean(false)
) {
    val stdinLineBuf = StringBuilder()
}

/**
 * Coordinates local Android sandbox shell editing, built-in commands, and POSIX process-group
 * child execution (`setsid`) on behalf of a [ShellSession].
 */
internal class LocalSandboxController(
    private val session: ShellSession,
    orderedWriteScope: CoroutineScope
) {
    private val localProcLock = Any()
    private val localDirState = LocalShellDirectoryState()
    private val sandboxLineBuf = StringBuilder()
    private val childRunner = LocalChildProcessRunner(
        session = session,
        orderedWriteScope = orderedWriteScope,
        localProcLock = localProcLock,
        localDirState = localDirState,
        sandboxLineBuf = sandboxLineBuf,
        promptProvider = ::localPrompt
    )

    val localProcess: Process?
        get() = childRunner.localProcess

    val currentWorkingDir: File
        get() = localDirState.snapshotCurrentDir()

    val homeDirectory: File?
        get() = localDirState.snapshotHomeDir()

    fun bindFilesDir(filesDir: File?) {
        localDirState.bindFilesDir(filesDir)
    }

    fun localPrompt(): String {
        val pathLabel = localDirState.formatPromptPath()
        return "\u001B[32mduoshell\u001B[0m:\u001B[36m$pathLabel\u001B[0m$ "
    }

    fun renderWelcome() {
        session.emulator.processText(LocalShellBuiltins.formatWelcome(localPrompt()))
    }

    fun cancelActiveProcess() {
        childRunner.cancelActiveProcess()
    }

    fun tryStepRunningProcessInput(text: String, startIndex: Int): Int? =
        childRunner.tryStepRunningProcessInput(text, startIndex)

    fun stepShellInput(text: String, startIndex: Int): Int {
        var i = startIndex
        var stopAtIndex: Int? = null
        while (i < text.length && stopAtIndex == null) {
            val step = processShellInputChar(text, i)
            if (step.yieldToOuterLoop) {
                stopAtIndex = step.nextIndex
            } else {
                i = step.nextIndex
            }
        }
        return stopAtIndex ?: text.length
    }

    private fun processShellInputChar(text: String, index: Int): InputCharStep {
        val ch = text[index]
        return when {
            ch == '\u0003' -> handleShellCtrlC(index)
            ch == '\u000C' -> {
                val curLine = synchronized(localProcLock) { sandboxLineBuf.toString() }
                session.emulator.processText("\u001B[2J\u001B[3J\u001B[H" + localPrompt() + curLine)
                InputCharStep(nextIndex = index + 1)
            }
            ch == '\r' || ch == '\n' -> handleShellEnter(text, index)
            ch == '\u007F' || ch == '\b' -> {
                eraseLastCodePoint(localProcLock, sandboxLineBuf, session.emulator)
                InputCharStep(nextIndex = index + 1)
            }
            ch == '\u001B' -> InputCharStep(nextIndex = skipAnsiEscapeSequence(text, index) + 1)
            ch >= ' ' -> {
                if (session.state.value != ConnectionState.CONNECTING) {
                    synchronized(localProcLock) { sandboxLineBuf.append(ch) }
                    session.emulator.processText(ch.toString())
                }
                InputCharStep(nextIndex = index + 1)
            }
            else -> InputCharStep(nextIndex = index + 1)
        }
    }

    private fun handleShellCtrlC(index: Int): InputCharStep {
        val lingerProc = childRunner.snapshotAndClearLineIfRunning()
        return when {
            lingerProc != null -> {
                LocalProcessLifecycle.terminateProcessGroup(lingerProc)
                session.emulator.processText("^C\r\n")
                InputCharStep(nextIndex = index + 1, yieldToOuterLoop = true)
            }
            session.state.value == ConnectionState.CONNECTING -> {
                session.abortConnectingSshSession()
                session.emulator.processText("^C\r\n")
                InputCharStep(nextIndex = index + 1, yieldToOuterLoop = true)
            }
            else -> {
                synchronized(localProcLock) { sandboxLineBuf.clear() }
                session.emulator.processText("^C\r\n" + localPrompt())
                InputCharStep(nextIndex = index + 1)
            }
        }
    }

    private fun handleShellEnter(text: String, index: Int): InputCharStep {
        val nextIndex = advanceCrLf(text, index) + 1
        if (session.state.value != ConnectionState.CONNECTING) {
            val cmd = synchronized(localProcLock) {
                val s = sandboxLineBuf.toString().trim()
                sandboxLineBuf.clear()
                s
            }
            session.emulator.processText("\r\n")
            executeCommand(cmd)
        }
        return InputCharStep(nextIndex = nextIndex, yieldToOuterLoop = true)
    }

    private fun executeCommand(cmd: String) {
        childRunner.detachExitedProcess()
        val builtinOutput = LocalShellBuiltins.tryFormatBuiltin(cmd, session, localPrompt())
        when {
            builtinOutput != null -> session.emulator.processText(builtinOutput)
            cmd == "ssh-vault" || cmd.startsWith("ssh-vault ") ->
                SshSessionManager.runSshVaultBuiltinCommand(session, cmd)
            cmd == "ssh" || cmd.startsWith("ssh ") -> {
                when (val parsed = SshCliParser.parse(cmd)) {
                    is SshCliParseResult.Error ->
                        session.emulator.processText("${parsed.usageMessage}\r\n" + localPrompt())
                    is SshCliParseResult.Success ->
                        SshSessionManager.runInlineSshInSession(session, parsed.request)
                }
            }
            else -> {
                when (val cdOutcome = localDirState.tryHandleBuiltinCd(cmd)) {
                    is BuiltinCdOutcome.Handled -> session.emulator.processText(cdOutcome.output + localPrompt())
                    is BuiltinCdOutcome.NotCd -> childRunner.launchChildShell(cmd)
                }
            }
        }
    }
}

private class LocalChildProcessRunner(
    private val session: ShellSession,
    private val orderedWriteScope: CoroutineScope,
    private val localProcLock: Any,
    private val localDirState: LocalShellDirectoryState,
    private val sandboxLineBuf: StringBuilder,
    private val promptProvider: () -> String
) {
    @Volatile
    private var activeLocalProc: ActiveLocalProcess? = null

    val localProcess: Process?
        get() = synchronized(localProcLock) { activeLocalProc?.process }

    fun snapshotAndClearLineIfRunning(): ActiveLocalProcess? = synchronized(localProcLock) {
        val cur = activeLocalProc
        if (cur != null) {
            sandboxLineBuf.clear()
        }
        cur
    }

    fun detachExitedProcess() {
        synchronized(localProcLock) {
            if (activeLocalProc?.process?.isAlive == false) {
                activeLocalProc = null
            }
        }
    }

    fun cancelActiveProcess() {
        val procToKill = synchronized(localProcLock) {
            val cur = activeLocalProc
            activeLocalProc = null
            cur
        }
        if (procToKill != null) {
            LocalProcessLifecycle.terminateProcessGroup(procToKill)
        }
    }

    fun tryStepRunningProcessInput(text: String, startIndex: Int): Int? {
        val curLocal = synchronized(localProcLock) { activeLocalProc }
        return if (curLocal != null && curLocal.process.isAlive) {
            stepRunningProcessInput(curLocal, text, startIndex)
        } else {
            null
        }
    }

    fun launchChildShell(cmd: String) {
        val setsidBin = LocalProcessLifecycle.findExecutable("setsid")
        val shBin = LocalProcessLifecycle.findExecutable("sh") ?: "/system/bin/sh"
        val (pb, cwdCaptureFile) = localDirState.prepareProcessBuilder(setsidBin, shBin, cmd, session.id)
        val proc = runCatching { pb.start() }.getOrElse { err ->
            rethrowIfFatal(err)
            runCatching { cwdCaptureFile?.delete() }
            session.emulator.processText(
                "\u001B[31msh: ${err.message ?: "execution failed"}\u001B[0m\r\n" + promptProvider()
            )
            return
        }
        val activeProc = ActiveLocalProcess(process = proc, isGroupLeader = setsidBin != null)
        synchronized(localProcLock) { activeLocalProc = activeProc }
        SessionIoPool.scope.launch {
            runChildShellLoop(activeProc, cwdCaptureFile, isActiveProvider = { isActive })
        }
    }

    private fun stepRunningProcessInput(activeProc: ActiveLocalProcess, text: String, startIndex: Int): Int {
        var i = startIndex
        var stopAtIndex: Int? = null
        while (i < text.length && stopAtIndex == null) {
            val step = processRunningProcChar(activeProc, text, i)
            if (step.yieldToOuterLoop) {
                stopAtIndex = step.nextIndex
            } else {
                i = step.nextIndex
            }
        }
        return stopAtIndex ?: text.length
    }

    private fun processRunningProcChar(activeProc: ActiveLocalProcess, text: String, index: Int): InputCharStep {
        val ch = text[index]
        return when {
            ch == '\u0003' -> {
                synchronized(localProcLock) { activeProc.stdinLineBuf.clear() }
                LocalProcessLifecycle.terminateProcessGroup(activeProc)
                session.emulator.processText("^C\r\n")
                InputCharStep(nextIndex = index + 1, yieldToOuterLoop = true)
            }
            ch == '\u0004' -> {
                handleRunningProcCtrlD(activeProc)
                InputCharStep(nextIndex = index + 1)
            }
            ch == '\r' || ch == '\n' -> {
                val endIndex = advanceCrLf(text, index)
                flushRunningProcLine(activeProc)
                InputCharStep(nextIndex = endIndex + 1)
            }
            ch == '\u007F' || ch == '\b' -> {
                eraseLastCodePoint(localProcLock, activeProc.stdinLineBuf, session.emulator)
                InputCharStep(nextIndex = index + 1)
            }
            ch == '\u001B' -> InputCharStep(nextIndex = skipAnsiEscapeSequence(text, index) + 1)
            ch >= ' ' || ch == '\t' -> {
                synchronized(localProcLock) { activeProc.stdinLineBuf.append(ch) }
                session.emulator.processText(ch.toString())
                InputCharStep(nextIndex = index + 1)
            }
            else -> InputCharStep(nextIndex = index + 1)
        }
    }

    private fun handleRunningProcCtrlD(activeProc: ActiveLocalProcess) {
        val proc = activeProc.process
        val pendingPayload = synchronized(localProcLock) {
            if (activeProc.stdinLineBuf.isNotEmpty()) {
                val bytes = activeProc.stdinLineBuf.toString().toByteArray(Charsets.UTF_8)
                activeProc.stdinLineBuf.clear()
                bytes
            } else {
                null
            }
        }
        orderedWriteScope.launch {
            runCatching {
                synchronized(proc.outputStream) {
                    if (pendingPayload != null) {
                        proc.outputStream.write(pendingPayload)
                        proc.outputStream.flush()
                    } else {
                        proc.outputStream.close()
                    }
                }
            }
        }
    }

    private fun flushRunningProcLine(activeProc: ActiveLocalProcess) {
        val proc = activeProc.process
        val lineBytes = synchronized(localProcLock) {
            val s = activeProc.stdinLineBuf.toString() + "\n"
            activeProc.stdinLineBuf.clear()
            s.toByteArray(Charsets.UTF_8)
        }
        session.emulator.processText("\r\n")
        orderedWriteScope.launch {
            runCatching {
                synchronized(proc.outputStream) {
                    proc.outputStream.write(lineBytes)
                    proc.outputStream.flush()
                }
            }
        }
    }

    private fun runChildShellLoop(
        activeProc: ActiveLocalProcess,
        cwdCaptureFile: File?,
        isActiveProvider: () -> Boolean
    ) {
        val proc = activeProc.process
        try {
            runCatching {
                LocalProcessLifecycle.streamOutput(session.emulator, proc, isActiveProvider)
                proc.waitFor()
                if (!activeProc.killedBySignal.get()) {
                    localDirState.applyCapturedCwdFile(cwdCaptureFile)
                }
            }.onFailure { err ->
                rethrowIfFatal(err)
                if (!activeProc.killedBySignal.get()) {
                    session.emulator.processText(
                        "\u001B[31msh: ${err.message ?: "execution failed"}\u001B[0m\r\n"
                    )
                }
            }
        } finally {
            runCatching { cwdCaptureFile?.delete() }
            val promptRestoreText = synchronized(localProcLock) {
                if (activeLocalProc !== activeProc) {
                    null
                } else {
                    activeLocalProc = null
                    if (session.state.value == ConnectionState.SANDBOX && session.remoteOut == null) {
                        if (sandboxLineBuf.isEmpty()) {
                            promptProvider()
                        } else {
                            "\r\n" + promptProvider() + sandboxLineBuf.toString()
                        }
                    } else {
                        null
                    }
                }
            }
            if (promptRestoreText != null) {
                session.emulator.processText(promptRestoreText)
            }
        }
    }
}

private fun eraseLastCodePoint(lock: Any, buf: StringBuilder, emulator: TerminalEmulator) {
    val eraseWidth = synchronized(lock) {
        if (buf.isNotEmpty()) {
            val lastCp = Character.codePointBefore(buf, buf.length)
            val charCount = Character.charCount(lastCp)
            buf.delete(buf.length - charCount, buf.length)
            WcWidth.width(lastCp).coerceAtLeast(1)
        } else {
            0
        }
    }
    repeat(eraseWidth) { emulator.processText("\b \b") }
}

private data class InputCharStep(
    val nextIndex: Int,
    val yieldToOuterLoop: Boolean = false
)

private fun advanceCrLf(text: String, index: Int): Int =
    if (text[index] == '\r' && index + 1 < text.length && text[index + 1] == '\n') index + 1 else index

private data class LocalDirSnapshot(
    val dir: File,
    val home: File?,
    val prev: File,
    val filesBase: File?
)

private object LocalShellBuiltins {
    fun formatWelcome(prompt: String): String = buildString {
        append("\u001B[32m\u001B[1m")
        append("╔════════════════════════════════════════════════════════════╗\r\n")
        append("║   DUOSHELL CYBERDECK // ERGONOMIC SPLIT-THUMB TERMINAL     ║\r\n")
        append("╚════════════════════════════════════════════════════════════╝\u001B[0m\r\n")
        append(
            "\u001B[90m• Run \u001B[32mssh user@host\u001B[90m (or \u001B[32mssh -p 2222 user@host\u001B[90m) " +
                "directly here, or tap \u001B[36m[+SSH]\u001B[0m\r\n"
        )
        append(
            "\u001B[90m• Built-ins: \u001B[32mhelp\u001B[90m, \u001B[32msize\u001B[90m, " +
                "\u001B[32mcolors\u001B[90m, \u001B[32mclear\u001B[90m, plus local Android shell commands\u001B[0m\r\n\r\n"
        )
        append(prompt)
    }

    fun tryFormatBuiltin(cmd: String, session: ShellSession, prompt: String): String? = when {
        cmd.isEmpty() -> prompt
        cmd == "clear" || cmd == "/clear" -> "\u001B[2J\u001B[H$prompt"
        cmd == "help" -> formatHelp(prompt)
        cmd == "size" -> {
            val (c, r) = session.dimensions.value
            "Active PTY Geometry: \u001B[1m\u001B[33m$c cols × $r rows\u001B[0m " +
                "(${session.lastWidthPx}×${session.lastHeightPx} px)\r\n$prompt"
        }
        cmd == "colors" -> formatColors(prompt)
        else -> null
    }

    private fun formatHelp(prompt: String): String = "Commands:\r\n" +
        "  \u001B[32mssh [-i key] [-p port] user@host\u001B[0m  Connect to remote SSH PTY\r\n" +
        "  \u001B[32mssh-vault <ls|info|rm|sync>\u001B[0m       Inspect/sync encrypted .ssh vault\r\n" +
        "  \u001B[32mcd [dir]\u001B[0m                          Change local working directory\r\n" +
        "  \u001B[32msize\u001B[0m                              Print live PTY cols × rows geometry\r\n" +
        "  \u001B[32mcolors\u001B[0m                            Render 24-bit TrueColor spectrum\r\n" +
        "  \u001B[32mclear\u001B[0m                             Clear terminal viewport\r\n" +
        prompt

    private fun formatColors(prompt: String): String = buildString {
        for (step in 0 until 48) {
            val r = (step * 5).coerceIn(0, 255)
            val g = (255 - step * 4).coerceIn(0, 255)
            val b = (128 + step * 2).coerceIn(0, 255)
            append("\u001B[48;2;$r;$g;${b}m ")
        }
        append("\u001B[0m\r\n")
        append(prompt)
    }
}

private object LocalShellPathHelper {
    private val CHAIN_OPERATORS = listOf(";", "&&", "||", "|", "&", "\n", "\r", "`", "\$(")

    fun resolveDefaultLocalDir(): File {
        val raw = System.getProperty("user.dir")?.takeIf { it.isNotBlank() } ?: "/"
        val f = File(raw)
        return runCatching { f.canonicalFile }.getOrElse { f.absoluteFile }
    }

    fun isStandaloneCdCommand(cmd: String): Boolean {
        val trimmed = cmd.trim()
        val startsWithCd = trimmed == "cd" || trimmed.startsWith("cd ") || trimmed.startsWith("cd\t")
        return startsWithCd && CHAIN_OPERATORS.none { trimmed.contains(it) }
    }

    fun expandHomeReference(rawArg: String, effectiveHome: File): String {
        val homePath = effectiveHome.absolutePath.trimEnd('/')
        return when {
            rawArg == "\$HOME" || rawArg == "\${HOME}" -> homePath
            rawArg.startsWith("~/") -> "$homePath/${rawArg.removePrefix("~/")}"
            rawArg.startsWith("\$HOME/") -> "$homePath/${rawArg.removePrefix("\$HOME/")}"
            rawArg.startsWith("\${HOME}/") -> "$homePath/${rawArg.removePrefix("\${HOME}/")}"
            else -> rawArg
        }
    }

    fun isBlockedEncryptedSshDir(homeDir: File?, candidate: File): Boolean {
        val home = homeDir ?: return false
        val sshDir = runCatching { File(home, ".ssh").canonicalFile }.getOrElse { File(home, ".ssh").absoluteFile }
        return candidate == sshDir || candidate.path.startsWith(sshDir.path + File.separator)
    }

    fun buildChildProcess(
        snap: LocalDirSnapshot,
        setsidBin: String?,
        shBin: String,
        cmd: String,
        sessionId: String
    ): Pair<ProcessBuilder, File?> {
        val cwdCaptureFile = snap.filesBase?.let { File(it, ".cwd_${sessionId}_${UUID.randomUUID()}") }
        val wrappedCmd = if (cwdCaptureFile != null) {
            "__sd_trap_cwd() { pwd -P > \"\$DUOSHELL_CWD_FILE\" 2>/dev/null; }\n" +
                "trap __sd_trap_cwd EXIT\n" +
                cmd
        } else {
            cmd
        }
        val argv = if (setsidBin != null) {
            listOf(
                setsidBin,
                shBin,
                "-c",
                wrappedCmd
            )
        } else {
            listOf(shBin, "-c", wrappedCmd)
        }
        val pb = ProcessBuilder(argv).redirectErrorStream(true)
        if (snap.dir.isDirectory) {
            pb.directory(snap.dir)
        }
        val env = pb.environment()
        if (snap.home != null) {
            env["HOME"] = snap.home.absolutePath
        }
        env["PWD"] = snap.dir.absolutePath
        env["OLDPWD"] = snap.prev.absolutePath
        env["TERM"] = "xterm-256color"
        env["COLORTERM"] = "truecolor"
        TerminalEnvProfileStore.current().toEnvVars().forEach { (key, value) ->
            env[key] = value
        }
        if (cwdCaptureFile != null) {
            env["DUOSHELL_CWD_FILE"] = cwdCaptureFile.absolutePath
        }
        return pb to cwdCaptureFile
    }
}

private object LocalProcessLifecycle {
    fun streamOutput(emulator: TerminalEmulator, proc: Process, isActiveProvider: () -> Boolean) {
        val buf = ByteArray(4096)
        val outBuf = ByteArrayOutputStream(4096)
        val stream = proc.inputStream
        var prevWasCr = false
        var eof = false
        while (isActiveProvider() && !eof) {
            val n = stream.read(buf)
            if (n < 0) {
                eof = true
            } else if (n > 0) {
                prevWasCr = normalizeAndEmitBytes(emulator, buf, n, outBuf, prevWasCr)
            }
        }
    }

    fun findExecutable(name: String): String? {
        val candidates = buildList {
            add(File("/system/bin", name))
            System.getenv("PATH")?.split(':')?.filter { it.isNotBlank() }?.forEach { dir ->
                add(File(dir, name))
            }
            add(File("/usr/bin", name))
            add(File("/bin", name))
        }
        return candidates.firstOrNull { it.isFile && it.canExecute() }?.absolutePath
    }

    fun terminateProcessGroup(activeProc: ActiveLocalProcess) {
        val proc = activeProc.process
        val firstKill = activeProc.killedBySignal.compareAndSet(false, true)
        val pid = if (firstKill && activeProc.isGroupLeader) extractProcessPid(proc) else null
        if (pid != null && pid > 1) {
            val isAndroidArt = System.getProperty("java.vm.name")?.contains("Dalvik", ignoreCase = true) == true
            if (isAndroidArt) {
                runCatching { android.system.Os.kill(-pid, 9) }
            } else {
                val shBin = findExecutable("sh") ?: "sh"
                runCatching {
                    ProcessBuilder(shBin, "-c", "kill -9 -$pid 2>/dev/null").start().waitFor()
                }
            }
            runCatching { proc.destroyForcibly() }
        } else {
            destroyWithDescendants(proc)
        }
        runCatching { proc.inputStream.close() }
        runCatching { proc.outputStream.close() }
    }

    fun destroyWithDescendants(proc: Process) {
        val descendants = snapshotDescendants(proc)
        runCatching { proc.destroyForcibly() }
        destroyHandles(descendants)
    }

    private fun extractProcessPid(proc: Process): Int? {
        val java9Pid = runCatching {
            val m = Process::class.java.getMethod("pid")
            (m.invoke(proc) as? Number)?.toInt()?.takeIf { it > 1 }
        }.getOrNull()
        val reflectedPid = java9Pid ?: runCatching {
            val f = proc.javaClass.getDeclaredField("pid").apply { isAccessible = true }
            (f.get(proc) as? Number)?.toInt()?.takeIf { it > 1 }
        }.getOrNull()
        return reflectedPid ?: Regex("""pid=(\d+)""").find(proc.toString())?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun normalizeAndEmitBytes(
        emulator: TerminalEmulator,
        buf: ByteArray,
        count: Int,
        outBuf: ByteArrayOutputStream,
        prevEndedWithCr: Boolean
    ): Boolean {
        var prevWasCr = prevEndedWithCr
        outBuf.reset()
        for (idx in 0 until count) {
            val b = buf[idx]
            if (b == 0x0A.toByte() && !prevWasCr) {
                outBuf.write(0x0D)
            }
            outBuf.write(b.toInt() and 0xFF)
            prevWasCr = (b == 0x0D.toByte())
        }
        val normalized = outBuf.toByteArray()
        emulator.processBytes(normalized, 0, normalized.size)
        return prevWasCr
    }

    private fun snapshotDescendants(proc: Process): List<Any> = runCatching {
        val stream = Process::class.java.getMethod("descendants").invoke(proc) as? java.util.stream.Stream<*>
        if (stream == null) {
            emptyList()
        } else {
            val result = mutableListOf<Any>()
            stream.use { s ->
                s.forEach { handle ->
                    if (handle != null) {
                        result.add(handle)
                    }
                }
            }
            result
        }
    }.getOrDefault(emptyList())

    private fun destroyHandles(handles: List<Any>) {
        if (handles.isEmpty()) return
        val destroyMethod = runCatching {
            Class.forName("java.lang.ProcessHandle").getMethod("destroyForcibly")
        }.getOrNull() ?: return
        handles.forEach { handle ->
            runCatching { destroyMethod.invoke(handle) }
        }
    }
}
