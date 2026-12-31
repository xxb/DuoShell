@file:Suppress("MatchingDeclarationName")

/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */

package dev.duoshell.app.ios

import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.parseOpenSshConfigPreview

/**
 * Result of parsing an OpenSSH `~/.ssh/config` text payload on iOS via `:shared`'s single-source
 * [dev.duoshell.app.ssh.OpenSshConfigParser].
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
 * [parseOpenSshConfigPreview] (zero duplicated parsing in Swift) and maps concrete host blocks
 * into [HostProfile] items plus actionable warnings.
 */
fun parseIosOpenSshConfig(configText: String): IosOpenSshImportResult {
    val preview = parseOpenSshConfigPreview(configText)
    return IosOpenSshImportResult(profiles = preview.profiles, warnings = preview.warnings)
}

/**
 * Atomically merges [candidates] into [controller] under the shared profile-store lock while
 * skipping duplicates that already match an existing saved host by `(username, lowercase host, port)`
 * or case-insensitive non-blank `alias`.
 */
fun importIosProfilesDeduplicated(
    controller: IosDuoShellSessionController,
    candidates: List<HostProfile>
): IosOpenSshMergeSummary = controller.importProfilesAtomic(candidates)

internal fun iosEndpointDedupeKey(profile: HostProfile): String =
    "${profile.username.trim()}@${profile.host.trim().lowercase()}:${profile.port}"

internal fun iosNormalizedAliasKey(profile: HostProfile): String? =
    profile.alias.trim().lowercase().takeIf { it.isNotEmpty() }
