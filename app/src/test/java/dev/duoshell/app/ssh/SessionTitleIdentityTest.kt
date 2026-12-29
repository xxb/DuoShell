/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import dev.duoshell.app.ui.components.formatScreensaverStatusLines
import dev.duoshell.app.ui.components.resolveTelemetryPanelTargetTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTitleIdentityTest {

    @After
    fun tearDown() {
        SshSessionManager.resetForTest()
    }

    @Test
    fun `osc 0 and osc 2 update oscTitleState without overwriting fixed host title`() {
        val aliasedProfile = HostProfile(
            id = "host-1",
            alias = "Prod-GPU",
            host = "10.0.0.8",
            username = "dev"
        )
        val aliasedSession = ShellSession(
            initialTitle = aliasedProfile.displayTitle,
            isSandbox = false,
            hostProfile = aliasedProfile
        )

        aliasedSession.emulator.processText("\u001B]0;hct\u0007")
        assertEquals("Prod-GPU", aliasedSession.titleState.value)
        assertEquals("Prod-GPU", aliasedSession.title)
        assertEquals("hct", aliasedSession.oscTitleState.value)
        assertEquals("hct", aliasedSession.oscTitle)

        aliasedSession.emulator.processText("\u001B]2;hct-workspace\u001B\\")
        assertEquals("Prod-GPU", aliasedSession.titleState.value)
        assertEquals("hct-workspace", aliasedSession.oscTitleState.value)

        // Blank-alias profile falls back to username@host and still resists OSC overrides
        val bareProfile = HostProfile(
            id = "host-2",
            alias = "",
            host = "10.0.0.8",
            username = "dev"
        )
        val bareSession = ShellSession(
            initialTitle = bareProfile.displayTitle,
            isSandbox = false,
            hostProfile = bareProfile
        )
        bareSession.emulator.processText("\u001B]0;hct\u0007")
        assertEquals("dev@10.0.0.8", bareSession.titleState.value)
        assertEquals("hct", bareSession.oscTitleState.value)

        // Local sandbox remains locked to "local" even when a local child outputs OSC 0/2
        val sandboxSession = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        sandboxSession.emulator.processText("\u001B]0;hct\u0007")
        assertEquals("local", sandboxSession.titleState.value)
        assertEquals("hct", sandboxSession.oscTitleState.value)
    }

    @Test
    fun `multiple concurrent sessions stay distinguishable when all emit osc hct`() {
        val p1 = HostProfile(id = "h1", alias = "GPU-A100", host = "10.1.0.10", username = "ops")
        val p2 = HostProfile(id = "h2", alias = "Staging-ARM", host = "10.1.0.10", username = "ops")
        val p3 = HostProfile(id = "h3", alias = "", host = "build.internal", username = "alice")
        val p4 = HostProfile(id = "h4", alias = "", host = "build.internal", username = "bob")

        val sessions = listOf(p1, p2, p3, p4).map { profile ->
            ShellSession(
                initialTitle = profile.displayTitle,
                isSandbox = false,
                hostProfile = profile
            )
        }

        sessions.forEach { session ->
            session.emulator.processText("\u001B]0;hct\u0007")
            session.emulator.processText("\u001B]2;hct\u0007")
            assertEquals("hct", session.oscTitleState.value)
        }

        val visibleTabTitles = sessions.map { it.titleState.value }
        assertEquals(
            listOf("GPU-A100", "Staging-ARM", "alice@build.internal", "bob@build.internal"),
            visibleTabTitles
        )
        assertEquals(4, visibleTabTitles.toSet().size)
    }

    @Test
    fun `osc title sanitization strips control characters bounds length and clears on blank`() {
        val profile = HostProfile(id = "h1", alias = "Prod-Box", host = "10.0.0.2", username = "root")
        val session = ShellSession(
            initialTitle = profile.displayTitle,
            isSandbox = false,
            hostProfile = profile
        )

        session.emulator.processText("\u001B]0;  \n\r\tbuild\u0001\u007F-ok \u009B\u2028 \u0007")
        assertEquals("build-ok", session.oscTitleState.value)
        assertEquals("Prod-Box", session.titleState.value)

        val longTitle = "x".repeat(120)
        session.emulator.processText("\u001B]2;$longTitle\u0007")
        assertEquals(MAX_OSC_TITLE_LENGTH, session.oscTitleState.value.length)
        assertEquals("x".repeat(MAX_OSC_TITLE_LENGTH), session.oscTitleState.value)
        assertEquals("Prod-Box", session.titleState.value)

        // Boundary surrogate pair should never be split at index 63
        val surrogateAtBoundary = "a".repeat(MAX_OSC_TITLE_LENGTH - 1) + "\uD83D\uDE80"
        val sanitizedSurrogate = sanitizeOscTitle(surrogateAtBoundary)
        assertEquals(MAX_OSC_TITLE_LENGTH - 1, sanitizedSurrogate.length)
        assertFalse(Character.isHighSurrogate(sanitizedSurrogate.last()))

        // Blank or control-only OSC payload clears oscTitleState without affecting titleState
        session.emulator.processText("\u001B]0;\n\t  \u0007")
        assertEquals("", session.oscTitleState.value)
        assertEquals("Prod-Box", session.titleState.value)

        // Disconnect reset clears stale OSC title while retaining host identity
        session.emulator.processText("\u001B]0;hct\u0007")
        assertEquals("hct", session.oscTitleState.value)
        session.clearOscTitle()
        session.updateState(ConnectionState.DISCONNECTED)
        assertEquals("", session.oscTitleState.value)
        assertEquals("Prod-Box", session.titleState.value)
    }

    @Test
    fun `inline ssh preserves matched profile alias and id and restores local on exit`() {
        val savedProd = HostProfile(
            id = "saved-gpu-id",
            alias = "Prod-GPU",
            host = "gpu.example.com",
            port = 2222,
            username = "deploy",
            authMethod = AuthMethod.PRIVATE_KEY,
            startupCommand = "tmux attach"
        )
        val savedBlankAlias = HostProfile(
            id = "saved-blank-id",
            alias = "",
            host = "plain.example.com",
            port = 22,
            username = "ops"
        )
        val vaultProfiles = listOf(savedProd, savedBlankAlias)

        // 1. Matched profile with alias preserves id & alias
        val reqMatched = SshCliRequest(
            host = "GPU.Example.com",
            port = 2222,
            username = "deploy",
            remoteCommand = ""
        )
        val (matched, effectiveProfile) = resolveInlineSshProfile(
            request = reqMatched,
            resolvedUser = "deploy",
            savedProfiles = vaultProfiles
        )
        assertEquals(savedProd.id, matched?.id)
        assertEquals(savedProd.id, effectiveProfile.id)
        assertEquals("Prod-GPU", effectiveProfile.alias)
        assertEquals("Prod-GPU", effectiveProfile.displayTitle)
        assertEquals(AuthMethod.PRIVATE_KEY, effectiveProfile.authMethod)
        assertEquals("tmux attach", effectiveProfile.startupCommand)

        // 2. Unmatched inline SSH falls back to user@host
        val reqUnmatched = SshCliRequest(
            host = "ad-hoc.internal",
            port = 22,
            username = "ubuntu",
            remoteCommand = "htop"
        )
        val (unmatched, fallbackProfile) = resolveInlineSshProfile(
            request = reqUnmatched,
            resolvedUser = "ubuntu",
            savedProfiles = vaultProfiles
        )
        assertNull(unmatched)
        assertEquals("", fallbackProfile.alias)
        assertEquals("ubuntu@ad-hoc.internal", fallbackProfile.displayTitle)

        // 3. Sandbox transition -> inline SSH -> OSC hct -> return to sandbox
        val sandbox = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        sandbox.updateState(ConnectionState.CONNECTING)
        sandbox.applyInlineSshProfile(effectiveProfile)
        sandbox.updateState(ConnectionState.CONNECTED)

        assertEquals("Prod-GPU", sandbox.titleState.value)
        assertEquals("saved-gpu-id", sandbox.hostProfile?.id)
        assertEquals("Prod-GPU", resolveTelemetryHostLabel(sandbox))

        sandbox.emulator.processText("\u001B]0;hct\u0007")
        assertEquals("Prod-GPU", sandbox.titleState.value)
        assertEquals("hct", sandbox.oscTitleState.value)
        assertEquals("Prod-GPU", resolveTelemetryHostLabel(sandbox))

        sandbox.restoreLocalSandboxIdentity()
        sandbox.updateState(ConnectionState.SANDBOX)
        assertEquals("local", sandbox.titleState.value)
        assertEquals("", sandbox.oscTitleState.value)
        assertNull(sandbox.hostProfile)
        assertNull(sandbox.hostProfileState.value)
    }

    @Test
    fun `live host profile alias update propagates to standalone and inline sessions`() = runBlocking {
        val originalProfile = HostProfile(
            id = "prod-1",
            alias = "Old-Prod",
            host = "10.0.0.8",
            port = 22,
            username = "dev"
        )
        val unrelatedProfile = HostProfile(
            id = "other-2",
            alias = "Other-Host",
            host = "10.0.0.9",
            port = 22,
            username = "ops"
        )

        val standaloneSession = ShellSession(
            initialTitle = originalProfile.displayTitle,
            isSandbox = false,
            hostProfile = originalProfile
        )
        standaloneSession.updateState(ConnectionState.CONNECTED)
        standaloneSession.emulator.processText("\u001B]0;hct\u0007")

        val inlineSession = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        val (_, inlineProfile) = resolveInlineSshProfile(
            request = SshCliRequest(host = "10.0.0.8", port = 22, username = "dev"),
            resolvedUser = "dev",
            savedProfiles = listOf(originalProfile)
        )
        inlineSession.updateState(ConnectionState.CONNECTING)
        inlineSession.applyInlineSshProfile(inlineProfile)
        inlineSession.updateState(ConnectionState.CONNECTED)
        inlineSession.emulator.processText("\u001B]2;hct\u0007")

        val idleSandbox = ShellSession(initialTitle = LOCAL_SANDBOX_TITLE, isSandbox = true)
        val unrelatedSession = ShellSession(
            initialTitle = unrelatedProfile.displayTitle,
            isSandbox = false,
            hostProfile = unrelatedProfile
        )

        SshSessionManager.setSessionsForTest(
            listOf(idleSandbox, standaloneSession, inlineSession, unrelatedSession)
        )
        val profilesFlow = MutableStateFlow(listOf(originalProfile, unrelatedProfile))
        SshSessionManager.bindProfilesFlow(profilesFlow)

        // Update alias in vault flow
        val renamedProfile = originalProfile.copy(alias = "New-Prod-Cluster")
        profilesFlow.value = listOf(renamedProfile, unrelatedProfile)
        awaitCondition {
            standaloneSession.titleState.value == "New-Prod-Cluster" &&
                inlineSession.titleState.value == "New-Prod-Cluster"
        }

        assertEquals("New-Prod-Cluster", standaloneSession.titleState.value)
        assertEquals("New-Prod-Cluster", standaloneSession.hostProfile?.displayTitle)
        assertEquals("hct", standaloneSession.oscTitleState.value)

        assertEquals("New-Prod-Cluster", inlineSession.titleState.value)
        assertEquals("New-Prod-Cluster", inlineSession.hostProfile?.displayTitle)
        assertEquals("hct", inlineSession.oscTitleState.value)

        assertEquals("local", idleSandbox.titleState.value)
        assertNull(idleSandbox.hostProfile)
        assertEquals("Other-Host", unrelatedSession.titleState.value)

        // Clearing alias falls back cleanly to dev@10.0.0.8
        val clearedAliasProfile = renamedProfile.copy(alias = "")
        profilesFlow.value = listOf(clearedAliasProfile, unrelatedProfile)
        awaitCondition {
            standaloneSession.titleState.value == "dev@10.0.0.8" &&
                inlineSession.titleState.value == "dev@10.0.0.8"
        }

        assertEquals("dev@10.0.0.8", standaloneSession.titleState.value)
        assertEquals("dev@10.0.0.8", inlineSession.titleState.value)
    }

    @Test
    fun `profile sync preserves connected endpoint when host username or port changes`() = runBlocking {
        val bareProfile = HostProfile(
            id = "bare-1",
            alias = "",
            host = "10.0.0.8",
            port = 22,
            username = "dev"
        )
        val aliasedProfile = HostProfile(
            id = "alias-2",
            alias = "Prod-GPU",
            host = "GPU.Example.com",
            port = 2222,
            username = "deploy"
        )
        val bareSession = ShellSession(
            initialTitle = bareProfile.displayTitle,
            isSandbox = false,
            hostProfile = bareProfile
        )
        val aliasedSession = ShellSession(
            initialTitle = aliasedProfile.displayTitle,
            isSandbox = false,
            hostProfile = aliasedProfile
        )

        SshSessionManager.setSessionsForTest(listOf(bareSession, aliasedSession))
        val profilesFlow = MutableStateFlow(listOf(bareProfile, aliasedProfile))
        SshSessionManager.bindProfilesFlow(profilesFlow)

        // Changing host, username, or port ("Save Only") must NOT mislead active sessions
        assertFalse(bareSession.syncHostProfile(bareProfile.copy(host = "10.0.0.99")))
        assertFalse(bareSession.syncHostProfile(bareProfile.copy(username = "root")))
        assertFalse(bareSession.syncHostProfile(bareProfile.copy(port = 2222)))
        assertFalse(aliasedSession.syncHostProfile(aliasedProfile.copy(host = "other.example.com", alias = "Other")))

        profilesFlow.value = listOf(
            bareProfile.copy(host = "10.0.0.99", username = "root"),
            aliasedProfile.copy(port = 2200, alias = "Repurposed")
        )
        delay(50L)

        assertEquals("dev@10.0.0.8", bareSession.titleState.value)
        assertEquals("10.0.0.8", bareSession.hostProfile?.host)
        assertEquals("dev", bareSession.hostProfile?.username)
        assertEquals("Prod-GPU", aliasedSession.titleState.value)
        assertEquals(2222, aliasedSession.hostProfile?.port)

        // Same-endpoint alias edit (case-insensitive host match) still syncs and keeps connected host casing
        val renamedSameEndpoint = aliasedProfile.copy(host = "gpu.example.com", alias = "Prod-GPU-2")
        assertTrue(aliasedSession.syncHostProfile(renamedSameEndpoint))
        assertEquals("Prod-GPU-2", aliasedSession.titleState.value)
        assertEquals("GPU.Example.com", aliasedSession.hostProfile?.host)
    }

    @Test
    fun `telemetry panel and screensaver stay aligned on host identity under osc hct`() {
        val profile = HostProfile(
            id = "gpu-9",
            alias = "Train-Node-9",
            host = "train9.internal",
            username = "ml"
        )
        val session = ShellSession(
            initialTitle = profile.displayTitle,
            isSandbox = false,
            hostProfile = profile
        )
        session.updateState(ConnectionState.CONNECTED)
        session.emulator.processText("\u001B]0;hct\u0007")

        assertEquals("Train-Node-9", resolveTelemetryHostLabel(session))
        assertEquals(
            "Train-Node-9",
            resolveTelemetryPanelTargetTitle(
                connectionState = ConnectionState.CONNECTED,
                activeProfile = session.hostProfileState.value,
                sessionTitle = session.titleState.value,
                snapshotHostLabel = null
            )
        )

        // Even when a cached snapshot holds an older host label, live profile edit takes precedence
        val edited = profile.copy(alias = "Train-Node-9-Renamed")
        session.syncHostProfile(edited)
        assertEquals(
            "Train-Node-9-Renamed",
            resolveTelemetryPanelTargetTitle(
                connectionState = ConnectionState.CONNECTED,
                activeProfile = session.hostProfileState.value,
                sessionTitle = session.titleState.value,
                snapshotHostLabel = "Train-Node-9"
            )
        )

        // Sandbox header always reads LOCAL regardless of stale snapshot label
        assertEquals(
            "LOCAL",
            resolveTelemetryPanelTargetTitle(
                connectionState = ConnectionState.SANDBOX,
                activeProfile = null,
                sessionTitle = "local",
                snapshotHostLabel = "Train-Node-9-Renamed"
            )
        )

        // OLED screensaver overlay status line consumes titleState and remains unpolluted
        val screensaverLines = formatScreensaverStatusLines(
            clockText = "14:25",
            sessionTitle = session.titleState.value,
            connectionState = session.state.value,
            lastTerminalOutputRealtimeMs = 10_000L,
            nowRealtimeMs = 11_000L
        )
        assertTrue(screensaverLines.primaryLine.contains("Train-Node-9-Renamed"))
        assertFalse(screensaverLines.primaryLine.contains("hct"))
    }

    private suspend fun awaitCondition(timeoutMs: Long = 2_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            delay(15L)
        }
        assertTrue("Condition did not become true within ${timeoutMs}ms", condition())
    }
}
