package com.opencloudgaming.opennow.vr

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.window.DialogProperties
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VrDialogHostInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @After fun leaveVr() {
        compose.runOnUiThread { VrSession.setEnabled(false) }
        compose.waitForIdle()
    }

    @Test fun nestedPickerKeepsOneWindowAndRestoresFocusOnControllerBack() {
        val localLabel = compositionLocalOf { "Missing" }
        val label = mutableStateOf("First")
        var dismissed = ""
        compose.runOnUiThread { VrSession.setEnabled(true) }
        compose.setContent {
            val input = LocalInputModeManager.current
            SideEffect { input.requestInputMode(InputMode.Keyboard) }
            VrDialogHost {
                var open by remember { mutableStateOf(false) }
                Button(onClick = { open = true }, modifier = Modifier.testTag("launch")) { Text("Open") }
                if (open) {
                    val current = label.value
                    CompositionLocalProvider(localLabel provides current) {
                        AlertDialog(
                            onDismissRequest = { dismissed = current; open = false },
                            title = { Text(localLabel.current) },
                            text = {
                                var expanded by remember { mutableStateOf(false) }
                                Button(onClick = { expanded = true }, modifier = Modifier.testTag("picker")) {
                                    Text("Pick")
                                }
                                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Choice") },
                                        onClick = { expanded = false },
                                        modifier = Modifier.testTag("choice"),
                                    )
                                }
                            },
                            confirmButton = {},
                        )
                    }
                }
            }
        }

        val launch = compose.onNodeWithTag("launch")
        launch.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        launch.assertIsFocused().performClick()
        compose.onNodeWithText("First").assertIsDisplayed()
        compose.onNodeWithTag("picker").assertIsFocused().performClick()
        compose.onNodeWithTag("choice").assertIsFocused()
        compose.onAllNodes(isRoot()).assertCountEquals(1)
        compose.runOnIdle {
            assertTrue(VrSession.dialogOpen)
            label.value = "Second"
        }

        val activity = compose.activity
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("choice").assertDoesNotExist()
        compose.onNodeWithTag("picker").assertIsFocused()
        compose.onNodeWithText("Second").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(VrSession.dialogOpen)
            activity.onBackPressedDispatcher.onBackPressed()
        }
        launch.assertIsFocused()
        compose.runOnIdle {
            assertEquals("Second", dismissed)
            assertFalse(VrSession.dialogOpen)
        }
    }

    @Test fun nonDismissibleDialogConsumesBackAndReturnsToPlatformWindowIn2d() {
        var backCount = 0
        compose.runOnUiThread { VrSession.setEnabled(true) }
        compose.setContent {
            VrDialogHost {
                androidx.activity.compose.BackHandler { backCount++ }
                Dialog(
                    onDismissRequest = { backCount++ },
                    properties = DialogProperties(dismissOnBackPress = false),
                ) { Text("Pending") }
            }
        }
        compose.onNodeWithText("Pending").assertIsDisplayed()
        compose.onAllNodes(isRoot()).assertCountEquals(1)
        val activity = compose.activity
        compose.runOnIdle {
            activity.onBackPressedDispatcher.onBackPressed()
            assertEquals(0, backCount)
            VrSession.setEnabled(false)
        }
        compose.onNodeWithText("Pending").assertIsDisplayed()
        compose.onAllNodes(isRoot()).assertCountEquals(2)
        compose.runOnIdle { assertFalse(VrSession.dialogOpen) }
    }
}
