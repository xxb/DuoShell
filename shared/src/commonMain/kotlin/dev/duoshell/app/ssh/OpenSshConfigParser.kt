/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

data class ResolvedSshHostConfig(
    val queryHost: String,
    val hostName: String? = null,
    val user: String? = null,
    val port: Int? = null,
    val identityFiles: List<String> = emptyList(),
    val proxyJump: String? = null,
    val proxyCommand: String? = null,
    val hasUnsupportedJumpOptions: Boolean = false
) {
    val primaryIdentityFile: String?
        get() = identityFiles.firstOrNull()

    fun effectiveHost(): String = hostName?.takeIf { it.isNotBlank() } ?: queryHost
}

data class ImportableSshHostEntry(
    val alias: String,
    val hostName: String,
    val user: String? = null,
    val port: Int = 22,
    val identityFiles: List<String> = emptyList(),
    val proxyJump: String? = null,
    val proxyCommand: String? = null,
    val hasUnsupportedJumpOptions: Boolean = false
) {
    val primaryIdentityFile: String?
        get() = identityFiles.firstOrNull()
}

internal data class SshConfigDirective(
    val key: String,
    val value: String
)

internal data class SshConfigSection(
    val hostPatterns: List<String>,
    val isImplicitGlobal: Boolean,
    val enclosingConditions: List<List<String>> = emptyList(),
    val directives: MutableList<SshConfigDirective> = mutableListOf()
) {
    fun matches(alias: String): Boolean {
        if (!enclosingConditions.all { matchesHostPatterns(alias, it) }) return false
        return isImplicitGlobal || matchesHostPatterns(alias, hostPatterns)
    }
}

class OpenSshConfigDocument internal constructor(
    private val sections: List<SshConfigSection>
) {
    val isEmpty: Boolean
        get() = sections.isEmpty() || sections.all { it.directives.isEmpty() }

    val sectionCount: Int
        get() = sections.size

    fun resolve(alias: String): ResolvedSshHostConfig {
        val trimmedAlias = alias.trim()
        if (trimmedAlias.isEmpty()) return ResolvedSshHostConfig(queryHost = alias)

        val acc = ResolveAccumulator()
        for (section in sections) {
            if (section.matches(trimmedAlias)) {
                acc.applySection(trimmedAlias, section.directives)
            }
        }
        return acc.build(trimmedAlias)
    }

    fun listImportableHostEntries(): List<ImportableSshHostEntry> {
        val seenAliases = linkedSetOf<String>()
        for (section in sections) {
            if (section.isImplicitGlobal) continue
            for (pattern in section.hostPatterns) {
                if (isConcreteHostAlias(pattern) && section.matches(pattern)) {
                    seenAliases.add(pattern)
                }
            }
        }
        return seenAliases.map { alias ->
            val resolved = resolve(alias)
            ImportableSshHostEntry(
                alias = alias,
                hostName = resolved.effectiveHost(),
                user = resolved.user,
                port = resolved.port ?: DEFAULT_SSH_PORT,
                identityFiles = resolved.identityFiles,
                proxyJump = resolved.proxyJump,
                proxyCommand = resolved.proxyCommand,
                hasUnsupportedJumpOptions = resolved.hasUnsupportedJumpOptions
            )
        }
    }

    private class ResolveAccumulator {
        private var hostName: String? = null
        private var user: String? = null
        private var port: Int? = null
        private val identityFiles = linkedSetOf<String>()
        private var proxyJumpRaw: String? = null
        private var proxyCommandRaw: String? = null

        fun applySection(queryHost: String, directives: List<SshConfigDirective>) {
            for (directive in directives) {
                applyDirective(queryHost, directive)
            }
        }

        private fun applyDirective(queryHost: String, directive: SshConfigDirective) {
            when (directive.key) {
                "hostname" -> if (hostName == null) {
                    hostName = expandHostNameTokens(directive.value, queryHost).takeIf { it.isNotBlank() }
                }
                "user" -> if (user == null) {
                    user = unquoteSingleToken(directive.value).takeIf { it.isNotBlank() }
                }
                "port" -> if (port == null) {
                    port = unquoteSingleToken(directive.value).toIntOrNull()?.takeIf { it in 1..MAX_SSH_PORT }
                }
                "identityfile" -> addIdentityFile(directive.value)
                "proxyjump" -> if (proxyJumpRaw == null) {
                    proxyJumpRaw = directive.value.trim().takeIf { it.isNotEmpty() }
                }
                "proxycommand" -> if (proxyCommandRaw == null) {
                    proxyCommandRaw = directive.value.trim().takeIf { it.isNotEmpty() }
                }
            }
        }

        private fun addIdentityFile(rawValue: String) {
            val unquoted = unquoteSingleToken(rawValue)
            if (unquoted.isEmpty() || unquoted.equals("none", ignoreCase = true)) return
            val normalized = normalizeSshReferencePathCommon(unquoted) ?: return
            identityFiles.add(normalized)
        }

        fun build(queryHost: String): ResolvedSshHostConfig {
            val activeJump = proxyJumpRaw?.takeUnless { it.equals("none", ignoreCase = true) }
            val activeCmd = proxyCommandRaw?.takeUnless { it.equals("none", ignoreCase = true) }
            return ResolvedSshHostConfig(
                queryHost = queryHost,
                hostName = hostName,
                user = user,
                port = port,
                identityFiles = identityFiles.toList(),
                proxyJump = activeJump,
                proxyCommand = activeCmd,
                hasUnsupportedJumpOptions = activeJump != null || activeCmd != null
            )
        }
    }

    private companion object {
        private const val DEFAULT_SSH_PORT = 22
        private const val MAX_SSH_PORT = 65535
    }
}

