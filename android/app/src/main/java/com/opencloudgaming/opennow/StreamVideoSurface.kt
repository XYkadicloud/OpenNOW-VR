package com.opencloudgaming.opennow

import android.content.Context
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import com.opencloudgaming.opennow.vr.VrFallbackTarget
import com.opencloudgaming.opennow.vr.VrVideoSurfaceRegistry
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/** Uses the live renderer layout for input, including the enclosing Compose zoom and pan. */
internal class StreamInputLayout {
    var renderer: StreamVideoSurface? = null
    var coordinates: LayoutCoordinates? = null

    fun windowOriginInRoot(): Offset {
        val layout = coordinates?.takeIf { it.isAttached } ?: return Offset.Zero
        return layout.localToRoot(Offset.Zero) - layout.localToWindow(Offset.Zero)
    }

    fun rootSize() = coordinates?.takeIf { it.isAttached }?.findRootCoordinates()?.size

    fun videoBounds(eventOriginInRoot: Offset? = null): StreamVideoBounds? {
        val layout = coordinates?.takeIf { it.isAttached } ?: return null
        val video = renderer?.laidOutVideoBounds() ?: return null
        // Activity events are window-local. Compose interop events are translated from the root
        // to the receiving node's origin but still use the root's pixel scale.
        fun inEventSpace(point: Offset): Offset = if (eventOriginInRoot == null) {
            layout.localToWindow(point)
        } else {
            layout.localToRoot(point) - eventOriginInRoot
        }
        val start = inEventSpace(Offset(video.left, video.top))
        val end = inEventSpace(Offset(video.left + video.width, video.top + video.height))
        val width = end.x - start.x
        val height = end.y - start.y
        return if (width > 0f && height > 0f) StreamVideoBounds(start.x, start.y, width, height) else null
    }
}

internal fun aspectFitStreamSurfaceSize(
    frameWidth: Int,
    frameHeight: Int,
    containerWidth: Int,
    containerHeight: Int,
): Pair<Int, Int> {
    if (frameWidth <= 0 || frameHeight <= 0 || containerWidth <= 0 || containerHeight <= 0) {
        return containerWidth.coerceAtLeast(0) to containerHeight.coerceAtLeast(0)
    }
    val scale = minOf(
        containerWidth.toFloat() / frameWidth,
        containerHeight.toFloat() / frameHeight,
    )
    return (frameWidth * scale).toInt().coerceIn(1, containerWidth) to
        (frameHeight * scale).toInt().coerceIn(1, containerHeight)
}

/** Allocate a second EGL worker only for a VR session receiving non-opaque frames. */
private class VrTextureSink(
    private val sharedContext: EglBase.Context,
    private val config: IntArray,
    private val sharpness: StreamSharpnessGlDrawer?,
) {
    private var renderer: EglRenderer? = null
    private var drawer: StreamSharpnessGlDrawer? = null
    private var target: VrFallbackTarget? = null
    private var released = false

    @Synchronized
    fun submit(output: VrFallbackTarget, frame: VideoFrame) {
        if (released) return
        try {
            val egl = renderer ?: EglRenderer("OpenNOW-VR").also {
                // GL objects belong to one render thread. Only share the decoder EGL context
                // and mirror the live sharpening strength from the ordinary display drawer.
                val vrDrawer = StreamSharpnessGlDrawer()
                it.init(sharedContext, config, vrDrawer)
                drawer = vrDrawer
                renderer = it
            }
            drawer?.amount = sharpness?.amount ?: 0f
            target = output
            output.submit(egl, frame)
        } catch (e: RuntimeException) {
            // A failed optional EGL path must not take down the decoder or recording.
            released = true
            NativeInputDiagnostics.addRetained("vr-video", "VR texture output failed: ${e.message}")
        }
    }

    /** WebRTC waits for the EGL thread here, on the same lifecycle worker as the 2D renderer. */
    @Synchronized
    fun release() {
        released = true
        val egl = renderer ?: return
        egl.release()
        target?.producerReleased(egl)
        renderer = null
        drawer = null
        target = null
    }
}

