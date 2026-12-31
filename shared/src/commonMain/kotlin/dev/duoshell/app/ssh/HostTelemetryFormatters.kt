/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val MIB_BYTES = 1024.0 * 1024.0
private const val GIB_BYTES = 1024.0 * 1024.0 * 1024.0
private const val PERCENT_SCALE = 100f
private const val BATTERY_TEMP_DIVISOR = 10f
private const val BATTERY_TEMP_MIN_C = 5f
private const val BATTERY_TEMP_MAX_C = 90f

/** Pure-Kotlin fixed-decimal formatter (US dot separator, no JVM `String.format` dependency). */
fun formatFixedDecimal(value: Double, decimals: Int): String {
    if (!value.isFinite()) return "0"
    val safeDecimals = decimals.coerceIn(0, 6)
    val scale = 10.0.pow(safeDecimals)
    val rounded = (value * scale).roundToLong()
    val sign = if (rounded < 0L) "-" else ""
    val mag = abs(rounded)
    val scaleLong = scale.roundToLong().coerceAtLeast(1L)
    return if (safeDecimals == 0) {
        "$sign$mag"
    } else {
        val intPart = mag / scaleLong
        val fracPart = (mag % scaleLong).toString().padStart(safeDecimals, '0')
        "$sign$intPart.$fracPart"
    }
}

fun formatTelemetryRate(bytesPerSec: Double?): String {
    if (bytesPerSec == null || !bytesPerSec.isFinite() || bytesPerSec < 0.0) return "—"
    return when {
        bytesPerSec < 1024.0 -> "${bytesPerSec.roundToInt()} B/s"
        bytesPerSec < MIB_BYTES -> "${formatFixedDecimal(bytesPerSec / 1024.0, 1)} KB/s"
        bytesPerSec < GIB_BYTES -> "${formatFixedDecimal(bytesPerSec / MIB_BYTES, 1)} MB/s"
        else -> "${formatFixedDecimal(bytesPerSec / GIB_BYTES, 2)} GB/s"
    }
}

fun formatTelemetryRateCompact(bytesPerSec: Double?): String {
    if (bytesPerSec == null || !bytesPerSec.isFinite() || bytesPerSec < 0.0) return "—"
    return when {
        bytesPerSec < 1024.0 -> "${bytesPerSec.roundToInt()}B"
        bytesPerSec < MIB_BYTES -> "${formatFixedDecimal(bytesPerSec / 1024.0, 0)}K"
        bytesPerSec < GIB_BYTES -> "${formatFixedDecimal(bytesPerSec / MIB_BYTES, 1)}M"
        else -> "${formatFixedDecimal(bytesPerSec / GIB_BYTES, 1)}G"
    }
}

fun formatMemoryGib(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return "—"
    val gib = bytes.toDouble() / GIB_BYTES
    val decimals = when {
        gib >= 100.0 -> 0
        gib >= 10.0 -> 1
        else -> 2
    }
    return "${formatFixedDecimal(gib, decimals)} GiB"
}

fun formatMemoryRatioCompact(usedBytes: Long, totalBytes: Long): String {
    if (totalBytes <= 0L) return "—"
    val usedGib = usedBytes.coerceAtLeast(0L).toDouble() / GIB_BYTES
    val totalGib = totalBytes.toDouble() / GIB_BYTES
    val usedDec = if (usedGib >= 10.0) 1 else 2
    val totalDec = if (totalGib >= 10.0) 1 else 2
    return "${formatFixedDecimal(usedGib, usedDec)}/${formatFixedDecimal(totalGib, totalDec)} G"
}

fun formatTelemetryPercent(value: Float?): String {
    if (value == null || !value.isFinite()) return "—"
    return "${value.coerceIn(0f, 100f).roundToInt()}%"
}

fun formatLoadAverage(load: LoadAverage?, includeAll: Boolean = false): String {
    if (load == null) return "—"
    return if (includeAll && load.fiveMin != null && load.fifteenMin != null) {
        val one = formatFixedDecimal(load.oneMin.toDouble(), 2)
        val five = formatFixedDecimal(load.fiveMin.toDouble(), 2)
        val fifteen = formatFixedDecimal(load.fifteenMin.toDouble(), 2)
        "$one $five $fifteen"
    } else {
        formatFixedDecimal(load.oneMin.toDouble(), 2)
    }
}

fun formatTemperatureCelsius(tempC: Float?): String {
    if (tempC == null || !tempC.isFinite()) return "—"
    return "${tempC.roundToInt()}°C"
}

fun parseBatteryIntentExtras(level: Int, scale: Int, rawTempDeciC: Int): Pair<Int?, Float?> {
    val percent = if (level >= 0 && scale > 0) {
        ((level.toFloat() * PERCENT_SCALE) / scale.toFloat()).roundToInt().coerceIn(0, 100)
    } else {
        null
    }
    val tempC = if (rawTempDeciC != Int.MIN_VALUE) {
        (rawTempDeciC.toFloat() / BATTERY_TEMP_DIVISOR).takeIf { it in BATTERY_TEMP_MIN_C..BATTERY_TEMP_MAX_C }
    } else {
        null
    }
    return percent to tempC
}
