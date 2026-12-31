/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ssh

import java.util.concurrent.TimeoutException

actual fun isOutOfBandTimeoutError(error: Throwable): Boolean =
    error is OutOfBandTimeoutException || error is TimeoutException
