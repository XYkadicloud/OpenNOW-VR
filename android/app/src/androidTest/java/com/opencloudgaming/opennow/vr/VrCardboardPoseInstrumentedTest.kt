package com.opencloudgaming.opennow.vr

import com.google.cardboard.sdk.HeadTransform
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** Check the quaternion convention of the Cardboard AAR packaged with the app. */
class VrCardboardPoseInstrumentedTest {
    @Test
    fun nodsRemainLocalAcrossAllSdkQuaternionExtractionBranches() {
        val sdk = HeadTransform()
        val initial = FloatArray(4)
        val moved = FloatArray(4)
        val output = FloatArray(16)
        val deltaView = VrMatrix4.rotation(1f, 0f, 0f, -0.31f)
        // Positive trace, then negative trace with each possible dominant diagonal.
        val rotations = listOf(
            VrMatrix4.rotation(0f, 1f, 0f, 0.65f),
            VrMatrix4.rotation(1f, 0f, 0f, 2.9f),
            VrMatrix4.rotation(0f, 1f, 0f, 2.9f),
            VrMatrix4.rotation(0f, 0f, 1f, 2.9f),
        )
        for (base in rotations) {
            val view = VrMatrix4.multiply(base, VrMatrix4.rotation(1f, 2f, -1f, 0.2f))
            view.copyInto(sdk.headView)
            sdk.getQuaternion(initial, 0)
            VrHeadPose.viewRotationInto(output, initial, 1f)
            assertArrayEquals(view, output, 1e-5f)

            VrMatrix4.multiply(deltaView, view).copyInto(sdk.headView)
            sdk.getQuaternion(moved, 0)
            VrHeadPose.viewRotationInto(output, moved, initial, 1f)
            assertArrayEquals(deltaView, output, 1e-5f)
        }
    }
}
