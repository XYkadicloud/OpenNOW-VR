package com.opencloudgaming.opennow.vr

import android.graphics.SurfaceTexture
import android.view.Surface
import com.opencloudgaming.opennow.DecoderSurfaceTarget
import org.webrtc.EglRenderer
import org.webrtc.VideoFrame

/** The EGL producer has its own BufferQueue, independent of the direct MediaCodec output. */
internal class VrFallbackTarget(private val texture: SurfaceTexture, private val surface: Surface) {
    private var closed = false
    private var producer: EglRenderer? = null
    private var width = 0
    private var height = 0

    @Synchronized
    fun submit(renderer: EglRenderer, frame: VideoFrame) {
        // The previous stream view may still be releasing its EGL window on the lifecycle worker.
        if (closed || (producer != null && producer !== renderer)) return
        val w = frame.rotatedWidth
        val h = frame.rotatedHeight
        if (w <= 0 || h <= 0) return
        if (producer == null || width != w || height != h) {
            // Reconnect on resize. WebRTC queues release before creation on the same EGL thread.
            producer?.releaseEglSurface {}
            texture.setDefaultBufferSize(w, h)
            renderer.createEglSurface(surface)
            producer = renderer
            width = w
            height = h
        }
        renderer.onFrame(frame)
    }

    /** Called after EglRenderer.release() has finished tearing down the native window. */
    @Synchronized
    fun producerReleased(renderer: EglRenderer) {
        if (producer === renderer) producer = null
    }

    @Synchronized
    fun close() {
        closed = true
        // Cancel pending createEglSurface before the GL owner releases the Java Surface.
        producer?.releaseEglSurface {}
        producer = null
    }
}

/**
 * Bridge between the streaming decoder and the VR GL thread.
 *
 * Streaming.kt asks for a decoder Surface on every frame:
 *   decoderSurface = { VrVideoSurfaceRegistry.target() ?: renderer?.decoderTarget }
 * MediaCodecSurfaceVideoDecoder detects a changed target and reconfigures the codec, so VR mode
 * can be toggled mid-stream without restarting the cloud session.
 *
 * Lifecycle rule: install()/clear() may be called from any thread, but updateTexImage() and
 * getTransformMatrix() MUST be called on the GL thread that created the SurfaceTexture.
 */
internal object VrVideoSurfaceRegistry {
    private class Targets(
        val owner: VrTheaterRenderer,
        val direct: DecoderSurfaceTarget,
        val fallback: VrFallbackTarget?,
    )

    @Volatile private var current: Targets? = null

    val isActive: Boolean get() = current != null
    fun target(): DecoderSurfaceTarget? = current?.direct
    fun fallbackTarget(): VrFallbackTarget? = current?.fallback

    @Synchronized
    fun install(owner: VrTheaterRenderer, direct: Surface, fallback: VrFallbackTarget?) {
        if (!VrSession.enabled.value) return
        current?.fallback?.close()
        current = Targets(owner, DecoderSurfaceTarget(direct), fallback)
    }

    /** Only a global VR exit may clear another renderer's targets. The GL owner releases them. */
    @Synchronized
    fun clear(owner: VrTheaterRenderer? = null) {
        val previous = current ?: return
        if (owner != null && owner !== previous.owner) return
        current = null
        previous.fallback?.close()
    }
}