/**
 * In-memory OpenSSH `ssh_config` parser with strict first-match-wins evaluation,
 * vault-confined `Include` expansion, `Match` block skipping, and `ProxyJump`/`ProxyCommand` warnings.
 */
object OpenSshConfigParser {

    private const val MAX_INCLUDE_DEPTH = 8
    private const val MAX_INCLUDED_FILES = 32
    private const val ROOT_CONFIG_SENTINEL = "__root_config__"

    fun parseFromReader(
        configPath: String = "config",
        readBytesOrNull: (String, (ByteArray) -> Unit) -> Boolean,
        entryPathLister: () -> List<String> = { emptyList() }
    ): OpenSshConfigDocument {
        val normalizedConfig = normalizeSshReferencePathCommon(configPath)
            ?: return OpenSshConfigDocument(emptyList())
        val state = ParserState(
            includeStreamParser = { includedPath, consumer ->
                readBytesOrNull(includedPath) { incBytes ->
                    consumer(incBytes.decodeToString().lineSequence())
                }
            },
            entryPathLister = entryPathLister
        )
        val found = readBytesOrNull(normalizedConfig) { bytes ->
            state.parseLineSequence(
                lines = bytes.decodeToString().lineSequence(),
                frame = IncludeFrame(
                    sourceId = normalizedConfig,
                    depth = 0,
                    activeStack = emptySet(),
                    enclosingConditions = emptyList()
                )
            )
        }
        return if (found) OpenSshConfigDocument(state.sections) else OpenSshConfigDocument(emptyList())
    }

    fun parse(
        configText: String,
        includeProvider: (String) -> String? = { null },
        entryPathLister: () -> List<String> = { emptyList() }
    ): OpenSshConfigDocument {
        val state = ParserState(
            includeStreamParser = { path, consumer ->
                val content = includeProvider(path) ?: return@ParserState false
                consumer(content.lineSequence())
                true
            },
            entryPathLister = entryPathLister
        )
        state.parseLineSequence(
            lines = configText.lineSequence(),
            frame = IncludeFrame(
                sourceId = ROOT_CONFIG_SENTINEL,
                depth = 0,
                activeStack = emptySet(),
                enclosingConditions = emptyList()
            )
        )
        return OpenSshConfigDocument(state.sections)
    }

