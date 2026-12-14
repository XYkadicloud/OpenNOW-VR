package com.opencloudgaming.opennow.vr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencloudgaming.opennow.AndroidTouchSettings
import com.opencloudgaming.opennow.TouchButtonAppearance
import com.opencloudgaming.opennow.appearanceKey
import com.opencloudgaming.opennow.withButtonAppearance

internal val LocalVrLayoutEditor = staticCompositionLocalOf<VrLayoutEditor?> { null }

/** Only mounted groups participate. Keep selection across disposal/remount when the size changes. */
internal class VrLayoutEditor {
    private val moves = mutableStateMapOf<String, (Float, Float) -> Unit>()
    private val upperHalf = mutableStateMapOf<String, Boolean>()
    private var preferred by mutableStateOf<String?>(null)
    val selected get() = preferred?.takeIf { it in moves } ?: moves.keys.minOrNull()
    val showBarAtBottom get() = selected?.let { upperHalf[it] } == true

    fun register(id: String, move: (Float, Float) -> Unit) {
        moves[id] = move
    }

    fun unregister(id: String) {
        moves.remove(id)
        upperHalf.remove(id)
    }

    fun updatePosition(id: String, atTop: Boolean) {
        upperHalf[id] = atTop
    }

    fun handleKey(
        key: Int,
        action: Int,
        repeat: Int,
        onDone: () -> Unit,
        onResize: (String, Float) -> Unit,
    ): Boolean {
        // B belongs to StreamScreen's existing BackHandler (also saves pending offsets).
        if (key == VrKeys.BUTTON_B || key == VrKeys.BACK) return false
        if (key == VrKeys.BUTTON_A || key == VrKeys.DPAD_CENTER) {
            if (action == VrKeys.ACTION_UP) onDone()
            return true
        }
        val id = selected ?: return true
        if (action != VrKeys.ACTION_DOWN) return true
        val step = if (repeat >= 4) 10f else 4f
        val move = moves[id] ?: return true
        when (key) {
            VrKeys.BUTTON_L1, VrKeys.BUTTON_R1 -> if (repeat == 0) {
                val ids = moves.keys.sorted()
                val index = ids.indexOf(id)
                val delta = if (key == VrKeys.BUTTON_L1) -1 else 1
                preferred = ids[(index + delta + ids.size) % ids.size]
            }
            VrKeys.DPAD_UP -> move(0f, -step)
            VrKeys.DPAD_DOWN -> move(0f, step)
            VrKeys.DPAD_LEFT -> move(-step, 0f)
            VrKeys.DPAD_RIGHT -> move(step, 0f)
            VrKeys.BUTTON_X, VrKeys.BUTTON_Y -> if (repeat == 0) {
                onResize(id, if (key == VrKeys.BUTTON_X) -0.05f else 0.05f)
            }
        }
        return true
    }
}

/** Preserve the 2D size controls' existing grouping and ranges. */
internal fun AndroidTouchSettings.withVrControlSize(id: String, delta: Float): AndroidTouchSettings {
    if (!delta.isFinite()) return this
    if (id.startsWith("keyboard-button-")) {
        val key = id.removePrefix("keyboard-button-").substringBeforeLast('-')
        val appearanceKey = keyboardButtons.firstOrNull { it.id == key }?.appearanceKey() ?: return this
        val appearance = buttonAppearances[appearanceKey] ?: TouchButtonAppearance()
        return withButtonAppearance(appearanceKey, appearance.copy(sizeScale = appearance.sizeScale + delta))
    }
    fun Float.adjust(low: Float = 0.6f, high: Float = 1.5f) = (this + delta).coerceIn(low, high)
    val group = id.substringAfter('-')
    return when (group) {
        "landscape-stick", "portrait-stick", "lstick" -> copy(leftStickScale = leftStickScale.adjust())
        "rstick" -> copy(rightStickScale = rightStickScale.adjust())
        "lt", "rt", "lb", "rb" -> copy(shoulderButtonScale = shoulderButtonScale.adjust())
        "l3", "r3", "select", "start" -> copy(centerButtonScale = centerButtonScale.adjust())
        "aim-zone-group" -> copy(aimZoneScale = aimZoneScale.adjust(0.5f))
        "face" -> copy(faceButtonScale = faceButtonScale.adjust())
        "dpad" -> copy(dpadScale = dpadScale.adjust())
        else -> if (group.startsWith("extra")) copy(extraButtonScale = extraButtonScale.adjust(high = 1.6f)) else this
    }
}

@Composable
internal fun BoxScope.VrLayoutEditorBar(
    editor: VrLayoutEditor,
    onDone: () -> Unit,
    onResize: (String, Float) -> Unit,
) {
    val finish by rememberUpdatedState(onDone)
    val resize by rememberUpdatedState(onResize)
    DisposableEffect(editor) {
        val handler: (Int, Int, Int) -> Boolean = { key, action, repeat ->
            editor.handleKey(key, action, repeat, finish, resize)
        }
        VrSession.layoutKey = handler
        VrSession.resetInputOwner()
        onDispose {
            if (VrSession.layoutKey === handler) {
                VrSession.layoutKey = null
                if (VrSession.enabled.value) VrSession.resetInputOwner()
            }
        }
    }
    val pad = vrPadLabels()
    BasicText(
        text = if (editor.selected != null) {
            "${pad.l1} / ${pad.r1} 切换控件    方向键移动    ${pad.x} / ${pad.y} 缩放同组控件    ${pad.a} 完成"
        } else {
            "当前布局没有可见控件    ${pad.a} 完成"
        },
        modifier = Modifier.align(if (editor.showBarAtBottom) Alignment.BottomCenter else Alignment.TopCenter)
            .padding(8.dp)
            .background(Color(0xef0d1421), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    )
}
