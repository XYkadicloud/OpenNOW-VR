package com.opencloudgaming.opennow.vr

import kotlin.math.cos
import kotlin.math.sin

/** Build once per layout. One draw call for the entire bank of raised keycaps in each eye. */
internal object VrSpatialMesh {
    private const val SEGMENTS = 24
    private val keys = VrKeyboardLayout().rows

    fun build(source: VrPlane): VrPlane {
        if (source.bend <= 0f) return source
        val p = source.positions
        val tex = source.uv
        val radius = (p[3] - p[0]) / (2 * source.bend)
        val vertexCount = if (source.keys) keys.sumOf { it.size } * 24 else (SEGMENTS + 1) * 2
        val positions = FloatArray(vertexCount * 3)
        val uv = FloatArray(vertexCount * 2)
        var n = 0
        fun vertex(u: Float, v: Float) {
            val angle = (2 * u - 1) * source.bend
            positions[3 * n] = radius * sin(angle)
            positions[3 * n + 1] = p[7] + (p[1] - p[7]) * v
            positions[3 * n + 2] = p[8] + (p[2] - p[8]) * v + radius * (1 - cos(angle))
            uv[2 * n] = tex[0] + (tex[2] - tex[0]) * u
            uv[2 * n + 1] = tex[5] + (tex[1] - tex[5]) * v
            n++
        }
        if (!source.keys) {
            for (i in 0..SEGMENTS) {
                val u = i.toFloat() / SEGMENTS
                vertex(u, 1f)
                vertex(u, 0f)
            }
        } else {
            // Triangulated octagons. Nothing is drawn in the gaps, so the live game or
            // environment remains visible even on devices with opaque Activity buffers.
            val xs = floatArrayOf(-.85f, -.98f, -.98f, -.85f, .85f, .98f, .98f, .85f)
            val ys = floatArrayOf(-1f, -.78f, .78f, 1f, 1f, .78f, -.78f, -1f)
            keys.forEachIndexed { row, cells ->
                val cy = (row + .5f) / keys.size
                cells.indices.forEach { col ->
                    val cx = (col + .5f) / cells.size
                    fun corner(i: Int) = vertex(cx + xs[i] * .46f / cells.size, cy + ys[i] * .445f / keys.size)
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
