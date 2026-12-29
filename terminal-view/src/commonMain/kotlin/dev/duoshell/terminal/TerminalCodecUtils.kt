/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

/** Pure-Kotlin equivalent of `Character.isValidCodePoint(cp)`. */
internal fun isValidUnicodeCodePoint(codePoint: Int): Boolean = codePoint in 0..0x10FFFF

/** Pure-Kotlin equivalent of `Character.charCount(cp)`. */
internal fun unicodeCharCount(codePoint: Int): Int = if (codePoint > 0xFFFF) 2 else 1

/** Pure-Kotlin equivalent of `StringBuilder.appendCodePoint(cp)`. */
@Suppress("MagicNumber")
internal fun StringBuilder.appendUnicodeCodePoint(codePoint: Int): StringBuilder {
    val safeCp = if (isValidUnicodeCodePoint(codePoint) && codePoint !in 0xD800..0xDFFF) codePoint else 0xFFFD
    if (safeCp <= 0xFFFF) {
        append(safeCp.toChar())
    } else {
        val u = safeCp - 0x10000
        append((0xD800 + (u ushr 10)).toChar())
        append((0xDC00 + (u and 0x3FF)).toChar())
    }
    return this
}

/**
 * Pure-Kotlin RFC 4648 Base64 decoder matching `java.util.Base64.getDecoder()` parity:
 * accepts both padded and unpadded Base64 (commonly emitted by CLI tools in OSC 52 / OSC 1337),
 * and rejects invalid alphabet characters, `length % 4 == 1`, and malformed padding.
 */
@Suppress("MagicNumber", "ReturnCount")
internal fun decodeBase64Strict(cleaned: String): ByteArray? {
    if (cleaned.isEmpty()) return ByteArray(0)
    val rem = cleaned.length % 4
    if (rem == 1) return null
    val hasPad = '=' in cleaned
    if (hasPad && rem != 0) return null

    val fullQuads = cleaned.length / 4
    val out = ByteArray(fullQuads * 3 + if (rem > 0) rem - 1 else 0)
    var outIdx = 0
    var i = 0
    while (i + 4 <= cleaned.length) {
        val written = if (i + 4 < cleaned.length) {
            decodeFullBase64Quad(cleaned, i, out, outIdx)
        } else {
            decodeFinalBase64Quad(cleaned, i, out, outIdx)
        }
        if (written < 0) return null
        outIdx += written
        i += 4
    }
    if (rem > 0) {
        val written = decodeUnpaddedTail(cleaned, i, rem, out, outIdx)
        if (written < 0) return null
        outIdx += written
    }
    return if (outIdx == out.size) out else out.copyOf(outIdx)
}

@Suppress("MagicNumber", "ReturnCount")
private fun decodeFullBase64Quad(cleaned: String, index: Int, out: ByteArray, outIdx: Int): Int {
    val c0 = base64DecodeChar(cleaned[index])
    val c1 = base64DecodeChar(cleaned[index + 1])
    val c2 = base64DecodeChar(cleaned[index + 2])
    val c3 = base64DecodeChar(cleaned[index + 3])
    if ((c0 or c1 or c2 or c3) < 0) return -1
    val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
    out[outIdx] = ((triple ushr 16) and 0xFF).toByte()
    out[outIdx + 1] = ((triple ushr 8) and 0xFF).toByte()
    out[outIdx + 2] = (triple and 0xFF).toByte()
    return 3
}

@Suppress("MagicNumber", "ReturnCount")
private fun decodeFinalBase64Quad(cleaned: String, index: Int, out: ByteArray, outIdx: Int): Int {
    val ch2 = cleaned[index + 2]
    val ch3 = cleaned[index + 3]
    if (ch2 != '=' && ch3 != '=') return decodeFullBase64Quad(cleaned, index, out, outIdx)
    if (ch2 == '=' && ch3 != '=') return -1
    val c0 = base64DecodeChar(cleaned[index])
    val c1 = base64DecodeChar(cleaned[index + 1])
    if ((c0 or c1) < 0) return -1
    if (ch2 == '=') {
        out[outIdx] = (((c0 shl 2) or (c1 ushr 4)) and 0xFF).toByte()
        return 1
    }
    val c2 = base64DecodeChar(ch2)
    if (c2 < 0) return -1
    val pair = (c0 shl 12) or (c1 shl 6) or c2
    out[outIdx] = ((pair ushr 10) and 0xFF).toByte()
    out[outIdx + 1] = ((pair ushr 2) and 0xFF).toByte()
    return 2
}

@Suppress("MagicNumber", "ReturnCount")
private fun decodeUnpaddedTail(cleaned: String, index: Int, rem: Int, out: ByteArray, outIdx: Int): Int {
    val c0 = base64DecodeChar(cleaned[index])
    val c1 = base64DecodeChar(cleaned[index + 1])
    if ((c0 or c1) < 0) return -1
    if (rem == 2) {
        out[outIdx] = (((c0 shl 2) or (c1 ushr 4)) and 0xFF).toByte()
        return 1
    }
    val c2 = base64DecodeChar(cleaned[index + 2])
    if (c2 < 0) return -1
    val pair = (c0 shl 12) or (c1 shl 6) or c2
    out[outIdx] = ((pair ushr 10) and 0xFF).toByte()
    out[outIdx + 1] = ((pair ushr 2) and 0xFF).toByte()
    return 2
}

@Suppress("MagicNumber")
private fun base64DecodeChar(ch: Char): Int = when (ch) {
    in 'A'..'Z' -> ch.code - 'A'.code
    in 'a'..'z' -> ch.code - 'a'.code + 26
    in '0'..'9' -> ch.code - '0'.code + 52
    '+' -> 62
    '/' -> 63
    else -> -1
}

/**
 * Strictly decodes UTF-8 [bytes], returning `null` on malformed/overlong/surrogate sequences.
 */
internal fun decodeUtf8StrictOrNull(bytes: ByteArray): String? =
    runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
