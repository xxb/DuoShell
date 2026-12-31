/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName", "ktlint:standard:filename")

package dev.duoshell.app.ui.components

/** Wall-clock reading used by the discrete E-Ink hourglass theater cartridge. */
data class EinkWallClockTime(
    val hour: Int,
    val minute: Int,
    val msUntilNextMinute: Long
)

expect fun currentWallClockTime(): EinkWallClockTime
