package com.opencloudgaming.opennow.vr

import android.view.InputDevice
import com.opencloudgaming.opennow.VrTouchInputRoute
import com.opencloudgaming.opennow.isVrStreamMousePointerSource
import com.opencloudgaming.opennow.vrTouchInputRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VrPointerInputTest {
    @Test fun vrMouseAndTouchpadClicksUseTheStreamPointerRoute() {
        assertEquals(VrTouchInputRoute.STREAM_MOUSE, vrTouchInputRoute(InputDevice.SOURCE_MOUSE))
        assertEquals(
            VrTouchInputRoute.STREAM_MOUSE,
            vrTouchInputRoute(InputDevice.SOURCE_MOUSE_RELATIVE),
        )
        assertEquals(
            VrTouchInputRoute.STREAM_MOUSE,
            vrTouchInputRoute(InputDevice.SOURCE_TOUCHPAD),
        )
    }

    @Test fun ps4TouchpadPointerSourceTakesPrecedenceOverCompositeControllerBits() {
        assertEquals(
            VrTouchInputRoute.STREAM_MOUSE,
            vrTouchInputRoute(InputDevice.SOURCE_MOUSE or InputDevice.SOURCE_GAMEPAD),
        )
        assertEquals(
            VrTouchInputRoute.STREAM_MOUSE,
            vrTouchInputRoute(InputDevice.SOURCE_TOUCHPAD or InputDevice.SOURCE_GAMEPAD),
        )
        assertEquals(
            VrTouchInputRoute.STREAM_MOUSE,
            vrTouchInputRoute(InputDevice.SOURCE_TOUCHPAD or InputDevice.SOURCE_JOYSTICK),
        )
        assertTrue(isVrStreamMousePointerSource(InputDevice.SOURCE_TOUCHPAD or InputDevice.SOURCE_GAMEPAD))
    }

    @Test fun onlyPhoneTouchscreenTapsUseTheRecenterRoute() {
        assertEquals(
            VrTouchInputRoute.RECENTER,
            vrTouchInputRoute(InputDevice.SOURCE_TOUCHSCREEN),
        )
        assertEquals(
            VrTouchInputRoute.IGNORE,
            vrTouchInputRoute(InputDevice.SOURCE_GAMEPAD),
        )
        assertEquals(
            VrTouchInputRoute.IGNORE,
            vrTouchInputRoute(InputDevice.SOURCE_JOYSTICK),
        )
    }

    @Test fun nonVrTouchEventsKeepTheirExistingHostRoute() {
        for (source in listOf(
            InputDevice.SOURCE_TOUCHSCREEN,
            InputDevice.SOURCE_MOUSE,
            InputDevice.SOURCE_TOUCHPAD,
            InputDevice.SOURCE_GAMEPAD,
        )) {
            assertEquals(VrTouchInputRoute.HOST, vrTouchInputRoute(source, inVr = false))
        }
    }
}
