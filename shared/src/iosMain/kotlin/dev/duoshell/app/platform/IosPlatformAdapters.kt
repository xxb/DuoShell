/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.platform

import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIDevice

internal actual class SharedLock {
    private val nativeLock = NSRecursiveLock()

    actual fun lock() {
        nativeLock.lock()
    }

    actual fun unlock() {
        nativeLock.unlock()
    }
}

actual fun randomUuidString(): String = NSUUID().UUIDString()

/**
 * Apple/iOS [NSUserDefaults]-backed implementation of [SettingsKeyValueStore].
 */
class NSUserDefaultsSettingsStore(
    private val userDefaults: NSUserDefaults = NSUserDefaults.standardUserDefaults
) : SettingsKeyValueStore {
    override fun getString(key: String): String? = userDefaults.stringForKey(key)

    override fun putString(key: String, value: String) {
        userDefaults.setObject(value, forKey = key)
    }
}

private val cachedIosHostFingerprint: HostDeviceFingerprint by lazy {
    val device = UIDevice.currentDevice
    HostDeviceFingerprint(
        manufacturer = "Apple",
        brand = "Apple",
        model = device.model,
        device = device.systemName,
        hardware = device.systemName,
        product = device.systemVersion
    )
}

actual fun currentHostDeviceFingerprint(): HostDeviceFingerprint = cachedIosHostFingerprint
