/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

const val DEFAULT_SSH_PORT = 22
const val MIN_SSH_PORT = 1
const val MAX_SSH_PORT = 65_535

/**
 * Concrete `(host, port)` target resolved from a [HostProfile] primary or fallback entry.
 */
data class HostEndpoint(
    val host: String,
    val port: Int,
    val isPrimary: Boolean = false
) {
    val label: String
        get() = if (host.contains(':')) "[$host]:$port" else "$host:$port"
}

sealed interface EndpointParseResult {
    data class Valid(
        val host: String,
        val explicitPort: Int?
    ) : EndpointParseResult {
        fun resolve(defaultPort: Int): HostEndpoint = HostEndpoint(
            host = host,
            port = explicitPort ?: defaultPort,
            isPrimary = false
        )

        fun normalizedSpec(): String = when {
            explicitPort != null && host.contains(':') -> "[$host]:$explicitPort"
            explicitPort != null -> "$host:$explicitPort"
            else -> host
        }
    }

    data class Invalid(
        val errorMessage: String,
        val errorKind: EndpointErrorKind = EndpointErrorKind.GENERIC
    ) : EndpointParseResult
}

fun validatePrimaryPort(portText: String): Int? {
    val trimmed = portText.trim()
    if (trimmed.isEmpty()) return DEFAULT_SSH_PORT
    return parseStrictPort(trimmed)
}

fun parseStrictPort(portText: String): Int? {
    if (portText.isEmpty() || !portText.all { it in '0'..'9' }) return null
    return portText.toIntOrNull()?.takeIf { it in MIN_SSH_PORT..MAX_SSH_PORT }
}

fun parseEndpointSpec(rawSpec: String): EndpointParseResult {
    val trimmed = rawSpec.trim()
    val precheckError = validateEndpointPrecheck(trimmed)
    if (precheckError != null) {
        return precheckError
    }
    return if (trimmed.startsWith("[")) {
        parseBracketedIpv6Spec(trimmed)
    } else {
        parseUnbracketedSpec(trimmed)
    }
}

private fun validateEndpointPrecheck(trimmed: String): EndpointParseResult.Invalid? = when {
    trimmed.isEmpty() -> EndpointParseResult.Invalid("Fallback address cannot be empty", EndpointErrorKind.EMPTY)
    trimmed.any { it.isWhitespace() } ->
        EndpointParseResult.Invalid("Address cannot contain whitespace", EndpointErrorKind.WHITESPACE)
    trimmed.contains('@') ->
        EndpointParseResult.Invalid("Enter hostname or IP only without user@", EndpointErrorKind.CONTAINS_USER)
    trimmed.contains('/') || trimmed.contains('\\') ->
        EndpointParseResult.Invalid("Invalid hostname or IP format", EndpointErrorKind.INVALID_HOST_CHARS)
    else -> null
}

private fun parseBracketedIpv6Spec(spec: String): EndpointParseResult {
    val closeIdx = spec.indexOf(']')
    val ipv6 = if (closeIdx > 1) spec.substring(1, closeIdx) else ""
    val rest = if (closeIdx > 1) spec.substring(closeIdx + 1) else ""
    return when {
        closeIdx <= 1 ->
            EndpointParseResult.Invalid("Invalid IPv6 bracket format", EndpointErrorKind.IPV6_BRACKET_FORMAT)
        !ipv6.contains(':') || ipv6.contains('[') ->
            EndpointParseResult.Invalid(
                "Bracketed value must be a valid IPv6 address",
                EndpointErrorKind.IPV6_INVALID_INNER
            )
        rest.isEmpty() ->
            EndpointParseResult.Valid(host = ipv6, explicitPort = null)
        !rest.startsWith(":") ->
            EndpointParseResult.Invalid(
                "Only :port suffix is supported after IPv6 brackets",
                EndpointErrorKind.IPV6_PORT_FORMAT
            )
        else -> parseStrictPort(rest.substring(1))?.let { port ->
            EndpointParseResult.Valid(host = ipv6, explicitPort = port)
        } ?: EndpointParseResult.Invalid(
            "Port must be between $MIN_SSH_PORT and $MAX_SSH_PORT",
            EndpointErrorKind.INVALID_PORT_RANGE
        )
    }
}

private fun parseUnbracketedSpec(spec: String): EndpointParseResult {
    val firstColon = spec.indexOf(':')
    val lastColon = spec.lastIndexOf(':')
    val hasSingleColon = firstColon >= 0 && firstColon == lastColon
    val hostPart = if (hasSingleColon) spec.substring(0, firstColon) else spec
    val portPart = if (hasSingleColon) spec.substring(firstColon + 1) else ""
    return when {
        spec.contains('[') || spec.contains(']') ->
            EndpointParseResult.Invalid("Invalid IPv6 bracket position", EndpointErrorKind.IPV6_BRACKET_POSITION)
        !hasSingleColon ->
            EndpointParseResult.Valid(host = spec, explicitPort = null)
        firstColon == 0 ->
            EndpointParseResult.Invalid("Hostname or IP cannot be empty", EndpointErrorKind.EMPTY_HOST)
        portPart.isEmpty() ->
            EndpointParseResult.Invalid("Missing port after colon", EndpointErrorKind.MISSING_PORT_AFTER_COLON)
        else -> parseStrictPort(portPart)?.let { port ->
            EndpointParseResult.Valid(host = hostPart, explicitPort = port)
        } ?: EndpointParseResult.Invalid(
            "Port must be between $MIN_SSH_PORT and $MAX_SSH_PORT",
            EndpointErrorKind.INVALID_PORT_RANGE
        )
    }
}

fun normalizePrimaryHost(rawHost: String): String {
    val trimmed = rawHost.trim()
    if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length > 2) {
        val inner = trimmed.substring(1, trimmed.length - 1)
        if (inner.contains(':')) return inner
    }
    return trimmed
}

fun moveFallbackHost(entries: List<String>, index: Int, delta: Int): List<String> {
    val target = index + delta
    if (index !in entries.indices || target !in entries.indices || index == target) return entries
    return entries.toMutableList().apply {
        val item = removeAt(index)
        add(target, item)
    }
}

fun isDuplicateFallbackEntry(
    rawEntry: String,
    primaryHost: String,
    primaryPort: Int,
    previousEntries: List<String>
): Boolean {
    val parsed = parseEndpointSpec(rawEntry) as? EndpointParseResult.Valid
    return if (parsed == null) {
        false
    } else {
        val candidate = parsed.resolve(primaryPort)
        val key = candidate.host.lowercase() to candidate.port
        val cleanPrimary = normalizePrimaryHost(primaryHost)
        val matchesPrimary = cleanPrimary.isNotEmpty() && (cleanPrimary.lowercase() to primaryPort) == key
        matchesPrimary || previousEntries.any { prevRaw ->
            val prevResolved = (parseEndpointSpec(prevRaw) as? EndpointParseResult.Valid)?.resolve(primaryPort)
            prevResolved != null && (prevResolved.host.lowercase() to prevResolved.port) == key
        }
    }
}

fun normalizeSavedFallbackHosts(entries: List<String>): List<String> = entries.mapNotNull { raw ->
    (parseEndpointSpec(raw) as? EndpointParseResult.Valid)?.normalizedSpec()
}
