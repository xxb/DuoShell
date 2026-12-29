/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

/**
 * Background SSH keep-alive and wake-lock policy options.
 *
 * Note: Android 15+ caps `dataSync` foreground services at ~6 hours cumulative runtime per 24h,
 * so even [LONG_KEEPALIVE] is bounded and relies on wake auto-reconnect when the OS terminates
 * background sockets or foreground services.
 */
enum class SshBackgroundKeepAlivePolicy {
    BALANCED,
    POWER_SAVER,
    LONG_KEEPALIVE
}

data class SshKeepAliveConfig(
    val policy: SshBackgroundKeepAlivePolicy = SshBackgroundKeepAlivePolicy.BALANCED,
    val longKeepAliveTimeoutMs: Long = DEFAULT_LONG_KEEPALIVE_TIMEOUT_MS
)

data class SshLifecycleKeepAlivePlan(
    val shouldRunService: Boolean,
    val wakeLockTimeoutMs: Long,
    val serverAliveIntervalMs: Int,
    val serverAliveCountMax: Int,
    val notificationLabel: String
)

const val FOREGROUND_SERVER_ALIVE_INTERVAL_MS = 15_000
const val FOREGROUND_SERVER_ALIVE_COUNT_MAX = 4

const val BALANCED_BG_SERVER_ALIVE_INTERVAL_MS = 60_000
const val BALANCED_BG_SERVER_ALIVE_COUNT_MAX = 4
const val BALANCED_BG_WAKE_LOCK_TIMEOUT_MS = 3 * 60 * 1000L

const val POWER_SAVER_BG_SERVER_ALIVE_INTERVAL_MS = 0
const val POWER_SAVER_BG_SERVER_ALIVE_COUNT_MAX = 1

const val LONG_KEEPALIVE_BG_SERVER_ALIVE_INTERVAL_MS = 30_000
const val LONG_KEEPALIVE_BG_SERVER_ALIVE_COUNT_MAX = 4

const val DEFAULT_LONG_KEEPALIVE_TIMEOUT_MS = 60 * 60 * 1000L
const val MIN_LONG_KEEPALIVE_TIMEOUT_MS = 30 * 60 * 1000L
const val MAX_LONG_KEEPALIVE_TIMEOUT_MS = 4 * 60 * 60 * 1000L

fun sanitizeLongKeepAliveTimeoutMs(timeoutMs: Long): Long = if (timeoutMs <= 0L) {
    DEFAULT_LONG_KEEPALIVE_TIMEOUT_MS
} else {
    timeoutMs.coerceIn(MIN_LONG_KEEPALIVE_TIMEOUT_MS, MAX_LONG_KEEPALIVE_TIMEOUT_MS)
}

fun longKeepAliveMinutesToTimeoutMs(minutes: Int): Long = sanitizeLongKeepAliveTimeoutMs(minutes.toLong() * 60_000L)

fun resolveSshLifecycleKeepAlivePlan(
    inForeground: Boolean,
    activeRemoteCount: Int,
    config: SshKeepAliveConfig
): SshLifecycleKeepAlivePlan {
    if (inForeground) {
        return SshLifecycleKeepAlivePlan(
            shouldRunService = false,
            wakeLockTimeoutMs = 0L,
            serverAliveIntervalMs = FOREGROUND_SERVER_ALIVE_INTERVAL_MS,
            serverAliveCountMax = FOREGROUND_SERVER_ALIVE_COUNT_MAX,
            notificationLabel = "Foreground"
        )
    }

    val hasActiveRemote = activeRemoteCount > 0
    return when (config.policy) {
        SshBackgroundKeepAlivePolicy.BALANCED -> SshLifecycleKeepAlivePlan(
            shouldRunService = hasActiveRemote,
            wakeLockTimeoutMs = if (hasActiveRemote) BALANCED_BG_WAKE_LOCK_TIMEOUT_MS else 0L,
            serverAliveIntervalMs = BALANCED_BG_SERVER_ALIVE_INTERVAL_MS,
            serverAliveCountMax = BALANCED_BG_SERVER_ALIVE_COUNT_MAX,
            notificationLabel = "Balanced background keep-alive"
        )
        SshBackgroundKeepAlivePolicy.POWER_SAVER -> SshLifecycleKeepAlivePlan(
            shouldRunService = false,
            wakeLockTimeoutMs = 0L,
            serverAliveIntervalMs = POWER_SAVER_BG_SERVER_ALIVE_INTERVAL_MS,
            serverAliveCountMax = POWER_SAVER_BG_SERVER_ALIVE_COUNT_MAX,
            notificationLabel = "Power saver (reconnect on wake)"
        )
        SshBackgroundKeepAlivePolicy.LONG_KEEPALIVE -> {
            val boundedTimeoutMs = sanitizeLongKeepAliveTimeoutMs(config.longKeepAliveTimeoutMs)
            val minutes = boundedTimeoutMs / 60_000L
            SshLifecycleKeepAlivePlan(
                shouldRunService = hasActiveRemote,
                wakeLockTimeoutMs = if (hasActiveRemote) boundedTimeoutMs else 0L,
                serverAliveIntervalMs = LONG_KEEPALIVE_BG_SERVER_ALIVE_INTERVAL_MS,
                serverAliveCountMax = LONG_KEEPALIVE_BG_SERVER_ALIVE_COUNT_MAX,
                notificationLabel = "Long keep-alive (${minutes}m cap)"
            )
        }
    }
}
