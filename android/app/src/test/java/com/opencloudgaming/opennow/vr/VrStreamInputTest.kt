package com.opencloudgaming.opennow.vr

import com.opencloudgaming.opennow.GameInfo
import com.opencloudgaming.opennow.GameVariant
import com.opencloudgaming.opennow.StreamInputMode
import com.opencloudgaming.opennow.chooseStreamInputModeAtStart
import com.opencloudgaming.opennow.gamepadHostSlot
import com.opencloudgaming.opennow.preferVrGamepadAtLaunch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VrStreamInputTest {
    private val game = GameInfo(
        id = "g", title = "Game",
        variants = listOf(
            GameVariant("1", "STEAM", supportedControls = listOf("TOUCH", "GAMEPAD")),
            GameVariant("2", "EPIC", supportedControls = listOf("TOUCH")),
            GameVariant("3", "XBOX", supportedControls = listOf("X_INPUT_GAMEPAD")),
        ),
    )

    @Test fun onlyGamepadCapableVrVariantsPreferAController() {
        assertFalse(preferVrGamepadAtLaunch(false, game))
        assertFalse(preferVrGamepadAtLaunch(true, null))
        assertFalse(preferVrGamepadAtLaunch(true, game.copy(variants = emptyList())))
        assertTrue(preferVrGamepadAtLaunch(true, game))
        assertFalse(preferVrGamepadAtLaunch(true, game.copy(selectedVariantIndex = 1)))
        assertTrue(preferVrGamepadAtLaunch(true, game.copy(selectedVariantIndex = 2)))
    }

    @Test fun rememberedPhoneTouchModeDoesNotDisableVrControllerProvisioning() = runBlocking {
        suspend fun mode(inVr: Boolean) = chooseStreamInputModeAtStart(
            nativeTouchAvailable = !preferVrGamepadAtLaunch(inVr, game),
            keyboardMouseConnected = false,
            promptForChoice = false,
            rememberedMode = StreamInputMode.NativeTouch,
        ) { error("Unexpected prompt") }
        assertEquals(StreamInputMode.KeyboardMouse, mode(true))
        assertEquals(StreamInputMode.NativeTouch, mode(false))
    }

    @Test fun onlyTheActiveVrPadDrivesPlayerOneOnSingleControllerHosts() {
        assertEquals(0, gamepadHostSlot(2, 2, multiController = false, inVr = true))
        assertNull(gamepadHostSlot(0, 2, multiController = false, inVr = true))
        assertEquals(2, gamepadHostSlot(2, 1, multiController = true, inVr = true))
        assertEquals(2, gamepadHostSlot(2, 2, multiController = false, inVr = false))
    }
}