/** Owns separate surface producers so MediaCodec and EGL never connect to the same Surface. */
class StreamVideoSurface(context: Context, private val hdr: Boolean, preferDirectSdr: Boolean = false) : FrameLayout(context), VideoSink {
    private val sdr = if (hdr) null else SurfaceViewRenderer(context)
    private var vrTextureSink: VrTextureSink? = null
    private val direct = if (hdr || preferDirectSdr) SurfaceView(context) else null
    private val surfaces = listOfNotNull(direct, sdr)
    @Volatile private var textureRequired = !preferDirectSdr
    /** True once recording/sharpening forced EGL texture frames for this session. */
    internal val textureOutputRequired: Boolean get() = textureRequired
    @Volatile internal var acceptingFrames = true
        private set
    private var released = false
    internal val prefersDirectSdr: Boolean get() = !hdr && direct != null && !textureRequired && acceptingFrames
    private val surfaceView: SurfaceView get() = if (hdr || prefersDirectSdr) direct!! else sdr!!
    val holder: SurfaceHolder get() = surfaceView.holder
    @Volatile internal var decoderTarget: DecoderSurfaceTarget? = null
        private set
    private var events: RendererCommon.RendererEvents? = null
    @Volatile private var decodedSize: Pair<Int, Int>? = null
    internal var stretchToFit = false
        private set
    private var firstFrame = true
    @Volatile private var recordingSink: VideoSink? = null

    // SDR can switch to texture frames before recording; HDR must keep opaque ten-bit output.
    internal val supportsDirectRecording: Boolean get() = sdr != null
    internal fun currentDecodedSize(): Pair<Int, Int>? = decodedSize

    internal fun laidOutVideoBounds(): StreamVideoBounds? {
        if (!acceptingFrames || decodedSize == null || !isAttachedToWindow || width <= 0 || height <= 0) return null
        val video = surfaceView
        if (video.visibility != VISIBLE || video.width <= 0 || video.height <= 0) return null
        val scaledWidth = video.width * video.scaleX
        val scaledHeight = video.height * video.scaleY
        return StreamVideoBounds(
            left = video.x + video.pivotX * (1f - video.scaleX),
            top = video.y + video.pivotY * (1f - video.scaleY),
            width = scaledWidth,
            height = scaledHeight,
        )
    }

    /** Copies only the active video layer, including the direct decoder path. Call on the UI thread. */
    internal suspend fun captureScreenshot(): android.graphics.Bitmap {
        check(acceptingFrames && currentDecodedSize() != null) { "No video frame available" }
        val source = surfaceView
        return copyStreamScreenshot(source) { acceptingFrames && surfaceView === source }
    }

    internal fun setRecordingSink(sink: VideoSink?) {
        if (sink != null) requestTextureOutput("recording needs texture frames")
        recordingSink = sink
    }

    internal fun addSurfaceCallback(callback: SurfaceHolder.Callback) = surfaces.forEach { it.holder.addCallback(callback) }
    internal fun removeSurfaceCallback(callback: SurfaceHolder.Callback) = surfaces.forEach { it.holder.removeCallback(callback) }

    internal fun requestTextureOutput(reason: String) {
        if (hdr || !acceptingFrames || textureRequired) return
        // Decoder workers observe the flag immediately. View mutations remain on the UI thread.
        textureRequired = true
        decoderTarget = null
        NativeInputDiagnostics.addRetained("surface-fallback", "video output switched to EGL textures reason=$reason")
        post {
            if (acceptingFrames) {
                direct?.visibility = GONE
                sdr?.visibility = VISIBLE
                requestLayout()
            }
        }
    }