    fun parse(
        configBytes: ByteArray,
        includeProvider: (String) -> ByteArray? = { null },
        entryPathLister: () -> List<String> = { emptyList() }
    ): OpenSshConfigDocument {
        val state = ParserState(
            includeStreamParser = { path, consumer ->
                val incBytes = includeProvider(path) ?: return@ParserState false
                incBytes.decodeToString().lineSequence().let { lines ->
                    consumer(lines)
                }
                true
            },
            entryPathLister = entryPathLister
        )
        configBytes.decodeToString().lineSequence().let { lines ->
            state.parseLineSequence(
                lines = lines,
                frame = IncludeFrame(
                    sourceId = ROOT_CONFIG_SENTINEL,
                    depth = 0,
                    activeStack = emptySet(),
                    enclosingConditions = emptyList()
                )
            )
        }
        return OpenSshConfigDocument(state.sections)
    }

    private data class IncludeFrame(
        val sourceId: String,
        val depth: Int,
        val activeStack: Set<String>,
        val enclosingConditions: List<List<String>>
    )

    private class FileScope(
        val nextStack: Set<String>,
        val depth: Int,
        val enclosingConditions: List<List<String>>
    ) {
        var localHostPatterns: List<String>? = null
        var inSkippedMatchBlock: Boolean = false
        var activeSection: SshConfigSection? = null
    }

    private class ParserState(
        private val includeStreamParser: (String, (Sequence<String>) -> Unit) -> Boolean,
        private val entryPathLister: () -> List<String>
    ) {
        val sections = mutableListOf<SshConfigSection>()
        private var includedFilesCount = 0

        fun parseLineSequence(lines: Sequence<String>, frame: IncludeFrame) {
            if (frame.depth > MAX_INCLUDE_DEPTH || frame.sourceId in frame.activeStack) return
            val scope = FileScope(
                nextStack = frame.activeStack + frame.sourceId,
                depth = frame.depth,
                enclosingConditions = frame.enclosingConditions
            )
            for (rawLine in lines) {
                val directive = parseDirectiveLine(rawLine) ?: continue
                handleDirective(directive, scope)
            }
        }

        private fun handleDirective(directive: SshConfigDirective, scope: FileScope) {
            when (directive.key) {
                "host" -> {
                    scope.inSkippedMatchBlock = false
                    val patterns = tokenizeValues(directive.value)
                    scope.localHostPatterns = patterns
                    scope.activeSection = SshConfigSection(
                        hostPatterns = patterns,
                        isImplicitGlobal = false,
                        enclosingConditions = scope.enclosingConditions
                    ).also { sections.add(it) }
                }
                "match" -> {
                    scope.inSkippedMatchBlock = true
                    scope.localHostPatterns = null
                    scope.activeSection = null
                }
                "include" -> {
                    if (scope.inSkippedMatchBlock) return
                    val localPatterns = scope.localHostPatterns
                    val childConditions = if (localPatterns != null) {
                        scope.enclosingConditions + listOf(localPatterns)
                    } else {
                        scope.enclosingConditions
                    }
                    processIncludeDirective(directive.value, scope.depth, scope.nextStack, childConditions)
                    // Start a fresh trailing section for resumed parent directives while keeping
                    // localHostPatterns intact across adjacent Includes or subsequent directives.
                    scope.activeSection = null
                }
                else -> {
                    if (scope.inSkippedMatchBlock) return
                    val localPatterns = scope.localHostPatterns
                    val target = scope.activeSection ?: SshConfigSection(
                        hostPatterns = localPatterns ?: listOf("*"),
                        isImplicitGlobal = scope.enclosingConditions.isEmpty() && localPatterns == null,
                        enclosingConditions = scope.enclosingConditions
                    ).also {
                        sections.add(it)
                        scope.activeSection = it
                    }
                    target.directives.add(directive)
                }
            }
        }

        private fun processIncludeDirective(
            rawPatterns: String,
            depth: Int,
            activeStack: Set<String>,
            enclosingConditions: List<List<String>>
        ) {
            if (depth >= MAX_INCLUDE_DEPTH) return
            val tokens = tokenizeValues(rawPatterns)
            for (rawPattern in tokens) {
                val matchedPaths = resolveIncludePaths(rawPattern)
                for (path in matchedPaths) {
                    if (path in activeStack || includedFilesCount >= MAX_INCLUDED_FILES) continue
                    includeStreamParser(path) { incLines ->
                        includedFilesCount++
                        parseLineSequence(
                            lines = incLines,
                            frame = IncludeFrame(
                                sourceId = path,
                                depth = depth + 1,
                                activeStack = activeStack,
                                enclosingConditions = enclosingConditions
                            )
                        )
                    }
                }
            }
        }

        private fun resolveIncludePaths(rawPattern: String): List<String> {
            val normalized = normalizeIncludePattern(rawPattern) ?: return emptyList()
            if (!hasGlobMetaChars(normalized)) {
                return listOf(normalized)
            }
            return entryPathLister()
                .asSequence()
                .filter { matchPathGlob(normalized, it) }
                .sorted()
                .toList()
        }
    }
}

