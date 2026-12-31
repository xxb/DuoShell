/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

/** Default stdout cap for bounded out-of-band SSH exec commands. */
const val DEFAULT_OUT_OF_BAND_OUTPUT_BYTES = 32 * 1024

/** Hard stdout ceiling for bounded out-of-band SSH exec commands (1 MiB). */
const val MAX_OUT_OF_BAND_OUTPUT_BYTES = 1024 * 1024

/** Cross-platform timeout exception raised by out-of-band SSH subchannels. */
class OutOfBandTimeoutException(
    message: String? = null,
    cause: Throwable? = null
) : RuntimeException(message, cause)

/** Returns true when [error] represents a timeout across Android JVM and Kotlin/Native iOS. */
expect fun isOutOfBandTimeoutError(error: Throwable): Boolean
