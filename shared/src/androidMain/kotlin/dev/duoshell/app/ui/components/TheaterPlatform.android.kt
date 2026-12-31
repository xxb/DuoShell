/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import java.util.Calendar

actual fun currentWallClockTime(): EinkWallClockTime {
    val cal = Calendar.getInstance()
    val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
    val minute = cal.get(Calendar.MINUTE).coerceIn(0, 59)
    val second = cal.get(Calendar.SECOND).coerceIn(0, 59)
    val millis = cal.get(Calendar.MILLISECOND).coerceIn(0, 999)
    val msUntilNext = ((60L - second) * 1_000L - millis).coerceIn(50L, 60_000L)
    return EinkWallClockTime(
        hour = hour,
        minute = minute,
        msUntilNextMinute = msUntilNext
    )
}
