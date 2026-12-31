/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

private const val KIB_BYTES = 1024L
private val WHITESPACE_REGEX = Regex("\\s+")

fun parseProcStatCpuLine(text: String): CpuCounters? {
    val line = text.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("cpu ") || it.startsWith("cpu\t") }
    val nums = line?.split(WHITESPACE_REGEX)
        ?.takeIf { it.size >= 5 && it[0] == "cpu" }
        ?.drop(1)
        ?.mapNotNull { it.toLongOrNull() }
        .orEmpty()
    if (nums.size < 4) return null
    val idleAll = nums.getOrElse(3) { 0L }.coerceAtLeast(0L) + nums.getOrElse(4) { 0L }.coerceAtLeast(0L)
    val busy = listOf(0, 1, 2, 5, 6, 7).sumOf { nums.getOrElse(it) { 0L }.coerceAtLeast(0L) }
    val total = idleAll + busy
    return if (total > 0L) CpuCounters(busyTicks = busy, totalTicks = total) else null
}

fun parseLoadAverage(text: String): LoadAverage? {
    val cleaned = text.replace("{", " ").replace("}", " ").replace(",", " ").trim()
    val floats = if (cleaned.isNotEmpty()) {
        cleaned.split(WHITESPACE_REGEX).take(3).mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
    } else {
        emptyList()
    }
    val one = floats.getOrNull(0)?.coerceAtLeast(0f) ?: return null
    return LoadAverage(
        oneMin = one,
        fiveMin = floats.getOrNull(1)?.coerceAtLeast(0f),
        fifteenMin = floats.getOrNull(2)?.coerceAtLeast(0f)
    )
}

fun parseProcMeminfo(text: String): MemoryStats? {
    val kvKb = parseMeminfoMap(text)
    val totalKb = kvKb["MemTotal"]?.takeIf { it > 0L }
    val availableKb = resolveMeminfoAvailableKb(kvKb)
    return if (totalKb != null && availableKb != null) {
        val totalBytes = totalKb * KIB_BYTES
        val availableBytes = availableKb.coerceIn(0L, totalKb) * KIB_BYTES
        MemoryStats(
            usedBytes = (totalBytes - availableBytes).coerceAtLeast(0L),
            totalBytes = totalBytes,
            availableBytes = availableBytes
        )
    } else {
        null
    }
}

private fun parseMeminfoMap(text: String): HashMap<String, Long> {
    val kvKb = HashMap<String, Long>()
    if (text.isBlank()) return kvKb
    for (line in text.lineSequence()) {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 0) continue
        val key = line.substring(0, colonIdx).trim()
        val valueToken = line.substring(colonIdx + 1).trim().split(WHITESPACE_REGEX).firstOrNull()?.toLongOrNull()
        if (valueToken != null) {
            kvKb[key] = valueToken.coerceAtLeast(0L)
        }
    }
    return kvKb
}

private fun resolveMeminfoAvailableKb(kvKb: Map<String, Long>): Long? {
    kvKb["MemAvailable"]?.let { return it }
    val hasLegacy = kvKb["MemFree"] != null || kvKb["Buffers"] != null || kvKb["Cached"] != null
    return if (hasLegacy) {
        (kvKb["MemFree"] ?: 0L) + (kvKb["Buffers"] ?: 0L) + (kvKb["Cached"] ?: 0L)
    } else {
        null
    }
}

fun parseProcNetDev(text: String): NetCounters? {
    if (text.isBlank()) return null
    var rxSum = 0L
    var txSum = 0L
    val entries = text.lineSequence().mapNotNull { rawLine ->
        val colonIdx = rawLine.indexOf(':')
        val iface = if (colonIdx > 0) rawLine.substring(0, colonIdx).trim() else ""
        if (iface.isNotEmpty()) iface to rawLine.substring(colonIdx + 1).trim() else null
    }.toList()
    for ((iface, body) in entries) {
        if (iface == "lo" || iface == "lo0") continue
        val cols = body.split(WHITESPACE_REGEX)
        val rx = cols.getOrNull(0)?.toLongOrNull()?.coerceAtLeast(0L)
        val tx = cols.getOrNull(8)?.toLongOrNull()?.coerceAtLeast(0L)
        if (cols.size >= 9 && rx != null && tx != null) {
            rxSum += rx
            txSum += tx
        }
    }
    return if (entries.isNotEmpty()) NetCounters(rxBytes = rxSum, txBytes = txSum) else null
}

fun parseDfKilobytesOutput(text: String): DiskStats? {
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val tokens = if (lines.size >= 2) {
        lines.drop(1).flatMap { it.split(WHITESPACE_REGEX) }.filter { it.isNotEmpty() }
    } else {
        emptyList()
    }
    for (i in 1..tokens.size - 4) {
        parseDfWindowAt(tokens, i)?.let { return it }
    }
    return null
}

private fun parseDfWindowAt(tokens: List<String>, index: Int): DiskStats? {
    val totalKb = tokens[index].toLongOrNull()?.takeIf { it > 0L }
    val usedKb = tokens[index + 1].toLongOrNull()
    val availKb = tokens[index + 2].toLongOrNull()
    val capToken = tokens[index + 3].takeIf { it.endsWith("%") }
    val kbValues = listOfNotNull(totalKb, usedKb, availKb)
    return if (kbValues.size == 3 && capToken != null) {
        val totalBytes = kbValues[0] * KIB_BYTES
        val usedBytes = kbValues[1].coerceAtLeast(0L) * KIB_BYTES
        val availBytes = kbValues[2].coerceAtLeast(0L) * KIB_BYTES
        val usedPercent = (
            capToken.removeSuffix("%").toFloatOrNull()
                ?: ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toFloat()
            ).coerceIn(0f, 100f)
        DiskStats(
            mountPoint = tokens.drop(index + 4).joinToString(" ").ifBlank { "/" },
            usedBytes = usedBytes,
            totalBytes = totalBytes,
            availableBytes = availBytes,
            usedPercent = usedPercent
        )
    } else {
        null
    }
}

fun parseNvidiaSmiCsv(text: String): List<GpuTelemetry> {
    if (text.isBlank()) return emptyList()
    val gpus = mutableListOf<GpuTelemetry>()
    for (rawLine in text.lineSequence()) {
        val cols = rawLine.trim().split(',').map { it.trim() }
        if (cols.size < 3) continue
        val util = parseOptionalGpuDouble(cols[0])?.toFloat()?.coerceIn(0f, 100f)
        val memUsed = parseOptionalGpuDouble(cols[1])?.coerceAtLeast(0.0)
        val memTotal = parseOptionalGpuDouble(cols[2])?.takeIf { it > 0.0 }
        val temp = cols.getOrNull(3)?.let(::parseOptionalGpuDouble)?.toFloat()
        if (util != null || memTotal != null) {
            gpus.add(GpuTelemetry(gpus.size, util, memUsed, memTotal, temp))
        }
    }
    return gpus
}

private fun parseOptionalGpuDouble(raw: String): Double? {
    val clean = raw.trim().removeSuffix("%").trim()
    val invalid = clean.isEmpty() ||
        clean.contains("N/A", ignoreCase = true) ||
        clean.contains("Not Supported", ignoreCase = true)
    return if (invalid) null else clean.toDoubleOrNull()?.takeIf { it.isFinite() }
}
