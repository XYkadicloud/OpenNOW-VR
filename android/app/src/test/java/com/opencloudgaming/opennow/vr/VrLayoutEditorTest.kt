package com.opencloudgaming.opennow.vr

import com.opencloudgaming.opennow.AndroidTouchSettings
import com.opencloudgaming.opennow.TouchButtonAppearance
import com.opencloudgaming.opennow.appearanceKey
import com.opencloudgaming.opennow.draggedTouchOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class VrLayoutEditorTest {
    @Test fun changesOnlyTheSelectedGroupAndClampsToTheSameBoundsAs2d() {
        val original = AndroidTouchSettings()
        assertEquals(original.copy(leftStickScale = 1.5f), original.withVrControlSize("landscape-lstick", 10f))
        assertEquals(original.copy(rightStickScale = .6f), original.withVrControlSize("portrait-rstick", -10f))
        assertEquals(original.copy(shoulderButtonScale = .6f), original.withVrControlSize("landscape-rt", -10f))
        assertEquals(original.copy(aimZoneScale = .5f), original.withVrControlSize("landscape-aim-zone-group", -10f))
        assertEquals(original.copy(extraButtonScale = 1.6f), original.withVrControlSize("landscape-extra2", 10f))
        assertEquals(original.copy(leftStickScale = .6f), original.withVrControlSize("keyboard-landscape-stick", -10f))
        assertEquals(original.copy(centerButtonScale = 1.05f), original.withVrControlSize("landscape-start", .05f))
        assertEquals(original.copy(dpadScale = 1.05f), original.withVrControlSize("landscape-dpad", .05f))
        assertEquals(original.copy(faceButtonScale = .95f), original.withVrControlSize("landscape-face", -.05f))
    }

    @Test fun keyboardResizeRetainsPerButtonAppearanceAndOtherAssignments() {
        val default = AndroidTouchSettings()
        val button = default.keyboardButtons.first().copy(id = "user-123-a")
        val appearance = TouchButtonAppearance(label = "VR", sizeScale = 1.96f)
        val original = default.copy(
            keyboardButtons = listOf(button),
            buttonAppearances = mapOf(button.appearanceKey() to appearance),
        )
        val resized = original.withVrControlSize("keyboard-button-user-123-a-landscape", .05f)
        assertEquals(original.copy(buttonAppearances = mapOf(button.appearanceKey() to appearance.copy(sizeScale = 2f))), resized)
        assertSame(original, original.withVrControlSize("keyboard-button-unknown-landscape", .05f))
        assertSame(original, original.withVrControlSize("landscape-face", Float.NaN))
    }

    @Test fun movingBeyondEitherEdgeStopsAtTheRealViewport() {
        assertEquals(6f, draggedTouchOffset(10f, -10f, 4f, 34f, 500f), .001f)
        assertEquals(12f, draggedTouchOffset(10f, 8f, 468f, 498f, 500f), .001f)
        assertEquals(14f, draggedTouchOffset(10f, 4f, 30f, 60f, 500f), .001f)
    }
}
