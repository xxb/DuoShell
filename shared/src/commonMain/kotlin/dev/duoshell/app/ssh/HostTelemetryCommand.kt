/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

/**
 * Builds a read-only POSIX `/bin/sh -c '<inner>'` telemetry sampling command compatible with both
 * POSIX shells and non-POSIX login shells (such as `fish`): `<inner>` intentionally contains zero
 * single quotes (`'`) or backslashes (`\`).
 */
fun buildHostTelemetryCommand(): String {
    val inner = buildString {
        append("LC_ALL=C; export LC_ALL; ")
        append("PATH=\"\$PATH:/usr/sbin:/sbin:/usr/local/nvidia/bin\"; export PATH; ")
        append("os=\$(uname -s 2>/dev/null || echo Unknown); ")
        append("echo \"$TELEMETRY_SECTION_OS\"; echo \"\$os\"; ")
        append("if [ \"\$os\" = \"Darwin\" ]; then ")
        append("echo \"$TELEMETRY_SECTION_DARWIN_SYSCTL\"; sysctl -n vm.loadavg hw.memsize 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DARWIN_VM_STAT\"; vm_stat 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DF\"; df -kP / 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DARWIN_NETSTAT\"; netstat -ibn 2>/dev/null || true; ")
        append("else ")
        append("echo \"$TELEMETRY_SECTION_PROC_STAT\"; head -n 1 /proc/stat 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_PROC_LOADAVG\"; cat /proc/loadavg 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_PROC_MEMINFO\"; cat /proc/meminfo 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_PROC_NET_DEV\"; cat /proc/net/dev 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_DF\"; df -kP / 2>/dev/null || df -k / 2>/dev/null || true; ")
        append("echo \"$TELEMETRY_SECTION_GPU\"; ")
        append(
            "nvidia-smi --query-gpu=utilization.gpu,memory.used,memory.total,temperature.gpu " +
                "--format=csv,noheader,nounits 2>/dev/null || true; "
        )
        append("echo \"$TELEMETRY_SECTION_CPU_TEMP\"; ")
        append("for z in /sys/class/thermal/thermal_zone*; do ")
        append("if [ -r \"\$z/temp\" ]; then ")
        append("zt=\$(cat \"\$z/type\" 2>/dev/null); zv=\$(cat \"\$z/temp\" 2>/dev/null); ")
        append("echo \"tz:\$zt=\$zv\"; ")
        append("fi; done; ")
        append("for h in /sys/class/hwmon/hwmon*; do ")
        append("if [ -d \"\$h\" ]; then ")
        append("hn=\$(cat \"\$h/name\" 2>/dev/null); ")
        append("for t in \"\$h\"/temp*_input; do ")
        append("if [ -r \"\$t\" ]; then ")
        append("tl=\$(cat \"\${t%_input}_label\" 2>/dev/null); ")
        append("tv=\$(cat \"\$t\" 2>/dev/null); ")
        append("echo \"hw:\$hn:\$tl=\$tv\"; ")
        append("fi; done; ")
        append("fi; done; ")
        append("true; ")
        append("fi")
    }
    return "/bin/sh -c '$inner'"
}

fun splitTelemetrySections(rawOutput: String): Map<String, String> {
    val result = linkedMapOf<String, StringBuilder>()
    var currentSection: String? = null
    for (rawLine in rawOutput.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("===") && trimmed.endsWith("===") && trimmed.length > 6) {
            currentSection = trimmed
            result.getOrPut(trimmed) { StringBuilder() }
        } else if (currentSection != null) {
            result.getOrPut(currentSection) { StringBuilder() }.appendLine(rawLine)
        }
    }
    return result.mapValues { it.value.toString().trim() }
}

fun parseHostTelemetryOutput(rawOutput: String): ParsedHostTelemetry {
    val sections = splitTelemetrySections(rawOutput)
    val osName = sections[TELEMETRY_SECTION_OS]?.lineSequence()?.firstOrNull()?.trim().orEmpty().ifBlank { "Unknown" }
    val isDarwin = osName.equals("Darwin", ignoreCase = true) ||
        sections.containsKey(TELEMETRY_SECTION_DARWIN_SYSCTL) ||
        sections.containsKey(TELEMETRY_SECTION_DARWIN_VM_STAT)
    if (isDarwin) {
        val (loadAvg, hwMemSize) = parseDarwinSysctl(sections[TELEMETRY_SECTION_DARWIN_SYSCTL].orEmpty())
        return ParsedHostTelemetry(
            source = TelemetrySource.REMOTE_DARWIN,
            osName = if (osName == "Unknown") "Darwin" else osName,
            loadAverage = loadAvg,
            memory = parseDarwinVmStat(sections[TELEMETRY_SECTION_DARWIN_VM_STAT].orEmpty(), hwMemSize),
            netCounters = parseDarwinNetstatIbn(sections[TELEMETRY_SECTION_DARWIN_NETSTAT].orEmpty()),
            disk = parseDfKilobytesOutput(sections[TELEMETRY_SECTION_DF].orEmpty())
        )
    }
    val cpu = parseProcStatCpuLine(sections[TELEMETRY_SECTION_PROC_STAT].orEmpty())
    val loadAvg = parseLoadAverage(sections[TELEMETRY_SECTION_PROC_LOADAVG].orEmpty())
    val memory = parseProcMeminfo(sections[TELEMETRY_SECTION_PROC_MEMINFO].orEmpty())
    val net = parseProcNetDev(sections[TELEMETRY_SECTION_PROC_NET_DEV].orEmpty())
    val hasLinuxMetrics = listOf(cpu, memory, loadAvg, net).any { it != null }
    val isLinux = osName.equals("Linux", ignoreCase = true) || hasLinuxMetrics
    val source = if (isLinux) TelemetrySource.REMOTE_LINUX else TelemetrySource.REMOTE_UNKNOWN
    return ParsedHostTelemetry(
        source = source,
        osName = osName,
        cpuCounters = cpu,
        loadAverage = loadAvg,
        memory = memory,
        netCounters = net,
        disk = parseDfKilobytesOutput(sections[TELEMETRY_SECTION_DF].orEmpty()),
        gpus = parseNvidiaSmiCsv(sections[TELEMETRY_SECTION_GPU].orEmpty()),
        cpuTemperatureC = parseCpuTemperatureCelsius(sections[TELEMETRY_SECTION_CPU_TEMP].orEmpty())
    )
}