private fun stripUnquotedComment(rawLine: String): String {
    var quoteChar: Char? = null
    for (idx in rawLine.indices) {
        val ch = rawLine[idx]
        when {
            quoteChar != null -> if (ch == quoteChar) quoteChar = null
            ch == '"' || ch == '\'' -> quoteChar = ch
            ch == '#' -> return rawLine.substring(0, idx)
        }
    }
    return rawLine
}

private fun parseDirectiveLine(rawLine: String): SshConfigDirective? {
    val trimmed = stripUnquotedComment(rawLine).trim()
    if (trimmed.isEmpty()) return null

    var idx = 0
    while (idx < trimmed.length && !trimmed[idx].isWhitespace() && trimmed[idx] != '=') {
        idx++
    }
    if (idx == 0) return null
    val key = trimmed.substring(0, idx).lowercase()
    var restStart = idx
    while (restStart < trimmed.length && trimmed[restStart].isWhitespace()) {
        restStart++
    }
    if (restStart < trimmed.length && trimmed[restStart] == '=') {
        restStart++
        while (restStart < trimmed.length && trimmed[restStart].isWhitespace()) {
            restStart++
        }
    }
    val value = if (restStart < trimmed.length) trimmed.substring(restStart) else ""
    return SshConfigDirective(key = key, value = value)
}

private fun tokenizeValues(input: String): List<String> {
    val tokens = mutableListOf<String>()
    val cur = StringBuilder()
    var quoteChar: Char? = null
    var hasToken = false

    for (ch in input) {
        when {
            quoteChar != null -> {
                if (ch == quoteChar) {
                    quoteChar = null
                } else {
                    cur.append(ch)
                }
            }
            ch == '"' || ch == '\'' -> {
                quoteChar = ch
                hasToken = true
            }
            ch.isWhitespace() -> {
                if (hasToken) {
                    tokens.add(cur.toString())
                    cur.clear()
                    hasToken = false
                }
            }
            else -> {
                cur.append(ch)
                hasToken = true
            }
        }
    }
    if (hasToken) tokens.add(cur.toString())
    return tokens
}

private fun unquoteSingleToken(rawValue: String): String {
    val trimmed = rawValue.trim()
    if (trimmed.length >= 2) {
        val first = trimmed.first()
        val last = trimmed.last()
        if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
            return trimmed.substring(1, trimmed.length - 1)
        }
    }
    return trimmed
}

private fun expandHostNameTokens(rawHostName: String, queryHost: String): String {
    val value = unquoteSingleToken(rawHostName)
    if (!value.contains('%')) return value
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        val c = value[i]
        if (c == '%' && i + 1 < value.length) {
            when (value[i + 1]) {
                'h' -> out.append(queryHost)
                '%' -> out.append('%')
                else -> out.append(c).append(value[i + 1])
            }
            i += 2
        } else {
            out.append(c)
            i++
        }
    }
    return out.toString()
}

