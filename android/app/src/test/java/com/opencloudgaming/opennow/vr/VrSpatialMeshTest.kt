package com.opencloudgaming.opennow.vr

import org.junit.Assert.assertArrayEquals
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
        val verticesPerKey = 8 * 3 // One triangle per edge of the octagonal keycap.
        assertEquals(rows.sumOf { it.size } * verticesPerKey * 3, keys.positions.size)
        var start = 0
        var previousBottom = Float.POSITIVE_INFINITY
        for (row in rows) {
            var previousRight = Float.NEGATIVE_INFINITY
            var bottom = Float.POSITIVE_INFINITY
            for (label in row) {
                val vertices = start until start + verticesPerKey * 3 step 3
                val p = keys.positions
                val left = vertices.minOf { p[it] }
                val right = vertices.maxOf { p[it] }
                val top = vertices.maxOf { p[it + 1] }
                val base = vertices.minOf { p[it + 1] }
                assertTrue(label, previousRight < left && left < right)
                assertTrue(label, previousBottom > top && top > base)
                previousRight = right
                bottom = minOf(bottom, base)
                start += verticesPerKey * 3
            }
            previousBottom = bottom
        }
    }

    @Test
    fun bothEyesKeepAProjectedGapWithExtremeCinemaAndViewerSettings() {
        val monitor = meshes(window.copy(stats = VrCrop(0, 0, 504, 640)), VrContent.GAME).single().positions
        for (scale in listOf(.4f, 1f, 3f)) for (distance in listOf(.8f, 2.2f, 6f)) {
            for (aspect in listOf(.25f, 16f / 9f, 21f / 9f, 8f)) for (curve in listOf(0f, .5f, 1f)) {
                for (offset in listOf(-1f, 0f, 1f)) {
                    val p = VrScreenGeometry.build(scale, distance, offset, curve, aspect).positions
                    val m = VrMatrix4.identity()
                    VrWindowGeometry.fitBesideStats(m, distance, -p[0], VrScreenGeometry.halfHeight(scale),
                        p[2] + distance, offset)
                    assertEquals(m[0], m[5], 0f)
                    for (eye in listOf(-.04f, .04f)) {
                        val left = (monitor.indices step 3).minOf { (monitor[it] - eye) / -monitor[it + 2] }
                        for (i in p.indices step 3) {
                            val depth = -(m[10] * p[i + 2] + m[14])
                            val x = (p[i] * m[0] + m[12] - eye) / depth
                            val y = (p[i + 1] * m[5] + m[13]) / depth
                            assertTrue(depth > .1f)
                            assertTrue(x > -.75f && x < left - .03f)
                            assertTrue(y in -0.38f..0.38f)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun gameDrawsOnlyTheClippedInwardFacingStatsMonitorOnTheRight() {
        val layout = window.copy(keyboard = keyboard, controls = VrCrop(10, 10, 1910, 1070))
        assertTrue(meshes(layout, VrContent.GAME).isEmpty())
        assertTrue(meshes(layout.copy(stats = VrCrop(0, -80, 980, 1)), VrContent.GAME).isEmpty())
        val hud = meshes(layout.copy(stats = VrCrop(-10, -8, 980, 72)), VrContent.GAME).single()
        assertFalse(hud.triangles)
        val p = hud.positions
        assertEquals(12, p.size)
        assertTrue((p.indices step 3).all { p[it] > 0f })
        assertTrue(p[5] > p[2])
        assertEquals(-p[1], p[7], 1e-6f)
        val l = .5f / layout.width
        val r = 979.5f / layout.width
        val t = .5f / layout.height
        val b = 71.5f / layout.height
        assertArrayEquals(floatArrayOf(l, b, r, b, l, t, r, t), hud.uv, 1e-6f)
    }
}
