package com.opencloudgaming.opennow

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.opencloudgaming.opennow.vr.LocalVrFrames
import com.opencloudgaming.opennow.vr.VrFrames
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VrStreamStatsPanelInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun compactPanelShowsCoreMetricsAndBatteryWithoutTakingFocus() {
        val frames = compose.runOnUiThread { VrFrames() }
        compose.setContent {
            CompositionLocalProvider(LocalVrFrames provides frames) {
                VrStreamStatsPanel(
                    stats = StreamRuntimeStats(fps = 90, pingMs = 23, bitrateKbps = 24_500),
                    targetFps = 120,
                    style = StreamStatsStyle.Compact,
                )
            }
        }
        compose.onNodeWithTag("vr-stream-stats").assertIsDisplayed()
        for (label in listOf("FPS", "延迟", "码率", "电量")) compose.onNodeWithText(label).assertIsDisplayed()
        for (value in listOf("90", "23 ms", "24.5 Mbps")) compose.onNodeWithText(value).assertIsDisplayed()
        compose.onAllNodes(isFocusable() or hasClickAction()).assertCountEquals(0)
        compose.runOnIdle { assertTrue(frames.statsVisible) }
    }

    @Test fun displaysReceivedSamplesWithoutOwningFocusAndReleasesCropWhenHidden() {
        val frames = compose.runOnUiThread { VrFrames() }
        val visible = mutableStateOf(true)
        val sample = mutableStateOf(StreamRuntimeStats())
        compose.setContent {
            CompositionLocalProvider(LocalVrFrames provides frames) {
                if (visible.value) VrStreamStatsPanel(stats = sample.value, targetFps = 120)
            }
        }
        compose.onNodeWithTag("vr-stream-stats").assertIsDisplayed()
        compose.onNodeWithText("120 FPS").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(frames.statsVisible)
            sample.value = StreamRuntimeStats(
                resolution = "2560x1440", codec = "H265", fps = 90, pingMs = 31,
                gameFps = 135, receivedFps = 91, decodedFps = 89, bitrateKbps = 28_500,
                jitterMs = 2.6, decodeMs = 7.1, packetLossPct = 0.52,
            )
        }
        for (reading in listOf(
            "2560×1440", "H265", "90 FPS", "31 ms", "135 FPS", "91 / 89 FPS",
            "28.5 Mbps", "2.6 ms", "7.1 ms", "0.52%",
        )) compose.onNodeWithText(reading).assertIsDisplayed()
        compose.onAllNodes(isFocusable() or hasClickAction()).assertCountEquals(0)
        compose.runOnIdle { visible.value = false }
        compose.onNodeWithTag("vr-stream-stats").assertDoesNotExist()
        compose.runOnIdle { assertFalse(frames.statsVisible) }
    }

    @Test fun shortViewportsKeepTheLastReadingVisibleAndOmitInvalidSamples() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                Box(Modifier.height(240.dp)) {
                    VrStreamStatsPanel(
                        stats = StreamRuntimeStats(
                            decodeMs = 3.0, pingMs = 0, packetLossPct = Double.NaN,
                            jitterMs = Double.POSITIVE_INFINITY, bitrateKbps = -1,
                        ),
                        targetFps = 60,
                    )
                }
            }
        }
        compose.onNodeWithText("串流信息").assertIsDisplayed()
        compose.onNodeWithText("0 ms").assertIsDisplayed()
        compose.onNodeWithText("3.0 ms").assertIsDisplayed()
        for (invalid in listOf("NaN", "Infinity", "-1 Kbps", "60 FPS")) {
            compose.onNodeWithText(invalid, substring = true).assertDoesNotExist()
        }
    }
}
