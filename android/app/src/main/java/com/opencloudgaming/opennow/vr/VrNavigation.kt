package com.opencloudgaming.opennow.vr

import kotlin.math.abs
import kotlin.math.max

/** Only controller MENU/BACK use these aliases. Preserve the original event for the cloud. */
internal fun vrShortcutKey(key: Int, controller: Boolean): Int = when {
    !controller -> key
    key == android.view.KeyEvent.KEYCODE_MENU -> VrKeys.BUTTON_START
    key == VrKeys.BACK -> VrKeys.BUTTON_SELECT
    else -> key
}

internal fun vrUiKey(key: Int): Int = if (key == VrKeys.BUTTON_SELECT) VrKeys.BACK else key

/** The compositor and the controller always follow the same screen. Only GAME accepts cloud input. */
enum class VrContent {
    APP, GAME, GAME_UI;

    companion object {
        internal fun resolve(ready: Boolean, overlay: Boolean, dialog: Boolean): VrContent = when {
            !ready -> APP
            overlay || dialog -> GAME_UI
            else -> GAME
        }
    }
}

/**
 * If a button changes owners (e.g. B closes a menu) its release must not activate a different
 * screen or reach the cloud. Track by device so two pads can use the same button independently.
 */
internal class VrButtonOwnership {
    private val held = mutableSetOf<Long>()
    private val draining = mutableSetOf<Long>()

    fun changeOwner() {
        draining.addAll(held)
        held.clear()
    }

    val isDraining: Boolean get() = draining.isNotEmpty()

    fun consume(
        device: Int, key: Int, action: Int, repeat: Int, track: Boolean = true,
        localUi: Boolean = false, canceled: Boolean = false,
    ): Boolean {
        val id = (device.toLong() shl 32) or (key.toLong() and 0xffffffffL)
        val confirm = localUi && (key == VrKeys.BUTTON_A || key == VrKeys.DPAD_CENTER)
        when (action) {
            VrKeys.ACTION_UP -> {
                val wasDown = held.remove(id)
                // Keyboard, layout editor and Compose all activate on UP. A release alone
                // must never confirm a newly focused control on a different screen.
                return draining.remove(id) || (confirm && (!wasDown || canceled))
            }
            VrKeys.ACTION_DOWN -> {
                // A fresh down may follow disconnection, sleep or another window taking focus.
                if (repeat == 0) draining.remove(id)
                if (id in draining) return true
                if (confirm && (repeat > 0 || id in held)) return true
                if (track) held.add(id)
            }
        }
        return false
    }
}

/** A hat wins over stick drift. A diagonal produces one focus move, with hysteresis at centre. */
internal class VrUiStick {
    var key: Int? = null
        private set
    private var owner: Int? = null

    fun reset() {
        key = null
        owner = null
    }

    /** True on a new direction or a release. A second controller cannot cancel the first. */
    fun update(device: Int, hatX: Float, hatY: Float, x: Float, y: Float, deadZone: Float): Boolean {
        if (owner != null && owner != device) return false
        val next = direction(hatX, hatY, 0.5f) ?: direction(
            x, y, if (key == null) max(0.45f, deadZone) else max(0.32f, deadZone * 0.8f),
        )
        if (next == key) return false
        key = next
        owner = if (next != null) device else null
        return true
    }

    private fun direction(x: Float, y: Float, threshold: Float): Int? = when {
        !x.isFinite() || !y.isFinite() || max(abs(x), abs(y)) < threshold -> null
        abs(x) > abs(y) -> if (x < 0f) VrKeys.DPAD_LEFT else VrKeys.DPAD_RIGHT
        y < 0f -> VrKeys.DPAD_UP
        else -> VrKeys.DPAD_DOWN
    }
}
