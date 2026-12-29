/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

data class SshCliRequest(
    val host: String,
    val port: Int = 22,
    val username: String? = null,
    val remoteCommand: String = "",
    val identityFiles: List<String> = emptyList(),
    val configPath: String? = null,
    val hasExplicitPort: Boolean = false
) {
    val identityPath: String?
        get() = identityFiles.firstOrNull()
}

sealed interface SshCliParseResult {
    data class Success(val request: SshCliRequest) : SshCliParseResult
    data class Error(val usageMessage: String) : SshCliParseResult
}

/**
 * Parses OpenSSH-style `ssh` command invocations typed directly into the local DuoShell prompt:
 * e.g. `ssh user@192.0.2.10`, `ssh -p 2222 -i ~/.ssh/id_ed25519 user@example.com`,
 * `ssh -F ~/.ssh/my_config host -l admin tmux attach`.
 */
object SshCliParser {

    private val FLAGS_WITH_ARG = setOf("-l", "-p", "-o", "-i", "-J", "-F", "-b", "-c", "-D", "-L", "-R", "-W")
    private const val USAGE_ERROR = "usage: ssh [-p port] [-l user] [user@]hostname [command]"
    private const val MAX_PORT = 65535

    private class CliParseState {
        var port: Int? = null
        var explicitUser: String? = null
        var destination: String? = null
        var configPath: String? = null
        var errorMessage: String? = null
        val identityFiles = mutableListOf<String>()
        val remoteCmdTokens = mutableListOf<String>()
    }

    fun parse(commandLine: String): SshCliParseResult {
        val tokens = tokenizeShellWords(commandLine.trim())
        if (tokens.size <= 1 || tokens[0] != "ssh") {
            return SshCliParseResult.Error(USAGE_ERROR)
        }

        val state = CliParseState()
        var i = 1
        while (i < tokens.size && state.errorMessage == null) {
            i = stepToken(tokens, i, state)
        }
        state.errorMessage?.let { return SshCliParseResult.Error(it) }
        return buildSuccessOrError(state)
    }

    private fun stepToken(tokens: List<String>, index: Int, state: CliParseState): Int {
        val tok = tokens[index]
        if (state.destination != null) {
            if (state.remoteCmdTokens.isEmpty()) {
                val consumed = tryConsumeValueFlag(tokens, index, state, includeGenericArgFlags = false)
                if (consumed != null) return consumed
            }
            state.remoteCmdTokens.add(tok)
            return index + 1
        }
        if (tok == "--") {
            val next = tokens.getOrNull(index + 1)
            if (next == null) {
                state.errorMessage = USAGE_ERROR
                return tokens.size
            }
            state.destination = next
            return index + 2
        }
        val consumed = tryConsumeValueFlag(tokens, index, state, includeGenericArgFlags = true)
        if (consumed != null) return consumed
        if (tok.startsWith("-")) {
            return index + 1
        }
        state.destination = tok
        return index + 1
    }

    private fun tryConsumeValueFlag(
        tokens: List<String>,
        index: Int,
        state: CliParseState,
        includeGenericArgFlags: Boolean
    ): Int? {
        val tok = tokens[index]
        if (!tok.startsWith("-") || tok.length < 2) return null
        return when (tok.substring(0, 2)) {
            "-p" -> consumePortFlag(tokens, index, state)
            "-l" -> consumeUserFlag(tokens, index, state)
            "-i" -> consumeIdentityFlag(tokens, index, state)
            "-F" -> consumeConfigFlag(tokens, index, state)
            else -> consumeGenericArgFlag(tokens, index, state, includeGenericArgFlags)
        }
    }

    private fun consumeGenericArgFlag(
        tokens: List<String>,
        index: Int,
        state: CliParseState,
        includeGenericArgFlags: Boolean
    ): Int? {
        if (!includeGenericArgFlags) return null
        val tok = tokens[index]
        if (tok in FLAGS_WITH_ARG) {
            if (index + 1 >= tokens.size) {
                state.errorMessage = "ssh: option requires an argument -- ${tok.removePrefix("-")}"
                return tokens.size
            }
            return index + 2
        }
        return if (hasAttachedArgFlagPrefix(tok)) index + 1 else null
    }

    private fun consumePortFlag(tokens: List<String>, index: Int, state: CliParseState): Int? {
        val tok = tokens[index]
        val (portRaw, nextIndex) = if (tok == "-p") {
            val next = tokens.getOrNull(index + 1)
            if (next == null) {
                state.errorMessage = "ssh: option requires an argument -- p"
                return tokens.size
            }
            next to (index + 2)
        } else {
            tok.substring(2) to (index + 1)
        }
        val parsed = portRaw.toIntOrNull()?.takeIf { it in 1..MAX_PORT }
        if (parsed == null) {
            if (state.destination != null && tok != "-p") return null
            state.errorMessage = "ssh: Bad port '$portRaw'"
            return tokens.size
        }
        state.port = parsed
        return nextIndex
    }

