package com.opencloudgaming.opennow.vr

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Build once per layout. One draw call for the entire bank of raised keycaps in each eye. */
internal object VrSpatialMesh {
    private const val SEGMENTS = 24
    private const val CORNER_STEPS = 10
    private val keys = VrKeyboardLayout().rows
    private val keyCells = keys.map(::vrKeyboardCells)

    fun build(source: VrPlane): VrPlane {
        if (source.bend <= 0f && source.cornerHeight <= 0f) return source
        val p = source.positions
        val tex = source.uv
        val width = p[3] - p[0]
        val height = hypot(p[7] - p[1], p[8] - p[2])
        val radius = if (source.bend > 0f) width / (2 * source.bend) else 0f
        val corner = minOf(source.cornerHeight * height, width * .49f, height * .49f)
        val steps = if (corner > 0f) CORNER_STEPS else 0
        val middle = if (source.bend > 0f) SEGMENTS else 1
        val vertexCount = if (source.keys) keys.sumOf { it.size } * 24 else (middle + 1 + steps * 2) * 2
        val positions = FloatArray(vertexCount * 3)
        val uv = FloatArray(vertexCount * 2)
        var n = 0
        fun vertex(u: Float, v: Float) {
            val angle = (2 * u - 1) * source.bend
            positions[3 * n] = if (radius > 0f) radius * sin(angle) else p[0] + width * u
            positions[3 * n + 1] = p[7] + (p[1] - p[7]) * v
            positions[3 * n + 2] = p[8] + (p[2] - p[8]) * v + radius * (1 - cos(angle))
            uv[2 * n] = tex[0] + (tex[2] - tex[0]) * u
            uv[2 * n + 1] = tex[5] + (tex[1] - tex[5]) * v
            n++
        }
        if (!source.keys) {
            // PixelCopy includes the opaque Activity underneath Compose's rounded corners.
            // Trim both edges of the strip along a circular arc, keeping UVs on the same arc.
            val inset = corner / width
            fun column(u: Float, cut: Float) {
                vertex(u, 1f - cut)
                vertex(u, cut)
            }
            fun arc(i: Int, right: Boolean) {
                val angle = (kotlin.math.PI * .5 * i / steps).toFloat()
                val u = inset * (1f - cos(angle))
                column(if (right) 1f - u else u, corner / height * (1f - sin(angle)))
            }
            for (i in 0 until steps) arc(i, false)
            for (i in 0..middle) column(inset + (1f - 2f * inset) * i / middle, 0f)
            for (i in steps - 1 downTo 0) arc(i, true)
        } else {
            // Triangulated octagons. Nothing is drawn in the gaps, so the live game or
            // environment remains visible even on devices with opaque Activity buffers.
            val xs = floatArrayOf(-.85f, -.98f, -.98f, -.85f, .85f, .98f, .98f, .85f)
            val ys = floatArrayOf(-1f, -.78f, .78f, 1f, 1f, .78f, -.78f, -1f)
            keyCells.forEachIndexed { row, cells ->
                val cy = (row + .5f) / keyCells.size
                cells.forEach { cell ->
                    val cx = cell.center
                    val halfWidth = (cell.right - cell.left) * .5f
                    fun corner(i: Int) = vertex(cx + xs[i] * halfWidth * .92f, cy + ys[i] * .445f / keyCells.size)
                    for (i in xs.indices) {
                        vertex(cx, cy)
                        corner(i)
                        corner((i + 1) % xs.size)
                    }
                }
            }
        }
        return VrPlane(positions, uv, triangles = source.keys)
    }
}
