package com.opencloudgaming.opennow.vr

import android.view.KeyEvent

internal data class VrFunctionKey(val label: String, val keyCode: Int, val modifier: Int? = null)

internal enum class VrKeyboardAction { BACKSPACE, SUBMIT, SPACE, CAPS_LOCK }

private val VR_KEYBOARD_MODIFIERS = setOf(
    KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
    KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
    KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
    KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
)

/** One visible key and its actual Android keyboard identity. */
internal data class VrKeyboardKey(
    val id: String,
    val label: String,
    val shiftedLabel: String? = null,
    val text: String? = null,
    val shiftedText: String? = null,
    val keyCode: Int? = null,
    val modifier: Int? = null,
    val action: VrKeyboardAction? = null,
    val width: Float = 1f,
    val gapBefore: Float = 0f,
) {
    fun displayLabel(shift: Boolean, capsLock: Boolean): String {
        val shifted = if (text?.length == 1 && text[0].isLetter()) shift.xor(capsLock) else shift
        return if (shifted) shiftedLabel ?: label else label
    }

    fun textValue(shift: Boolean, capsLock: Boolean): String? {
        val shifted = if (text?.length == 1 && text[0].isLetter()) shift.xor(capsLock) else shift
        return if (shifted) shiftedText ?: text else text
    }
}

internal data class VrKeyboardCell(val key: VrKeyboardKey, val left: Float, val right: Float) {
    val center: Float get() = (left + right) * .5f
}

internal fun vrKeyboardCells(row: List<VrKeyboardKey>): List<VrKeyboardCell> {
    var position = 0f
    return row.map { key ->
        position += key.gapBefore
        val cell = VrKeyboardCell(key, position / VR_KEYBOARD_WIDTH, (position + key.width) / VR_KEYBOARD_WIDTH)
        position += key.width
        cell
    }
}

internal const val VR_KEYBOARD_WIDTH = 18.5f

internal fun toggleVrKeyboardModifier(modifiers: Set<Int>, keyCode: Int): Set<Int> {
    if (keyCode !in VR_KEYBOARD_MODIFIERS) return modifiers
    return if (keyCode in modifiers) modifiers - keyCode else modifiers + keyCode
}

