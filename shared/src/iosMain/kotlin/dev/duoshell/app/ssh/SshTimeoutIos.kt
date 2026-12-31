/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

actual fun isOutOfBandTimeoutError(error: Throwable): Boolean = error is OutOfBandTimeoutException
