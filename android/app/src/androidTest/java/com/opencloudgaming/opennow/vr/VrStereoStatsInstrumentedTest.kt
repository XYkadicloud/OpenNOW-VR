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
import androidx.core.view.allViews
import androidx.test.platform.app.InstrumentationRegistry
import com.google.cardboard.sdk.CardboardView
import com.google.cardboard.sdk.HeadTransform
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
    private val previousSettings = VrSession.settings.value

    @After fun leaveVr() {
        compose.runOnUiThread {
            VrSession.setEnabled(false)
            VrSession.setStreamContent(false, false)
            VrSession.updateSettings(previousSettings)
            VrSession.setVideoAspect((previousAspect * 10000).toInt(), 10000)
        }
    }

    @Test fun wideSurfaceKeepsItsBoundsAndZoomInEachEye() = checkMonitor(wide = true)

    // A narrower stream also leaves part of the monitor in the straight-ahead field of view.
    @Test fun readOnlyMonitorAppearsBesideANarrowSurfaceInEachEye() = checkMonitor(wide = false)

    @Test fun movingAndScalingTheCinemaMovesTheWholeMonitorInSingleEyePreview() =
        checkMonitor(wide = true, mono = true)

    @Test fun topMonitorStaysAboveTheCinemaWhileItsScaleAndDistanceChange() =
        checkMonitor(wide = true, mono = true, position = VrStreamMonitorPosition.TOP)

    // Replace only the sensor sample on an emulator. Use the actual SDK projection, lens
    // distortion, production tracking, video surface and monitor texture for both eyes.
    private fun useControlledPose(): HeadTransform {
        val centered = HeadTransform().apply { VrMatrix4.identityInto(headView) }
        val view = compose.runOnIdle {
            compose.activity.window.decorView.allViews.filterIsInstance<VrTheaterView>().single()
        }
        val field = CardboardView::class.java.getDeclaredField("renderer").apply { isAccessible = true }
        val original = field.get(view) as CardboardView.Renderer
        view.queueEvent {
            field.set(view, object : CardboardView.Renderer by original {
                override fun onNewFrame(headTransform: HeadTransform) = original.onNewFrame(centered)
            })
            view.recenter()
        }
        return centered
    }

    private fun checkMonitor(
        wide: Boolean,
        mono: Boolean = false,
        position: VrStreamMonitorPosition = VrStreamMonitorPosition.RIGHT,
    ) {
        val show = mutableStateOf(true)
        val window = compose.activity.window
        compose.runOnUiThread {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
            VrSession.updateSettings(VrSettings.DEFAULT.copy(streamMonitorPosition = position,
                streamMonitorDisplay = VrStreamMonitorDisplay.DETAILED))
            if (mono) {
                VrSession.updateSettings(VrSettings.DEFAULT.copy(viewerMode = VrViewerMode.SIMULATION,
                    screenScale = .8f, screenDistanceMeters = 3.2f, zoomScale = 1f,
                    headTrackingEnabled = false, backgroundEnabled = false,
                    streamMonitorPosition = position, streamMonitorDisplay = VrStreamMonitorDisplay.DETAILED))
                VrSession.setVideoAspect(1376, 640)
            } else if (wide) VrSession.setVideoAspect(1680, 720) else VrSession.setVideoAspect(540, 1080)
            VrSession.setStreamContent(true, false)
            VrSession.setEnabled(true)
        }
        compose.setContent {
            VrWorkspace(window) {
                Box(Modifier.fillMaxSize()) {
                    if (show.value) VrStreamStatsPanel(
                        StreamRuntimeStats(resolution = if (mono) "1376x640" else if (wide) "1680x720" else "540x1080", fps = 60, pingMs = 23,
                            codec = "H265", bitrateKbps = 24500, gameFps = 90, receivedFps = 60,
                            decodedFps = 60, jitterMs = 2.1, packetLossPct = 0.12, decodeMs = 4.8),
                        targetFps = 60, modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
        compose.waitUntil(10000) { VrVideoSurfaceRegistry.target()?.surface?.isValid == true }
        val pose = useControlledPose()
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
        if (mono) {
            val tag = if (position == VrStreamMonitorPosition.TOP) "mono-top" else "mono"
            val near = measureSingleEye(capture("$tag-near"), position)
            compose.runOnIdle { VrSession.updateSettings(VrSession.settings.value.copy(screenDistanceMeters = 4.8f)) }
            val far = measureSingleEye(capture("$tag-far"), position)
            compose.runOnIdle { VrSession.updateSettings(VrSession.settings.value.copy(screenScale = .55f)) }
            val small = measureSingleEye(capture("$tag-small"), position)
            for (i in 0..1) {
                assertTrue(far[i].height().toFloat() / near[i].height() in .60f.. .74f)
                assertTrue(small[i].height().toFloat() / far[i].height() in .62f.. .75f)
            }
            return
        }
        val withPanel = capture(if (wide) "wide-stats" else "stats")
        compose.runOnIdle { show.value = false }
        monitor.assertDoesNotExist()
        val videoOnly = capture(if (wide) "wide-video" else "video")
        if (wide) {
            compose.runOnIdle {
                show.value = true
                val view = window.decorView.allViews.filterIsInstance<VrTheaterView>().single()
                view.queueEvent {
                    VrMatrix4.rotationInto(pose.headView, 0f, 1f, 0f, Math.toRadians(48.0).toFloat())
                }
            }
            assertFullMonitor(capture("wide-right"))
        }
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

    private fun measureSingleEye(image: Bitmap, position: VrStreamMonitorPosition): List<android.graphics.Rect> {
        val game = android.graphics.Rect()
        val stats = android.graphics.Rect()
        for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
            val pixel = image.getPixel(x, y)
            if (Color.red(pixel) > 145 && Color.green(pixel) < 95 && Color.blue(pixel) < 110) {
                game.union(x, y, x + 1, y + 1)
            } else if (Color.blue(pixel) > Color.red(pixel) + 16 && Color.green(pixel) > 12) {
                stats.union(x, y, x + 1, y + 1)
            }
        }
        assertTrue("Missing game or panel: $game, $stats", game.height() > 80 && stats.height() > 20)
        val separated = if (position == VrStreamMonitorPosition.TOP) stats.bottom < game.top
            else stats.left > game.right
        assertTrue("Monitor overlaps or clips: $game, $stats", separated && stats.left > 2 &&
            stats.right < image.width - 2 && stats.top > 2 && stats.bottom < image.height - 2)
        assertTrue("Monitor taller than screen: $game, $stats", stats.height() <= game.height() * 1.1f)
        return listOf(game, stats)
    }

    private fun assertFullMonitor(image: Bitmap) {
        val half = image.width / 2
        for (eye in 0..1) {
            val start = half * eye
            val bounds = android.graphics.Rect()
            for (y in 0 until image.height step 2) {
                for (x in start until start + half step 2) {
                    val pixel = image.getPixel(x, y)
                    if (Color.blue(pixel) > Color.red(pixel) + 16 && Color.green(pixel) > 12) {
                        bounds.union(x, y, x + 1, y + 1)
                    }
                }
            }
            assertTrue("Clipped monitor on eye $eye: $bounds", bounds.height() > 100 &&
                bounds.width().toFloat() / bounds.height() in 0.70f..0.90f &&
                bounds.left > start + 2 && bounds.right < start + half - 2 &&
                bounds.top > 2 && bounds.bottom < image.height - 2)
            // Require text on both sides of the title/codec row and the last decode row.
            for (right in listOf(false, true)) for (bottom in listOf(false, true)) {
                val x0 = bounds.left + (bounds.width() * if (right) .59f else .02f).toInt()
                val y0 = bounds.top + (bounds.height() * if (bottom) .88f else .02f).toInt()
                var count = 0
                for (y in y0 until y0 + bounds.height() / 10) {
                    for (x in x0 until x0 + bounds.width() * 38 / 100) {
                        if (Color.green(image.getPixel(x, y)) > 105) count++
                    }
                }
                assertTrue("Missing text in eye $eye right=$right bottom=$bottom: $count", count > 8)
            }
        }
    }
}
