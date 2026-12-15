package com.opencloudgaming.opennow.vr

import com.opencloudgaming.opennow.StreamKeyboardReturn
import org.junit.Assert.assertEquals
import org.junit.Test

class VrStreamOverlayTest {
    @Test fun closeReturnsToTheVrMenuThatOpenedTheKeyboard() {
        assertEquals(StreamKeyboardReturn.QuickMenu,
            StreamKeyboardReturn.resolve(inVr = true, controlsOpen = true, fullControls = false))
        assertEquals(StreamKeyboardReturn.FullMenu,
            StreamKeyboardReturn.resolve(inVr = true, controlsOpen = true, fullControls = true))
    }

    @Test fun directShortcutsDoNotReopenAPreviousMenu() {
        for (fullControls in listOf(false, true)) {
            assertEquals(StreamKeyboardReturn.Game,
                StreamKeyboardReturn.resolve(inVr = true, controlsOpen = false, fullControls = fullControls))
        }
    }

    @Test fun phoneKeyboardStillClosesToGameplay() {
        for (controlsOpen in listOf(false, true)) {
            assertEquals(StreamKeyboardReturn.Game,
                StreamKeyboardReturn.resolve(inVr = false, controlsOpen = controlsOpen, fullControls = false))
        }
    }
}
