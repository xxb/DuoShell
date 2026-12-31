/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import dev.duoshell.app.platform.asciiLowercase

private const val CPU_TEMP_MILLIDEGREE_THRESHOLD = 200f
private const val CPU_TEMP_MIN_C = 5f
private const val CPU_TEMP_MAX_C = 125f
private const val DARWIN_MIN_HW_MEM_BYTES = 65_536L
private const val DARWIN_DEFAULT_PAGE_SIZE = 4096L

private val WHITESPACE_REGEX = Regex("\\s+")
private val PAGE_SIZE_REGEX = Regex("""page size of (\d+) bytes""", RegexOption.IGNORE_CASE)

private val CPU_TEMP_TIER_1_TOKENS = listOf(
    "x86_pkg_temp",
    "coretemp",
    "k10temp",
    "zenpower",
    "cpu-thermal",
    "cpu_thermal",
    "soc-thermal",
    "soc_thermal",
    "tctl",
    "tdie"
)

private val CPU_TEMP_TIER_2_TOKENS = listOf("cpu", "soc", "pkg", "core", "tsens")
private val CPU_TEMP_EXCLUDED_TOKENS = listOf(
    "gpu",
    "wifi",
    "wlan",
    "modem",
    "batt",
    "chg",
    "usb",
    "skin",
    "nvme"
)
private val CPU_TEMP_TIER_3_TOKENS = listOf("acpitz")

private data class DarwinNetstatRow(
    val iface: String,
    val isLinkRow: Boolean,
    val rx: Long,
    val tx: Long
)

fun parseDarwinSysctl(text: String): Pair<LoadAverage?, Long?> {
    var loadAvg: LoadAverage? = null
    var memBytes: Long? = null
    for (line in text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }) {
        val parsedLoad = if (loadAvg == null && (line.startsWith("{") || line.contains(" "))) {
            parseLoadAverage(line)
        } else {
            null
        }
        if (parsedLoad != null) {
            loadAvg = parsedLoad
        } else if (memBytes == null) {
            memBytes = line.toLongOrNull()?.takeIf { it >= DARWIN_MIN_HW_MEM_BYTES }
        }
    }
    return loadAvg to memBytes
}

private class VmStatAccumulator {
    var pagesFree = 0L
    var pagesActive = 0L
    var pagesInactive = 0L
    var pagesSpeculative = 0L
    var pagesWired = 0L
    var pagesCompressor = 0L
    var parsedAny = false

    fun applyField(label: String, value: Long) {
        parsedAny = true
        when {
            label.contains("pages free") -> pagesFree = value
            label.contains("pages active") -> pagesActive = value
            label.contains("pages inactive") -> pagesInactive = value
            label.contains("pages speculative") -> pagesSpeculative = value
            label.contains("pages wired") -> pagesWired = value
            label.contains("pages occupied by compressor") -> pagesCompressor = value
        }
    }

    fun toMemoryStats(pageSize: Long, hwMemSizeBytes: Long?): MemoryStats? {
        val sumPages = pagesFree + pagesActive + pagesInactive + pagesSpeculative + pagesWired + pagesCompressor
        val totalBytes = if (parsedAny) {
            hwMemSizeBytes?.takeIf { it > 0L } ?: (sumPages * pageSize).takeIf { it > 0L }
        } else {
            null
        }
        return totalBytes?.let { total ->
            val activePlusWired = pagesActive + pagesWired + pagesCompressor
            val usedBytes = if (activePlusWired > 0L) {
                (activePlusWired * pageSize).coerceIn(0L, total)
            } else {
                val freeBytes = ((pagesFree + pagesInactive + pagesSpeculative) * pageSize).coerceIn(0L, total)
                (total - freeBytes).coerceAtLeast(0L)
            }
            MemoryStats(
                usedBytes = usedBytes,
                totalBytes = total,
                availableBytes = (total - usedBytes).coerceAtLeast(0L)
            )
        }
    }
}

fun parseDarwinVmStat(text: String, hwMemSizeBytes: Long?): MemoryStats? {
    val pageSize = PAGE_SIZE_REGEX.find(text)?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0L }
        ?: DARWIN_DEFAULT_PAGE_SIZE
    val acc = VmStatAccumulator()
    for (rawLine in text.lineSequence()) {
        val colonIdx = rawLine.indexOf(':')
        if (colonIdx <= 0) continue
        val label = asciiLowercase(rawLine.substring(0, colonIdx).trim())
        val value = rawLine.substring(colonIdx + 1).trim().trimEnd('.').toLongOrNull()?.coerceAtLeast(0L)
        if (value != null) {
            acc.applyField(label, value)
        }
    }
    return acc.toMemoryStats(pageSize, hwMemSizeBytes)
}

