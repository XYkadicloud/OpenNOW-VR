package com.opencloudgaming.opennow.vr

import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** GL-thread only. Take a single immutable frame before Cardboard starts drawing either eye. */
internal class VrUiTexture(private val frames: VrFrames) {
    private var texture = 0
    private var width = 0
    private var height = 0
    private var generation = -1L
    private var layout: VrWindowLayout? = null
    private var content: VrContent? = null
    var compactStats: Boolean = false
        private set
    private class Mesh(plane: VrPlane) {
        private fun buffer(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder())
                .asFloatBuffer().apply { put(values); position(0) }

        val count = plane.positions.size / 3
        val primitive = if (plane.triangles) GLES20.GL_TRIANGLES else GLES20.GL_TRIANGLE_STRIP
        val position = buffer(plane.positions)
        val uv = buffer(plane.uv)
    }
    private var meshes: List<Mesh> = emptyList()

    fun reset(delete: Boolean) {
        if (delete && texture != 0) GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        texture = 0
        width = 0
        height = 0
        generation = -1
        frames.dirty = true
    }

    fun begin(screen: VrContent, menu: Boolean): Boolean {
        if (menu) {
            generation = -1
            return false
        }
        val frame = frames.take()
        if (frame != null) {
            try {
                if (frame.generation == frames.generation && frame.content == screen) {
                    upload(frame)
                    generation = frame.generation
                }
            } finally {
                frames.release(frame)
            }
        }
        return generation == frames.generation && content == screen && meshes.isNotEmpty()
    }

    private fun upload(frame: VrUiFrame) {
        if (texture == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        }
        val bitmap = frame.bitmap
        if (width != bitmap.width || height != bitmap.height) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            width = bitmap.width
            height = bitmap.height
        } else {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
        }
        if (layout != frame.layout || content != frame.content) {
            meshes = VrWindowGeometry.build(frame.layout, frame.content).map { Mesh(VrSpatialMesh.build(it)) }
            layout = frame.layout
            content = frame.content
            compactStats = frame.layout.compactStats
        }
    }

    fun draw(position: Int, uv: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glEnableVertexAttribArray(uv)
        var i = 0
        while (i < meshes.size) {
            val mesh = meshes[i++]
            GLES20.glVertexAttribPointer(position, 3, GLES20.GL_FLOAT, false, 12, mesh.position)
            GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 8, mesh.uv)
            GLES20.glDrawArrays(mesh.primitive, 0, mesh.count)
        }
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(uv)
    }
}
