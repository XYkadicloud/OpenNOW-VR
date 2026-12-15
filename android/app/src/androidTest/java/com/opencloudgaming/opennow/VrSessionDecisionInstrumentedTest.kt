package com.opencloudgaming.opennow

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.opencloudgaming.opennow.vr.VrSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VrSessionDecisionInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var cancellations = 0
    private var parentBacks = 0

    @After fun leaveVr() {
        compose.runOnUiThread { VrSession.setEnabled(false) }
        compose.waitForIdle()
    }

    private fun showDecision(inVr: Boolean) {
        val state = OpenNowUiState(
            page = AppPage.Stream,
            activeSessionDecision = ActiveSessionDecision(
                ActiveSessionInfo(sessionId = "existing", appId = 1, status = 2),
                requestedGameTitle = "New game",
            ),
        )
        compose.runOnUiThread { VrSession.setEnabled(inVr) }
        compose.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            BackHandler { parentBacks++ }
            ActiveSessionDecisionScreen(
                state = state,
                onResumeSession = { error("Unexpected resume") },
                onReplaceSession = { error("Unexpected replacement") },
                onCancel = { cancellations++ },
            )
        }
    }

    @Test fun vrStartsOnCancelAndControllerBackDismissesOnlyTheDecision() {
        showDecision(inVr = true)
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.action_cancel)).assertIsFocused()
        compose.runOnIdle {
            // MainActivity dispatches the gamepad B / Circle release through this dispatcher.
            activity.onBackPressedDispatcher.onBackPressed()
            assertEquals(1, cancellations)
            assertEquals(0, parentBacks)
        }
    }

    @Test fun phoneStillUsesItsParentBackHandler() {
        showDecision(inVr = false)
        val activity = compose.activity
        compose.runOnIdle {
            activity.onBackPressedDispatcher.onBackPressed()
            assertEquals(0, cancellations)
            assertEquals(1, parentBacks)
        }
    }
}