private fun matchesHostPatterns(target: String, patterns: List<String>): Boolean {
    var positiveMatch = false
    for (pattern in patterns) {
        if (pattern.startsWith("!")) {
            val negated = pattern.substring(1)
            if (negated.isNotEmpty() && matchGlob(negated, target)) {
                return false
            }
        } else if (matchGlob(pattern, target)) {
            positiveMatch = true
        }
    }
    return positiveMatch
}

private fun isConcreteHostAlias(pattern: String): Boolean {
    if (pattern.isEmpty() || pattern.startsWith("!")) return false
    return !pattern.contains('*') && !pattern.contains('?')
}

private fun hasGlobMetaChars(pattern: String): Boolean = pattern.contains('*') || pattern.contains('?')

private fun normalizeIncludePattern(rawPattern: String): String? {
    val trimmed = rawPattern.trim()
    if (trimmed.isEmpty()) return null
    val placeholderSafe = trimmed.replace('*', 'x').replace('?', 'y')
    val normalizedCheck = normalizeSshReferencePathCommon(placeholderSafe) ?: return null
    if (normalizedCheck.isEmpty()) return null

    var out = trimmed
    val prefixes = listOf("~/.ssh/", "\$HOME/.ssh/", "\${HOME}/.ssh/", ".ssh/")
    for (prefix in prefixes) {
        if (out.startsWith(prefix)) {
            out = out.removePrefix(prefix)
            break
        }
    }
    while (out.startsWith("./")) {
        out = out.removePrefix("./")
    }
    return out.takeIf { it.isNotEmpty() }
}

private fun matchPathGlob(pattern: String, candidate: String): Boolean {
    val patSegments = pattern.split('/')
    val candSegments = candidate.split('/')
    if (patSegments.size != candSegments.size) return false
    for (i in patSegments.indices) {
        if (!matchGlob(patSegments[i], candSegments[i])) return false
    }
    return true
}

internal fun matchGlob(pattern: String, text: String): Boolean {
    var pIdx = 0
    var tIdx = 0
    var starIdx = -1
    var matchIdx = 0

    while (tIdx < text.length) {
        when {
            pIdx < pattern.length && (pattern[pIdx] == '?' || pattern[pIdx] == text[tIdx]) -> {
                pIdx++
                tIdx++
            }
            pIdx < pattern.length && pattern[pIdx] == '*' -> {
                starIdx = pIdx
                matchIdx = tIdx
                pIdx++
            }
            starIdx != -1 -> {
                pIdx = starIdx + 1
                matchIdx++
                tIdx = matchIdx
            }
            else -> return false
        }
    }
    while (pIdx < pattern.length && pattern[pIdx] == '*') {
        pIdx++
    }
    return pIdx == pattern.length
}

private const val MAX_VAULT_LOGICAL_PATH_LENGTH = 512
private const val MAX_VAULT_LOGICAL_PATH_SEGMENTS = 16

@Suppress("ReturnCount")
internal fun normalizeSshReferencePathCommon(rawPath: String): String? {
    val trimmed = stripSshReferencePrefix(rawPath.trim())
    if (trimmed.isEmpty() || trimmed != trimmed.trim() || trimmed.length > MAX_VAULT_LOGICAL_PATH_LENGTH) return null
    if (trimmed.contains('\\') || trimmed.startsWith("~") || trimmed.startsWith("/")) return null
    if (trimmed.any { it.isISOControl() }) return null
    val segments = trimmed.split('/')
    if (segments.size > MAX_VAULT_LOGICAL_PATH_SEGMENTS) return null
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
    return segments.joinToString("/")
}

private fun stripSshReferencePrefix(value: String): String {
    var out = value
    val prefixes = listOf("~/.ssh/", "\$HOME/.ssh/", "\${HOME}/.ssh/", ".ssh/")
    for (prefix in prefixes) {
        if (out.startsWith(prefix)) {
            out = out.removePrefix(prefix)
            break
        }
    }
    while (out.startsWith("./")) {
        out = out.removePrefix("./")
    }
    return out
}
