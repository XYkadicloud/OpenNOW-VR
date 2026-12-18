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
        for (key in listOf(android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, VrKeys.DPAD_CENTER)) {
            assertEquals(key, vrShortcutKey(key, controller = false))
            assertEquals(VrKeys.BUTTON_A, vrShortcutKey(key, controller = true))
        }
    }

    @Test fun freshConfirmReplacesLostReleaseButAnOldReleaseCannotConfirmAgain() {
        val keys = VrButtonOwnership()
        var canceled = 0
        fun key(time: Long, action: Int, code: Int = VrKeys.BUTTON_A) = keys.consume(
            1, vrShortcutKey(code, true), action, repeat = 0, localUi = true, downTime = time,
        ) { canceled++ }
        assertFalse(key(100, VrKeys.ACTION_DOWN))
        assertTrue(key(100, VrKeys.ACTION_DOWN, VrKeys.DPAD_CENTER))
        assertFalse(key(200, VrKeys.ACTION_DOWN))
        assertEquals(1, canceled)
        assertTrue(key(100, VrKeys.ACTION_UP))
        assertFalse(key(200, VrKeys.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER))
        assertTrue(key(200, VrKeys.ACTION_UP))
    }

    @Test fun sameHoldCannotCrossWindowsEvenWhenFirmwareReportsZeroRepeats() {
        val keys = VrButtonOwnership()
        fun event(code: Int, action: Int, time: Long) = keys.consume(
            2, vrShortcutKey(code, true), action, repeat = 0, localUi = true, downTime = time,
        )
        assertFalse(event(VrKeys.BACK, VrKeys.ACTION_DOWN, 100))
        keys.changeOwner()
        assertTrue(event(VrKeys.BUTTON_SELECT, VrKeys.ACTION_DOWN, 100))
        assertTrue(event(VrKeys.BUTTON_SELECT, VrKeys.ACTION_UP, 100))
        assertTrue(event(VrKeys.BACK, VrKeys.ACTION_UP, 100))
        assertFalse(event(VrKeys.BUTTON_SELECT, VrKeys.ACTION_DOWN, 120))
        assertFalse(event(VrKeys.BACK, VrKeys.ACTION_UP, 120))
    }

    @Test fun canceledOrOrphanedStartCannotSubmitTheNewKeyboard() {
        val keys = VrButtonOwnership()
        fun start(action: Int, canceled: Boolean = false) = keys.consume(
            4, VrKeys.BUTTON_START, action, repeat = 0, localUi = true, canceled = canceled,
        )
        assertTrue(start(VrKeys.ACTION_UP))
        assertFalse(start(VrKeys.ACTION_DOWN))
        assertTrue(start(VrKeys.ACTION_UP, canceled = true))
        assertFalse(start(VrKeys.ACTION_DOWN))
        assertFalse(start(VrKeys.ACTION_UP))
    }

    @Test fun disconnectAndCancelOnlyReleaseTheAffectedPad() {
        val keys = VrButtonOwnership()
        for (device in 1..2) keys.consume(device, VrKeys.DPAD_UP, VrKeys.ACTION_DOWN, 0, downTime = 100)
        keys.changeOwner()
        keys.disconnect(1)
        assertFalse(keys.consume(1, VrKeys.DPAD_UP, VrKeys.ACTION_DOWN, 0, downTime = 100))
        assertTrue(keys.consume(2, VrKeys.DPAD_UP, VrKeys.ACTION_DOWN, 0, downTime = 100))
        val stick = VrUiStick()
        assertTrue(stick.update(1, 1f, 0f, 0f, 0f, .2f))
        assertFalse(stick.cancel(2))
        assertEquals(VrKeys.DPAD_RIGHT, stick.key)
        assertTrue(stick.cancel(1))
        assertNull(stick.key)
        assertTrue(stick.update(2, 0f, 0f, -1f, 0f, .2f))
    }

    @Test fun heldStickAndHatAreReleasedSeparatelyOnWindowChange() {
        val axes = VrNavigationAxes()
        fun move(x: Float, hatY: Float) = axes.update(x, 0f, 0f, hatY, .2f)
        move(.8f, -1f)
        axes.changeOwner(.2f)
        assertTrue(axes.waitingForCenter)
        move(.85f, -1f)
        assertEquals(0f, axes.x)
        assertEquals(0f, axes.hatY)
        axes.changeOwner(.2f)
        move(.8f, 0f)
        move(.7f, 1f)
        assertEquals(0f, axes.x)
        assertEquals(1f, axes.hatY)
        move(.05f, 1f)
        assertFalse(axes.waitingForCenter)
        move(-.7f, 0f)
        assertEquals(-.7f, axes.x)
    }

    @Test fun idlePadCannotRetriggerAnotherPadsMenuRepeatOrHat() {
        val router = VrGamepadRouter().apply { menuOpen = true; repeatMs = 180L }
        assertEquals(VrCommand.MoveSelection(1), router.onHat(1f, 1))
        assertEquals(VrCommand.Consumed, router.onHat(0f, 2))
        assertEquals(VrCommand.Consumed, router.onHat(1f, 1))
        assertEquals(VrCommand.MoveSelection(-1), router.onAxis(0f, -1f, 100, 1))
        assertEquals(VrCommand.Consumed, router.onAxis(0f, 0f, 110, 2))
        assertEquals(VrCommand.Consumed, router.onAxis(0f, -1f, 120, 1))
        router.cancelAxes(1)
        assertEquals(VrCommand.MoveSelection(1), router.onHat(1f, 1))
        assertEquals(VrCommand.MoveSelection(-1), router.onAxis(0f, -1f, 130, 1))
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

    @Test fun keyboardNavigationStaysInBoundsAcrossUnequalPcRows() {
        for (page in listOf(VrKeyboardLayout(), VrKeyboardLayout(shift = true), VrKeyboardLayout(capsLock = true))) {
            page.rows.forEachIndexed { y, row ->
                row.indices.forEach { x ->
                    val here = page.copy(row = y, column = x)
                    assertEquals(here, here.move(VrKeys.DPAD_RIGHT).move(VrKeys.DPAD_LEFT))
                    assertTrue(here.move(VrKeys.DPAD_UP).selected.label.isNotBlank())
                    assertTrue(here.move(VrKeys.DPAD_DOWN).selected.label.isNotBlank())
                    assertEquals(here.capsLock.not(), here.toggleCase().capsLock)
                }
            }
        }
    }

    @Test fun keyboardIncludesPrintableAsciiAndEditingActions() {
        val grid = VrKeyboardLayout()
        val printable = grid.rows.flatten().flatMap { listOfNotNull(it.text, it.shiftedText) }.toSet() + " "
        for (c in '!'..'~') assertTrue("Missing $c", c.toString() in printable)
        assertEquals(VrKeyboardAction.BACKSPACE, grid.rows.flatten().single { it.id == "backspace" }.action)
        assertEquals(VrKeyboardAction.SUBMIT, grid.rows.flatten().single { it.id == "enter" }.action)
        assertEquals(VrKeyboardAction.SPACE, grid.rows.flatten().single { it.id == "space" }.action)
    }

    @Test fun pcKeyboardShowsCommonFunctionNavigationAndModifierKeysOnOneGrid() {
        val keys = VrKeyboardLayout(stream = true).rows.flatten()
        assertEquals(6, VrKeyboardLayout().rows.size)
        assertEquals(87, keys.size)
        val byId = keys.associateBy { it.id }
        assertEquals(android.view.KeyEvent.KEYCODE_ESCAPE, byId.getValue("escape").keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_F12, byId.getValue("function_f12").keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_TAB, byId.getValue("tab").keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_SHIFT_LEFT, byId.getValue("shift_left").modifier)
        assertEquals(android.view.KeyEvent.KEYCODE_CTRL_LEFT, byId.getValue("ctrl_left").modifier)
        assertEquals(android.view.KeyEvent.KEYCODE_MOVE_HOME, byId.getValue("home").keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_PAGE_DOWN, byId.getValue("page_down").keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_DPAD_UP, byId.getValue("arrow_up").keyCode)
        assertTrue(byId.getValue("space").width > byId.getValue("letter_a").width)
        assertEquals(VrKeyboardLayout().rows, VrKeyboardLayout(stream = true).rows)
    }

    @Test fun verticalNavigationTargetsTheNearestPhysicalKeyCenter() {
        val numberRow = VrKeyboardLayout(row = 1, column = 0).move(VrKeys.DPAD_DOWN)
        assertEquals("tab", numberRow.selected.id)
        val qRowEnd = VrKeyboardLayout(row = 2, column = 16).move(VrKeys.DPAD_DOWN)
        assertEquals("enter", qRowEnd.selected.id)
        val bottomToArrow = VrKeyboardLayout(row = 5, column = 9).move(VrKeys.DPAD_UP)
        assertEquals("arrow_up", bottomToArrow.selected.id)
    }

    @Test fun physicalKeyRowsAndMeshShareWidthsAndGaps() {
        val rows = VrKeyboardLayout().rows
        for (row in rows) {
            val cells = vrKeyboardCells(row)
            assertEquals(row.size, cells.size)
            assertTrue(cells.first().left >= 0f)
            assertTrue(cells.last().right <= 1f)
            assertTrue(cells.zipWithNext().all { (left, right) -> left.right <= right.left })
        }
    }

    @Test fun streamKeyboardModifierLatchBuildsAndClearsMetaState() {
        var modifiers = emptySet<Int>()
        modifiers = toggleVrKeyboardModifier(modifiers, android.view.KeyEvent.KEYCODE_CTRL_LEFT)
        modifiers = toggleVrKeyboardModifier(modifiers, android.view.KeyEvent.KEYCODE_SHIFT_LEFT)
        assertEquals(android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON or
            android.view.KeyEvent.META_SHIFT_ON or android.view.KeyEvent.META_SHIFT_LEFT_ON,
            vrKeyboardMetaState(modifiers))

        modifiers = toggleVrKeyboardModifier(modifiers, android.view.KeyEvent.KEYCODE_SHIFT_LEFT)
        assertEquals(android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON,
            vrKeyboardMetaState(modifiers))
        modifiers = toggleVrKeyboardModifier(modifiers, android.view.KeyEvent.KEYCODE_CTRL_LEFT)
        assertEquals(0, vrKeyboardMetaState(modifiers))
        modifiers = toggleVrKeyboardModifier(modifiers, android.view.KeyEvent.KEYCODE_ALT_RIGHT)
        assertEquals(android.view.KeyEvent.META_ALT_ON or android.view.KeyEvent.META_ALT_RIGHT_ON,
            vrKeyboardMetaState(modifiers))
        assertEquals(modifiers, toggleVrKeyboardModifier(modifiers, android.view.KeyEvent.KEYCODE_F1))
    }

    @Test fun capsLockAffectsLettersAndShiftUsesThePrintedSymbolOnTheSameKey() {
        val keys = VrKeyboardLayout().rows.flatten().associateBy { it.id }
        assertEquals("A", keys.getValue("letter_a").textValue(shift = false, capsLock = true))
        assertEquals("a", keys.getValue("letter_a").textValue(shift = true, capsLock = true))
        assertEquals("!", keys.getValue("digit_1").textValue(shift = true, capsLock = true))
        assertEquals("1", keys.getValue("digit_1").textValue(shift = false, capsLock = true))
        assertEquals(android.view.KeyEvent.KEYCODE_1, keys.getValue("digit_1").keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_0, keys.getValue("digit_0").keyCode)
    }
}
