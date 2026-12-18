package com.opencloudgaming.opennow.vr

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Pixel coordinates in the app window. The stereo SurfaceView is a separate layer. */
internal data class VrCrop(
    val left: Int, val top: Int, val right: Int, val bottom: Int, val cornerRadiusPx: Float = 0f,
) {
    val width get() = right - left
    val height get() = bottom - top

    fun inside(window: VrCrop): VrCrop? {
        val clipped = copy(maxOf(left, window.left), maxOf(top, window.top),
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
    val monocular: Boolean = false,
    val compactStats: Boolean = false,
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
    const val STATS_WIDTH = 252
    const val STATS_HEIGHT = 320
    const val STATS_RADIUS = 20
    const val COMPACT_STATS_WIDTH = 672
    const val COMPACT_STATS_HEIGHT = 112
    private const val COMPACT_STATS_ASPECT = COMPACT_STATS_WIDTH.toFloat() / COMPACT_STATS_HEIGHT
    private const val STATS_ASPECT = STATS_WIDTH.toFloat() / STATS_HEIGHT

    fun statsAspect(compact: Boolean): Float =
        if (compact) COMPACT_STATS_ASPECT else STATS_ASPECT

    fun build(layout: VrWindowLayout, content: VrContent): List<VrPlane> {
        if (layout.width < 2 || layout.height < 2) return emptyList()
        val full = VrCrop(0, 0, layout.width, layout.height)
        if (content == VrContent.GAME) {
            val stats = layout.stats?.inside(full) ?: return emptyList()
            // Local coordinates. The renderer positions only this mesh when the game changes.
            val h = if (layout.compactStats) minOf(1f, COMPACT_STATS_ASPECT * stats.height / stats.width)
                else minOf(1f, STATS_ASPECT * stats.height / stats.width)
            return listOf(plane(full, stats, 1f, 0f, h, 0f)
                .copy(cornerHeight = if (layout.compactStats) 18f / COMPACT_STATS_HEIGHT else
                    STATS_RADIUS.toFloat() / STATS_HEIGHT))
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
        var mainHeight = if (main == null) 0f else minOf(
            if (keyboard != null) .43f else if (library != null) .79f else if (dock != null) .63f else .74f,
            mainWidth * main.height / main.width,
        )
        var lowerHeight = if (lower == null) 0f else minOf(
            if (keyboard != null) .39f else .15f, 1.18f * lower.height / lower.width,
        )
        var gap = if (lower == null) 0f else .055f
        if (library != null && layout.monocular) {
            // Cardboard's single-eye preview spans 2*tan(22.5°) at unit depth. Reserve
            // room for the curved edges and tilted dock, keeping both panels proportional.
            val span = .72f
            val scale = minOf(1f, span / (mainHeight + gap + lowerHeight),
                span * layout.width / layout.height / mainWidth)
            mainHeight *= scale
            lowerHeight *= scale
            gap *= scale
        }
        // Keep the live game's central login fields visible above the editor.
        val center = if (typingInGame) -.125f else (lowerHeight + gap) / 2
        if (main != null) {
            result.add(plane(full, main, if (foreground) 1.48f else 1.92f, center, mainHeight, 0f)
                .copy(bend = if (dialog != null) .14f else .30f,
                    cornerHeight = if (library != null) .045f else main.cornerRadiusPx / main.height))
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
    fun placeStats(out: FloatArray, edgeX: Float, edgeDepth: Float, centerY: Float, halfHeight: Float) {
        // Match the range of the cinema's curved edge. Cap angular height at very close range.
        val range = hypot(edgeX, edgeDepth).coerceAtLeast(.1f)
        val height = minOf(2f * halfHeight * .92f, .52f * range)
        val gap = (.12f * height / range).coerceIn(.018f, .06f)
        val yaw = atan2(edgeX, edgeDepth) + atan(.5f * STATS_ASPECT * height / range) + gap
        val c = cos(yaw)
        val s = sin(yaw)
        VrMatrix4.identityInto(out)
        out[0] = c * height
        out[2] = s * height
        out[5] = height
        out[8] = -s * range
        out[10] = c * range
        out[13] = centerY
    }

    /** Place the compact monitor above the cinema, following its scale, distance and offset. */
    fun placeCompactStats(out: FloatArray, centerX: Float, depth: Float, centerY: Float, halfHeight: Float) {
        val panelHeight = (halfHeight * .28f).coerceAtLeast(.04f)
        VrMatrix4.identityInto(out)
        out[0] = panelHeight
        out[5] = panelHeight
        out[10] = 1f
        out[12] = centerX
        out[13] = centerY + halfHeight + panelHeight * .62f
        out[14] = -depth + .025f
    }

    /**
     * Place the VR stream monitor relative to the stream screen.
     *
     * The source panel's aspect ratio comes from its captured Compose bounds. Depth offset moves
     * the panel along the viewer's forward axis, while offsets move its center in world metres.
     * The compact bar is height-limited when placed on the right so its wide source aspect cannot
     * consume the whole field of view.
     */
    fun placeStreamMonitor(
        out: FloatArray,
        position: VrStreamMonitorPosition,
        compact: Boolean,
        edgeX: Float,
        edgeDepth: Float,
        centerX: Float,
        depth: Float,
        centerY: Float,
        halfHeight: Float,
        aspect: Float,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        depthOffset: Float,
    ) {
        val safeAspect = aspect.coerceIn(.2f, 8f)
        val safeScale = scale.coerceIn(VrRanges.STREAM_MONITOR_SCALE_MIN, VrRanges.STREAM_MONITOR_SCALE_MAX)
        when (position) {
            VrStreamMonitorPosition.TOP -> {
                val panelDepth = (depth - .025f + depthOffset).coerceIn(.5f, 8f)
                val baseHeight = (if (compact) {
                    minOf(halfHeight * .28f, panelDepth * .16f)
                } else {
                    minOf(halfHeight * .58f, panelDepth * .40f)
                }).coerceAtLeast(.04f)
                val panelHeight = baseHeight * safeScale
                VrMatrix4.identityInto(out)
                out[0] = panelHeight
                out[5] = panelHeight
                out[10] = 1f
                out[12] = centerX + offsetX
                out[13] = centerY + halfHeight + panelHeight * .62f + offsetY
                // The captured source plane is already at z = -1.
                out[14] = 1f - panelDepth
            }
            VrStreamMonitorPosition.RIGHT -> {
                val baselineRange = hypot(edgeX, edgeDepth).coerceAtLeast(.1f)
                val panelDepth = (baselineRange + depthOffset).coerceIn(.5f, 8f)
                val heightLimit = if (compact) .52f * baselineRange / safeAspect else .52f * baselineRange
                val panelHeight = minOf(2f * halfHeight * .92f, heightLimit) * safeScale
                val gap = (.12f * panelHeight / panelDepth).coerceIn(.018f, .06f)
                val yaw = atan2(edgeX, edgeDepth) +
                    atan(.5f * safeAspect * panelHeight / panelDepth) + gap
                val c = cos(yaw)
                val s = sin(yaw)
                VrMatrix4.identityInto(out)
                out[0] = c * panelHeight
                out[2] = s * panelHeight
                out[5] = panelHeight
                out[8] = -s * panelDepth
                out[10] = c * panelDepth
                out[12] = centerX + offsetX
                out[13] = centerY + offsetY
            }
        }
    }

    /** Center the crop within this eye, including the odd pixel on odd-width displays. */
    fun zoomEdge(edge: Float, eyeCenter: Float, zoom: Float) =
        eyeCenter + (edge - eyeCenter) / zoom.coerceAtLeast(1f)
}
