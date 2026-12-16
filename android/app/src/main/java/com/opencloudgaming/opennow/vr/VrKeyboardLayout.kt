package com.opencloudgaming.opennow.vr

import android.view.KeyEvent
import com.opencloudgaming.opennow.keyboardButtonOption

internal data class VrFunctionKey(val label: String, val keyCode: Int, val modifier: Int? = null)

internal fun toggleVrKeyboardModifier(modifiers: Set<Int>, keyCode: Int): Set<Int> {
    if (keyCode !in setOf(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT)) {
        return modifiers
    }
    return if (keyCode in modifiers) modifiers - keyCode else modifiers + keyCode
}

internal fun vrKeyboardMetaState(modifiers: Set<Int>): Int = buildSet {
    if (KeyEvent.KEYCODE_CTRL_LEFT in modifiers) add(KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
    if (KeyEvent.KEYCODE_ALT_LEFT in modifiers) add(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
    if (KeyEvent.KEYCODE_SHIFT_LEFT in modifiers) add(KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
}.fold(0, Int::or)

/** Immutable, controller-navigable grid. Never contains the input field's actual text. */
internal data class VrKeyboardLayout(
    val row: Int = 1,
    val column: Int = 0,
    val shift: Boolean = false,
    val symbols: Boolean = false,
    val stream: Boolean = false,
    val functions: Boolean = false,
) {
    val rows: List<List<String>>
        get() = when {
            stream && functions -> functionRows
            stream && symbols -> streamPunctuation
            stream && shift -> streamUpper
            stream -> streamLower
            symbols -> punctuation
            shift -> upper
            else -> lower
        }
    val selected: String get() = rows[row][column]
    val functionKey: VrFunctionKey?
        get() = if (stream && functions) controls.getOrNull(row)?.get(column) else null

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
            else -> (column + 0.5f).times(count).div(rows[row].size).toInt().coerceIn(0, count - 1)
        }
        return copy(row = nextRow, column = nextColumn)
    }

    fun togglePage() = if (!stream) copy(symbols = !symbols) else when {
        functions -> copy(row = 1, column = 0, symbols = true, functions = false)
        symbols -> copy(row = 1, column = 0, symbols = false, functions = true)
        else -> copy(row = 1, column = 0, symbols = true, functions = false)
    }
    fun toggleCase() = copy(shift = !shift, symbols = false, functions = false)

    // Land on Tab immediately. A second shoulder press restores the previous typing page.
    fun toggleFunctions() = if (stream) copy(row = 1, column = 0, functions = !functions) else this

    companion object {
        const val CASE = "Aa"
        const val PAGE = "#+="
        const val LETTERS = "ABC"
        const val FUNCTIONS = "功能"
        const val SPACE = "空格"
        const val ERASE = "删除"
        const val SUBMIT = "确认"
        private fun grid(lines: List<String>, toggle: String) = lines.map { line ->
            line.map(Char::toString)
        } + listOf(listOf(CASE, toggle, SPACE, ERASE, SUBMIT))
        private val letters = listOf("1234567890", "qwertyuiop", "asdfghjkl@", "zxcvbnm.-_")
        private val lower = grid(letters, PAGE)
        private val upper = grid(letters.map { it.uppercase() }, PAGE)
        private val punctuation = grid(
            listOf("1234567890", "!@#\$%^&*()", "+=/:;,?\"'~", "[]{}<>\\|`-"),
            LETTERS,
        )

        // Keep the same keycap counts as the 3D mesh. Y / Triangle still toggles case.
        private fun List<List<String>>.withFunctions() =
            dropLast(1) + listOf(listOf(FUNCTIONS) + last().drop(1))
        private val streamLower = lower.withFunctions()
        private val streamUpper = upper.withFunctions()
        private val streamPunctuation = punctuation.withFunctions()

        private fun key(id: String, label: String? = null, modifier: Int? = null): VrFunctionKey {
            val option = checkNotNull(keyboardButtonOption(id))
            return VrFunctionKey(label ?: option.capLabel, checkNotNull(option.keyCode), modifier)
        }

        private val controls by lazy {
            listOf(
                (1..10).map { key("function_f$it") },
                listOf(
                    key("tab", "Tab"), key("escape", "Esc"), key("function_f11"), key("function_f12"),
                    key("insert", "Ins"), key("delete", "Del"), key("home", "Home"), key("arrow_up"),
                    key("end", "End"), key("page_up", "PgUp"),
                ),
                listOf(
                    key("ctrl_left", "Ctrl"), key("alt_left", "Alt"), key("shift_left", "Shift"),
                    key("caps_lock", "Caps"), key("print_screen", "PrtSc"), key("menu", "Menu"),
                    key("arrow_left"), key("arrow_down"), key("arrow_right"), key("page_down", "PgDn"),
                ),
                "acvxzys".map {
                    key("letter_$it", "Ctrl+${it.uppercaseChar()}", KeyEvent.KEYCODE_CTRL_LEFT)
                } + listOf(
                    key("tab", "Ctrl+Tab", KeyEvent.KEYCODE_CTRL_LEFT),
                    key("tab", "Alt+Tab", KeyEvent.KEYCODE_ALT_LEFT),
                    key("tab", "Shift+Tab", KeyEvent.KEYCODE_SHIFT_LEFT),
                ),
            )
        }
        private val functionRows by lazy {
            controls.map { row -> row.map { it.label } } +
                listOf(listOf(LETTERS, PAGE, SPACE, ERASE, SUBMIT))
        }
    }
}
