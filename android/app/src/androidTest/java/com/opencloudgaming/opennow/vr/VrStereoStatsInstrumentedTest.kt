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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
    private val previousAspect = VrSession.videoAspect

    @After fun leaveVr() {
        compose.runOnUiThread {
            VrSession.setEnabled(false)
            VrSession.setStreamContent(false, false)
            VrSession.setVideoAspect((previousAspect * 10000).toInt(), 10000)
        }
    }

    @Test fun wideSurfaceKeepsItsBoundsAndZoomInEachEye() = checkMonitor(wide = true)

    // A fixed emulator cannot turn right. Leave space in both lenses for the whole side panel.
    @Test fun readOnlyMonitorAppearsBesideANarrowSurfaceInEachEye() = checkMonitor(wide = false)

    private fun checkMonitor(wide: Boolean) {
        val show = mutableStateOf(true)
        val window = compose.activity.window
        compose.runOnUiThread {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
            if (wide) VrSession.setVideoAspect(1680, 720) else VrSession.setVideoAspect(540, 1080)
            VrSession.setStreamContent(true, false)
            VrSession.setEnabled(true)
        }
        compose.setContent {
            VrWorkspace(window) {
                Box(Modifier.fillMaxSize()) {
                    if (show.value) VrStreamStatsPanel(
                        StreamRuntimeStats(resolution = if (wide) "1680x720" else "540x1080", fps = 60, pingMs = 23,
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
            // Compose's test dispatcher drives the sampling coroutine. SurfaceTexture, PixelCopy
            // and the GL thread still need real frames. Advancing only one clock loses the HUD.
            repeat(20) {
                compose.mainClock.advanceTimeBy(80L)
                SystemClock.sleep(65L)
            }
            compose.waitForIdle()
            val bitmap = checkNotNull(automation.takeScreenshot())
            if (save) {
                File(compose.activity.cacheDir, "stereo-" + tag + ".png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            return bitmap
        }
        val monitor = compose.onNodeWithTag("vr-stream-stats")
        monitor.assertIsDisplayed()
        val withPanel = capture(if (wide) "wide-stats" else "stats")
        compose.runOnIdle { show.value = false }
        monitor.assertDoesNotExist()
        val videoOnly = capture(if (wide) "wide-video" else "video")
        for (eye in 0..1) {
            val half = withPanel.width / 2
            val range = (eye * half) until (eye + 1) * half
            // Cardboard bottom-aligns the lenses. On 270 dpi landscape displays the
            // optical centre can be hundreds of pixels below the display centre.
            fun videoBounds(image: Bitmap): android.graphics.Rect {
                val bounds = android.graphics.Rect()
                var count = 0
                for (y in 0 until image.height step 3) {
                    for (x in range step 3) {
                        val pixel = image.getPixel(x, y)
                        if (Color.red(pixel) > 145 && Color.green(pixel) < 95 && Color.blue(pixel) < 110) {
                            count++
                            bounds.union(x, y, x + 1, y + 1)
                        }
                    }
                }
                assertTrue("Missing video frame for eye $eye", count > 500)
                return bounds
            }
            val video = videoBounds(withPanel)
            val baseline = videoBounds(videoOnly)
            // The sampled surface must retain all four edges, including the saved fill zoom.
            val tolerance = 6
            assertTrue("Eye $eye reframed the game ($video vs $baseline)",
                kotlin.math.abs(video.left - baseline.left) <= tolerance &&
                kotlin.math.abs(video.top - baseline.top) <= tolerance &&
                kotlin.math.abs(video.right - baseline.right) <= tolerance &&
                kotlin.math.abs(video.bottom - baseline.bottom) <= tolerance)
            if (wide) continue
            fun cyanCount(image: Bitmap): Int {
                var count = 0
                for (x in video.right..range.last step 2) {
                    for (y in 0 until image.height step 2) {
                        val pixel = image.getPixel(x, y)
                        if (Color.blue(pixel) > 150 && Color.green(pixel) > 110 &&
                            Color.red(pixel) < Color.blue(pixel) - 55) count++
                    }
                }
                return count
            }
            val shown = cyanCount(withPanel)
            val hidden = cyanCount(videoOnly)
            assertTrue("Missing right monitor on eye $eye ($shown -> $hidden)", shown > hidden + 10)
        }
    }
}
