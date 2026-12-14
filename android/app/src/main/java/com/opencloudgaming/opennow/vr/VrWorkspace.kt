package com.opencloudgaming.opennow.vr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal val LocalVrFrames = staticCompositionLocalOf<VrFrames?> { null }
internal enum class VrRegion { DOCK, KEYBOARD, CONTROLS, DIALOG }
internal fun Modifier.vrDockBounds() = vrBounds(VrRegion.DOCK)
internal fun Modifier.vrKeyboardBounds() = vrBounds(VrRegion.KEYBOARD)
internal fun Modifier.vrControlsBounds() = vrBounds(VrRegion.CONTROLS)
internal fun Modifier.vrDialogBounds() = vrBounds(VrRegion.DIALOG)

private fun Modifier.vrBounds(region: VrRegion) = composed {
    val frames = LocalVrFrames.current ?: return@composed this
    val owner = remember { Any() }
    DisposableEffect(frames, region) {
        onDispose { frames.detach(owner) }
    }
    onGloballyPositioned { coordinates ->
        val b = coordinates.boundsInWindow()
        frames.attach(owner, region, VrCrop(b.left.roundToInt(), b.top.roundToInt(),
            b.right.roundToInt(), b.bottom.roundToInt()))
    }
}

internal data class VrUiFrame(
    val bitmap: Bitmap, val layout: VrWindowLayout, val content: VrContent, val generation: Long,
)

/**
 * Main thread produces at most one pending frame. GL owns a bitmap from take() through release().
 * A late PixelCopy callback cannot publish after a mode change, a pause or an Activity restart.
 */
internal class VrFrames {
    private val regions = linkedMapOf<Any, Pair<VrRegion, VrCrop>>()
    private val pending = AtomicReference<VrUiFrame?>()
    private val spare = AtomicReference<Bitmap?>()
    private val handler = Handler(Looper.getMainLooper())
    private var copying = false
    private var copyErrors = 0
    @Volatile var generation = 0L
        private set
    @Volatile private var active = false
    @Volatile var dirty = true

    fun attach(owner: Any, region: VrRegion, bounds: VrCrop) { regions[owner] = region to bounds }
    fun detach(owner: Any) { regions.remove(owner) }
    private fun bounds(region: VrRegion) = regions.values.lastOrNull { it.first == region }?.second

    fun activate(enabled: Boolean) {
        active = enabled
        generation++
        copyErrors = 0
        pending.getAndSet(null)?.bitmap?.recycle()
        if (!enabled) spare.getAndSet(null)?.recycle()
        dirty = true
    }

    fun take(): VrUiFrame? = pending.getAndSet(null)
    fun release(frame: VrUiFrame) {
        if (!active || frame.generation != generation || !spare.compareAndSet(null, frame.bitmap)) {
            frame.bitmap.recycle()
        }
    }

    fun capture(window: Window, content: VrContent) {
        val view = window.decorView
        if (copying || pending.get() != null || !view.isAttachedToWindow || !view.hasWindowFocus()) return
        val w = view.width
        val h = view.height
        if (w < 2 || h < 2) return
        // Keep the upload budget bounded on high DPI phones. Video is never copied here.
        val scale = minOf(1f, 1440f / maxOf(w, h), 810f / minOf(w, h))
        val width = (w * scale).roundToInt().coerceAtLeast(1)
        val height = (h * scale).roundToInt().coerceAtLeast(1)
        val old = spare.getAndSet(null)
        val bitmap = if (old != null && old.width == width && old.height == height) old else {
            old?.recycle()
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        val layout = VrWindowLayout(w, h, bounds(VrRegion.DOCK), bounds(VrRegion.KEYBOARD),
            bounds(VrRegion.CONTROLS), bounds(VrRegion.DIALOG), VrSession.dialogOpen)
        val frame = VrUiFrame(bitmap, layout, content, generation)
        copying = true
        dirty = false
        fun complete(success: Boolean, code: Int = -1) {
            copying = false
            if (active && frame.generation == generation && view.hasWindowFocus() &&
                view.width == w && view.height == h && VrSession.content.value == content) {
                copyErrors = if (success) 0 else copyErrors + 1
                if (copyErrors >= 16) {
                    Log.w("VrWorkspace", "Failed to copy Activity surface (code=$code), returning to 2D")
                    VrSession.setEnabled(false)
                }
            }
            if (!success || !active || generation != frame.generation || view.width != w || view.height != h ||
                content != VrSession.content.value || !pending.compareAndSet(null, frame)) {
                dirty = true
                release(frame)
            }
        }
        // Window copies only the Activity buffer. The topmost Cardboard SurfaceView and the
        // underlying decoder SurfaceView are separately composed by SurfaceFlinger.
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                PixelCopy.request(window, bitmap, { complete(it == PixelCopy.SUCCESS, it) }, handler)
            } catch (_: IllegalArgumentException) {
                complete(false) // Window surface was replaced during rotation.
            }
        } else {
            try {
                bitmap.eraseColor(0)
                val canvas = Canvas(bitmap)
                canvas.scale(width.toFloat() / w, height.toFloat() / h)
                view.draw(canvas)
                complete(true)
            } catch (error: RuntimeException) {
                Log.w("VrWorkspace", "Legacy window draw failed, returning to 2D", error)
                complete(false)
                VrSession.setEnabled(false)
            }
        }
    }
}

/** Keep a single composition (including navigation, editor and stream state) across switches. */
@Composable
internal fun VrWorkspace(window: Window, content: @Composable () -> Unit) {
    val frames = remember(window) { VrFrames() }
    val enabled by VrSession.enabled.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    if (enabled) {
        val input = androidx.compose.ui.platform.LocalInputModeManager.current
        LaunchedEffect(input) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
        val screen by VrSession.content.collectAsStateWithLifecycle()
        val menu by VrSession.menuOpen.collectAsStateWithLifecycle()
        if (!menu && screen != VrContent.GAME) {
            LaunchedEffect(window, owner, screen) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    frames.activate(true)
                    val observer = window.decorView.viewTreeObserver
                    val listener = ViewTreeObserver.OnDrawListener { frames.dirty = true }
                    observer.addOnDrawListener(listener)
                    try {
                        var ticks = 0
                        while (isActive) {
                            delay(40)
                            if (frames.dirty || ++ticks >= 12) {
                                frames.capture(window, screen)
                                ticks = 0
                            }
                        }
                    } finally {
                        if (observer.isAlive) observer.removeOnDrawListener(listener)
                        frames.activate(false)
                    }
                }
            }
        }
    }
    CompositionLocalProvider(LocalVrFrames provides frames) {
        Box(Modifier.fillMaxSize()) {
            content()
            VrModeHost()
        }
    }
}
