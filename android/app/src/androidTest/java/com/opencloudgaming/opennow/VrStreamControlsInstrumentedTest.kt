package com.opencloudgaming.opennow

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.input.TextFieldValue
import com.opencloudgaming.opennow.vr.VrContent
import com.opencloudgaming.opennow.vr.VrKeyboardHost
import com.opencloudgaming.opennow.vr.VrKeys
import com.opencloudgaming.opennow.vr.VrSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VrStreamControlsInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val draft = mutableStateOf(TextFieldValue())
    private val submissions = mutableListOf<String>()
    private var fullControlsOpened = false

    @After fun leaveVr() {
        compose.runOnUiThread {
            VrSession.openStreamControls = null
            VrSession.sendGameKey = null
            VrSession.dialogOpen = false
            VrSession.setEnabled(false)
            VrSession.setStreamContent(ready = false, overlayOpen = false)
        }
        compose.waitForIdle()
    }

    private fun showPanel(startInGame: Boolean = false) {
        compose.runOnUiThread {
            VrSession.setStreamContent(ready = true, overlayOpen = !startInGame)
            VrSession.setEnabled(true)
        }
        compose.setContent {
            val content by VrSession.content.collectAsState()
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            var editing by remember { mutableStateOf(false) }
            var statsVisible by remember { mutableStateOf(false) }
            VrKeyboardHost {
                if (editing) {
                    StreamKeyboardBar(
                        value = draft.value,
                        onValueChange = { draft.value = it },
                        clearConfirmationEnabled = false,
                        onClear = {},
                        onDisableClearConfirmation = {},
                        onEnter = { submissions.add(draft.value.text) },
                        onEsc = {},
                        onDone = { editing = false },
                    )
                } else if (content == VrContent.GAME_UI) {
                    VrStreamControls(
                        gameTitle = "Game",
                        stats = StreamRuntimeStats(),
                        statsVisible = statsVisible,
                        onKeyboard = { editing = true },
                        onStatsToggle = { statsVisible = !statsVisible },
                        onFullControls = { fullControlsOpened = true },
                        onResume = { error("Unexpected resume") },
                    )
                }
            }
        }
    }

    private fun gamepadEvent(key: Int, action: Int, downTime: Long) = KeyEvent(
        downTime, SystemClock.uptimeMillis(), action, key, 0, 0, 1, 0, 0, VrKeys.SOURCE_GAMEPAD,
    )

    private fun pressKeyboardKey(key: Int) {
        compose.runOnIdle {
            val downTime = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                val event = gamepadEvent(key, action, downTime)
                assertFalse(VrSession.onKeyEvent(event))
                assertTrue(checkNotNull(VrSession.keyboardKey)(key, action, event.repeatCount))
            }
        }
    }

    private fun openKeyboardAndType() {
        compose.onNodeWithText("软键盘").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("vr-stream-controls").assertDoesNotExist()
        compose.waitUntil(5_000) { compose.runOnUiThread { VrSession.keyboardKey != null } }
        compose.onNode(hasSetTextAction()).assertIsFocused()
        pressKeyboardKey(VrKeys.BUTTON_A)
        compose.waitUntil(5_000) { draft.value.text.isNotEmpty() }
        compose.runOnIdle { assertEquals("q", draft.value.text) }
    }

    @Test fun switchingModesReleasesHeldButtonsUsingThePreviousHostSlot() {
        compose.runOnUiThread {
            val oldOwnerChanged = VrSession.onInputOwnerChanged
            val releasedSlots = mutableListOf<Int?>()
            try {
                VrSession.onInputOwnerChanged = {
                    releasedSlots.add(gamepadHostSlot(1, 1, multiController = false, inVr = VrSession.enabled.value))
                }
                VrSession.setEnabled(true)
                VrSession.setEnabled(false)
                assertEquals(listOf(1, 0), releasedSlots)
            } finally {
                VrSession.onInputOwnerChanged = oldOwnerChanged
            }
        }
    }

    @Test fun gameTakesFocusWithoutClickingOnEntryAndAfterReturningFromUi() {
        compose.runOnUiThread {
            VrSession.setStreamContent(ready = true, overlayOpen = false)
            VrSession.setEnabled(true)
        }
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("game").vrStreamGamepadFocus(true))
        }
        val focusedGame = hasTestTag("game") and isFocused()
        fun awaitGameFocus() = compose.waitUntil(5_000) {
            compose.onAllNodes(focusedGame).fetchSemanticsNodes().isNotEmpty()
        }
        awaitGameFocus()
        compose.runOnIdle { VrSession.setMenuOpen(true) }
        compose.onNode(focusedGame).assertDoesNotExist()
        compose.runOnIdle { VrSession.setMenuOpen(false) }
        awaitGameFocus()
        compose.runOnIdle { VrSession.dialogOpen = true }
        compose.onNode(focusedGame).assertDoesNotExist()
        compose.runOnIdle { VrSession.dialogOpen = false }
        awaitGameFocus()
        compose.runOnIdle { VrSession.setStreamContent(ready = false, overlayOpen = false) }
        compose.onNode(focusedGame).assertDoesNotExist()
        compose.runOnIdle { VrSession.setStreamContent(ready = true, overlayOpen = false) }
        awaitGameFocus()
    }

    @Test fun firstConfirmOpensStreamEditorAndVrKeyEditsItsDraft() {
        showPanel()
        openKeyboardAndType()
    }

    @Test fun backClosesTheStreamEditorWithoutSendingEnter() {
        showPanel()
        openKeyboardAndType()
        pressKeyboardKey(VrKeys.BUTTON_B)
        compose.waitUntil(5_000) { compose.runOnUiThread { VrSession.keyboardKey == null } }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("软键盘").assertIsFocused()
        compose.runOnIdle { assertTrue(submissions.isEmpty()) }
    }

    @Test fun startHoldWithoutRepeatsOpensControlsThenKeyboardSubmitsAndCloses() {
        showPanel(startInGame = true)
        compose.onNodeWithTag("vr-stream-controls").assertDoesNotExist()
        val openedAt = mutableListOf<Long>()
        val gameKeys = mutableListOf<Int>()
        val down = compose.runOnIdle {
            VrSession.openStreamControls = {
                openedAt.add(SystemClock.uptimeMillis())
                true
            }
            VrSession.sendGameKey = { gameKeys.add(it.keyCode) }
            val event = gamepadEvent(VrKeys.BUTTON_START, KeyEvent.ACTION_DOWN, SystemClock.uptimeMillis())
            assertTrue(VrSession.onKeyEvent(event))
            assertEquals(VrContent.GAME, VrSession.content.value)
            event
        }
        // Wait for the Android main looper before sending UP, which can itself resolve a hold.
        compose.waitUntil(5_000) { VrSession.content.value == VrContent.GAME_UI }
        compose.onNodeWithTag("vr-stream-controls").assertExists()
        compose.runOnIdle {
            assertTrue(openedAt.single() - down.eventTime >= VrKeys.MENU_LONG_PRESS_MS)
            assertTrue(VrSession.onKeyEvent(gamepadEvent(VrKeys.BUTTON_START, KeyEvent.ACTION_UP, down.downTime)))
        }
        openKeyboardAndType()
        pressKeyboardKey(VrKeys.BUTTON_START)
        compose.waitUntil(5_000) { compose.runOnUiThread { VrSession.keyboardKey == null } }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("软键盘").assertIsFocused()
        compose.runOnIdle {
            assertEquals(listOf("q"), submissions)
            assertEquals(1, openedAt.size)
            assertTrue(gameKeys.isEmpty())
        }
    }

    @Test fun togglingStatsPreservesFocusOnTheWayToFullControls() {
        showPanel()
        compose.onNodeWithText("软键盘").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("性能统计 · 关").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("性能统计 · 开").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("完整串流菜单").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertTrue(fullControlsOpened) }
    }
}
