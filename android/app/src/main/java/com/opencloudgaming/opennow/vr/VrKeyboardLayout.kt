package com.opencloudgaming.opennow.vr

/** Immutable, controller-navigable grid. Never contains the input field's actual text. */
internal data class VrKeyboardLayout(
    val row: Int = 1,
    val column: Int = 0,
    val shift: Boolean = false,
    val symbols: Boolean = false,
) {
    val rows: List<List<String>>
        get() = when {
            symbols -> punctuation
            shift -> upper
            else -> lower
        }
    val selected: String get() = rows[row][column]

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

    fun togglePage() = copy(symbols = !symbols)
    fun toggleCase() = copy(shift = !shift, symbols = false)

    companion object {
        const val CASE = "Aa"
        const val PAGE = "#+="
        const val LETTERS = "ABC"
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
    }
}
