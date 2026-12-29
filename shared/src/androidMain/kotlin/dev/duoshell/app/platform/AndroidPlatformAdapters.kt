/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.platform

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock

internal actual class SharedLock {
    private val delegate = ReentrantLock()

    actual fun lock() {
        delegate.lock()
    }

    actual fun unlock() {
        delegate.unlock()
    }
}

actual fun randomUuidString(): String = UUID.randomUUID().toString()

/**
 * Android [SharedPreferences] implementation of [SettingsKeyValueStore].
 */
class SharedPreferencesSettingsStore(
    private val prefs: SharedPreferences
) : SettingsKeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/**
 * Adapts Android [Context.getAssets] to [DeckAssetTextReader].
 */
fun Context.asDeckAssetTextReader(): DeckAssetTextReader = DeckAssetTextReader { assetPath ->
    assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
}

private val cachedHostDeviceFingerprint: HostDeviceFingerprint by lazy(LazyThreadSafetyMode.PUBLICATION) {
    HostDeviceFingerprint(
        manufacturer = Build.MANUFACTURER.orEmpty(),
        brand = Build.BRAND.orEmpty(),
        model = Build.MODEL.orEmpty(),
        device = Build.DEVICE.orEmpty(),
        hardware = Build.HARDWARE.orEmpty(),
        product = Build.PRODUCT.orEmpty()
    )
}

/**
 * Reads the current Android device identity fields as a cached [HostDeviceFingerprint].
 */
actual fun currentHostDeviceFingerprint(): HostDeviceFingerprint = cachedHostDeviceFingerprint
