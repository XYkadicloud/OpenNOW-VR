package com.opencloudgaming.opennow.vr

import kotlin.math.roundToInt

/** Output geometry for one eye after Cardboard has applied its lens-distortion mesh. */
internal data class VrStereoEyeWindow(
    val viewportX: Int,
    val viewportWidth: Int,
    /** Keep each shifted eye clipped to its original half of the phone display. */
    val clipX: Int,
    val clipWidth: Int,
)

/**
 * Moves the already-distorted left and right eye windows on the physical phone screen.
 *
 * A spacing of 1 keeps the SDK's two half-screen windows in their original positions. Larger
 * values move both windows away from the phone centre. Smaller values move them toward the centre.
 * The viewport may extend across its original half, while [VrStereoEyeWindow.clipX] and
 * [VrStereoEyeWindow.clipWidth] prevent pixels from either eye crossing into the other eye's area.
 */
internal object VrStereoWindowSpacing {
    fun eyeWindow(screenWidth: Int, eyeIndex: Int, spacing: Float): VrStereoEyeWindow {
        require(screenWidth > 1) { "screenWidth must be at least 2 pixels" }
        require(eyeIndex == 0 || eyeIndex == 1) { "eyeIndex must be 0 (left) or 1 (right)" }

        val middle = screenWidth / 2
        val clipX = if (eyeIndex == 0) 0 else middle
        val clipEnd = if (eyeIndex == 0) middle else screenWidth
        val clipWidth = clipEnd - clipX
        val eyeCenter = (clipX + clipEnd) / 2f
        val screenCenter = screenWidth / 2f
        val offset = (eyeCenter - screenCenter) * (spacing - 1f)

        return VrStereoEyeWindow(
            viewportX = (clipX + offset).roundToInt(),
            viewportWidth = clipWidth,
            clipX = clipX,
            clipWidth = clipWidth,
        )
    }
}
