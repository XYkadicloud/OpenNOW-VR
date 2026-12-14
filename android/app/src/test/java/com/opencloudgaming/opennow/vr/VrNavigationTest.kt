package com.opencloudgaming.opennow.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VrNavigationTest {
    @Test fun legacyControllerAliasesWorkInTheGameKeyboardAndQueueWithoutTakingPhoneBack() {
        val menu = android.view.KeyEvent.KEYCODE_MENU
        assertEquals(menu, vrShortcutKey(menu, controller = false))
        assertEquals(VrKeys.BACK, vrShortcutKey(VrKeys.BACK, controller = false))
        assertEquals(VrKeys.BUTTON_START, vrUiKey(vrShortcutKey(menu, controller = true)))
        assertEquals(VrKeys.BUTTON_SELECT, vrShortcutKey(VrKeys.BACK, controller = true))
        assertEquals(VrKeys.BACK, vrUiKey(vrShortcutKey(VrKeys.BACK, controller = true)))
        assertEquals(VrKeys.BACK, vrUiKey(VrKeys.BUTTON_SELECT))
        assertEquals(VrKeys.BUTTON_B, vrUiKey(VrKeys.BUTTON_B))
    }

    @Test fun onlyAnUnobstructedReadySessionReceivesGameInput() {
        for (ready in listOf(false, true)) {
            for (overlay in listOf(false, true)) {
                for (dialog in listOf(false, true)) {
                    val mode = VrContent.resolve(ready, overlay, dialog)
                    assertEquals(!ready, mode == VrContent.APP)
                    assertEquals(ready && !(overlay || dialog), mode == VrContent.GAME)
                    assertEquals(ready && (overlay || dialog), mode == VrContent.GAME_UI)
                }
            }
        }
    }

    @Test fun closingNestedDialogPreservesUnderlyingQuickMenu() {
        try {
            VrSession.setStreamContent(ready = true, overlayOpen = true)
            VrSession.dialogOpen = true
            VrSession.dialogOpen = false
            assertEquals(VrContent.GAME_UI, VrSession.content.value)
            VrSession.setStreamContent(true, false)
            assertEquals(VrContent.GAME, VrSession.content.value)
            VrSession.dialogOpen = true
            assertEquals(VrContent.GAME_UI, VrSession.content.value)
            VrSession.setStreamContent(false, false)
            assertEquals(VrContent.APP, VrSession.content.value)
        } finally {
            VrSession.dialogOpen = false
            VrSession.setStreamContent(false, false)
        }
    }

    @Test fun releasesAndRepeatsDoNotCrossMenuOrModeBoundary() {
        val keys = VrButtonOwnership()
        assertFalse(keys.consume(21, VrKeys.BUTTON_B, VrKeys.ACTION_DOWN, 0))
        keys.changeOwner()
        keys.changeOwner()
        assertTrue(keys.consume(21, VrKeys.BUTTON_B, VrKeys.ACTION_DOWN, 1))
        assertFalse(keys.consume(22, VrKeys.BUTTON_B, VrKeys.ACTION_DOWN, 0))
        assertFalse(keys.consume(22, VrKeys.BUTTON_B, VrKeys.ACTION_UP, 0))
        assertTrue(keys.consume(21, VrKeys.BUTTON_B, VrKeys.ACTION_UP, 0))
        assertFalse(keys.isDraining)
    }

    @Test fun missingReleaseDoesNotEatNextRealPress() {
        val keys = VrButtonOwnership()
        keys.consume(1, VrKeys.BUTTON_A, VrKeys.ACTION_DOWN, 0)
        keys.changeOwner()
        assertFalse(keys.consume(1, VrKeys.BUTTON_A, VrKeys.ACTION_DOWN, 0))
        assertFalse(keys.consume(1, VrKeys.BUTTON_A, VrKeys.ACTION_UP, 0))
    }

    @Test fun noRepeatPadCanOpenMenuOnceAndCancelAnotherHold() {
        val pad = VrGamepadRouter().apply { vrEnabled = true }
        pad.onKey(VrKeys.BUTTON_START, VrKeys.ACTION_DOWN, true, 0L)
        assertNull(pad.nextHoldMs())
        pad.onKey(VrKeys.BUTTON_SELECT, VrKeys.ACTION_DOWN, true, 88L)
        assertEquals(588L, pad.nextHoldMs())
        assertEquals(VrCommand.PassThrough, pad.pollHolds(587L))
        assertEquals(VrCommand.ToggleMenu, pad.pollHolds(588L))
        assertNull(pad.nextHoldMs())
        assertEquals(VrCommand.PassThrough, pad.pollHolds(1090L))
        pad.reset()
        pad.onKey(VrKeys.BUTTON_MODE, VrKeys.ACTION_DOWN, true, 1200L)
        pad.onKey(VrKeys.BUTTON_MODE, VrKeys.ACTION_UP, true, 1600L)
        assertNull(pad.nextHoldMs())
        assertEquals(VrCommand.PassThrough, pad.pollHolds(1700L))
    }

    @Test fun cameraDeadlineAlsoWorksWithoutRepeats() {
        val pad = VrGamepadRouter().apply { vrEnabled = true }
        pad.onKey(VrKeys.BUTTON_L2, VrKeys.ACTION_DOWN, true, 100L)
        pad.onKey(VrKeys.BUTTON_R2, VrKeys.ACTION_DOWN, true, 250L)
        assertEquals(750L, pad.nextHoldMs())
        assertEquals(VrCommand.TogglePassthrough, pad.pollHolds(751L))
        assertNull(pad.nextHoldMs())
    }

    @Test fun hatBeatsStickAndOnlyItsOwnerCanReleaseIt() {
        val stick = VrUiStick()
        assertTrue(stick.update(42, -1f, 0f, 0f, 1f, .2f))
        assertEquals(VrKeys.DPAD_LEFT, stick.key)
        assertFalse(stick.update(42, -1f, 0f, 0f, 1f, .2f))
        assertFalse(stick.update(43, 0f, 0f, 0f, 0f, .2f))
        assertEquals(VrKeys.DPAD_LEFT, stick.key)
        assertTrue(stick.update(42, 0f, 1f, 0f, 0f, .2f))
        assertEquals(VrKeys.DPAD_DOWN, stick.key)
        assertTrue(stick.update(42, 0f, 0f, 0f, 0f, .2f))
        assertNull(stick.key)
    }

    @Test fun stickHysteresisAndDiagonalNavigation() {
        val stick = VrUiStick()
        fun move(x: Float, y: Float) = stick.update(1, 0f, 0f, x, y, .2f)
        assertFalse(move(.4f, 0f))
        assertTrue(move(.5f, -.9f))
        assertEquals(VrKeys.DPAD_UP, stick.key)
        assertFalse(move(0f, -.4f))
        assertTrue(move(.8f, .6f))
        assertEquals(VrKeys.DPAD_RIGHT, stick.key)
        assertTrue(move(.1f, .1f))
        assertFalse(move(Float.NaN, .4f))
    }

    @Test fun keyboardNavigationStaysInBoundsIncludingShortActionRow() {
        for (page in listOf(VrKeyboardLayout(), VrKeyboardLayout(shift = true), VrKeyboardLayout(symbols = true))) {
            page.rows.forEachIndexed { y, row ->
                row.indices.forEach { x ->
                    val here = page.copy(row = y, column = x)
                    assertEquals(here, here.move(VrKeys.DPAD_RIGHT).move(VrKeys.DPAD_LEFT))
                    assertTrue(here.move(VrKeys.DPAD_UP).selected.isNotBlank())
                    assertTrue(here.move(VrKeys.DPAD_DOWN).selected.isNotBlank())
                    assertTrue(here.togglePage().selected.isNotBlank())
                    assertTrue(here.toggleCase().selected.isNotBlank())
                }
            }
        }
    }

    @Test fun keyboardIncludesPrintableAsciiAndEditingActions() {
        val grid = VrKeyboardLayout()
        val labels = (grid.rows + grid.toggleCase().rows + grid.togglePage().rows).flatten().toSet()
        for (c in '!'..'~') assertTrue("Missing $c", c.toString() in labels)
        assertTrue(VrKeyboardLayout.ERASE in labels)
        assertTrue(VrKeyboardLayout.SUBMIT in labels)
        assertTrue(VrKeyboardLayout.SPACE in labels)
    }
}
