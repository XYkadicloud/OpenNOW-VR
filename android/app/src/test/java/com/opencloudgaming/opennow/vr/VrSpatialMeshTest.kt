package com.opencloudgaming.opennow.vr

import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VrSpatialMeshTest {
    private val window = VrWindowLayout(1920, 1080, dock = VrCrop(300, 940, 1620, 1070))
    private val keyboard = VrCrop(120, 650, 1800, 1080)

    private fun meshes(layout: VrWindowLayout, content: VrContent) =
        VrWindowGeometry.build(layout, content).map(VrSpatialMesh::build).onEach { mesh ->
            val p = mesh.positions
            assertEquals(0, p.size % 3)
            assertEquals(p.size / 3 * 2, mesh.uv.size)
            assertTrue(p.all { it.isFinite() })
            assertTrue((2 until p.size step 3).all { p[it] < 0f })
            assertTrue(mesh.uv.all { it in 0f..1f })
        }

    private fun assertSeparated(planes: List<VrPlane>) {
        assertEquals(2, planes.size)
        val main = planes[0].positions
        val lower = planes[1].positions
        val back = main.indices step 3
        val front = lower.indices step 3
        assertTrue(front.minOf { lower[it + 2] } > back.maxOf { main[it + 2] })
        // Curving the sides towards the viewer can close a gap that existed on the flat planes.
        val bottom = back.minOf { main[it + 1] / -main[it + 2] }
        val top = front.maxOf { lower[it + 1] / -lower[it + 2] }
        assertTrue("lower top $top overlaps main bottom $bottom", top < bottom)
    }

    @Test
    fun curvedWindowAndDockKeepTheirDepthOrderAndProjectedGap() {
        val planes = meshes(window, VrContent.APP)
        assertSeparated(planes)
        for (mesh in planes) {
            assertFalse(mesh.triangles)
            val p = mesh.positions
            assertTrue(p.size > 12)
            val center = (p.indices step 6).minBy { kotlin.math.abs(p[it]) }
            assertTrue(p[2] > p[center + 2])
            assertEquals(p[2], p[p.size - 4], 1e-6f)
            assertTrue(mesh.uv[1] > mesh.uv[3])
            assertTrue((4 until mesh.uv.size step 4).all { mesh.uv[it] > mesh.uv[it - 4] })
        }
    }

    @Test
    fun keyboardStaysInFrontOfTheAppDialogAndGameEditorAcrossScreenShapes() {
        for ((w, h) in listOf(1080 to 1920, 1920 to 1080, 2341 to 1081, 3840 to 1080)) {
            val layout = VrWindowLayout(w, h, keyboard = VrCrop(0, h * 3 / 5, w, h))
            val dialog = VrCrop(w / 4, h / 6, 3 * w / 4, 5 * h / 6)
            val editor = VrCrop(w / 8, h / 2, 7 * w / 8, 3 * h / 4)
            assertSeparated(meshes(layout, VrContent.APP))
            assertSeparated(meshes(layout.copy(dialog = dialog), VrContent.GAME_UI))
            val editing = meshes(layout.copy(controls = editor), VrContent.GAME_UI)
            assertSeparated(editing)
            assertTrue(editing.all { mesh ->
                (1 until mesh.positions.size step 3).all { mesh.positions[it] < 0f }
            })
        }
    }

    @Test
    fun gameTypingWithoutAnEditorDrawsOnlySeparatedKeycaps() {
        val keys = meshes(window.copy(keyboard = keyboard), VrContent.GAME_UI).single()
        assertTrue(keys.triangles)
        val rows = VrKeyboardLayout().rows
        val cells = rows.map(::vrKeyboardCells)
        val verticesPerKey = 8 * 3 // One triangle per edge of the octagonal keycap.
        assertEquals(rows.sumOf { it.size } * verticesPerKey * 3, keys.positions.size)
        var start = 0
        var previousBottom = Float.POSITIVE_INFINITY
        for ((rowIndex, row) in rows.withIndex()) {
            var previousRight = Float.NEGATIVE_INFINITY
            var bottom = Float.POSITIVE_INFINITY
            for ((column, key) in row.withIndex()) {
                val vertices = start until start + verticesPerKey * 3 step 3
                val p = keys.positions
                val left = vertices.minOf { p[it] }
                val right = vertices.maxOf { p[it] }
                val top = vertices.maxOf { p[it + 1] }
                val base = vertices.minOf { p[it + 1] }
                assertTrue(key.id, previousRight < left && left < right)
                assertTrue(key.id, previousBottom > top && top > base)
                assertTrue(key.id, cells[rowIndex][column].right > cells[rowIndex][column].left)
                previousRight = right
                bottom = minOf(bottom, base)
                start += verticesPerKey * 3
            }
            previousBottom = bottom
        }
    }

    @Test
    fun bothEyesKeepAGapBesideTheUnmodifiedCinemaEvenWhenTurningRight() {
        val monitor = meshes(window.copy(stats = VrCrop(0, 0, 504, 640)), VrContent.GAME).single().positions
        for (scale in listOf(.5f, 1f, 3f)) for (distance in listOf(.8f, 2.2f, 6f)) {
            for (aspect in listOf(.25f, 16f / 9f, 21f / 9f, 8f)) for (curve in listOf(0f, .5f, 1f)) {
                for (offset in listOf(-1f, 0f, 1f)) {
                    val p = VrScreenGeometry.build(scale, distance, offset, curve, aspect).positions
                    val m = VrMatrix4.identity()
                    VrWindowGeometry.placeStats(m, -p[0], -p[2], offset, VrScreenGeometry.halfHeight(scale))
                    assertEquals(m[5], hypot(m[0], m[2]), 1e-5f)
                    assertEquals(hypot(p[0], p[2]), hypot(m[8], m[10]), 1e-5f)
                    assertEquals(offset, m[13], 0f)
                    for (eye in listOf(-.04f, .04f)) {
                        val left = (monitor.indices step 3).minOf {
                            val x = m[0] * monitor[it] + m[8] * monitor[it + 2]
                            val z = m[2] * monitor[it] + m[10] * monitor[it + 2]
                            atan2(x - eye, -z)
                        }
                        val right = (p.indices step 3).maxOf { atan2(p[it] - eye, -p[it + 2]) }
                        assertTrue("screen $right overlaps monitor $left", left > right + .01f)
                    }
                }
            }
        }
    }

    @Test
    fun gameDrawsOnlyTheClippedStatsMonitor() {
        val layout = window.copy(keyboard = keyboard, controls = VrCrop(10, 10, 1910, 1070))
        assertTrue(meshes(layout, VrContent.GAME).isEmpty())
        assertTrue(meshes(layout.copy(stats = VrCrop(0, -80, 980, 1)), VrContent.GAME).isEmpty())
        val hud = meshes(layout.copy(stats = VrCrop(-10, -8, 980, 72)), VrContent.GAME).single()
        assertFalse(hud.triangles)
        val u = hud.uv.indices step 2
        val v = 1 until hud.uv.size step 2
        assertEquals(.5f / layout.width, u.minOf { hud.uv[it] }, 1e-6f)
        assertEquals(979.5f / layout.width, u.maxOf { hud.uv[it] }, 1e-6f)
        assertEquals(.5f / layout.height, v.minOf { hud.uv[it] }, 1e-6f)
        assertEquals(71.5f / layout.height, v.maxOf { hud.uv[it] }, 1e-6f)
    }

    @Test
    fun libraryDockQuickControlsAndMonitorExcludeAllFourOpaqueCorners() {
        val library = VrWindowLayout(2340, 1080, dock = VrCrop(390, 944, 1950, 1064),
            library = VrCrop(349, 0, 1991, 1080))
        val panels = meshes(library, VrContent.APP)
        assertSeparated(panels)
        val main = panels.first().positions
        assertTrue((main[4] - main[1]) / -main[2] > .70f)
        val stats = meshes(window.copy(stats = VrCrop(0, 0, 504, 640)), VrContent.GAME)
        val controls = meshes(window.copy(controls = VrCrop(60, 80, 1060, 620, 44f)), VrContent.GAME_UI)
        for (mesh in panels + stats + controls) {
            val uv = mesh.uv
            val v = 1 until uv.size step 2
            val top = v.minOf { uv[it] }
            val bottom = v.maxOf { uv[it] }
            for (i in listOf(0, uv.size - 4)) {
                assertTrue(uv[i + 3] > top && uv[i + 1] < bottom)
                assertTrue(uv[i + 3] < uv[i + 1])
            }
        }
    }

    @Test fun monitorTracksMovingAndResizingTheCinemaAtTheReportedAspect() {
        fun size(scale: Float, distance: Float): Float {
            val p = VrScreenGeometry.build(scale, distance, .2f, .3f, 1376f / 640f).positions
            val m = VrMatrix4.identity()
            VrWindowGeometry.placeStats(m, -p[0], -p[2], .2f, VrScreenGeometry.halfHeight(scale))
            val range = hypot(m[8], m[10])
            assertEquals(.2f, m[13], 0f)
            assertEquals(.92f * (p[4] - p[1]), m[5], 1e-5f)
            return m[5] / range
        }
        val original = size(1f, 2.2f)
        val smaller = size(.6f, 2.2f)
        assertTrue(smaller < original * .75f)
        assertTrue(size(.6f, 4.4f) < smaller * .55f)
    }

    @Test fun compactMonitorStaysAboveAndScalesWithTheCinema() {
        fun measure(scale: Float, distance: Float, offset: Float): FloatArray {
            val plane = VrWindowGeometry.build(
                window.copy(stats = VrCrop(0, 0, 672, 112), compactStats = true), VrContent.GAME,
            ).single()
            assertEquals(18f / VrWindowGeometry.COMPACT_STATS_HEIGHT,
                plane.cornerHeight, 1e-6f)
            val screen = VrScreenGeometry.build(scale, distance, offset, .2f, 16f / 9f)
            val model = VrMatrix4.identity()
            VrWindowGeometry.placeCompactStats(model, 0f, distance, offset, VrScreenGeometry.halfHeight(scale))
            assertEquals(distance - .025f, -model[14], 1e-5f)
            assertEquals(offset + VrScreenGeometry.halfHeight(scale) + model[5] * .62f,
                model[13], 1e-5f)
            val gameTop = (screen.positions.indices step 3).maxOf { screen.positions[it + 1] }
            val panelBottom = model[13] - model[5] / 2
            assertTrue("compact panel intersects the game", panelBottom > gameTop)
            return model
        }
        val base = measure(1f, 2.2f, 0f)
        val smaller = measure(.6f, 2.2f, 0f)
        val farther = measure(1f, 4.4f, 0f)
        assertTrue(smaller[5] < base[5])
        assertEquals(base[5], farther[5], 1e-6f)
        assertEquals(.4f, measure(1f, 2.2f, .4f)[13] - base[13], 1e-5f)
    }
}
