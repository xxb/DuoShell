/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitNanosecond
import platform.Foundation.NSCalendarUnitSecond
import platform.Foundation.NSDate

actual fun currentWallClockTime(): EinkWallClockTime {
    val units = NSCalendarUnitHour or NSCalendarUnitMinute or NSCalendarUnitSecond or NSCalendarUnitNanosecond
    val components = NSCalendar.currentCalendar.components(units, fromDate = NSDate())
    val hour = components.hour.toInt().coerceIn(0, 23)
    val minute = components.minute.toInt().coerceIn(0, 59)
    val second = components.second.toInt().coerceIn(0, 59)
    val millis = (components.nanosecond / 1_000_000L).toInt().coerceIn(0, 999)
    val msUntilNext = ((60L - second) * 1_000L - millis).coerceIn(50L, 60_000L)
    return EinkWallClockTime(
        hour = hour,
        minute = minute,
        msUntilNextMinute = msUntilNext
    )
}
