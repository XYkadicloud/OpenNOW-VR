package com.opencloudgaming.opennow.vr

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.tan
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VrWindowGeometryTest {
    private val window = VrWindowLayout(1920, 1080, dock = VrCrop(300, 940, 1620, 1070))
    private val keyboard = VrCrop(120, 650, 1800, 1080)
    private val controls = VrCrop(80, 64, 1840, 1016)
    private val dialog = VrCrop(440, 150, 1480, 820)

    private fun assertCrop(layout: VrWindowLayout, plane: VrPlane, crop: VrCrop) {
        val p = plane.positions
        assertEquals(12, p.size)
        assertTrue(p.all { it.isFinite() })
        assertTrue((2..11 step 3).all { p[it] < 0f })
        assertTrue(p[1] < p[7])
        // Measure the tilted edge in 3D so the intentional tilt doesn't count as stretching.
        val height = hypot(p[7] - p[1], p[8] - p[2])
        assertEquals(crop.toString(), crop.width.toFloat() / crop.height, (p[3] - p[0]) / height, 1e-4f)

        // The strip starts at bottom left. The source is a top-down bitmap.
        val l = (crop.left + .5f) / layout.width
        val t = (crop.top + .5f) / layout.height
        val r = (crop.right - .5f) / layout.width
        val b = (crop.bottom - .5f) / layout.height
        assertArrayEquals(crop.toString(), floatArrayOf(l, b, r, b, l, t, r, t), plane.uv, 1e-6f)
    }

    private fun assertSeparated(planes: List<VrPlane>) {
        assertEquals(2, planes.size)
        val main = planes[0].positions
        val lower = planes[1].positions
        val vertices = 0..9 step 3
        assertTrue(lower[2] > lower[8])
        assertTrue(vertices.minOf { lower[it + 2] } > vertices.maxOf { main[it + 2] })
        // Compare projected heights, since a gap in world coordinates can still overlap on screen.
        val mainBottom = vertices.minOf { main[it + 1] / -main[it + 2] }
        val lowerTop = vertices.maxOf { lower[it + 1] / -lower[it + 2] }
        assertTrue("lower top $lowerTop overlaps main bottom $mainBottom", lowerTop < mainBottom)
    }

    @Test
    fun compactAndDetailedStatsUseTheirOwnRoundedPanelGeometry() {
        val bounds = VrCrop(0, 0, 1920, 200)
        val detailedLayout = VrWindowLayout(1920, 1080, stats = bounds)
        val compactLayout = detailedLayout.copy(compactStats = true)
        val detailed = VrWindowGeometry.build(detailedLayout, VrContent.GAME).single()
        val compact = VrWindowGeometry.build(compactLayout, VrContent.GAME).single()

        assertEquals(0.7875f * 200f / 1920f, detailed.positions[7] - detailed.positions[1], 1e-5f)
        assertEquals(0.625f, compact.positions[7] - compact.positions[1], 1e-5f)
        assertEquals(20f / 320f, detailed.cornerHeight, 1e-6f)
        assertEquals(18f / 112f, compact.cornerHeight, 1e-6f)
    }

    @Test
    fun streamMonitorPositionAndOffsetsChangeItsWorldTransform() {
        val defaults = VrMatrix4.identity()
        VrWindowGeometry.placeStreamMonitor(
            out = defaults,
            position = VrStreamMonitorPosition.TOP,
            compact = true,
            edgeX = 1f,
            edgeDepth = 2f,
            centerX = .2f,
            depth = 2.2f,
            centerY = .1f,
            halfHeight = .8f,
            aspect = VrWindowGeometry.statsAspect(compact = true),
            scale = 1f,
            offsetX = 0f,
            offsetY = 0f,
            depthOffset = 0f,
        )
        val adjusted = VrMatrix4.identity()
        VrWindowGeometry.placeStreamMonitor(
            out = adjusted,
            position = VrStreamMonitorPosition.TOP,
            compact = true,
            edgeX = 1f,
            edgeDepth = 2f,
            centerX = .2f,
            depth = 2.2f,
            centerY = .1f,
            halfHeight = .8f,
            aspect = VrWindowGeometry.statsAspect(compact = true),
            scale = 1.4f,
            offsetX = .3f,
            offsetY = -.2f,
            depthOffset = .5f,
        )
        assertTrue(defaults[13] > .1f + .8f)
        assertEquals("top monitor must use the requested physical depth",
            -(2.2f - .025f), -defaults[10] + defaults[14], 1e-5f)
        val bottomAtScreenDepth = (defaults[13] - defaults[5] / 2f) *
            2.2f / (defaults[10] - defaults[14])
        assertTrue("top monitor must clear the cinema in projection", bottomAtScreenDepth > .1f + .8f)
        assertEquals(.3f, adjusted[12] - defaults[12], 1e-5f)
        assertEquals(-.2f + (adjusted[5] - defaults[5]) * .62f,
            adjusted[13] - defaults[13], 1e-5f)
        assertEquals(-.5f, adjusted[14] - defaults[14], 1e-5f)
        assertTrue(adjusted[5] > defaults[5])

        val right = VrMatrix4.identity()
        VrWindowGeometry.placeStreamMonitor(
            out = right,
            position = VrStreamMonitorPosition.RIGHT,
            compact = false,
            edgeX = 1.5f,
            edgeDepth = 2f,
            centerX = 0f,
            depth = 2.2f,
            centerY = 0f,
            halfHeight = .8f,
            aspect = VrWindowGeometry.statsAspect(compact = false),
            scale = 1f,
            offsetX = 0f,
            offsetY = 0f,
            depthOffset = 0f,
        )
        assertTrue("side-facing geometry must rotate around the viewer", kotlin.math.abs(right[2]) > .01f)
        // The captured monitor's source plane is at z = -1. Its transformed center must stay
        // at the edge's range, including rotation, without an extra forward/back translation.
        assertEquals(kotlin.math.hypot(1.5f, 2f),
            kotlin.math.hypot(-right[8] + right[12], -right[10] + right[14]), 1e-5f)
    }

    @Test
    fun dockAndKeyboardStayBelowTheWindowAcrossDisplayShapes() {
        val sizes = listOf(1024 to 768, 1920 to 1080, 2520 to 1080, 3840 to 1080, 1080 to 1920, 2341 to 1081)
        for ((w, h) in sizes) {
            val dock = VrCrop(w / 6, h * 9 / 10, w * 5 / 6, h)
            val keys = VrCrop(0, h * 3 / 5, w, h)
            for (lower in listOf(dock, keys)) {
                val layout = VrWindowLayout(w, h, dock = dock, keyboard = keys.takeIf { lower == keys })
                val planes = VrWindowGeometry.build(layout, VrContent.APP)
                assertSeparated(planes)
                assertCrop(layout, planes[0], VrCrop(0, 0, w, lower.top))
                assertCrop(layout, planes[1], lower)
            }
        }
    }

    @Test
    fun monocularLibraryFitsHeaderAndDockWithoutReducingTheStereoGrid() {
        val halfHeight = tan(Math.PI / 8).toFloat()
        for ((w, h) in listOf(2360 to 1080, 1920 to 1080, 1024 to 768, 2341 to 1081)) {
            val scale = minOf(w / 800f, h / 526f)
            val x = (w - 800f * scale) / 2
            val y = (h - 526f * scale) / 2
            fun crop(l: Int, t: Int, r: Int, b: Int) = VrCrop(
                (x + scale * l).toInt(), (y + scale * t).toInt(),
                (x + scale * r).toInt(), (y + scale * b).toInt(),
            )
            val layout = VrWindowLayout(w, h, dock = crop(20, 460, 780, 518), library = crop(0, 0, 800, 526))
            val stereo = VrWindowGeometry.build(layout, VrContent.APP)
            val mono = VrWindowGeometry.build(layout.copy(monocular = true), VrContent.APP)
            assertEquals(1.34f, 2 * stereo[0].positions[3] / -stereo[0].positions[2], 1e-5f)
            assertSeparated(mono)
            for ((i, plane) in mono.withIndex()) {
                assertArrayEquals(stereo[i].uv, plane.uv, 0f)
                val p = VrSpatialMesh.build(plane).positions
                for (v in p.indices step 3) {
                    assertTrue("$w x $h panel $i exceeds horizontal field", abs(p[v]) / -p[v + 2] < halfHeight * w / h)
                    assertTrue("$w x $h panel $i exceeds vertical field", abs(p[v + 1]) / -p[v + 2] < halfHeight)
                }
            }
        }
    }

    @Test
    fun streamControlsReplaceDockAndAreClippedAboveKeyboard() {
        val layout = window.copy(controls = controls)
        assertCrop(layout, VrWindowGeometry.build(layout, VrContent.GAME_UI).single(), controls)
        val planes = VrWindowGeometry.build(layout.copy(keyboard = keyboard), VrContent.GAME_UI)
        assertSeparated(planes)
        assertCrop(layout, planes[0], controls.copy(bottom = keyboard.top))
        assertCrop(layout, planes[1], keyboard)
    }

    @Test
    fun modalSuppressesDockAndControlsBeforeDialogMeasurement() {
        val layout = window.copy(controls = controls, modal = true)
        val modal = VrWindowGeometry.build(layout, VrContent.APP).single()
        assertCrop(layout, modal, VrCrop(0, 0, layout.width, layout.height))
        val background = VrWindowGeometry.build(window.copy(dock = null), VrContent.APP).single()
        assertTrue(modal.positions[2] > background.positions[2])
    }

    @Test
    fun measuredDialogWinsOverControlsAndKeepsKeyboardInFront() {
        val layout = window.copy(controls = controls, dialog = dialog)
        assertCrop(layout, VrWindowGeometry.build(layout, VrContent.APP).single(), dialog)
        val planes = VrWindowGeometry.build(layout.copy(keyboard = keyboard), VrContent.GAME_UI)
        assertSeparated(planes)
        assertCrop(layout, planes[0], dialog.copy(bottom = keyboard.top))
        assertCrop(layout, planes[1], keyboard)
    }

    @Test
    fun cropClipsAllEdgesAndRejectsEmptyOrSinglePixelIntersections() {
        val bounds = VrCrop(10, 20, 200, 100)
        assertEquals(bounds, VrCrop(-1, -2, 320, 240).inside(bounds))
        assertEquals(VrCrop(198, 98, 200, 100), VrCrop(198, 98, 250, 180).inside(bounds))
        assertNull(VrCrop(199, 20, 201, 90).inside(bounds))
        assertNull(VrCrop(10, 19, 50, 21).inside(bounds))
        assertNull(VrCrop(15, 120, 90, 150).inside(bounds))
        assertNull(VrCrop(50, 60, 20, 30).inside(bounds))
    }

    @Test
    fun fullHeightKeyboardLeavesNoDegenerateMainPlane() {
        val layout = window.copy(keyboard = VrCrop(-5, -4, 2000, 1200))
        val plane = VrWindowGeometry.build(layout, VrContent.APP).single()
        assertCrop(layout, plane, VrCrop(0, 0, layout.width, layout.height))
    }

    @Test
    fun gameAndUnmeasuredWindowsDoNotDrawUi() {
        assertTrue(VrWindowGeometry.build(window.copy(dialog = dialog, keyboard = keyboard), VrContent.GAME).isEmpty())
        for (size in listOf(-1, 0, 1)) {
            assertTrue(VrWindowGeometry.build(window.copy(width = size), VrContent.APP).isEmpty())
            assertTrue(VrWindowGeometry.build(window.copy(height = size), VrContent.GAME_UI).isEmpty())
        }
        val tiny = VrWindowLayout(2, 2)
        assertCrop(tiny, VrWindowGeometry.build(tiny, VrContent.APP).single(), VrCrop(0, 0, 2, 2))
    }

    @Test
    fun monoZoomKeepsTheCenterFixedAndNeverExpandsOutsideTheTexture() {
        for (zoom in listOf(-1f, 0f, .75f, VrRanges.ZOOM_MIN)) {
            assertEquals(0f, VrWindowGeometry.zoomEdge(0f, .5f, zoom), 1e-6f)
            assertEquals(1f, VrWindowGeometry.zoomEdge(1f, .5f, zoom), 1e-6f)
        }
        assertEquals(.25f, VrWindowGeometry.zoomEdge(0f, .5f, 2f), 1e-6f)
        assertEquals(.75f, VrWindowGeometry.zoomEdge(1f, .5f, 2f), 1e-6f)
    }

    @Test
    fun stereoZoomPreservesEachEyeCenterAndDoesNotCrossTheSeam() {
        for (width in listOf(1920, 1921)) {
            val seam = (width / 2).toFloat() / width
            for ((left, right) in listOf(0f to seam, seam to 1f)) {
                val center = (left + right) / 2
                for (zoom in listOf(VrRanges.ZOOM_MIN, 1.35f, VrRanges.ZOOM_MAX)) {
                    val l = VrWindowGeometry.zoomEdge(left, center, zoom)
                    val r = VrWindowGeometry.zoomEdge(right, center, zoom)
                    assertTrue(l >= left - 1e-6f && l < center && r > center && r <= right + 1e-6f)
                    assertEquals(center, (l + r) / 2, 1e-6f)
                    assertEquals((right - left) / zoom, r - l, 1e-6f)
                }
            }
        }
    }
}
