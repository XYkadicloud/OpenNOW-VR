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
)

internal data class VrPlane(val positions: FloatArray, val uv: FloatArray)

/** Each plane has its own depth in metres. Only the source texture is shared. */
internal object VrWindowGeometry {
    fun build(layout: VrWindowLayout, content: VrContent): List<VrPlane> {
        if (content == VrContent.GAME || layout.width < 2 || layout.height < 2) return emptyList()
        val full = VrCrop(0, 0, layout.width, layout.height)
        val keyboard = layout.keyboard?.inside(full)
        val dialog = layout.dialog?.inside(full)
        val modal = layout.modal || dialog != null
        val control = if (!modal) layout.controls?.inside(full) else null
        val dock = if (modal || keyboard != null || control != null) null else layout.dock?.inside(full)
        val lower = keyboard ?: dock
        val upper = full.copy(bottom = lower?.top ?: full.bottom)
        val main = (dialog ?: control ?: full).inside(upper)
        val foreground = modal || content == VrContent.GAME_UI
        val result = ArrayList<VrPlane>(2)
        // Use angular dimensions to keep panels apart even on very wide phones.
        val mainWidth = if (dialog != null) 0.94f else if (foreground) 1.16f else 1.36f
        val mainHeight = if (main == null) 0f else minOf(
            if (keyboard != null) .43f else if (dock != null) .63f else .74f,
            mainWidth * main.height / main.width,
        )
        val lowerHeight = if (lower == null) 0f else minOf(
            if (keyboard != null) .34f else .13f, 1.16f * lower.height / lower.width,
        )
        val gap = if (lower == null) 0f else .045f
        val center = (lowerHeight + gap) / 2
        if (main != null) {
            result.add(plane(full, main, if (foreground) 1.48f else 1.92f, center, mainHeight, 0f))
        }
        if (lower != null) {
            result.add(plane(full, lower, if (keyboard != null) 1.16f else 1.42f,
                -(mainHeight + gap) / 2, lowerHeight, if (keyboard != null) .29f else .18f))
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

    /** Center the crop within this eye, including the odd pixel on odd-width displays. */
    fun zoomEdge(edge: Float, eyeCenter: Float, zoom: Float) =
        eyeCenter + (edge - eyeCenter) / zoom.coerceAtLeast(1f)
}
