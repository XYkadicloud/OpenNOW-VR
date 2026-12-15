package com.opencloudgaming.opennow.vr

import kotlin.math.atan
import kotlin.math.atan2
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
    val library: VrCrop? = null,
)

internal data class VrPlane(
    val positions: FloatArray,
    val uv: FloatArray,
    val bend: Float = 0f,
    val keys: Boolean = false,
    val triangles: Boolean = false,
    /** Radius as a fraction of the panel height, before curvature or tilt. */
    val cornerHeight: Float = 0f,
)

/** Each plane has its own depth in metres. Only the source texture is shared. */
internal object VrWindowGeometry {
    private const val MONITOR_WIDTH = .41f
    private const val MONITOR_DEPTH = 1.85f

    fun build(layout: VrWindowLayout, content: VrContent): List<VrPlane> {
        if (layout.width < 2 || layout.height < 2) return emptyList()
        val full = VrCrop(0, 0, layout.width, layout.height)
        if (content == VrContent.GAME) {
            val stats = layout.stats?.inside(full) ?: return emptyList()
            // Local coordinates. The renderer positions only this mesh when the game changes.
            val h = minOf(.52f, MONITOR_WIDTH * stats.height / stats.width)
            return listOf(plane(full, stats, MONITOR_DEPTH, 0f, h, 0f).copy(cornerHeight = 20f / 320f))
        }
        val keyboard = layout.keyboard?.inside(full)
        val dialog = layout.dialog?.inside(full)
        val modal = layout.modal || dialog != null
        val control = if (!modal) layout.controls?.inside(full) else null
        val dock = if (modal || keyboard != null || control != null) null else layout.dock?.inside(full)
        val lower = keyboard ?: dock
        val upper = full.copy(bottom = lower?.top ?: full.bottom)
        val typingInGame = content == VrContent.GAME_UI && keyboard != null && !modal
        val library = if (dock != null) layout.library?.inside(upper) else null
        val main = (dialog ?: control ?: library ?: full.takeUnless { typingInGame })?.inside(upper)
        val foreground = modal || content == VrContent.GAME_UI
        val result = ArrayList<VrPlane>(2)
        // Use angular dimensions to keep panels apart even on very wide phones.
        val mainWidth = if (dialog != null) 1.07f else if (typingInGame) .99f else if (foreground) 1.12f else 1.34f
        val mainHeight = if (main == null) 0f else minOf(
            if (keyboard != null) .43f else if (library != null) .79f else if (dock != null) .63f else .74f,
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
                .copy(bend = if (dialog != null) .14f else .30f,
                    cornerHeight = if (library != null) .045f else 0f))
        }
        if (lower != null) {
            result.add(plane(full, lower, if (keyboard != null) 1.16f else 1.42f,
                center - (mainHeight + lowerHeight) / 2 - gap, lowerHeight,
                if (keyboard != null) .48f else .23f).copy(
                    bend = if (keyboard != null) .49f else .34f, keys = keyboard != null,
                    cornerHeight = if (dock != null) 28f / 58f else 0f,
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
     * Rotate the monitor around the viewer to clear the actual right edge of the cinema.
     * Only its model matrix changes. Even with a large screen or zoom, looking right reveals
     * the rest of the monitor without shifting the game. Allow for both eyes at short distances.
     */
    fun placeStats(out: FloatArray, edgeX: Float, edgeDepth: Float, centerY: Float) {
        val yaw = atan2(edgeX, edgeDepth) + atan(MONITOR_WIDTH / 2) + .055f
        VrMatrix4.identityInto(out)
        out[0] = cos(yaw)
        out[2] = sin(yaw)
        out[8] = -out[2]
        out[10] = out[0]
        out[13] = MONITOR_DEPTH * centerY / kotlin.math.hypot(edgeX, edgeDepth).coerceAtLeast(.1f)
    }

    /** Center the crop within this eye, including the odd pixel on odd-width displays. */
    fun zoomEdge(edge: Float, eyeCenter: Float, zoom: Float) =
        eyeCenter + (edge - eyeCenter) / zoom.coerceAtLeast(1f)
}
