/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import dev.duoime.core.engine.InputSink
import dev.duoime.core.layout.KeyCodes
import dev.duoime.core.model.ChineseScheme
import dev.duoime.core.model.InputMode
import dev.duoime.core.model.KeyAction
import dev.duoime.core.model.SinkCapabilities
import dev.duoime.embed.KeyboardController
import dev.duoime.embed.KeyboardControllerConfig
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.engine.lite.LiteInputEngine
import dev.duoime.runtime.DuoImePostureKeys
import dev.duoime.runtime.PostureSchemeCoordinator
import dev.duoime.runtime.settings.DuoImeSettings
import dev.duoime.runtime.settings.DuoImeSettingsStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntegratedPostureCoordinatorTest {

    private class FakeDuoImeSettingsStore(initial: DuoImeSettings = DuoImeSettings()) : DuoImeSettingsStore {
        private var current = initial
        private val observers = LinkedHashSet<(DuoImeSettings) -> Unit>()

        override fun load(): DuoImeSettings = current

        override fun save(settings: DuoImeSettings) {
            current = settings
            observers.toList().forEach { it(current) }
        }

        override fun observe(onChanged: (DuoImeSettings) -> Unit): AutoCloseable {
            observers.add(onChanged)
            return AutoCloseable { observers.remove(onChanged) }
        }
    }

    private class NoOpSink : InputSink {
        override val capabilities: SinkCapabilities = SinkCapabilities.STANDARD_IME

        override fun commitText(text: CharSequence) = Unit

        override fun setComposing(text: CharSequence?) = Unit

        override fun deleteBackward(count: Int) = Unit

        override fun sendKey(keyCode: Int, metaState: Int) = Unit

        override fun performEditorAction(action: Int) = Unit
    }

    @Test
    fun `posture key resolution prioritizes dual_screen then overlay then portrait then landscape`() {
        assertEquals(
            DuoImePostureKeys.DUAL_SCREEN,
            DuoImePostureKeys.resolve(
                isOverlay = true,
                isPortrait = true,
                isDualScreen = true
            )
        )
        assertEquals(
            DuoImePostureKeys.OVERLAY,
            DuoImePostureKeys.resolve(
                isOverlay = true,
                isPortrait = true,
                isDualScreen = false
            )
        )
        assertEquals(
            DuoImePostureKeys.PORTRAIT,
            DuoImePostureKeys.resolve(
                isOverlay = false,
                isPortrait = true,
                isDualScreen = false
            )
        )
        assertEquals(
            DuoImePostureKeys.LANDSCAPE,
            DuoImePostureKeys.resolve(
                isOverlay = false,
                isPortrait = false,
                isDualScreen = false
            )
        )
    }

    @Test
    fun `posture coordinator syncs independent 9 and 26 key schemes with zero feedback loops`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = FakeDuoImeSettingsStore(DuoImeSettings(chineseScheme = ChineseScheme.PINYIN_26))
        var prefsChangedCount = 0
        var updatePrefsEchoCount = 0
        lateinit var controller: KeyboardController
        val coordinator = PostureSchemeCoordinator(
            settingsStore = store,
            onApplyPosture = { key, scheme -> controller.updatePosture(key, scheme) },
            onPosturePersisted = { saved ->
                if (saved.toKeyboardPrefs() != store.load().toKeyboardPrefs()) {
                    updatePrefsEchoCount++
                    controller.updatePrefs(saved.toKeyboardPrefs())
                }
            }
        )
        controller = KeyboardController(
            scope = this,
            config = KeyboardControllerConfig(
                engineDispatcher = dispatcher,
                sinkDispatcher = dispatcher,
                initialPrefs = store.load().toKeyboardPrefs()
            ),
            engineFactory = { LiteInputEngine.createDefault() },
            hostCallbacks = KeyboardHostCallbacks(
                onPrefsChanged = { prefsChangedCount++ },
                onPostureSchemeChanged = { key, scheme ->
                    val before = store.load().toKeyboardPrefs()
                    val saved = coordinator.onPostureSchemeChanged(key, scheme)
                    if (saved != null && saved.toKeyboardPrefs() != before) {
                        updatePrefsEchoCount++
                        controller.updatePrefs(saved.toKeyboardPrefs())
                    }
                }
            )
        )
        controller.attachSink(NoOpSink())
        advanceUntilIdle()

        // 1) Portrait inherits global PINYIN_26; explicit user toggle saves portrait -> T9 without prefs echo
        assertTrue(coordinator.onPostureChanged(DuoImePostureKeys.PORTRAIT))
        advanceUntilIdle()
        assertEquals(InputMode.PINYIN_26, controller.uiState.value.activeLayout.mode)

        controller.setChineseScheme(ChineseScheme.PINYIN_T9)
        advanceUntilIdle()
        assertEquals(InputMode.PINYIN_T9, controller.uiState.value.activeLayout.mode)
        assertEquals(ChineseScheme.PINYIN_T9, store.load().postureSchemes[DuoImePostureKeys.PORTRAIT])
        assertEquals(ChineseScheme.PINYIN_26, store.load().chineseScheme)
        assertEquals(0, prefsChangedCount)
        assertEquals(0, updatePrefsEchoCount)

        // 2) Duplicate notification for same posture is a no-op
        assertFalse(coordinator.onPostureChanged(DuoImePostureKeys.PORTRAIT))
        advanceUntilIdle()
        assertEquals(InputMode.PINYIN_T9, controller.uiState.value.activeLayout.mode)

        // 3) Switching to dual_screen falls back to global PINYIN_26 and saves XIAOHE_SHUANGPIN independently
        assertTrue(coordinator.onPostureChanged(DuoImePostureKeys.DUAL_SCREEN))
        advanceUntilIdle()
        assertEquals(InputMode.PINYIN_26, controller.uiState.value.activeLayout.mode)

        controller.setChineseScheme(ChineseScheme.XIAOHE_SHUANGPIN)
        advanceUntilIdle()
        assertEquals(
            ChineseScheme.XIAOHE_SHUANGPIN,
            store.load().postureSchemes[DuoImePostureKeys.DUAL_SCREEN]
        )

        // 4) Switching to overlay while composing preserves active pre-edit until Space commits
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('n')))
        controller.dispatchKeyAction(KeyAction.Engine(KeyCodes.keysymForChar('i')))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)

        assertTrue(coordinator.onPostureChanged(DuoImePostureKeys.OVERLAY))
        advanceUntilIdle()
        assertTrue(controller.uiState.value.snapshot.isComposing)
        assertEquals(ChineseScheme.XIAOHE_SHUANGPIN, controller.uiState.value.derived.effectiveChineseScheme)

        controller.dispatchKeyAction(KeyAction.Space)
        advanceUntilIdle()
        assertFalse(controller.uiState.value.snapshot.isComposing)
        assertEquals(ChineseScheme.PINYIN_26, controller.uiState.value.derived.effectiveChineseScheme)

        // 5) Returning to portrait restores T9 without disturbing dual_screen or global default
        assertTrue(coordinator.onPostureChanged(DuoImePostureKeys.PORTRAIT))
        advanceUntilIdle()
        assertEquals(ChineseScheme.PINYIN_T9, controller.uiState.value.derived.effectiveChineseScheme)
        assertEquals(InputMode.PINYIN_T9, controller.uiState.value.activeLayout.mode)
        assertEquals(0, prefsChangedCount)
        assertEquals(0, updatePrefsEchoCount)

        controller.close()
    }

    @Test
    fun `dynamic T9 symbol usage persists via store without keyboard prefs echo loops`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = FakeDuoImeSettingsStore(DuoImeSettings(symbolUsageCounts = mapOf(":" to 2)))
        var prefsChangedCount = 0
        var updatePrefsEchoCount = 0
        lateinit var controller: KeyboardController
        controller = KeyboardController(
            scope = this,
            config = KeyboardControllerConfig(
                engineDispatcher = dispatcher,
                sinkDispatcher = dispatcher,
                initialPrefs = store.load().toKeyboardPrefs(),
                initialSymbolUsageCounts = store.load().symbolUsageCounts
            ),
            engineFactory = { LiteInputEngine.createDefault() },
            hostCallbacks = KeyboardHostCallbacks(
                onPrefsChanged = { prefsChangedCount++ },
                onSymbolUsed = { symbol ->
                    val before = store.load()
                    val saved = store.recordSymbolUsage(symbol)
                    if (saved.toKeyboardPrefs() != before.toKeyboardPrefs()) {
                        updatePrefsEchoCount++
                        controller.updatePrefs(saved.toKeyboardPrefs())
                    }
                }
            )
        )
        controller.attachSink(NoOpSink())
        advanceUntilIdle()

        assertEquals(mapOf(":" to 2), controller.uiState.value.symbolUsageCounts)

        controller.dispatchKeyAction(KeyAction.Text("="))
        controller.dispatchKeyAction(KeyAction.CommitPanelSymbol("()", keepOpen = false))
        advanceUntilIdle()

        assertEquals(mapOf(":" to 2, "=" to 1, "()" to 1), store.load().symbolUsageCounts)
        assertEquals(mapOf(":" to 2, "=" to 1, "()" to 1), controller.uiState.value.symbolUsageCounts)
        assertEquals(0, prefsChangedCount)
        assertEquals(0, updatePrefsEchoCount)

        controller.updatePrefs(store.load().toKeyboardPrefs().copy(incognito = true))
        advanceUntilIdle()
        controller.dispatchKeyAction(KeyAction.Text("~"))
        advanceUntilIdle()

        assertFalse(store.load().symbolUsageCounts.containsKey("~"))
        controller.close()
    }
}
