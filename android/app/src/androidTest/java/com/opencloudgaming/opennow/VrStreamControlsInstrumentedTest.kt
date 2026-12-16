package com.opencloudgaming.opennow

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.opencloudgaming.opennow.vr.VrContent
import com.opencloudgaming.opennow.vr.VrKeyboardHost
import com.opencloudgaming.opennow.vr.VrKeys
import com.opencloudgaming.opennow.vr.VrSession
import com.opencloudgaming.opennow.vr.VrVideoSurfaceRegistry
import com.opencloudgaming.opennow.vr.VrViewerMode
import com.opencloudgaming.opennow.vr.VrWorkspace
import com.opencloudgaming.opennow.vr.vrShortcutKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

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
                if (action == KeyEvent.ACTION_UP && (key == VrKeys.BUTTON_B || key == VrKeys.BUTTON_START)) {
                    // Do not wait for the text connection to be disposed on a later frame.
                    assertTrue(VrSession.keyboardKey == null)
                }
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

    @Test fun monocularQuickPanelClipsTheActivityBehindItsRoundedCorners() {
        val saved = VrSession.settings.value
        val window = compose.activity.window
        try {
            compose.runOnUiThread {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
                VrSession.updateSettings(saved.copy(viewerMode = VrViewerMode.SIMULATION,
                    headTrackingEnabled = false, backgroundEnabled = false, passthroughEnabled = false))
                VrSession.setStreamContent(ready = true, overlayOpen = true)
                VrSession.setEnabled(true)
            }
            compose.setContent {
                VrWorkspace(window) {
                    // PixelCopy includes the Activity behind the rounded Compose shape. A rectangular
                    // GL mesh would leak four bright magenta wedges into the black theatre.
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Magenta),
                        contentAlignment = Alignment.Center) {
                        VrStreamControls(
                            gameTitle = "OpenNOW VR", stats = StreamRuntimeStats(fps = 60, pingMs = 23, bitrateKbps = 24500),
                            statsVisible = false, onKeyboard = {}, onStatsToggle = {}, onFullControls = {}, onResume = {},
                        )
                    }
                }
            }
            compose.waitUntil(10_000) { VrVideoSurfaceRegistry.target()?.surface?.isValid == true }
            compose.onNodeWithText("软键盘").assertIsFocused()
            // Both the Compose capture loop and the real GL thread must advance.
            repeat(20) {
                compose.mainClock.advanceTimeBy(80L)
                SystemClock.sleep(65L)
            }
            compose.waitForIdle()
            val frame = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            if (InstrumentationRegistry.getArguments().getString("saveStereo") == "true") {
                File(compose.activity.cacheDir, "quick-controls.png").outputStream().use {
                    assertTrue(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
            var cyan = 0
            var magenta = 0
            for (y in 0 until frame.height step 2) {
                for (x in 0 until frame.width step 2) {
                    val pixel = frame.getPixel(x, y)
                    if (Color.blue(pixel) > 175 && Color.green(pixel) > 155 && Color.red(pixel) < 145) cyan++
                    if (Color.red(pixel) > 210 && Color.blue(pixel) > 210 && Color.green(pixel) < 45) magenta++
                }
            }
            assertTrue("Missing focused quick action", cyan > 50)
            assertTrue("Activity leaked around the quick panel ($magenta samples)", magenta < 15)
        } finally {
            compose.runOnUiThread {
                VrSession.setEnabled(false)
                VrSession.updateSettings(saved)
            }
        }
    }

    @Test fun windowLossIn2dBreaksTheEntryChordWithoutReleasingVrGamepads() {
        compose.runOnUiThread {
            val previous = VrSession.onInputOwnerChanged
            var releases = 0
            val now = SystemClock.uptimeMillis()
            try {
                VrSession.onInputOwnerChanged = { releases++ }
                assertFalse(VrSession.onKeyEvent(gamepadEvent(VrKeys.BUTTON_L1, KeyEvent.ACTION_DOWN, now - 1)))
                // L1 is released in another window and its UP never reaches this Activity.
                VrSession.resetLocalInput()
                assertFalse(VrSession.onKeyEvent(gamepadEvent(VrKeys.BUTTON_R1, KeyEvent.ACTION_DOWN, now)))
                assertFalse(VrSession.enabled.value)
                assertEquals(0, releases)
                assertTrue(VrSession.onKeyEvent(gamepadEvent(VrKeys.BUTTON_L1, KeyEvent.ACTION_DOWN, now)))
                assertTrue(VrSession.enabled.value)
                assertEquals(1, releases)
            } finally {
                VrSession.onKeyEvent(gamepadEvent(VrKeys.BUTTON_L1, KeyEvent.ACTION_UP, now))
                VrSession.onKeyEvent(gamepadEvent(VrKeys.BUTTON_R1, KeyEvent.ACTION_UP, now))
                VrSession.onInputOwnerChanged = previous
            }
        }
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
        compose.runOnIdle {
            val decor = compose.activity.window.decorView
            val focused = checkNotNull(decor.findFocus())
            assertTrue(focused !== decor)
            assertTrue(streamPointerCaptureTarget(decor, inVr = true) === focused)
            assertTrue(decor.findFocus() === focused)
        }
        compose.onNodeWithTag("game").assertIsFocused()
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

    @Test fun shortStartAndOptionsReachTheGameWithTimeBetweenPressAndRelease() {
        showPanel(startInGame = true)
        val sent = mutableListOf<KeyEvent>()
        compose.runOnIdle {
            VrSession.sendGameKey = { sent.add(it) }
            val keys = listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_START)
            for ((index, key) in keys.withIndex()) {
                val source = if (index == 0) InputDevice.SOURCE_KEYBOARD else InputDevice.SOURCE_GAMEPAD
                val time = SystemClock.uptimeMillis()
                val down = KeyEvent(time, time, KeyEvent.ACTION_DOWN, key, 0, 0, index + 42, 0, 0, source)
                val normalized = vrShortcutKey(key, controller = true)
                assertTrue(VrSession.onKeyEvent(down, normalized))
                assertTrue(VrSession.onKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP), normalized))
            }
            assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_DOWN), sent.map { it.action })
        }
        compose.waitUntil(5_000) { compose.runOnUiThread { sent.size == 4 } }
        compose.runOnIdle {
            for (id in 42..43) {
                val pair = sent.filter { it.deviceId == id }
                assertEquals(listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP), pair.map { it.action })
                assertTrue(pair.all { it.keyCode == VrKeys.BUTTON_START && it.source == VrKeys.SOURCE_GAMEPAD })
                assertTrue(pair.last().eventTime - pair.first().eventTime >= VrKeys.GAME_TAP_MS)
            }
            assertEquals(VrContent.GAME, VrSession.content.value)
        }
    }

    @Test fun pendingTapsNeverOverlapIntoGuideAndReleaseBeforeInputChangesOwners() {
        showPanel(startInGame = true)
        val sent = mutableListOf<Pair<Int, Int>>()
        compose.runOnIdle {
            VrSession.sendGameKey = { sent.add(it.keyCode to it.action) }
            for (key in listOf(VrKeys.BUTTON_START, VrKeys.BUTTON_SELECT)) {
                val time = SystemClock.uptimeMillis()
                assertTrue(VrSession.onKeyEvent(gamepadEvent(key, KeyEvent.ACTION_DOWN, time)))
                assertTrue(VrSession.onKeyEvent(gamepadEvent(key, KeyEvent.ACTION_UP, time)))
            }
            VrSession.setMenuOpen(true)
            assertEquals(listOf(
                VrKeys.BUTTON_START to KeyEvent.ACTION_DOWN, VrKeys.BUTTON_START to KeyEvent.ACTION_UP,
                VrKeys.BUTTON_SELECT to KeyEvent.ACTION_DOWN, VrKeys.BUTTON_SELECT to KeyEvent.ACTION_UP,
            ), sent)
        }
        compose.waitUntil(2_000) { compose.runOnUiThread { sent.size == 4 } }
        compose.runOnIdle { assertEquals(4, sent.size) }
    }

    @Test fun togglingStatsPreservesFocusOnTheWayToFullControls() {
        showPanel()
        compose.onNodeWithText("软键盘").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("性能统计 · 关").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("性能统计 · 开").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("完整串流菜单").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertTrue(fullControlsOpened) }
    }

    @Test fun passthroughUsesTheSharedPermissionAndKeepsFocusOnTheQuickPanel() {
        val saved = VrSession.settings.value
        val previousRequest = VrSession.requestCameraPermission
        var permissionRequests = 0
        try {
            compose.runOnUiThread {
                VrSession.requestCameraPermission = { permissionRequests++ }
                VrSession.updateSettings(saved.copy(passthroughEnabled = false))
            }
            showPanel()
            fun press(label: String, key: Key) {
                compose.onNodeWithText(label).assertIsFocused().performKeyInput { pressKey(key) }
            }
            press("软键盘", Key.DirectionDown)
            press("性能统计 · 关", Key.DirectionDown)
            press("完整串流菜单", Key.DirectionRight)
            press("摄像头透视 · 关", Key.DirectionCenter)
            compose.runOnIdle {
                assertTrue(VrSession.settings.value.passthroughEnabled)
                assertEquals(1, permissionRequests)
            }
            press("摄像头透视 · 开", Key.DirectionCenter)
            compose.onNodeWithText("摄像头透视 · 关").assertIsFocused()
            compose.runOnIdle {
                assertFalse(VrSession.settings.value.passthroughEnabled)
                assertEquals(1, permissionRequests)
                assertEquals(VrContent.GAME_UI, VrSession.content.value)
            }
        } finally {
            compose.runOnUiThread {
                VrSession.requestCameraPermission = null
                VrSession.updateSettings(saved)
                VrSession.requestCameraPermission = previousRequest
            }
        }
    }
}
