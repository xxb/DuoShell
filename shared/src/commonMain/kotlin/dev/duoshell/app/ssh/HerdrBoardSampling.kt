/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import dev.duoshell.app.platform.MonotonicClock
import kotlinx.coroutines.CancellationException

private data class HerdrResolvedScreen(
    val rawText: String,
    val detailEntry: HerdrTerminalEntry?
)

suspend fun probeHerdrBoard(
    sessionId: String,
    configuredTarget: String,
    configuredHint: String,
    sampledAtMs: Long,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrBoardSnapshot> = probeHerdrBoard(
    request = HerdrProbeRequest(
        sessionId = sessionId,
        configuredTarget = configuredTarget,
        configuredHint = configuredHint,
        sampledAtMs = sampledAtMs
    ),
    execCommand = execCommand
)

suspend fun probeHerdrBoard(
    request: HerdrProbeRequest,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrBoardSnapshot> {
    val requestedTarget = (request.probeTargetOverride ?: request.configuredTarget)
        .trim()
        .takeIf(::isValidHerdrTarget)
    return execCommand(buildHerdrProbeCommand(requestedTarget)).fold(
        onFailure = { Result.failure(it) },
        onSuccess = { probeOutput ->
            val sections = splitTelemetrySections(probeOutput)
            val lsJson = sections[HERDR_SECTION_LS].orEmpty().trim()
            when {
                sections.containsKey(HERDR_SECTION_MISSING) ->
                    Result.failure(HerdrBoardException(HerdrBoardErrorKind.HC_MISSING, "hc command not found"))
                lsJson.isBlank() || (!lsJson.startsWith("{") && !lsJson.startsWith("[")) ->
                    Result.failure(HerdrBoardException(HerdrBoardErrorKind.READ_FAILED, "Invalid hc ls output"))
                else -> resolveAndFetchHerdrSnapshot(request, sections, parseHerdrTerminals(lsJson), execCommand)
            }
        }
    )
}

private suspend fun resolveAndFetchHerdrSnapshot(
    request: HerdrProbeRequest,
    sections: Map<String, String>,
    terminals: List<HerdrTerminalEntry>,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrBoardSnapshot> {
    val resolved = resolveHerdrTarget(terminals, request.configuredTarget, request.configuredHint)
    return if (resolved == null) {
        Result.failure(HerdrBoardException(HerdrBoardErrorKind.NO_LIVE_TERMINALS, "No live hc terminals"))
    } else {
        fetchHerdrResolvedScreen(sections, resolved, execCommand).map { screen ->
            HerdrBoardSnapshot(
                sessionId = request.sessionId,
                targetAddress = resolved.address,
                targetHint = computeHerdrTargetHint(resolved),
                targetLabel = formatHerdrTargetLabel(resolved),
                terminals = terminals,
                rawText = screen.rawText,
                compactLines = compactHerdrScreenLines(screen.rawText),
                dedupKey = normalizeForEinkDedup(screen.rawText),
                sampledAtMs = request.sampledAtMs,
                targetCols = screen.detailEntry?.cols?.takeIf { it > 0 } ?: resolved.cols,
                targetRows = screen.detailEntry?.rows?.takeIf { it > 0 } ?: resolved.rows
            )
        }
    }
}

private suspend fun fetchHerdrResolvedScreen(
    probeSections: Map<String, String>,
    resolved: HerdrTerminalEntry,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrResolvedScreen> {
    val firstReadTarget = probeSections[HERDR_SECTION_READ_TARGET]?.trim().orEmpty()
    val firstReadMatches = firstReadTarget == resolved.address ||
        (resolved.name.isNotBlank() && firstReadTarget == resolved.name)
    val initialText = if (firstReadMatches) probeSections[HERDR_SECTION_READ]?.let(::parseHerdrReadText) else null
    if (initialText != null) {
        return Result.success(
            HerdrResolvedScreen(
                rawText = initialText,
                detailEntry = probeSections[HERDR_SECTION_GET]?.let(::parseHerdrTerminalDetail)
            )
        )
    }
    return fetchFollowUpScreen(resolved, execCommand)
}

private suspend fun fetchFollowUpScreen(
    resolved: HerdrTerminalEntry,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrResolvedScreen> {
    val followUpOutput = execCommand(buildHerdrReadCommand(resolved.address)).getOrElse { return Result.failure(it) }
    val followSections = splitTelemetrySections(followUpOutput)
    val followText = followSections[HERDR_SECTION_READ]?.let(::parseHerdrReadText)
    return when {
        followSections.containsKey(HERDR_SECTION_MISSING) ->
            Result.failure(HerdrBoardException(HerdrBoardErrorKind.HC_MISSING, "hc command not found"))
        followText == null ->
            Result.failure(
                HerdrBoardException(HerdrBoardErrorKind.READ_FAILED, "Failed to read hc terminal ${resolved.address}")
            )
        else -> Result.success(
            HerdrResolvedScreen(
                rawText = followText,
                detailEntry = followSections[HERDR_SECTION_GET]?.let(::parseHerdrTerminalDetail)
            )
        )
    }
}

suspend fun sampleHerdrBoard(
    session: OutOfBandExecSession,
    configuredTarget: String,
    configuredHint: String,
    monotonicNowMs: Long = MonotonicClock.nowMs(),
    probeTargetOverride: String? = null
): Result<HerdrBoardSnapshot> {
    val connState = session.state.value
    val activeToken = session.activeTransportToken
    return when {
        session.canRunOutOfBandExec && activeToken != null -> probeHerdrBoard(
            request = HerdrProbeRequest(
                sessionId = session.id,
                configuredTarget = configuredTarget,
                configuredHint = configuredHint,
                sampledAtMs = monotonicNowMs,
                probeTargetOverride = probeTargetOverride
            )
        ) { command ->
            session.execOutOfBand(command = command, timeoutMs = HERDR_BOARD_SSH_TIMEOUT_MS).map { out ->
                check(
                    session.activeTransportToken === activeToken && session.state.value == ConnectionState.CONNECTED
                ) {
                    "SSH session state changed"
                }
                out
            }
        }
        connState == ConnectionState.CONNECTING ->
            Result.failure(HerdrBoardException(HerdrBoardErrorKind.SSH_CONNECTING, "Connecting SSH..."))
        else ->
            Result.failure(HerdrBoardException(HerdrBoardErrorKind.SSH_NOT_CONNECTED, "SSH not connected"))
    }
}

suspend fun fetchHerdrReaderPayload(
    target: String,
    session: String? = null,
    lines: Int = HERDR_READER_DEFAULT_LINES,
    execCommand: suspend (String) -> Result<String>
): Result<HerdrReaderPayload> = if (!isValidHerdrTarget(target)) {
    Result.failure(IllegalArgumentException("Invalid hc target: $target"))
} else {
    runCatching { normalizeValidatedHerdrSession(session) }.fold(
        onFailure = { Result.failure(it) },
        onSuccess = { cleanSession ->
            val command = buildHerdrReaderFetchCommand(target = target, session = cleanSession, lines = lines)
            runCatching { execCommand(command).getOrThrow() }.fold(
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    Result.failure(err)
                },
                onSuccess = { rawOutput -> parseHerdrReaderOutput(target, rawOutput) }
            )
        }
    )
}

private fun parseHerdrReaderOutput(target: String, rawOutput: String): Result<HerdrReaderPayload> {
    val sections = splitTelemetrySections(rawOutput)
    val rawText = sections[HERDR_SECTION_READ]?.let(::parseHerdrReadText)
    return when {
        sections.containsKey(HERDR_SECTION_MISSING) ->
            Result.failure(HerdrBoardException(HerdrBoardErrorKind.HC_MISSING, "hc command not found"))
        rawText.isNullOrBlank() ->
            Result.failure(
                HerdrBoardException(HerdrBoardErrorKind.READ_FAILED, "Failed to read hc terminal $target")
            )
        else -> {
            val entry = sections[HERDR_SECTION_GET]?.let(::parseHerdrTerminalDetail)
            val title = entry?.let {
                it.name.trim().ifBlank { it.title.trim() }.ifBlank { it.address }
            } ?: target
            Result.success(
                HerdrReaderPayload(
                    title = title,
                    rawText = rawText,
                    isAgent = entry?.let(::isHerdrAgentTerminal)
                )
            )
        }
    }
}

/**
 * Samples remote SSH host telemetry over [OutOfBandExecSession] and updates [tracker].
 * Rejects stale responses when the underlying transport token changes mid-flight.
 */
suspend fun sampleRemoteTelemetry(
    session: OutOfBandExecSession,
    tracker: HostTelemetryTracker,
    monotonicNowMs: Long = MonotonicClock.nowMs()
): Result<HostTelemetrySnapshot> {
    val activeToken = session.activeTransportToken ?: return Result.failure(IllegalStateException("会话未连接"))
    val sourceTag = session.activeSourceTag ?: "ssh:${session.id}"
    return session.execOutOfBand(command = buildHostTelemetryCommand(), timeoutMs = TELEMETRY_SSH_TIMEOUT_MS)
        .mapCatching { output ->
            check(session.activeTransportToken === activeToken && session.state.value == ConnectionState.CONNECTED) {
                "SSH 会话状态已切换"
            }
            check(output.isNotBlank()) { "远端未返回监控数据" }
            val parsed = parseHostTelemetryOutput(output)
            val hasAnyMetric = parsed.cpuCounters != null ||
                parsed.loadAverage != null ||
                parsed.memory != null ||
                parsed.netCounters != null ||
                parsed.disk != null ||
                parsed.gpus.isNotEmpty() ||
                parsed.cpuTemperatureC != null
            check(hasAnyMetric) { "未解析到监控指标" }
            val hostLabel = session.hostProfileState.value?.displayTitle?.trim()?.takeIf { it.isNotEmpty() }
                ?: session.title.trim().ifEmpty { "SSH" }
            tracker.recordSample(
                sessionId = session.id,
                hostLabel = hostLabel,
                parsed = parsed,
                timestampMs = monotonicNowMs,
                sourceTag = sourceTag
            )
        }
}