fun parseDarwinNetstatIbn(text: String): NetCounters? {
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    val headerTokens = lines.firstOrNull()?.split(WHITESPACE_REGEX).orEmpty()
    val ibytesIdx = headerTokens.indexOfFirst { it.equals("Ibytes", ignoreCase = true) }
    val obytesIdx = headerTokens.indexOfFirst { it.equals("Obytes", ignoreCase = true) }
    val rows = if (lines.size >= 2 && ibytesIdx >= 0 && obytesIdx >= 0) {
        val ibytesFromEnd = headerTokens.size - ibytesIdx
        val obytesFromEnd = headerTokens.size - obytesIdx
        lines.drop(1).mapNotNull { parseNetstatRow(it, ibytesFromEnd, obytesFromEnd) }
    } else {
        emptyList()
    }
    return if (rows.isEmpty()) {
        null
    } else {
        val hasLinkRows = rows.any { it.isLinkRow }
        val seen = HashSet<String>()
        var rxSum = 0L
        var txSum = 0L
        for (row in rows) {
            if ((!hasLinkRows || row.isLinkRow) && seen.add(row.iface)) {
                rxSum += row.rx
                txSum += row.tx
            }
        }
        NetCounters(rxBytes = rxSum, txBytes = txSum)
    }
}

private fun parseNetstatRow(line: String, ibytesFromEnd: Int, obytesFromEnd: Int): DarwinNetstatRow? {
    val tokens = line.split(WHITESPACE_REGEX)
    val iface = tokens.getOrNull(0)?.trimEnd('*').orEmpty()
    val minTokens = maxOf(ibytesFromEnd, obytesFromEnd) + 2
    val invalid = tokens.size < minTokens || iface.isEmpty() || iface == "lo" || iface == "lo0"
    if (invalid) return null
    val rx = parseNetstatCounter(tokens[tokens.size - ibytesFromEnd])
    val tx = parseNetstatCounter(tokens[tokens.size - obytesFromEnd])
    return if (rx != null && tx != null) {
        DarwinNetstatRow(
            iface = iface,
            isLinkRow = tokens.getOrNull(2).orEmpty().startsWith("<Link#"),
            rx = rx,
            tx = tx
        )
    } else {
        null
    }
}

private fun parseNetstatCounter(raw: String): Long? = if (raw == "-") 0L else raw.toLongOrNull()?.coerceAtLeast(0L)

fun parseCpuTemperatureCelsius(text: String): Float? {
    if (text.isBlank()) return null
    var tier1: Float? = null
    var tier2: Float? = null
    var tier3: Float? = null
    for (rawLine in text.lineSequence()) {
        val (labelLower, tempC) = parseCpuTemperatureLine(rawLine) ?: continue
        when (classifyCpuTemperatureTier(labelLower)) {
            1 -> if (tier1 == null) tier1 = tempC
            2 -> if (tier2 == null) tier2 = tempC
            3 -> if (tier3 == null) tier3 = tempC
        }
    }
    return tier1 ?: tier2 ?: tier3
}

private fun parseCpuTemperatureLine(rawLine: String): Pair<String, Float>? {
    val pair = splitTemperatureLabelValue(rawLine.trim()) ?: return null
    val labelLower = asciiLowercase(pair.first.trim())
    val rawNumeric = pair.second.trim().toFloatOrNull()?.takeIf { it.isFinite() }
    val celsius = rawNumeric?.let { if (it > CPU_TEMP_MILLIDEGREE_THRESHOLD) it / 1000f else it }
    val validCelsius = celsius?.takeIf { it in CPU_TEMP_MIN_C..CPU_TEMP_MAX_C }
    return if (labelLower.isNotEmpty() && validCelsius != null) labelLower to validCelsius else null
}

private fun splitTemperatureLabelValue(line: String): Pair<String, String>? {
    val eqIdx = line.indexOf('=')
    val colonIdx = line.lastIndexOf(':')
    return when {
        line.isEmpty() -> null
        eqIdx > 0 -> line.substring(0, eqIdx) to line.substring(eqIdx + 1)
        colonIdx > 0 -> line.substring(0, colonIdx) to line.substring(colonIdx + 1)
        else -> {
            val tokens = line.split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
            if (tokens.size >= 2) tokens.dropLast(1).joinToString(" ") to tokens.last() else null
        }
    }
}

private fun classifyCpuTemperatureTier(labelLower: String): Int? = when {
    CPU_TEMP_EXCLUDED_TOKENS.any { it in labelLower } -> null
    CPU_TEMP_TIER_1_TOKENS.any { it in labelLower } -> 1
    CPU_TEMP_TIER_2_TOKENS.any { it in labelLower } -> 2
    CPU_TEMP_TIER_3_TOKENS.any { it in labelLower } -> 3
    else -> null
}
