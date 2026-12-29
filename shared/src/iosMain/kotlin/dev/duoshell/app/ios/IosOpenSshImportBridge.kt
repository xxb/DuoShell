@file:Suppress("MatchingDeclarationName")

/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */

package dev.duoshell.app.ios

import dev.duoshell.app.ssh.AuthMethod
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.OpenSshConfigParser

private const val MAX_PORT = 65535
private const val DEFAULT_PORT = 22
private const val DEFAULT_FALLBACK_USER = "root"

/**
 * Result of parsing an OpenSSH `~/.ssh/config` text payload on iOS via `:shared`'s single-source
 * [OpenSshConfigParser].
 */
data class IosOpenSshImportResult(
    val profiles: List<HostProfile>,
    val warnings: List<String>
)

/**
 * Summary returned after deduplicated import of OpenSSH-parsed [HostProfile] entries into
 * [IosDuoShellSessionController].
 */
data class IosOpenSshMergeSummary(
    val importedCount: Int,
    val skippedDuplicateCount: Int
)

/**
 * Parses an OpenSSH `~/.ssh/config` text document using `:shared/commonMain`'s single-source
 * [OpenSshConfigParser] (zero duplicated parsing in Swift) and maps importable concrete host
 * blocks into [HostProfile] items plus actionable iOS warnings.
 */
fun parseIosOpenSshConfig(configText: String): IosOpenSshImportResult {
    val entries = if (configText.isBlank()) {
        emptyList()
    } else {
        OpenSshConfigParser.parse(configText).listImportableHostEntries()
    }
    if (entries.isEmpty()) {
        val message = if (configText.isBlank()) {
            "SSH config text is empty."
        } else {
            "No concrete Host entries found (wildcard-only Host blocks are skipped)."
        }
        return IosOpenSshImportResult(profiles = emptyList(), warnings = listOf(message))
    }

    val profiles = mutableListOf<HostProfile>()
    val warnings = mutableListOf<String>()
    var identityFileCount = 0

    for (entry in entries) {
        val safePort = entry.port.coerceIn(1, MAX_PORT).takeIf { entry.port in 1..MAX_PORT } ?: DEFAULT_PORT
        val resolvedUser = entry.user?.trim()?.takeIf { it.isNotEmpty() }
        if (resolvedUser == null) {
            warnings += "${entry.alias}: missing User directive (defaulted to '$DEFAULT_FALLBACK_USER')."
        }
        val identityPath = entry.primaryIdentityFile?.trim()?.takeIf { it.isNotEmpty() }
        if (identityPath != null) {
            identityFileCount++
        }
        if (entry.hasUnsupportedJumpOptions) {
            warnings += "${entry.alias}: ProxyJump/ProxyCommand is not yet supported on iOS direct SSH."
        }
        profiles += HostProfile(
            alias = entry.alias,
            host = entry.hostName,
            port = safePort,
            username = resolvedUser ?: DEFAULT_FALLBACK_USER,
            authMethod = if (identityPath != null) AuthMethod.PRIVATE_KEY else AuthMethod.PASSWORD,
            vaultKeyPath = identityPath
        )
    }

    if (identityFileCount > 0) {
        warnings += "$identityFileCount host(s) reference IdentityFile paths; paste or generate their Ed25519 key in Apple Keychain after import."
    }

    return IosOpenSshImportResult(profiles = profiles, warnings = warnings)
}

/**
 * Merges [candidates] into [controller] while skipping duplicates that already match an existing
 * saved host by case-insensitive `(host, port, username)` or case-insensitive non-blank `alias`.
 */
fun importIosProfilesDeduplicated(
    controller: IosDuoShellSessionController,
    candidates: List<HostProfile>
): IosOpenSshMergeSummary {
    val existing = controller.syncProfilesFromStore()
    val seenEndpoints = existing.map { endpointKey(it) }.toMutableSet()
    val seenAliases = existing.mapNotNull { normalizedAlias(it) }.toMutableSet()

    var imported = 0
    var skipped = 0
    for (candidate in candidates) {
        val epKey = endpointKey(candidate)
        val aliasKey = normalizedAlias(candidate)
        val isDuplicate = epKey in seenEndpoints || (aliasKey != null && aliasKey in seenAliases)
        if (isDuplicate) {
            skipped++
        } else {
            controller.upsertProfile(candidate, secret = null)
            seenEndpoints.add(epKey)
            if (aliasKey != null) seenAliases.add(aliasKey)
            imported++
        }
    }
    return IosOpenSshMergeSummary(importedCount = imported, skippedDuplicateCount = skipped)
}

private fun endpointKey(profile: HostProfile): String =
    "${profile.username.trim().lowercase()}@${profile.host.trim().lowercase()}:${profile.port}"

private fun normalizedAlias(profile: HostProfile): String? = profile.alias.trim().lowercase().takeIf { it.isNotEmpty() }
