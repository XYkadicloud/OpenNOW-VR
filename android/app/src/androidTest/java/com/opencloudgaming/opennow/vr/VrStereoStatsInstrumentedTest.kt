package com.opencloudgaming.opennow.vr

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.opencloudgaming.opennow.StreamRuntimeStats
import com.opencloudgaming.opennow.VrStreamStatsPanel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Offline landscape check for a Cardboard-capable device. No network session or account needed. */
class VrStereoStatsInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @After fun leaveVr() {
        compose.runOnUiThread {
            VrSession.setEnabled(false)
            VrSession.setStreamContent(false, false)
        }
    }

    @Test fun liveSurfaceAndReadOnlyMonitorRemainSeparatedInEachEye() {
        val show = mutableStateOf(true)
        val window = compose.activity.window
        compose.runOnUiThread {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
            VrSession.setStreamContent(true, false)
            VrSession.setEnabled(true)
        }
        compose.setContent {
            VrWorkspace(window) {
                Box(Modifier.fillMaxSize()) {
                    if (show.value) VrStreamStatsPanel(
                        StreamRuntimeStats(resolution = "1920x1080", fps = 60, pingMs = 23,
                            codec = "H265", bitrateKbps = 24500, gameFps = 90, receivedFps = 60,
                            decodedFps = 60, jitterMs = 2.1, packetLossPct = 0.12, decodeMs = 4.8),
                        targetFps = 60, modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
        compose.waitUntil(10000) { VrVideoSurfaceRegistry.target()?.surface?.isValid == true }
        val sink = checkNotNull(VrVideoSurfaceRegistry.target()).surface
        val canvas = sink.lockCanvas(null)
        try {
            canvas.drawColor(Color.rgb(210, 45, 70))
        } finally {
            sink.unlockCanvasAndPost(canvas)
        }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val save = InstrumentationRegistry.getArguments().getString("saveStereo") == "true"
        fun capture(tag: String): Bitmap {
            SystemClock.sleep(1450)
            val bitmap = checkNotNull(automation.takeScreenshot())
            if (save) {
                File(compose.activity.cacheDir, "stereo-" + tag + ".png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            return bitmap
        }
        val withPanel = capture("stats")
        compose.runOnIdle { show.value = false }
        val videoOnly = capture("video")
        for (eye in 0..1) {
            val half = withPanel.width / 2
            val range = (eye * half) until (eye + 1) * half
            fun redRight(image: Bitmap): Int = range.lastOrNull {
                val pixel = image.getPixel(it, image.height / 2)
                Color.red(pixel) > 145 && Color.green(pixel) < 95
            } ?: error("No video frame for eye " + eye)
            val edge = redRight(withPanel)
            assertTrue("Game fills the space again when the panel closes", redRight(videoOnly) > edge)
            var cyan = 0
            for (x in edge + 1..range.last step 2) {
                for (y in withPanel.height / 4 until withPanel.height * 3 / 4 step 2) {
                    val pixel = withPanel.getPixel(x, y)
                    if (Color.blue(pixel) > 150 && Color.green(pixel) > 110 &&
                        Color.red(pixel) < Color.blue(pixel) - 55) cyan++
                }
            }
            assertTrue("No side window to the right of eye " + eye, cyan > 10)
        }
    }
}
