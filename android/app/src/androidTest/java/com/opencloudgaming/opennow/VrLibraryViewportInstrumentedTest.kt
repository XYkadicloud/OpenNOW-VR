package com.opencloudgaming.opennow

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.opencloudgaming.opennow.vr.LocalVrFrames
import com.opencloudgaming.opennow.vr.VrContent
import com.opencloudgaming.opennow.vr.VrFrames
import com.opencloudgaming.opennow.vr.VrLibraryViewport
import com.opencloudgaming.opennow.vr.VrSpatialMesh
import com.opencloudgaming.opennow.vr.VrWindowGeometry
import com.opencloudgaming.opennow.vr.VrWindowLayout
import com.opencloudgaming.opennow.vr.VrWorkspace
import com.opencloudgaming.opennow.vr.vrDockBounds
import kotlin.math.abs
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Exercise the production viewport and capture path without starting account or catalog jobs. */
class VrLibraryViewportInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun expandedLibraryAndDockFitAndAcceptDirectionalInput() {
        val window = compose.activity.window
        val third = FocusRequester()
        lateinit var frames: VrFrames
        lateinit var grid: VrShelfPage
        compose.setContent {
            VrWorkspace(window) {
                val input = LocalInputModeManager.current
                val queue = checkNotNull(LocalVrFrames.current)
                SideEffect {
                    frames = queue
                    input.requestInputMode(InputMode.Keyboard)
                }
                VrLibraryViewport(expanded = true) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 62.dp, bottom = 42.dp)) {
                            // Reserve the toolbar, hints and spacing used by the library.
                            val page = VrShelfPage.forGrid(6, maxWidth.value.toInt(),
                                maxHeight.value.toInt(), focusedIndex = 2)
                            SideEffect { grid = page }
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                repeat(page.rows) { row ->
                                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        repeat(page.columns) { column ->
                                            val slot = row * page.columns + column
                                            VrControl("$slot", Icons.Outlined.Explore,
                                                Modifier.weight(1f).testTag("card-$slot")
                                                    .then(if (slot == 2) Modifier.focusRequester(third) else Modifier)) {}
                                        }
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().vrDockBounds().padding(5.dp), horizontalArrangement = Arrangement.End) {
                            VrControl("2D", Icons.Outlined.Smartphone, Modifier.testTag("dock")) {}
                        }
                    }
                }
            }
        }
        // BoxWithConstraints creates its cards during measurement. Start the navigation
        // sequence once all six focus targets have attached, as in the populated catalog.
        compose.runOnIdle { assertTrue(third.requestFocus()) }
        compose.onNodeWithTag("card-2").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        val sixth = compose.onNodeWithTag("card-5")
        sixth.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("dock").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        sixth.assertIsFocused()
        assertEquals(3, grid.columns)
        assertEquals(2, grid.rows)

        // Pull a real PixelCopy frame before GL consumes it. This also checks that the two
        // bounds modifiers report crops in the same coordinate space on wide displays.
        var captured: VrWindowLayout? = null
        compose.runOnIdle { frames.activate(true) }
        try {
            compose.waitUntil(5_000) {
                compose.runOnUiThread {
                    val frame = frames.take()
                    if (frame == null) frames.capture(window, VrContent.APP) else {
                        captured = frame.layout
                        frames.release(frame)
                    }
                }
                captured != null
            }
        } finally {
            compose.runOnUiThread { frames.activate(false) }
        }
        val layout = checkNotNull(captured)
        val library = checkNotNull(layout.library)
        val dock = checkNotNull(layout.dock)
        assertEquals(800f / 526f, library.width.toFloat() / library.height, .01f)
        assertEquals(dock, dock.inside(library))
        val planes = VrWindowGeometry.build(layout.copy(monocular = true), VrContent.APP)
        assertEquals(2, planes.size)
        for (plane in planes) {
            val positions = VrSpatialMesh.build(plane).positions
            for (i in positions.indices step 3) {
                assertTrue(abs(positions[i + 1]) / -positions[i + 2] < tan(Math.PI / 8))
            }
        }
    }
}