internal fun vrKeyboardMetaState(modifiers: Set<Int>): Int = buildSet {
    if (KeyEvent.KEYCODE_CTRL_LEFT in modifiers) add(KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
    if (KeyEvent.KEYCODE_CTRL_RIGHT in modifiers) add(KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_RIGHT_ON)
    if (KeyEvent.KEYCODE_ALT_LEFT in modifiers) add(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
    if (KeyEvent.KEYCODE_ALT_RIGHT in modifiers) add(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON)
    if (KeyEvent.KEYCODE_SHIFT_LEFT in modifiers) add(KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
    if (KeyEvent.KEYCODE_SHIFT_RIGHT in modifiers) add(KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_RIGHT_ON)
    if (KeyEvent.KEYCODE_META_LEFT in modifiers) add(KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON)
    if (KeyEvent.KEYCODE_META_RIGHT in modifiers) add(KeyEvent.META_META_ON or KeyEvent.META_META_RIGHT_ON)
}.fold(0, Int::or)

/** A stable 87-key PC grid shared by the Compose texture and the 3D keycap mesh. */
internal data class VrKeyboardLayout(
    val row: Int = 2,
    val column: Int = 1,
    val shift: Boolean = false,
    val capsLock: Boolean = false,
    val stream: Boolean = false,
) {
    val rows: List<List<VrKeyboardKey>> get() = KEY_ROWS
    val selected: VrKeyboardKey get() = rows[row][column]

    fun move(key: Int): VrKeyboardLayout {
        val nextRow = when (key) {
            VrKeys.DPAD_UP -> (row + rows.lastIndex) % rows.size
            VrKeys.DPAD_DOWN -> (row + 1) % rows.size
            else -> row
        }
        val count = rows[nextRow].size
        val nextColumn = when (key) {
            VrKeys.DPAD_LEFT -> (column + count - 1) % count
            VrKeys.DPAD_RIGHT -> (column + 1) % count
            else -> {
                val center = vrKeyboardCells(rows[row])[column].center
                val cells = vrKeyboardCells(rows[nextRow])
                cells.indices.minBy { index -> kotlin.math.abs(cells[index].center - center) }
            }
        }
        return copy(row = nextRow, column = nextColumn)
    }

    fun toggleCase() = copy(capsLock = !capsLock)

    companion object {
        const val SPACE = "Space"
        const val ERASE = "⌫"
        const val SUBMIT = "Enter"

        private fun function(id: String, label: String, keyCode: Int, modifier: Int? = null) =
            VrKeyboardKey(id = id, label = label, keyCode = keyCode, modifier = modifier)

        private fun letter(char: Char) = VrKeyboardKey(
            id = "letter_$char", label = char.toString(), shiftedLabel = char.uppercaseChar().toString(),
            text = char.toString(), shiftedText = char.uppercaseChar().toString(),
            keyCode = KeyEvent.KEYCODE_A + char.code - 'a'.code,
        )

        private fun printable(
            id: String,
            label: String,
            shiftedLabel: String,
            keyCode: Int,
        ) = VrKeyboardKey(
            id = id, label = label, shiftedLabel = shiftedLabel, text = label,
            shiftedText = shiftedLabel, keyCode = keyCode,
        )

        private fun actionKey(id: String, label: String, action: VrKeyboardAction, keyCode: Int) =
            VrKeyboardKey(id = id, label = label, keyCode = keyCode, action = action)

        private val KEY_ROWS = listOf(
            listOf(
                function("escape", "Esc", KeyEvent.KEYCODE_ESCAPE),
                *(1..12).map {
                    function("function_f$it", "F$it", KeyEvent.KEYCODE_F1 + it - 1)
                        .copy(gapBefore = when (it) { 1 -> 1f; 5, 9 -> .5f; else -> 0f })
                }.toTypedArray(),
                function("print_screen", "PrtSc", KeyEvent.KEYCODE_SYSRQ).copy(gapBefore = .5f),
                function("scroll_lock", "Scroll", KeyEvent.KEYCODE_SCROLL_LOCK),
                function("pause", "Pause", KeyEvent.KEYCODE_BREAK),
            ),
            listOf(
                printable("grave", "`", "~", KeyEvent.KEYCODE_GRAVE),
                *("1234567890".mapIndexed { index, c ->
                    val keyCode = KeyEvent.KEYCODE_0 + if (c == '0') 0 else c - '0'
                    printable("digit_$c", c.toString(), "!@#\$%^&*()"[index].toString(), keyCode)
                }).toTypedArray(),
                printable("minus", "-", "_", KeyEvent.KEYCODE_MINUS),
                printable("equals", "=", "+", KeyEvent.KEYCODE_EQUALS),
                actionKey("backspace", ERASE, VrKeyboardAction.BACKSPACE, KeyEvent.KEYCODE_DEL).copy(width = 2f),
                function("insert", "Ins", KeyEvent.KEYCODE_INSERT).copy(gapBefore = .5f),
                function("home", "Home", KeyEvent.KEYCODE_MOVE_HOME),
                function("page_up", "PgUp", KeyEvent.KEYCODE_PAGE_UP),
            ),
            listOf(
                function("tab", "Tab", KeyEvent.KEYCODE_TAB).copy(width = 1.5f),
                *"qwertyuiop".map(::letter).toTypedArray(),
                printable("left_bracket", "[", "{", KeyEvent.KEYCODE_LEFT_BRACKET),
                printable("right_bracket", "]", "}", KeyEvent.KEYCODE_RIGHT_BRACKET),
                printable("backslash", "\\", "|", KeyEvent.KEYCODE_BACKSLASH).copy(width = 1.5f),
                function("delete", "Del", KeyEvent.KEYCODE_FORWARD_DEL).copy(gapBefore = .5f),
                function("end", "End", KeyEvent.KEYCODE_MOVE_END),
                function("page_down", "PgDn", KeyEvent.KEYCODE_PAGE_DOWN),
            ),
            listOf(
                actionKey("caps_lock", "Caps", VrKeyboardAction.CAPS_LOCK, KeyEvent.KEYCODE_CAPS_LOCK).copy(width = 1.75f),
                *"asdfghjkl".map(::letter).toTypedArray(),
                printable("semicolon", ";", ":", KeyEvent.KEYCODE_SEMICOLON),
                printable("apostrophe", "'", "\"", KeyEvent.KEYCODE_APOSTROPHE),
                actionKey("enter", SUBMIT, VrKeyboardAction.SUBMIT, KeyEvent.KEYCODE_ENTER).copy(width = 2.25f),
            ),
            listOf(
                function("shift_left", "Shift", KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT).copy(width = 2.25f),
                *"zxcvbnm".map(::letter).toTypedArray(),
                printable("comma", ",", "<", KeyEvent.KEYCODE_COMMA),
                printable("period", ".", ">", KeyEvent.KEYCODE_PERIOD),
                printable("slash", "/", "?", KeyEvent.KEYCODE_SLASH),
                function("shift_right", "Shift", KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_SHIFT_RIGHT).copy(width = 2.75f),
                function("arrow_up", "↑", KeyEvent.KEYCODE_DPAD_UP).copy(gapBefore = 1.5f),
            ),
            listOf(
                function("ctrl_left", "Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_LEFT).copy(width = 1.25f),
                function("meta_left", "Win", KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_LEFT).copy(width = 1.25f),
                function("alt_left", "Alt", KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_LEFT).copy(width = 1.25f),
                actionKey("space", SPACE, VrKeyboardAction.SPACE, KeyEvent.KEYCODE_SPACE).copy(width = 6.25f),
                function("alt_right", "AltGr", KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_ALT_RIGHT).copy(width = 1.25f),
                function("meta_right", "Win", KeyEvent.KEYCODE_META_RIGHT, KeyEvent.KEYCODE_META_RIGHT).copy(width = 1.25f),
                function("menu", "Menu", KeyEvent.KEYCODE_MENU).copy(width = 1.25f),
                function("ctrl_right", "Ctrl", KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_CTRL_RIGHT).copy(width = 1.25f),
                function("arrow_left", "←", KeyEvent.KEYCODE_DPAD_LEFT).copy(gapBefore = .5f),
                function("arrow_down", "↓", KeyEvent.KEYCODE_DPAD_DOWN),
                function("arrow_right", "→", KeyEvent.KEYCODE_DPAD_RIGHT),
            ),
        )
    }
}
