package com.hydrogen.ai.desktop

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Turning the phone makes the screen anew. The PC, the open task, the unsent words and the open question come back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp-xhdpi")
class DeskTurnTest {
    @get:Rule val compose = createNamedComposeRule()

    private class OnePairing : DeskStorage {
        private var binding: DeskPair? = null
        override var generation = 0L
        private fun DeskPair.copied() = DeskPair(target, DeskIdentity(identity.privateKey.copyOf()))
        override fun save(pair: DeskPair, expectedGeneration: Long) { generation++; binding = pair.copied() }
        override fun load() = binding?.copied()
        override fun forget() { binding = null; generation++ }
    }

    private suspend fun DeskController.ready() = withTimeout(5_000) { while (busy) delay(10) }

    @Test fun theNextScreenOpensTheSameTaskWithTheUnsentWords() = runBlocking {
        withTimeout(20_000) {
            DeskTestPeer().use { peer ->
                val storage = OnePairing()
                val host = async(Dispatchers.IO) {
                    repeat(2) { visit ->
                        peer.accept(pairing = visit == 0) {
                            read("tasks.list"); reply("[{$TEST_SUMMARY}]")
                            assertEquals("t1", read("task.get").string("task")); reply(TEST_TASK)
                            // Nothing typed is ever sent by turning the phone.
                            expectClose()
                        }
                    }
                }
                val first = DeskController(this, storage)
                first.load(); first.ready()
                assertNull(first.resumePoint())
                first.connect(peer.offer, peer.target.address); first.ready()
                first.open("t1"); first.ready()
                first.changeDraft("Add the opening hours")
                val point = first.resumePoint()!!
                first.disconnect()

                val next = DeskController(this, storage)
                next.load(); next.ready()
                next.resume(point); next.ready()
                assertEquals("t1", next.task?.summary?.id)
                assertEquals("Add the opening hours", next.draft)
                next.disconnect()

                // A pairing made or removed in between is a different PC.
                storage.generation++
                val other = DeskController(this, storage)
                other.load(); other.ready()
                other.resume(point)
                assertEquals(false, other.busy)
                host.await()
            }
        }
    }

    @Test fun anOpenQuestionStaysOpen() {
        val scope = MainScope()
        val controller = DeskController(scope, OnePairing())
        controller.load()
        val task = Json.parseToJsonElement(TEST_TASK.replace("\"steps\":[]", "\"steps\":[$TEST_STEP]")).jsonObject.snapshot("t1")
        val restore = StateRestorationTester(compose)
        restore.setContent { HydrogenAITheme(darkTheme = true) { DeskTaskPanel(controller, task) } }
        compose.onNodeWithText("Review step").performClick()
        compose.onNodeWithText("Edit once").assertIsDisplayed()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Edit once").assertIsDisplayed()

        compose.onNodeWithContentDescription("Back, decide later").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Edit once").assertDoesNotExist()
        scope.cancel()
    }
}
