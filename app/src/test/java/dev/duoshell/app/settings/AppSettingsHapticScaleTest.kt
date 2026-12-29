/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsHapticScaleTest {

    @Test
    fun `legacy V1 and V2 haptic settings migrate cleanly once to stepless 0-100 scale`() {
        // V1 disabled
        val disabledV1 = SettingsJson.decodeFromString<AppSettings>(
            """{"hapticEnabled":false,"hapticStrength":2}"""
        ).migratedHapticScaleV3()
        assertEquals(0, disabledV1.hapticStrength)
        assertFalse(disabledV1.hapticEnabled)
        assertTrue(disabledV1.hapticScaleV2Migrated)
        assertTrue(disabledV1.hapticScaleV3Migrated)

        // V1 1..3 discrete levels
        val lightV1 = SettingsJson.decodeFromString<AppSettings>("""{"hapticEnabled":true,"hapticStrength":1}""")
            .migratedHapticScaleV3()
        assertEquals(35, lightV1.hapticStrength)
        assertTrue(lightV1.hapticEnabled)
        assertTrue(lightV1.hapticScaleV3Migrated)

        val mediumV1 = SettingsJson.decodeFromString<AppSettings>("""{"hapticEnabled":true,"hapticStrength":2}""")
            .migratedHapticScaleV3()
        assertEquals(55, mediumV1.hapticStrength)
        assertTrue(mediumV1.hapticEnabled)

        val strongV1 = SettingsJson.decodeFromString<AppSettings>("""{"hapticEnabled":true,"hapticStrength":3}""")
            .migratedHapticScaleV3()
        assertEquals(100, strongV1.hapticStrength)
        assertTrue(strongV1.hapticEnabled)

        // V1 JSON omitting hapticStrength keeps default 50% instead of jumping to 100%
        val omittedStrengthV1 = SettingsJson.decodeFromString<AppSettings>("""{"hapticEnabled":true}""")
            .migratedHapticScaleV3()
        assertEquals(50, omittedStrengthV1.hapticStrength)
        assertTrue(omittedStrengthV1.hapticEnabled)

        // V2 0..5 stepped levels migrate cleanly
        val v2Expectations = mapOf(1 to 15, 2 to 35, 3 to 55, 4 to 78, 5 to 100)
        for ((v2Level, expectedPercent) in v2Expectations) {
            val v2 = SettingsJson.decodeFromString<AppSettings>(
                """{"hapticEnabled":true,"hapticStrength":$v2Level,"hapticScaleV2Migrated":true}"""
            ).migratedHapticScaleV3()
            assertEquals(expectedPercent, v2.hapticStrength)
            assertTrue(v2.hapticEnabled)
            assertTrue(v2.hapticScaleV3Migrated)
        }
        val disabledV2 = SettingsJson.decodeFromString<AppSettings>(
            """{"hapticEnabled":false,"hapticStrength":0,"hapticScaleV2Migrated":true}"""
        ).migratedHapticScaleV3()
        assertEquals(0, disabledV2.hapticStrength)
        assertFalse(disabledV2.hapticEnabled)
        assertTrue(disabledV2.hapticScaleV3Migrated)

        // Fresh defaults and V3 user choices are strictly idempotent
        val defaults = AppSettings.freshDefaults()
        assertEquals(50, defaults.hapticStrength)
        assertTrue(defaults.hapticEnabled)
        assertTrue(defaults.hapticScaleV3Migrated)

        for (chosen in listOf(1, 2, 3, 5, 15, 42, 100)) {
            val v3User = defaults.copy(hapticStrength = chosen, hapticEnabled = true)
            val afterReload = v3User.migratedHapticScaleV3()
            assertEquals(chosen, afterReload.hapticStrength)
            assertTrue(afterReload.hapticEnabled)
        }
    }

    @Test
    fun `quick toggle preserves custom haptic strength across disable, reload, and re-enable`() {
        val prefs = inMemoryPrefs(
            """{"hapticEnabled":true,"hapticStrength":78,"hapticScaleV3Migrated":true}"""
        )

        val repo1 = AppSettingsRepository(prefs = prefs, isEinkDevice = false)
        assertTrue(repo1.settings.value.hapticEnabled)
        assertEquals(78, repo1.settings.value.hapticStrength)
        assertEquals(78, repo1.settings.value.lastActiveHapticStrength)

        repo1.update { it.copy(hapticEnabled = false) }
        assertFalse(repo1.settings.value.hapticEnabled)
        assertEquals(0, repo1.settings.value.hapticStrength)
        assertEquals(78, repo1.settings.value.lastActiveHapticStrength)

        val repo2 = AppSettingsRepository(prefs = prefs, isEinkDevice = false)
        assertFalse(repo2.settings.value.hapticEnabled)
        assertEquals(0, repo2.settings.value.hapticStrength)
        assertEquals(78, repo2.settings.value.lastActiveHapticStrength)

        repo2.update { it.copy(hapticEnabled = true) }
        assertTrue(repo2.settings.value.hapticEnabled)
        assertEquals(78, repo2.settings.value.hapticStrength)
        assertEquals(78, repo2.settings.value.lastActiveHapticStrength)

        repo2.update { it.copy(hapticStrength = 35, hapticEnabled = true) }
        repo2.update { it.copy(hapticStrength = 0, hapticEnabled = false) }

        val repo3 = AppSettingsRepository(prefs = prefs, isEinkDevice = false)
        assertFalse(repo3.settings.value.hapticEnabled)
        assertEquals(0, repo3.settings.value.hapticStrength)
        assertEquals(35, repo3.settings.value.lastActiveHapticStrength)
    }

    private fun inMemoryPrefs(initialJson: String? = null): SharedPreferences {
        val store = mutableMapOf<String, Any?>()
        if (initialJson != null) {
            store["settings_json"] = initialJson
        }
        lateinit var editor: SharedPreferences.Editor
        editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)
        ) { _, method, args ->
            when (method.name) {
                "putString" -> {
                    store[args[0] as String] = args[1] as String?
                    editor
                }
                "remove" -> {
                    store.remove(args[0] as String)
                    editor
                }
                "clear" -> {
                    store.clear()
                    editor
                }
                "commit" -> true
                "apply" -> Unit
                else -> editor
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getString" -> (store[args[0] as String] as? String) ?: (args[1] as? String)
                "contains" -> store.containsKey(args[0] as String)
                "edit" -> editor
                else -> null
            }
        } as SharedPreferences
    }
}
