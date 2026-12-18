package com.opencloudgaming.opennow.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VrStereoWindowSpacingTest {
    @Test
    fun defaultSpacingKeepsTheTwoEyeWindowsInTheirNativeHalves() {
        val left = VrStereoWindowSpacing.eyeWindow(screenWidth = 1000, eyeIndex = 0, spacing = 1f)
        val right = VrStereoWindowSpacing.eyeWindow(screenWidth = 1000, eyeIndex = 1, spacing = 1f)

        assertEquals(0, left.viewportX)
        assertEquals(500, left.viewportWidth)
        assertEquals(0, left.clipX)
        assertEquals(500, left.clipWidth)
        assertEquals(500, right.viewportX)
        assertEquals(500, right.viewportWidth)
        assertEquals(500, right.clipX)
        assertEquals(500, right.clipWidth)
    }

    @Test
    fun increasingSpacingMovesBothEyeWindowsOutward() {
        val leftDefault = VrStereoWindowSpacing.eyeWindow(1000, 0, 1f)
        val rightDefault = VrStereoWindowSpacing.eyeWindow(1000, 1, 1f)
        val leftWide = VrStereoWindowSpacing.eyeWindow(1000, 0, 1.2f)
        val rightWide = VrStereoWindowSpacing.eyeWindow(1000, 1, 1.2f)

        assertTrue(leftWide.viewportX < leftDefault.viewportX)
        assertTrue(rightWide.viewportX > rightDefault.viewportX)
        val defaultCenterGap = rightDefault.viewportX - (leftDefault.viewportX + leftDefault.viewportWidth)
        val wideCenterGap = rightWide.viewportX - (leftWide.viewportX + leftWide.viewportWidth)
        assertTrue(wideCenterGap > defaultCenterGap)
    }

    @Test
    fun reducingSpacingMovesBothEyeWindowsTowardTheCenter() {
        val left = VrStereoWindowSpacing.eyeWindow(1000, 0, .8f)
        val right = VrStereoWindowSpacing.eyeWindow(1000, 1, .8f)

        assertTrue(left.viewportX > 0)
        assertTrue(right.viewportX < 500)
        assertEquals(0, left.clipX)
        assertEquals(500, left.clipX + left.clipWidth)
        assertEquals(500, right.clipX)
        assertEquals(1000, right.clipX + right.clipWidth)
    }
}
