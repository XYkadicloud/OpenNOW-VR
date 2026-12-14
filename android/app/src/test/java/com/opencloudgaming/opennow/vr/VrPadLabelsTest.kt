package com.opencloudgaming.opennow.vr

import com.opencloudgaming.opennow.AndroidControllerFamily
import com.opencloudgaming.opennow.AndroidControllerInput
import com.opencloudgaming.opennow.GamepadButtonMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VrPadLabelsTest {
    private val ps4 = AndroidControllerInput.controllerFamily("Wireless Controller", 0x054c)
    private val xbox = AndroidControllerInput.controllerFamily("Xbox 360 Controller", 0x045e)

    @Test fun physicalLegendsDependOnDetectedPadAndUnknownClonesUseXInput() {
        val tracker = VrPadTracker()
        for (family in listOf(ps4, AndroidControllerInput.controllerFamily("DualShock 4 Wireless Controller"))) {
            tracker.updateDevices(mapOf(1 to family))
            with(tracker.labels.value) {
                assertEquals(listOf("×", "○", "□", "△", "OPTIONS", "SHARE", "PS"),
                    listOf(a, b, x, y, start, select, mode))
                assertEquals(listOf("L1", "R1", "L2", "R2"), listOf(l1, r1, l2, r2))
            }
        }
        for (family in listOf(xbox, AndroidControllerInput.controllerFamily("XInput Gamepad"),
            AndroidControllerFamily.Generic)) {
            tracker.updateDevices(mapOf(2 to family))
            with(tracker.labels.value) {
                assertEquals(listOf("A", "B", "X", "Y", "START", "BACK", "GUIDE"),
                    listOf(a, b, x, y, start, select, mode))
                assertEquals(listOf("LB", "RB", "LT", "RT"), listOf(l1, r1, l2, r2))
            }
        }
    }

    @Test fun deliberateInputSwitchesLegendsAndDisconnectFallsBackToRemainingPad() {
        val tracker = VrPadTracker()
        tracker.updateDevices(mapOf(1 to ps4, 2 to xbox))
        tracker.onPress(2)
        tracker.updateDevices(mapOf(1 to ps4, 2 to xbox))
        tracker.onAxes(1, .08f, -.1f, 0f, 0f, .2f)
        tracker.onPress(-1)
        assertEquals(VrPadLabels.XBOX, tracker.labels.value)
        tracker.onAxes(1, 0f, 0f, 0f, -1f, .2f)
        assertEquals(VrPadLabels.PLAYSTATION, tracker.labels.value)
        tracker.onAxes(2, .8f, 0f, 0f, 0f, .2f)
        assertEquals(VrPadLabels.XBOX, tracker.labels.value)
        tracker.updateDevices(mapOf(1 to ps4))
        tracker.onPress(2)
        assertEquals(VrPadLabels.PLAYSTATION, tracker.labels.value)
        tracker.updateDevices(emptyMap())
        assertEquals(VrPadLabels.XBOX, tracker.labels.value)
    }

    @Test fun bothPadsKeepAndroidGameButtonPositionsAndOriginalStreamMasks() {
        val router = VrGamepadRouter().apply { vrEnabled = true }
        for ((key, mask) in mapOf(
            VrKeys.BUTTON_A to GamepadButtonMapping.A, VrKeys.BUTTON_B to GamepadButtonMapping.B,
            VrKeys.BUTTON_X to GamepadButtonMapping.X, VrKeys.BUTTON_Y to GamepadButtonMapping.Y,
            VrKeys.BUTTON_L1 to GamepadButtonMapping.LEFT_SHOULDER,
            VrKeys.BUTTON_R1 to GamepadButtonMapping.RIGHT_SHOULDER,
        )) {
            for (device in 1..2) {
                for (action in listOf(VrKeys.ACTION_DOWN, VrKeys.ACTION_UP)) {
                    assertEquals(VrCommand.PassThrough, router.onKey(
                        key, action, true, gameActive = true, deviceId = device,
                    ))
                }
                assertEquals(mask, GamepadButtonMapping.maskForKeyCode(key, controllerActivation = true))
            }
        }
    }

    @Test fun shoulderAndCameraChordsRequireOnePadAndDisconnectCancelsPendingHolds() {
        val router = VrGamepadRouter()
        fun down(device: Int, key: Int) =
            router.onKey(key, VrKeys.ACTION_DOWN, true, 10L, gameActive = router.vrEnabled, deviceId = device)
        down(1, VrKeys.BUTTON_L1)
        assertEquals(VrCommand.PassThrough, down(2, VrKeys.BUTTON_R1))
        assertEquals(VrCommand.ToggleVrMode, down(1, VrKeys.BUTTON_R1))
        router.reset()
        router.vrEnabled = true
        down(1, VrKeys.BUTTON_L2)
        down(2, VrKeys.BUTTON_R2)
        assertNull(router.nextHoldMs())
        down(1, VrKeys.BUTTON_R2)
        assertEquals(510L, router.nextHoldMs())
        router.onDisconnect(2)
        assertEquals(510L, router.nextHoldMs())
        down(1, VrKeys.BUTTON_START)
        router.onDisconnect(1)
        assertNull(router.nextHoldMs())
        assertEquals(VrCommand.PassThrough, router.pollHolds(600L))
    }
}
