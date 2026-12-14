package com.opencloudgaming.opennow.vr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog as MaterialAlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenu as MaterialDropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as PlatformDialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private data class DialogSpec(
    val locals: CompositionLocalContext,
    val dismiss: () -> Unit,
    val properties: DialogProperties,
    val content: @Composable () -> Unit,
)

private class DialogEntry(val spec: State<DialogSpec>) {
    val focus = FocusRequester()
}

private class DialogStack {
    val entries = mutableStateListOf<DialogEntry>()
    val appFocus = FocusRequester()
    var focused: DialogEntry? = null

    fun updateInputOwner(oldTop: DialogEntry?) {
        val top = entries.lastOrNull()
        if (oldTop === top) return
        if (oldTop != null && top != null && VrSession.enabled.value) VrSession.resetInputOwner()
        VrSession.dialogOpen = top != null
    }
}

private val LocalDialogs = compositionLocalOf<DialogStack?> { null }

internal val useVrDialogs: Boolean
    @Composable get() = LocalDialogs.current != null

/**
 * Android windows and popups are absent from the Activity buffer copied to Cardboard.
 * Keep each modal composed here until its caller leaves, including covered modals that
 * still own form state or the condition that opened a nested picker.
 */
@Composable
internal fun VrDialogHost(content: @Composable () -> Unit) {
    val enabled by VrSession.enabled.collectAsStateWithLifecycle()
    val stack = remember { DialogStack() }
    val top = if (enabled) stack.entries.lastOrNull() else null
    val focusManager = LocalFocusManager.current
    CompositionLocalProvider(LocalDialogs provides stack.takeIf { enabled }) {
        Box(Modifier.fillMaxSize()) {
            val app = if (enabled) Modifier.modalFocus(stack.appFocus, top == null, modal = false) else Modifier
            Box(app.fillMaxSize()) { content() }
            if (enabled) {
                stack.entries.forEach { entry ->
                    key(entry) { DialogLayer(entry, active = entry === top) }
                }
            }
            if (top != null) key(top) {
                // Consume B even for a non-dismissible progress dialog.
                BackHandler {
                    val current = top.spec.value
                    if (current.properties.dismissOnBackPress) current.dismiss()
                }
            }
        }
    }
    LaunchedEffect(enabled, top) {
        val previous = stack.focused
        stack.focused = top
        if (!enabled || previous === top) return@LaunchedEffect
        if (previous == null || previous in stack.entries) {
            (previous?.focus ?: stack.appFocus).saveFocusedChild()
        }
        // The page behind a modal may itself be a locked focus group.
        focusManager.clearFocus(force = true)
        val target = top?.focus ?: stack.appFocus
        if (!target.restoreFocusedChild()) target.requestFocus()
    }
}

private fun Modifier.modalFocus(requester: FocusRequester, active: Boolean, modal: Boolean) =
    focusRequester(requester)
        .onPreviewKeyEvent { !active }
        .focusProperties {
            onEnter = { if (!active) cancelFocusChange() }
            onExit = { if (active && modal) cancelFocusChange() }
        }
        .focusGroup()

@Composable
private fun DialogLayer(entry: DialogEntry, active: Boolean) {
    val spec by entry.spec
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f))
            .padding(bottom = if (active) LocalVrKeyboardInset.current else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().pointerInput(entry, active) {
            detectTapGestures {
                val current = entry.spec.value
                if (active && current.properties.dismissOnClickOutside) current.dismiss()
            }
        })
        val bounds = if (active) Modifier.vrDialogBounds() else Modifier
        Box(bounds.modalFocus(entry.focus, active, modal = true).semantics { dialog() }) {
            CompositionLocalProvider(spec.locals, content = spec.content)
        }
    }
}

@Composable
internal fun Dialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    val stack = LocalDialogs.current
    if (stack == null) {
        PlatformDialog(onDismissRequest, properties, content)
        return
    }
    val spec = rememberUpdatedState(DialogSpec(currentCompositionLocalContext, onDismissRequest, properties, content))
    val entry = remember(stack) { DialogEntry(spec) }
    DisposableEffect(stack, entry) {
        val oldTop = stack.entries.lastOrNull()
        stack.entries.add(entry)
        stack.updateInputOwner(oldTop)
        onDispose {
            val previous = stack.entries.lastOrNull()
            stack.entries.remove(entry)
            stack.updateInputOwner(previous)
        }
    }
}

@Composable
internal fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: @Composable () -> Unit,
    containerColor: Color = AlertDialogDefaults.containerColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    properties: DialogProperties = DialogProperties(),
    textHandlesScroll: Boolean = false,
) {
    if (!useVrDialogs) {
        MaterialAlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier,
            dismissButton = dismissButton, icon = icon, title = title, text = text,
            containerColor = containerColor, titleContentColor = titleContentColor,
            textContentColor = textContentColor, properties = properties,
        )
        return
    }
    Dialog(onDismissRequest, properties) {
        val width = if (properties.usePlatformDefaultWidth) Modifier.widthIn(max = 560.dp) else Modifier
        Surface(
            modifier = modifier.then(width).fillMaxWidth(),
            shape = AlertDialogDefaults.shape,
            color = containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (icon != null) CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.iconContentColor) {
                    Box(Modifier.align(Alignment.CenterHorizontally)) { icon() }
                }
                if (title != null) CompositionLocalProvider(LocalContentColor provides titleContentColor) {
                    ProvideTextStyle(MaterialTheme.typography.titleLarge, title)
                }
                // Actions keep their measured height. Lazy lists and existing scroll containers
                // must receive a bounded viewport, never an unbounded verticalScroll parent.
                Box(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    CompositionLocalProvider(LocalContentColor provides textContentColor) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                            if (textHandlesScroll) text() else ScrollableDialogText(text)
                        }
                    }
                }
                // B dismisses the inline keyboard by clearing text-field focus. Give the
                // controller a target so its next direction does not reopen the same field.
                val actions = remember { FocusRequester() }
                val keyboardOpen = LocalVrKeyboardInset.current > 0.dp
                var wasEditing by remember { mutableStateOf(false) }
                LaunchedEffect(keyboardOpen) {
                    if (!keyboardOpen && wasEditing) actions.requestFocus()
                    wasEditing = keyboardOpen
                }
                FlowRow(
                    Modifier.fillMaxWidth().focusRequester(actions).focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

@Composable
private fun ScrollableDialogText(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val step = with(LocalDensity.current) { 56.dp.toPx() }
    Box(
        Modifier.onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (event.key) {
                Key.DirectionUp -> scroll.dispatchRawDelta(-step) != 0f
                Key.DirectionDown -> scroll.dispatchRawDelta(step) != 0f
                else -> false
            }
        }.focusable(enabled = scroll.maxValue in 1 until Int.MAX_VALUE).verticalScroll(scroll),
    ) { content() }
}

@Composable
internal fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MenuDefaults.containerColor,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!useVrDialogs) {
        MaterialDropdownMenu(
            expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier,
            containerColor = containerColor, content = content,
        )
    } else if (expanded) {
        Dialog(onDismissRequest) {
            Surface(
                modifier = modifier.widthIn(max = 420.dp).fillMaxWidth(),
                color = containerColor,
                shape = MenuDefaults.shape,
                tonalElevation = MenuDefaults.TonalElevation,
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    content = content,
                )
            }
        }
    }
}
