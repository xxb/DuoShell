/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

enum class ConnectionState {
    SANDBOX,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    ERROR
}

enum class DisconnectReason {
    NONE,
    USER_EOF_EXIT,
    ABNORMAL_DROP,
    MANUAL_DISCONNECT
}

enum class EndpointErrorKind {
    EMPTY,
    WHITESPACE,
    CONTAINS_USER,
    INVALID_HOST_CHARS,
    IPV6_BRACKET_FORMAT,
    IPV6_INVALID_INNER,
    IPV6_PORT_FORMAT,
    INVALID_PORT_RANGE,
    IPV6_BRACKET_POSITION,
    EMPTY_HOST,
    MISSING_PORT_AFTER_COLON,
    GENERIC
}

enum class RemoteDownloadErrorKind {
    NOT_CONNECTED,
    INVALID_PATH,
    FILE_NOT_FOUND,
    PERMISSION_DENIED,
    NOT_REGULAR_FILE,
    SFTP_UNAVAILABLE,
    FILE_TOO_LARGE,
    TIMEOUT,
    WRITE_FAILED,
    TRANSFER_FAILED
}