    init {
        clipChildren = false
        clipToPadding = false
        surfaces.forEach { child ->
            child.visibility = if (child === surfaceView) VISIBLE else GONE
            addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        }
        direct?.holder?.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                decoderTarget = when {
                    !acceptingFrames || (!hdr && !prefersDirectSdr) -> null
                    hdr && StreamHdr.displayProfile(context) == null -> null
                    else -> DecoderSurfaceTarget(holder.surface)
                }
                if (hdr && acceptingFrames && decoderTarget == null) NativeInputDiagnostics.add("HDR surface unavailable: display no longer supports HDR10")
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) { decoderTarget = null }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
        })
    }

    fun init(context: EglBase.Context, events: RendererCommon.RendererEvents, config: IntArray,
        drawer: RendererCommon.GlDrawer) {
        this.events = events
        if (sdr != null) vrTextureSink = VrTextureSink(context, config, drawer as? StreamSharpnessGlDrawer)
        sdr?.init(context, object : RendererCommon.RendererEvents {
            override fun onFirstFrameRendered() {
                if (acceptingFrames) events.onFirstFrameRendered()
            }
            override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                if (!acceptingFrames) return
                val quarterTurns = ((rotation % 360) + 360) % 360
                publishSize(if (quarterTurns == 90 || quarterTurns == 270) height else width,
                    if (quarterTurns == 90 || quarterTurns == 270) width else height)
                events.onFrameResolutionChanged(width, height, rotation)
            }
        }, config, drawer)
    }

    private fun publishSize(width: Int, height: Int): Boolean {
        val previous = decodedSize
        if (width <= 0 || height <= 0 || (previous?.first == width && previous.second == height)) return false
        decodedSize = width to height
        post { requestLayout() }
        return true
    }

    override fun onFrame(frame: VideoFrame) {
        if (!acceptingFrames) return
        val opaque = frame.buffer as? MediaCodecSurfaceBuffer
        if (opaque != null) {
            // VR owns the decoder surface even when the 2D view uses EGL textures, so the opaque
            // buffer must still be presented; otherwise every VR frame is released undisplayed.
            if ((!hdr && !prefersDirectSdr && !VrVideoSurfaceRegistry.isActive) || !opaque.present()) return
            if (publishSize(frame.rotatedWidth, frame.rotatedHeight)) {
                events?.onFrameResolutionChanged(frame.rotatedWidth, frame.rotatedHeight, 0)
            }
            if (firstFrame) {
                firstFrame = false
                events?.onFirstFrameRendered()
            }
        } else if (sdr != null) {
            // A renderer may be recreated while an existing decoder has already fallen back.
            // Follow the frame type rather than leaving that new direct surface black.
            if (prefersDirectSdr) requestTextureOutput("decoder produced texture frames")
            publishSize(frame.rotatedWidth, frame.rotatedHeight)
            recordingSink?.onFrame(frame)
            sdr.onFrame(frame)
            VrVideoSurfaceRegistry.fallbackTarget()?.let { vrTextureSink?.submit(it, frame) }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val frame = decodedSize
        val (videoWidth, videoHeight) = aspectFitStreamSurfaceSize(frame?.first ?: 0, frame?.second ?: 0, width, height)
        val x = (width - videoWidth) / 2
        val y = (height - videoHeight) / 2
        surfaces.forEach { surface ->
            surface.layout(x, y, x + videoWidth, y + videoHeight)
            updatePresentationScale(surface)
        }
    }

    fun setEnableHardwareScaler(enabled: Boolean) { sdr?.setEnableHardwareScaler(enabled) }
    fun setMirror(mirror: Boolean) { sdr?.setMirror(mirror) }
    fun setScalingType(type: RendererCommon.ScalingType) { sdr?.setScalingType(type) }

    fun updateStretchToFit(enabled: Boolean) {
        if (stretchToFit == enabled) return
        stretchToFit = enabled
        surfaces.forEach(::updatePresentationScale)
    }

    private fun updatePresentationScale(surface: SurfaceView) {
        // Keep the actual surface aspect-fitted so EGL and MediaCodec show the full frame.
        // Scale from the laid-out bounds, which update as soon as the decoded size changes.
        surface.scaleX = if (stretchToFit && surface.width > 0) width.toFloat() / surface.width else 1f
        surface.scaleY = if (stretchToFit && surface.height > 0) height.toFloat() / surface.height else 1f
        surface.translationX = if (stretchToFit) (width - surface.width) / 2f - surface.left else 0f
        surface.translationY = if (stretchToFit) (height - surface.height) / 2f - surface.top else 0f
    }

    /** Called on Main before the native worker tears down the renderer. */
    internal fun prepareForRelease() {
        acceptingFrames = false
        recordingSink = null
        decoderTarget = null
        // Hide the retiring view without asking SurfaceView to destroy its EGL window while
        // WebRTC can still be inside eglSwapBuffers. Android can still detach the view itself.
        alpha = 0f
    }

    /** Called on the native lifecycle worker. WebRTC waits for its EGL thread here. */
    internal fun release() {
        if (released) return
        released = true
        vrTextureSink?.release()
        sdr?.release()
        post { visibility = GONE }
    }
}
