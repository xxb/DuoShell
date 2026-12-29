/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

fun OpenSshConfigParser.parseFromStore(
    store: EncryptedSshStore,
    configPath: String = EncryptedSshStore.DEFAULT_CONFIG_PATH
): OpenSshConfigDocument = parseFromReader(
    configPath = configPath,
    readBytesOrNull = { path, consumer -> store.useBytesOrNull(path, consumer) != null },
    entryPathLister = { store.listEntries().map { it.logicalPath } }
)
