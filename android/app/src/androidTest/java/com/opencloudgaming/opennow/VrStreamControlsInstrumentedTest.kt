package com.opencloudgaming.opennow

import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.input.TextFieldValue
import com.opencloudgaming.opennow.vr.VrKeyboardHost
import com.opencloudgaming.opennow.vr.VrKeys
import com.opencloudgaming.opennow.vr.VrSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VrStreamControlsInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val draft = mutableStateOf(TextFieldValue())
    private var fullControlsOpened = false

    @After fun leaveVr() {
        compose.runOnUiThread { VrSession.setEnabled(false) }
        compose.waitForIdle()
    }

    private fun showPanel() {
        compose.runOnUiThread { VrSession.setEnabled(true) }
        compose.setContent {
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
                        onEnter = {},
                        onEsc = {},
                        onDone = { editing = false },
                    )
                } else {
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

    @Test fun firstConfirmOpensStreamEditorAndVrKeyEditsItsDraft() {
        showPanel()
        compose.onNodeWithText("软键盘").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("vr-stream-controls").assertDoesNotExist()
        compose.waitUntil(5_000) { compose.runOnUiThread { VrSession.keyboardKey != null } }
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.runOnIdle {
            val press = checkNotNull(VrSession.keyboardKey)
            assertTrue(press(VrKeys.BUTTON_A, VrKeys.ACTION_DOWN, 0))
            assertTrue(press(VrKeys.BUTTON_A, VrKeys.ACTION_UP, 0))
        }
        compose.waitUntil(5_000) { draft.value.text.isNotEmpty() }
        compose.runOnIdle { assertEquals(1, draft.value.text.length) }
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
