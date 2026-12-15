package com.opencloudgaming.opennow.vr

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
    var layout by remember(target) { mutableStateOf(VrKeyboardLayout()) }
    val focus = LocalFocusManager.current
    DisposableEffect(target, focus, actions) {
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
            when (val key = layout.selected) {
                VrKeyboardLayout.CASE -> layout = layout.toggleCase()
                VrKeyboardLayout.PAGE, VrKeyboardLayout.LETTERS -> layout = layout.togglePage()
                VrKeyboardLayout.ERASE -> target.delete()
                VrKeyboardLayout.SUBMIT -> finish(submit = true)
                VrKeyboardLayout.SPACE -> target.connection.commitText(" ", 1)
                else -> target.connection.commitText(key, 1)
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
                    if (down) target.delete()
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
    Column(modifier) {
        layout.rows.forEachIndexed { y, row ->
            Row(Modifier.fillMaxWidth().weight(1f)) {
                row.forEachIndexed { x, label ->
                    val selected = y == layout.row && x == layout.column
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxSize().background(
                            when {
                                selected -> active
                                y == layout.rows.lastIndex -> action
                                else -> regular
                            },
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val size = minOf(24f, maxHeight.value * .62f, maxWidth.value * .42f)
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
            }
        }
    }
}
