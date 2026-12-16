package com.opencloudgaming.opennow.vr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
internal enum class VrRegion { DOCK, KEYBOARD, CONTROLS, DIALOG, STATS, LIBRARY }
internal fun Modifier.vrStatsBounds() = vrBounds(VrRegion.STATS)
internal fun Modifier.vrDockBounds() = vrBounds(VrRegion.DOCK)
internal fun Modifier.vrKeyboardBounds() = vrBounds(VrRegion.KEYBOARD)
internal fun Modifier.vrControlsBounds(cornerRadius: Dp = 0.dp) = vrBounds(VrRegion.CONTROLS, cornerRadius)
internal fun Modifier.vrDialogBounds() = vrBounds(VrRegion.DIALOG)

/** Give the two rows a taller source image, independent of a wide phone's aspect ratio.
 * Keep the grid in the same composition when opening search, a dialog or the settings. */
@Composable
internal fun VrLibraryViewport(expanded: Boolean, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val device = LocalDensity.current
        val density = if (expanded) {
            val scale = minOf(constraints.maxWidth / 800f, constraints.maxHeight / 526f)
            remember(scale, device) { Density(scale.coerceAtLeast(.1f), device.fontScale) }
        } else device
        val viewport = if (expanded) Modifier.aspectRatio(800f / 526f).vrBounds(VrRegion.LIBRARY)
            else Modifier.fillMaxSize()
        Box(viewport) {
            CompositionLocalProvider(LocalDensity provides density, content = content)
        }
    }
}

private fun Modifier.vrBounds(region: VrRegion, cornerRadius: Dp = 0.dp) = composed {
    val frames = LocalVrFrames.current ?: return@composed this
    val radiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    val owner = remember { Any() }
    DisposableEffect(frames, region) {
        onDispose { frames.detach(owner) }
    }
    onGloballyPositioned { coordinates ->
        val b = coordinates.boundsInWindow()
        frames.attach(owner, region, VrCrop(b.left.roundToInt(), b.top.roundToInt(),
            b.right.roundToInt(), b.bottom.roundToInt(), radiusPx))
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

    var statsVisible by mutableStateOf(false)
        private set

    fun attach(owner: Any, region: VrRegion, bounds: VrCrop) {
        regions[owner] = region to bounds
        if (region == VrRegion.STATS) statsVisible = true
    }

    fun detach(owner: Any) {
        if (regions.remove(owner)?.first == VrRegion.STATS) statsVisible = bounds(VrRegion.STATS) != null
    }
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
        val full = VrCrop(0, 0, w, h)
        // A live stream only needs the small stats region. Never copy the game for the HUD.
        val hud = content == VrContent.GAME
        val area = if (hud) bounds(VrRegion.STATS)?.inside(full) ?: return else full
        val region = if (hud) Rect(area.left, area.top, area.right, area.bottom) else null
        val scale = minOf(1f, 1440f / maxOf(area.width, area.height), 810f / minOf(area.width, area.height))
        val width = (area.width * scale).roundToInt().coerceAtLeast(1)
        val height = (area.height * scale).roundToInt().coerceAtLeast(1)
        val old = spare.getAndSet(null)
        val bitmap = if (old != null && old.width == width && old.height == height) old else {
            old?.recycle()
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        val layout = if (hud) VrWindowLayout(width, height, stats = VrCrop(0, 0, width, height),
            compactStats = area.width > area.height * 2)
        else VrWindowLayout(w, h, bounds(VrRegion.DOCK), bounds(VrRegion.KEYBOARD),
            bounds(VrRegion.CONTROLS), bounds(VrRegion.DIALOG), VrSession.dialogOpen,
            library = bounds(VrRegion.LIBRARY),
            monocular = VrSession.settings.value.viewerMode == VrViewerMode.SIMULATION)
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
                PixelCopy.request(window, region, bitmap, { complete(it == PixelCopy.SUCCESS, it) }, handler)
            } catch (_: IllegalArgumentException) {
                complete(false) // Window surface was replaced during rotation.
            }
        } else {
            try {
                bitmap.eraseColor(0)
                val canvas = Canvas(bitmap)
                canvas.scale(width.toFloat() / area.width, height.toFloat() / area.height)
                canvas.translate(-area.left.toFloat(), -area.top.toFloat())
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
        if (!menu && (screen != VrContent.GAME || frames.statsVisible)) {
            LaunchedEffect(window, owner, screen) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    frames.activate(true)
                    val observer = window.decorView.viewTreeObserver
                    val listener = ViewTreeObserver.OnDrawListener { frames.dirty = true }
                    observer.addOnDrawListener(listener)
                    try {
                        var ticks = 0
                        var firstCapture = true
                        while (isActive) {
                            delay(if (screen == VrContent.GAME && !firstCapture) 250L else 40L)
                            firstCapture = false
                            if (frames.dirty || ++ticks >= 12 || screen == VrContent.GAME) {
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
            // Keep a usable line length on ultrawide devices, even at low emulator density.
            // Retain the physical density for the Cardboard SurfaceView and for every 2D screen.
            val device = LocalDensity.current
            val config = LocalConfiguration.current
            val scale = if (enabled) minOf(config.screenWidthDp / 960f, config.screenHeightDp / 365f)
                .coerceAtLeast(1f) else 1f
            val density = remember(device, scale) {
                if (scale == 1f) device else Density(device.density * scale, device.fontScale)
            }
            CompositionLocalProvider(LocalDensity provides density, content = content)
            VrModeHost()
        }
    }
}
