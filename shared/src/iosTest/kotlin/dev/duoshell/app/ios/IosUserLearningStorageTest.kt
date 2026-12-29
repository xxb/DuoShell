/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.duoshell.app.ios

import dev.duoime.core.engine.EngineKeyEvent
import dev.duoime.core.handwriting.HandwritingStatus
import dev.duoime.core.model.KeyProcessResult
import dev.duoime.engine.lite.LiteInputEngine
import dev.duoime.engine.lite.UserLearningStore
import dev.duoshell.app.platform.randomUuidString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory

class IosUserLearningStorageTest {

    @Test
    fun fileStorageRoundTripsAtomicallyOverwritesAndSurvivesEngineRestart() = runTest {
        val tempRoot = "${NSTemporaryDirectory().trimEnd('/')}/duoshell-learning-test-${randomUuidString()}"
        try {
            val storage = IosFileUserLearningStorage(baseDirectoryPath = tempRoot)

            // Missing file returns null cleanly
            assertNull(storage.readPayload())
            assertTrue(storage.isDurableDirectory)
            assertTrue(storage.lastWriteSucceeded)

            // Write -> reload -> overwrite round-trip
            storage.writePayload("""{"version":1,"entries":[]}""")
            assertEquals("""{"version":1,"entries":[]}""", storage.readPayload())
            storage.writePayload("""{"version":2,"entries":[]}""")
            assertEquals("""{"version":2,"entries":[]}""", storage.readPayload())

            // Real LiteInputEngine.selectCandidate end-to-end learning persistence (no manual recordCommit)
            val learningStorage = IosFileUserLearningStorage(
                baseDirectoryPath = tempRoot,
                fileName = "engine-learning.json"
            )
            val asyncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
            var latestWriteDone = CompletableDeferred<Unit>()
            val storeA = UserLearningStore(
                storage = learningStorage,
                asyncSaveScheduler = { block ->
                    asyncScope.launch {
                        block()
                        latestWriteDone.complete(Unit)
                    }
                }
            )
            val engineA = LiteInputEngine.createDefault(learningStore = storeA)
            val enginePeer = LiteInputEngine.createDefault(learningStore = storeA)
            val committedText: String
            try {
                engineA.selectSchema(LiteInputEngine.SCHEMA_PINYIN_26)
                for (ch in "ceshi") {
                    engineA.onKey(EngineKeyEvent.fromChar(ch))
                }
                val target = engineA.state.value.candidates.firstOrNull { it.text == "测试" }
                    ?: engineA.state.value.candidates.first()
                val res = engineA.selectCandidate(target.indexOnPage)
                assertTrue(res is KeyProcessResult.CommitText)
                committedText = res.text

                // Peer multi-window engine sharing the same store immediately sees the learned boost
                assertTrue(storeA.getBoost("ce shi", committedText) > 0L)
                latestWriteDone.await()
            } finally {
                enginePeer.close()
                engineA.close()
                asyncScope.cancel()
            }

            assertTrue(learningStorage.lastWriteSucceeded)
            val persistedJson = learningStorage.readPayload()
            assertNotNull(persistedJson, "Expected async background save to persist learning JSON")
            assertTrue(persistedJson.contains(committedText))

            // Fresh store & engine reading the same persisted file must observe the learned boost
            val storeB = UserLearningStore(storage = learningStorage)
            val engineB = LiteInputEngine.createDefault(learningStore = storeB)
            try {
                assertTrue(
                    storeB.getBoost("ce shi", committedText) > 0L,
                    "Expected persisted user learning boost for 'ce shi' -> '$committedText' across engine restart"
                )
            } finally {
                engineB.close()
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempRoot, error = null)
        }
    }

    @Test
    fun iosVisionHandwritingRecognizerInitializesAndClosesCleanly() {
        assertEquals(HandwritingStatus.READY.name, iosHandwritingEngineStatusName())
        assertEquals("Persistent", iosLearningStorageStatusLabel())
        val recognizer = createIosVisionHandwritingRecognizer()
        assertEquals(HandwritingStatus.READY, recognizer.status)
        recognizer.close()
        recognizer.close()
    }
}
