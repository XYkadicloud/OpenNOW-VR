package com.opencloudgaming.opennow.vr

import kotlin.math.cos
import kotlin.math.sin

/** Pixel coordinates in the app window. The stereo SurfaceView is a separate layer. */
internal data class VrCrop(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top

    fun inside(window: VrCrop): VrCrop? {
        val clipped = VrCrop(maxOf(left, window.left), maxOf(top, window.top),
            minOf(right, window.right), minOf(bottom, window.bottom))
        return clipped.takeIf { it.width > 1 && it.height > 1 }
    }
}

internal data class VrWindowLayout(
    val width: Int,
    val height: Int,
    val dock: VrCrop? = null,
    val keyboard: VrCrop? = null,
    val controls: VrCrop? = null,
    val dialog: VrCrop? = null,
    val modal: Boolean = false,
    val stats: VrCrop? = null,
)

internal data class VrPlane(
    val positions: FloatArray,
    val uv: FloatArray,
    val bend: Float = 0f,
    val keys: Boolean = false,
    val triangles: Boolean = false,
)

/** Each plane has its own depth in metres. Only the source texture is shared. */
internal object VrWindowGeometry {
    fun build(layout: VrWindowLayout, content: VrContent): List<VrPlane> {
        if (layout.width < 2 || layout.height < 2) return emptyList()
        val full = VrCrop(0, 0, layout.width, layout.height)
        if (content == VrContent.GAME) {
            val stats = layout.stats?.inside(full) ?: return emptyList()
            // A portrait monitor to the right of the cinema. Its outer edge turns towards
            // the viewer. Both eyes see the same world points with their own eye transforms.
            val depth = 1.85f
            val h = minOf(.52f, .41f * stats.height / stats.width)
            val monitor = plane(full, stats, depth, 0f, h, 0f)
            val points = monitor.positions
            val yaw = .43f
            for (i in points.indices step 3) {
                val x = points[i]
                points[i] = .47f * depth + x * cos(yaw)
                points[i + 2] += x * sin(yaw)
            }
            return listOf(monitor)
        }
        val keyboard = layout.keyboard?.inside(full)
        val dialog = layout.dialog?.inside(full)
        val modal = layout.modal || dialog != null
        val control = if (!modal) layout.controls?.inside(full) else null
        val dock = if (modal || keyboard != null || control != null) null else layout.dock?.inside(full)
        val lower = keyboard ?: dock
        val upper = full.copy(bottom = lower?.top ?: full.bottom)
        val typingInGame = content == VrContent.GAME_UI && keyboard != null && !modal
        val main = (dialog ?: control ?: full.takeUnless { typingInGame })?.inside(upper)
        val foreground = modal || content == VrContent.GAME_UI
        val result = ArrayList<VrPlane>(2)
        // Use angular dimensions to keep panels apart even on very wide phones.
        val mainWidth = if (dialog != null) 1.07f else if (typingInGame) .99f else if (foreground) 1.12f else 1.34f
        val mainHeight = if (main == null) 0f else minOf(
            if (keyboard != null) .43f else if (dock != null) .63f else .74f,
            mainWidth * main.height / main.width,
        )
        val lowerHeight = if (lower == null) 0f else minOf(
            if (keyboard != null) .39f else .15f, 1.18f * lower.height / lower.width,
        )
        val gap = if (lower == null) 0f else .055f
        // Keep the live game's central login fields visible above the editor.
        val center = if (typingInGame) -.125f else (lowerHeight + gap) / 2
        if (main != null) {
            result.add(plane(full, main, if (foreground) 1.48f else 1.92f, center, mainHeight, 0f)
                .copy(bend = if (dialog != null) .14f else .30f))
        }
        if (lower != null) {
            result.add(plane(full, lower, if (keyboard != null) 1.16f else 1.42f,
                center - (mainHeight + lowerHeight) / 2 - gap, lowerHeight,
                if (keyboard != null) .48f else .23f).copy(
                    bend = if (keyboard != null) .49f else .34f, keys = keyboard != null,
                ))
        }
        return result
    }

    private fun plane(full: VrCrop, crop: VrCrop, depth: Float, center: Float, height: Float, tilt: Float): VrPlane {
        val half = height * depth / 2
        val x = half * crop.width / crop.height
        val y = center * depth
        val dy = half * cos(tilt)
        val dz = half * sin(tilt)
        val l = (crop.left + .5f) / full.width
        val r = (crop.right - .5f) / full.width
        val t = (crop.top + .5f) / full.height
        val b = (crop.bottom - .5f) / full.height
        return VrPlane(
            floatArrayOf(-x, y - dy, -depth + dz, x, y - dy, -depth + dz,
                -x, y + dy, -depth - dz, x, y + dy, -depth - dz),
            floatArrayOf(l, b, r, b, l, t, r, t),
        )
    }

    /**
     * Fit the whole cinema left of the monitor without stretching the decoded image.
     * Distances here are metres. The curved edge is the nearest point on the screen, so
     * bounding it also bounds all interior vertices, even for a very wide curved screen.
     * Recomputed only when the video mesh or passthrough layout changes.
     */
    fun fitBesideStats(
        out: FloatArray, distance: Float, halfWidth: Float, halfHeight: Float, edgeRise: Float,
        verticalOffset: Float,
    ) {
        val d = distance.coerceAtLeast(1.65f)
        val k = minOf(d / distance, .45f * d / (halfWidth + .45f * edgeRise),
            .36f * d / (halfHeight + .36f * edgeRise))
        val near = d - k * edgeRise
        val room = (.37f * near - k * halfHeight).coerceAtLeast(0f)
        VrMatrix4.identityInto(out)
        out[0] = k
        out[5] = k
        out[10] = k
        out[12] = minOf(0f, .195f * near - k * halfWidth)
        out[13] = (k * verticalOffset).coerceIn(-room, room) - k * verticalOffset
        out[14] = k * distance - d
    }

    /** Center the crop within this eye, including the odd pixel on odd-width displays. */
    fun zoomEdge(edge: Float, eyeCenter: Float, zoom: Float) =
        eyeCenter + (edge - eyeCenter) / zoom.coerceAtLeast(1f)
}
