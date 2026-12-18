package com.opencloudgaming.opennow.vr

import android.view.KeyEvent
import android.view.InputDevice
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.awaitCancellation

/** For input bars anchored to the bottom of the viewport (there are no IME insets in VR). */
internal val LocalVrKeyboardInset = compositionLocalOf { 0.dp }

/** A transient editor can close itself directly. In keyboard mode clearFocus() may immediately
 * re-focus the only field in the window, so a zero IME inset is not a reliable dismissal event. */
internal class VrEditorActions {
    var finish: ((submit: Boolean) -> Unit)? = null
    var remoteKeySent: (() -> Unit)? = null
    var streamKeyboard by mutableStateOf(false)
}
internal val LocalVrEditorActions = staticCompositionLocalOf<VrEditorActions?> { null }

/**
 * Bind to the focused editor's real connection. A normal Android IME would be a separate,
 * flat window outside Cardboard. The keys below never request focus and never copy field text
 * into a second state store. Delegating in 2D keeps the same composition and original IME.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun VrKeyboardHost(content: @Composable () -> Unit) {
    val enabled by VrSession.enabled.collectAsStateWithLifecycle()
    var editor by remember { mutableStateOf<VrEditor?>(null) }
    val interceptor = remember(enabled) {
        PlatformTextInputInterceptor { request, next ->
            if (!enabled) next.startInputMethod(request)
            val info = EditorInfo()
            val target = VrEditor(request.createInputConnection(info), info.imeOptions and EditorInfo.IME_MASK_ACTION)
            editor = target
            try {
                awaitCancellation()
            } finally {
                if (editor === target) editor = null
                target.connection.closeConnection()
            }
        }
    }
    val actions = remember { VrEditorActions() }
    InterceptPlatformTextInput(interceptor) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val target = editor.takeIf { enabled }
            val height = if (target != null) minOf(maxHeight * .45f, 218.dp) else 0.dp
            CompositionLocalProvider(
                LocalVrKeyboardInset provides height, LocalVrEditorActions provides actions, content = content,
            )
            if (target != null) {
                VrKeyboardPanel(
                    target, actions,
                    Modifier.align(Alignment.BottomCenter).zIndex(1000f)
                        .widthIn(max = 640.dp).fillMaxWidth().height(height).vrKeyboardBounds(),
                )
            }
        }
    }
}

private class VrEditor(val connection: InputConnection, val action: Int) {
    fun delete() {
        if (connection.getSelectedText(0).isNullOrEmpty()) {
            if (!connection.deleteSurroundingTextInCodePoints(1, 0)) connection.deleteSurroundingText(1, 0)
        } else {
            connection.commitText("", 1)
        }
    }
}

@Composable
private fun VrKeyboardPanel(target: VrEditor, actions: VrEditorActions, modifier: Modifier) {
    var layout by remember(target, actions.streamKeyboard) {
        mutableStateOf(VrKeyboardLayout(stream = actions.streamKeyboard))
    }
    var latchedModifiers by remember(target, actions.streamKeyboard) { mutableStateOf(emptySet<Int>()) }
    val focus = LocalFocusManager.current
    DisposableEffect(target, focus, actions, actions.streamKeyboard) {
        lateinit var handle: (Int, Int, Int) -> Boolean
        fun releaseKeyboard() {
            if (VrSession.keyboardKey === handle) {
                VrSession.keyboardKey = null
                if (VrSession.enabled.value) VrSession.resetInputOwner()
            }
        }
        fun finish(submit: Boolean) {
            // The stream field owns submission and cancellation. Never also dispatch an IME
            // action here, which would send a second Enter to the remote game.
            actions.finish?.let {
                // The editor connection may be disposed a frame after the game or menu gets
                // focus. Release now so that late disposal cannot drop the next window's DOWN.
                releaseKeyboard()
                it(submit)
                return
            }
            if (!submit) {
                focus.clearFocus(force = true)
                return
            }
            val action = target.action
            if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                target.connection.performEditorAction(action)
            }
            if (action != EditorInfo.IME_ACTION_NEXT && action != EditorInfo.IME_ACTION_PREVIOUS) {
                focus.clearFocus(force = true)
            }
        }
        fun activate() {
            val key = layout.selected
            key.modifier?.let { modifierKey ->
                latchedModifiers = toggleVrKeyboardModifier(latchedModifiers, modifierKey)
                layout = layout.copy(
                    shift = latchedModifiers.any {
                        it == KeyEvent.KEYCODE_SHIFT_LEFT || it == KeyEvent.KEYCODE_SHIFT_RIGHT
                    },
                )
                return
            }
            fun clearLatchedShift() {
                latchedModifiers = latchedModifiers - KeyEvent.KEYCODE_SHIFT_LEFT - KeyEvent.KEYCODE_SHIFT_RIGHT
                layout = layout.copy(shift = false)
            }
            val shortcut = latchedModifiers.any {
                it != KeyEvent.KEYCODE_SHIFT_LEFT && it != KeyEvent.KEYCODE_SHIFT_RIGHT
            }
            if ((shortcut || (latchedModifiers.isNotEmpty() && key.text == null)) &&
                key.action != VrKeyboardAction.CAPS_LOCK && key.keyCode != null
            ) {
                sendFunctionKey(VrFunctionKey(key.label, key.keyCode), latchedModifiers, target, actions)
                clearLatchedShift()
                return
            }
            when (key.action) {
                VrKeyboardAction.BACKSPACE -> {
                    if (actions.streamKeyboard) {
                        sendFunctionKey(VrFunctionKey("Backspace", KeyEvent.KEYCODE_DEL), emptySet(), target, actions)
                    } else target.delete()
                    clearLatchedShift()
                }
                VrKeyboardAction.SUBMIT -> {
                    clearLatchedShift()
                    finish(submit = true)
                }
                VrKeyboardAction.SPACE -> {
                    target.connection.commitText(" ", 1)
                    clearLatchedShift()
                }
                VrKeyboardAction.CAPS_LOCK -> {
                    layout = layout.toggleCase()
                }
                null -> {
                    val text = key.textValue(layout.shift, layout.capsLock)
                    if (text != null) {
                        target.connection.commitText(text, 1)
                    } else {
                        key.keyCode?.let {
                            sendFunctionKey(VrFunctionKey(key.label, it), latchedModifiers, target, actions)
                        }
                    }
                    clearLatchedShift()
                }
            }
        }
        handle = { key, action, repeat ->
            val down = action == KeyEvent.ACTION_DOWN
            val up = action == KeyEvent.ACTION_UP
            when (key) {
                VrKeys.DPAD_UP, VrKeys.DPAD_DOWN, VrKeys.DPAD_LEFT, VrKeys.DPAD_RIGHT -> {
                    if (down) layout = layout.move(key)
                    true
                }
                VrKeys.BUTTON_A, VrKeys.DPAD_CENTER -> {
                    if (up) activate()
                    true
                }
                VrKeys.BUTTON_X -> {
                    if (down) {
                        if (actions.streamKeyboard) {
                            sendFunctionKey(VrFunctionKey("Backspace", KeyEvent.KEYCODE_DEL), emptySet(), target, actions)
                        } else target.delete()
                    }
                    true
                }
                VrKeys.BUTTON_Y -> {
                    if (down && repeat == 0) layout = layout.toggleCase()
                    true
                }
                VrKeys.BUTTON_START -> {
                    if (up) finish(submit = true)
                    true
                }
                VrKeys.BUTTON_B, VrKeys.BACK, KeyEvent.KEYCODE_ESCAPE -> {
                    if (up) finish(submit = false)
                    true
                }
                else -> false // retain hardware keyboard input
            }
        }
        VrSession.keyboardKey = handle
        VrSession.resetInputOwner()
        onDispose { releaseKeyboard() }
    }
    // This is a glyph atlas. The GL mesh clips each cell independently, so leave no
    // inter-cell padding here. The void between keys shows the actual scene behind them.
    val regular = remember { Brush.verticalGradient(listOf(Color(0xff354d65), Color(0xff192d42))) }
    val action = remember { Brush.verticalGradient(listOf(Color(0xff215166), Color(0xff123443))) }
    val active = remember { Brush.verticalGradient(listOf(Color(0xffb2f8ff), Color(0xff51dcfc))) }
    val latched = remember { Brush.verticalGradient(listOf(Color(0xff72517c), Color(0xff473055))) }
    Column(modifier) {
        layout.rows.forEachIndexed { y, row ->
            Row(Modifier.fillMaxWidth().weight(1f)) {
                row.forEachIndexed { x, key ->
                    if (key.gapBefore > 0f) Spacer(Modifier.weight(key.gapBefore).fillMaxSize())
                    val selected = y == layout.row && x == layout.column
                    val pressed = key.modifier in latchedModifiers ||
                        (key.action == VrKeyboardAction.CAPS_LOCK && layout.capsLock)
                    val label = key.displayLabel(layout.shift, layout.capsLock)
                    BoxWithConstraints(
                        Modifier.weight(key.width).fillMaxSize().background(
                            when {
                                selected -> active
                                pressed -> latched
                                y == layout.rows.lastIndex -> action
                                else -> regular
                            },
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val size = minOf(24f, maxHeight.value * .62f,
                            maxWidth.value * .9f / maxOf(1f, label.length * .62f))
                        BasicText(
                            label,
                            style = TextStyle(
                                color = if (selected) Color(0xff03182b) else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = size.sp,
                                lineHeight = (size * 1.12f).sp,
                            ),
                            maxLines = 1,
                        )
                    }
                }
                val trailing = VR_KEYBOARD_WIDTH - row.sumOf { (it.width + it.gapBefore).toDouble() }.toFloat()
                if (trailing > 0f) Spacer(Modifier.weight(trailing).fillMaxSize())
            }
        }
    }
}

private fun sendFunctionKey(
    key: VrFunctionKey,
    modifiers: Set<Int>,
    target: VrEditor,
    actions: VrEditorActions,
) {
    val now = android.os.SystemClock.uptimeMillis()
    val meta = vrKeyboardMetaState(modifiers)
    val device = android.view.KeyCharacterMap.VIRTUAL_KEYBOARD
    fun event(action: Int) = KeyEvent(
        now, android.os.SystemClock.uptimeMillis(), action, key.keyCode, 0, meta,
        device, 0, 0, InputDevice.SOURCE_KEYBOARD,
    )
    val send = if (actions.streamKeyboard) VrSession.sendKeyboardKey else null
    if (send != null) {
        send(event(KeyEvent.ACTION_DOWN))
        send(event(KeyEvent.ACTION_UP))
        // Navigation and shortcuts can change the remote field or cursor. Its text cannot be
        // read back, so stop applying suffix edits based on the previous local draft.
        actions.remoteKeySent?.invoke()
    } else {
        target.connection.sendKeyEvent(event(KeyEvent.ACTION_DOWN))
        target.connection.sendKeyEvent(event(KeyEvent.ACTION_UP))
    }
}
