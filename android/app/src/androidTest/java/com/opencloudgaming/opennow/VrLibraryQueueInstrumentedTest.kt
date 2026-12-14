package com.opencloudgaming.opennow

import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VrLibraryQueueInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var cancels = 0
    private var minimizes = 0
    private val canMinimize = mutableStateOf(true)

    private fun showQueue(withAd: Boolean = false) {
        compose.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            VrQueueStatus(
                title = "Game", status = "Queue 17", waitCopy = null, error = null,
                withAd = withAd, connectingProgress = null, canMinimize = canMinimize.value,
                onMinimize = { minimizes++ }, onCancel = { cancels++ },
            )
        }
    }

    private fun press(tag: String, key: Key = Key.DirectionCenter) {
        compose.onNodeWithTag("vr-queue-$tag").assertIsFocused().performKeyInput { pressKey(key) }
    }

    @Test fun defaultConfirmDoesNothingEvenWhenMinimizeDisappears() {
        showQueue()
        press("status")
        press("status", Key.DirectionDown)
        compose.onNodeWithTag("vr-queue-minimize").assertIsFocused()
        compose.runOnIdle { canMinimize.value = false }
        repeat(2) { press("status") }
        press("status", Key.DirectionDown)
        press("cancel")
        press("continue")
        compose.onNodeWithTag("vr-queue-status").assertIsFocused()
        compose.runOnIdle {
            assertEquals(0, minimizes)
            assertEquals(0, cancels)
        }
    }

    @Test fun adQueueRequiresExplicitNavigationToConfirmExit() {
        showQueue(withAd = true)
        press("status", Key.DirectionDown)
        press("minimize", Key.DirectionRight)
        press("cancel")
        compose.runOnIdle { assertEquals(0, cancels) }
        press("continue", Key.DirectionRight)
        press("exit")
        compose.runOnIdle { assertEquals(1, cancels) }
    }
}