    private fun consumeUserFlag(tokens: List<String>, index: Int, state: CliParseState): Int {
        val tok = tokens[index]
        if (tok == "-l") {
            val next = tokens.getOrNull(index + 1)
            if (next == null) {
                state.errorMessage = "ssh: option requires an argument -- l"
                return tokens.size
            }
            state.explicitUser = next
            return index + 2
        }
        state.explicitUser = tok.substring(2)
        return index + 1
    }

    private fun consumeIdentityFlag(tokens: List<String>, index: Int, state: CliParseState): Int {
        val tok = tokens[index]
        val (path, nextIndex) = extractFlagValue(tokens, index, tok, 'i', state) ?: return tokens.size
        state.identityFiles.add(path)
        return nextIndex
    }

    private fun consumeConfigFlag(tokens: List<String>, index: Int, state: CliParseState): Int {
        val tok = tokens[index]
        val (path, nextIndex) = extractFlagValue(tokens, index, tok, 'F', state) ?: return tokens.size
        state.configPath = path
        return nextIndex
    }

    private fun extractFlagValue(
        tokens: List<String>,
        index: Int,
        tok: String,
        flagChar: Char,
        state: CliParseState
    ): Pair<String, Int>? {
        val raw = if (tok.length == 2) tokens.getOrNull(index + 1) else tok.substring(2)
        if (raw.isNullOrBlank()) {
            state.errorMessage = "ssh: option requires an argument -- $flagChar"
            return null
        }
        val nextIndex = if (tok.length == 2) index + 2 else index + 1
        return raw to nextIndex
    }

    private fun hasAttachedArgFlagPrefix(tok: String): Boolean =
        tok.length > 2 && tok.startsWith("-") && FLAGS_WITH_ARG.any { flag -> tok.startsWith(flag) }

    private fun buildSuccessOrError(state: CliParseState): SshCliParseResult {
        val rawDest = state.destination ?: return SshCliParseResult.Error(USAGE_ERROR)
        val strippedScheme = rawDest.removePrefix("ssh://").trimEnd('/')
        val atIdx = strippedScheme.lastIndexOf('@')
        val userPart = if (atIdx > 0) strippedScheme.substring(0, atIdx) else null
        val hostPortPart = if (atIdx >= 0) strippedScheme.substring(atIdx + 1) else strippedScheme

        if (hostPortPart.isBlank()) {
            return SshCliParseResult.Error("ssh: Missing hostname in '$rawDest'")
        }

        val (parsedHost, parsedPort) = splitHostAndPort(hostPortPart)
            ?: return SshCliParseResult.Error("ssh: Invalid host or port in '$hostPortPart'")

        val finalUser = state.explicitUser ?: userPart
        val hasExplicitPort = state.port != null || parsedPort != null
        val finalPort = state.port ?: parsedPort ?: 22

        return SshCliParseResult.Success(
            SshCliRequest(
                host = parsedHost,
                port = finalPort,
                username = finalUser?.takeIf { it.isNotBlank() },
                remoteCommand = state.remoteCmdTokens.joinToString(" "),
                identityFiles = state.identityFiles.toList(),
                configPath = state.configPath,
                hasExplicitPort = hasExplicitPort
            )
        )
    }

    private fun splitHostAndPort(hostPort: String): Pair<String, Int?>? {
        if (hostPort.startsWith("[")) {
            val closeBracket = hostPort.indexOf(']')
            if (closeBracket <= 1) return null
            val ipv6 = hostPort.substring(1, closeBracket)
            val rest = hostPort.substring(closeBracket + 1)
            if (rest.isEmpty()) return ipv6 to null
            if (!rest.startsWith(":")) return null
            val p = rest.substring(1).toIntOrNull()?.takeIf { it in 1..MAX_PORT } ?: return null
            return ipv6 to p
        }
        val firstColon = hostPort.indexOf(':')
        val lastColon = hostPort.lastIndexOf(':')
        if (firstColon > 0 && firstColon == lastColon) {
            val host = hostPort.substring(0, firstColon)
            val p = hostPort.substring(firstColon + 1).toIntOrNull()?.takeIf { it in 1..MAX_PORT } ?: return null
            return host to p
        }
        return hostPort to null
    }

    fun tokenizeShellWords(input: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inSingle = false
        var inDouble = false
        var tokenStarted = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c == '\\' && !inSingle && i + 1 < input.length -> {
                    val next = input[i + 1]
                    if (!inDouble || next == '"' || next == '\\' || next == '$' || next == '`') {
                        cur.append(next)
                        tokenStarted = true
                        i += 2
                        continue
                    } else {
                        cur.append(c)
                        tokenStarted = true
                    }
                }
                c == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    tokenStarted = true
                }
                c == '"' && !inSingle -> {
                    inDouble = !inDouble
                    tokenStarted = true
                }
                c.isWhitespace() && !inSingle && !inDouble -> {
                    if (tokenStarted) {
                        out.add(cur.toString())
                        cur.clear()
                        tokenStarted = false
                    }
                }
                else -> {
                    cur.append(c)
                    tokenStarted = true
                }
            }
            i++
        }
        if (tokenStarted) out.add(cur.toString())
        return out
    }
}
