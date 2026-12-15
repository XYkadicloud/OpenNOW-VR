package com.opencloudgaming.opennow.vr

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opencloudgaming.opennow.AndroidControllerFamily
import com.opencloudgaming.opennow.AndroidControllerInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/** Android maps the south/east/west/north buttons to A/B/X/Y on both families.
 * These legends only describe the physical pad. Never remap a game packet with them. */
internal enum class VrPadLabels(
    val a: String, val b: String, val x: String, val y: String,
    val start: String, val select: String, val mode: String,
    val l1: String, val r1: String, val l2: String, val r2: String,
) {
    XBOX("A", "B", "X", "Y", "START", "BACK", "GUIDE", "LB", "RB", "LT", "RT"),
    PLAYSTATION("×", "○", "□", "△", "OPTIONS", "SHARE", "PS", "L1", "R1", "L2", "R2");

    val isPlayStation get() = this == PLAYSTATION
}

@Composable
internal fun vrPadLabels(): VrPadLabels = VrSession.padLabels.collectAsStateWithLifecycle().value

/** Main-thread input state. Cache families on hot-plug so joystick events never enumerate devices. */
internal class VrPadTracker {
    private var connected = emptyMap<Int, AndroidControllerFamily>()
    private var lastUsed: Int? = null
    private val current = MutableStateFlow(VrPadLabels.XBOX)
    val labels = current.asStateFlow()

    fun updateDevices(devices: Map<Int, AndroidControllerFamily>) {
        connected = devices
        if (lastUsed !in devices) lastUsed = null
        val family = lastUsed?.let(devices::get) ?: devices.values.firstOrNull {
            it == AndroidControllerFamily.PlayStation || it == AndroidControllerFamily.Xbox
        }
        show(family)
    }

    fun onPress(deviceId: Int) {
        if (lastUsed == deviceId) return
        val family = connected[deviceId] ?: return
        lastUsed = deviceId
        show(family)
    }

    fun onAxes(deviceId: Int, x: Float, y: Float, hatX: Float, hatY: Float, deadZone: Float) {
        // Neutral reports and small stick drift from an idle second pad must not steal the hints.
        if (lastUsed == deviceId) return
        val threshold = maxOf(0.45f, deadZone)
        if (abs(x) >= threshold || abs(y) >= threshold || abs(hatX) >= 0.5f || abs(hatY) >= 0.5f) {
            onPress(deviceId)
        }
    }

    private fun show(family: AndroidControllerFamily?) {
        current.value = if (family == AndroidControllerFamily.PlayStation) {
            VrPadLabels.PLAYSTATION
        } else VrPadLabels.XBOX
    }

    fun watch(context: Context, disconnected: (Int) -> Unit): () -> Unit {
        val manager = context.applicationContext.getSystemService(Context.INPUT_SERVICE) as InputManager
        fun refresh() {
            val devices = mutableMapOf<Int, AndroidControllerFamily>()
            for (id in InputDevice.getDeviceIds()) {
                val device = InputDevice.getDevice(id) ?: continue
                if (device.isVirtual) continue
                val family = AndroidControllerInput.controllerFamily(device) ?: continue
                devices[id] = family
            }
            updateDevices(devices)
        }
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = refresh()
            override fun onInputDeviceChanged(deviceId: Int) = refresh()
            override fun onInputDeviceRemoved(deviceId: Int) {
                // Composite pads may emit real keys without a recognized controller family.
                disconnected(deviceId)
                refresh()
            }
        }
        manager.registerInputDeviceListener(listener, null)
        refresh()
        return { manager.unregisterInputDeviceListener(listener) }
    }
}
