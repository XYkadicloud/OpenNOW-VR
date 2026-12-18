package com.opencloudgaming.opennow.vr

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Application-wide VR state and the single entry point for physical-gamepad interception.
 *
 * MainActivity calls onKeyEvent()/onMotionEvent() BEFORE NativeStreamInputRouter. Returning true
 * means the VR layer consumed the event; otherwise the original stream input path is untouched.
 *
 * IMPORTANT: there is no gaze/eye/dwell input anywhere in this file. Head pose only reaches
 * VrTheaterRenderer as a view matrix.
 */
object VrSession {
    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _settings = MutableStateFlow(VrSettings.DEFAULT)
    val settings: StateFlow<VrSettings> = _settings.asStateFlow()

    private val _menuOpen = MutableStateFlow(false)
    val menuOpen: StateFlow<Boolean> = _menuOpen.asStateFlow()

    /** Active second-level settings page (category chip). */
    private val _menuPage = MutableStateFlow(VrMenuModel.pages.first())
    val menuPage: StateFlow<VrMenuPage> = _menuPage.asStateFlow()

    /** True only after A armed value editing on a RANGE row; the left stick is gated on this. */
    private val _editMode = MutableStateFlow(false)
    val editMode: StateFlow<Boolean> = _editMode.asStateFlow()

    private val _selectedIndex = MutableStateFlow(0)
    val selectedIndex: StateFlow<Int> = _selectedIndex.asStateFlow()

    /** Real decoder frame aspect, written by Streaming.kt.onFrameResolutionChanged. */
    @Volatile var videoAspect: Float = VrScreenGeometry.DEFAULT_ASPECT
        private set

    /** Guards against 0/NaN/rotated extremes; the renderer rebuilds its mesh when this changes. */
    fun setVideoAspect(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val aspect = width.toFloat() / height.toFloat()
        if (aspect.isNaN() || aspect.isInfinite()) return
        videoAspect = aspect.coerceIn(0.25f, 8f)
    }

    /** Set by VrModeHost so the "scan Cardboard QR" menu row can reach the SDK view. */
    @Volatile var onScanQr: (() -> Unit)? = null

    /** Set by VrModeHost so the VR menu can trigger head-tracking recenter. */
    @Volatile var onRecenter: (() -> Unit)? = null

    /**
     * Set by MainActivity. Requests the CAMERA runtime permission whenever passthrough is switched
     * OFF -> ON, no matter WHICH entry point did it (2D settings page, in-VR 环境 menu, or the
     * L2+R2 shortcut). Without this, a shortcut-enabled passthrough on a device that never visited
     * the 2D settings page would silently fall back to black with no way to grant the permission.
     * MainActivity clears this in onDestroy() so the singleton never retains a dead Activity.
     */
    @Volatile var requestCameraPermission: (() -> Unit)? = null

    private var store: VrSettingsStore? = null
    private val router = VrGamepadRouter()
    private val pads = VrPadTracker()
    internal val padLabels = pads.labels
    private var stopWatchingPads: (() -> Unit)? = null

    // Analogue LT/RT long-press. A held trigger axis can STOP emitting MotionEvents once it
    // bottoms out, so unlike the keycode path there is no OS key-repeat to "兑现" the 500 ms hold.
    // A main-looper delayed runnable is the clock; releasing a trigger / opening the menu / leaving
    // VR cancels it. This is the REAL-DEVICE path for most Bluetooth / Xbox / PlayStation pads.
    // Lazy on purpose: VrSession.recenter() is reachable from the PURE-JVM VrMenuModelTest via
    // the RECENTER action row. An eager Handler(Looper.getMainLooper()) would initialise at class
    // load and crash those tests with "Method getMainLooper not mocked". The handler is only
    // needed on a real device once onTriggerEvent() arms a hold.
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private var triggerHoldRunnable: Runnable? = null
    private var triggerOwner: Int? = null
    private var triggerHoldArmed = false
    /**
     * Latched once this physical hold has produced its ONE toggle. Some pads keep reporting a
     * bottomed-out trigger axis at a fixed rate; without this latch those extra MotionEvents would
     * re-arm the runnable every 500 ms and flip passthrough on/off while the user simply holds the
     * triggers down. It is cleared ONLY when a trigger is actually released (or VR/menu state
     * changes), so one deliberate long-press == exactly one ON/OFF.
     */
    private var triggerHoldConsumed = false
    private var lastPassthroughToggleMs = 0L

    // Compose reports the screen state even in 2D. An active game can therefore switch
    // modes at any time without waiting for another stream-ready event.
    private var streamReady = false
    private var overlayOpen = false
    private val _content = MutableStateFlow(VrContent.APP)
    val content: StateFlow<VrContent> = _content.asStateFlow()

    var dialogOpen: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                refreshContent(dialogChanged = true)
            }
        }

    fun setStreamContent(ready: Boolean, overlayOpen: Boolean) {
        streamReady = ready
        this.overlayOpen = overlayOpen
        refreshContent()
    }

    private fun refreshContent(dialogChanged: Boolean = false) {
        val next = VrContent.resolve(streamReady, overlayOpen, dialogOpen)
        if (_content.value != next || dialogChanged) {
            _content.value = next
            if (_enabled.value && !_menuOpen.value) resetInputOwner()
        }
    }

    /** Activity-owned input state (held keys, repeat timers, remote buttons). */
    internal var onInputOwnerChanged: (() -> Unit)? = null
    internal var onAxesCanceled: ((Int) -> Unit)? = null
    internal var openStreamControls: (() -> Boolean)? = null
    internal var sendGameKey: ((KeyEvent) -> Boolean)? = null
    internal var sendKeyboardKey: ((KeyEvent) -> Boolean)? = null
    internal var keyboardKey: ((keyCode: Int, action: Int, repeat: Int) -> Boolean)? = null
    internal var layoutKey: ((keyCode: Int, action: Int, repeat: Int) -> Boolean)? = null

    private val buttons = VrButtonOwnership()
    private val gameReleases = mutableMapOf<Int, Runnable>()
    internal val drainingButtons get() = buttons.isDraining
    private val axesByPad = mutableMapOf<Int, VrNavigationAxes>()
    internal fun navigationAxes(deviceId: Int): VrNavigationAxes? = axesByPad[deviceId]
    private var keyHoldAt: Long? = null
    private val keyHold = Runnable {
        keyHoldAt = null
        if (_enabled.value && !_menuOpen.value) {
            handle(router.pollHolds(SystemClock.uptimeMillis()))
            scheduleKeyHold()
        }
    }

    private fun scheduleKeyHold() {
        val due = if (_enabled.value && !_menuOpen.value) router.nextHoldMs() else null
        if (due == keyHoldAt) return
        if (keyHoldAt != null) mainHandler.removeCallbacks(keyHold)
        keyHoldAt = due
        if (due != null) mainHandler.postAtTime(keyHold, due)
    }

    internal fun resetInputOwner() {
        resetLocalInput()
        onInputOwnerChanged?.invoke()
    }

    /** Even in 2D we track the entry chord. The OS may deliver its UP to a different window. */
    internal fun resetLocalInput() {
        releaseGameTaps()
        buttons.changeOwner()
        axesByPad.values.forEach { it.changeOwner(router.deadZone) }
        router.reset()
        router.editing = _editMode.value
        cancelTriggerHold()
        scheduleKeyHold()
    }

    fun attach(context: Context) {
        store = VrSettingsStore(context)
        _settings.value = store!!.load()
        syncRouter()
        detachPads()
        stopWatchingPads = pads.watch(context) { deviceId ->
            releaseGameTap(deviceId)
            buttons.disconnect(deviceId)
            cancelAxes(deviceId)
            router.onDisconnect(deviceId)
            scheduleKeyHold()
        }
    }

    internal fun detachPads() {
        releaseGameTaps()
        stopWatchingPads?.invoke()
        stopWatchingPads = null
    }

    fun setEnabled(value: Boolean) {
        if (_enabled.value == value) return
        Log.d("VrSession", "setEnabled($value): toggling VR; router.vrEnabled=$value")
        // Send releases to the same host slots that received the presses before changing modes.
        resetInputOwner()
        _enabled.value = value
        router.vrEnabled = value
        if (!value) {
            axesByPad.clear()
            setMenuOpen(false)
            VrVideoSurfaceRegistry.clear()
        }
    }

    fun toggle() = setEnabled(!_enabled.value)

    /** Triggers head-tracking recenter: current head orientation becomes the new "forward". */
    fun recenter() {
        onRecenter?.invoke()
    }

    fun setMenuOpen(value: Boolean) {
        val wasOpen = _menuOpen.value
        _menuOpen.value = value
        router.menuOpen = value
        if (!value) setEditMode(false)
        if (wasOpen != value && _enabled.value) resetInputOwner()
    }

    /** Switches the second-level page and lands selection on its first row. */
    fun setMenuPage(page: VrMenuPage) {
        _menuPage.value = page
        setEditMode(false)
        _selectedIndex.value = VrMenuModel.firstIndexOf(page)
    }

    /**
     * Single source of truth for A-armed editing. Mirrors the flag into the router (which decides
     * whether the stick NAVIGATES or ADJUSTS) and restarts the stick's repeat cadence, so the new
     * mode responds immediately instead of waiting out the previous mode's throttle window.
     */
    private fun setEditMode(value: Boolean) {
        _editMode.value = value
        router.editing = value
        router.resetAxisHold()
    }

    fun changePage(delta: Int) {
        val index = VrMenuModel.pageIndex(_menuPage.value) + delta
        val clamped = index.coerceIn(0, VrMenuModel.pages.lastIndex)
        setMenuPage(VrMenuModel.pages[clamped])
    }

    /** Selection never leaves the active page: D-pad cannot jump into another category. */
    fun setSelectedIndex(index: Int) {
        _selectedIndex.value = VrMenuModel.clampToPage(index, _menuPage.value)
    }

    fun updateSettings(value: VrSettings) {
        val wasPassthroughEnabled = _settings.value.passthroughEnabled
        val clean = value.sanitized()
        _settings.value = clean
        store?.save(clean)
        syncRouter()
        // ANY entry point that turns passthrough ON must ensure CAMERA has been granted. On denial
        // MainActivity restores the switch to off and the renderer falls back to black. Fires only
        // on the OFF -> ON edge, so re-saving an already-on setting never re-prompts.
        if (!wasPassthroughEnabled && clean.passthroughEnabled) requestCameraPermission?.invoke()
    }

    /** Handle shortcuts before the Activity chooses between visible Compose UI and game input. */
    fun onKeyEvent(event: KeyEvent, shortcutKey: Int = event.keyCode): Boolean {
        val key = event.keyCode
        val action = event.action
        if (action == VrKeys.ACTION_DOWN && event.repeatCount == 0 && !event.isCanceled) {
            pads.onPress(event.deviceId)
        }
        val active = _enabled.value
        val game = active && !_menuOpen.value && _content.value == VrContent.GAME
        if (!active && !isGamepadSource(event.source) && !buttons.isDraining) return false
        if (buttons.consume(
                event.deviceId, shortcutKey, action, event.repeatCount,
                track = active || key == VrKeys.BUTTON_L1 || key == VrKeys.BUTTON_R1,
                localUi = active && (!game || keyboardKey != null || shortcutKey == VrKeys.BACK),
                canceled = event.isCanceled, downTime = event.downTime,
                cancelPrevious = {
                    router.onKey(shortcutKey, VrKeys.ACTION_UP, isGamepad = true, timeMs = event.eventTime,
                        gameActive = game, deviceId = event.deviceId, canceled = true)
                    scheduleKeyHold()
                },
            )
        ) return true
        if (!active && !isGamepadSource(event.source)) return false
        // While typing, START submits and SELECT/B cancel the editor. They must reach the
        // keyboard before the stream/menu shortcut state machine can defer or consume them.
        if (active && !_menuOpen.value && keyboardKey != null) return false
        if (active && key == VrKeys.BACK && (shortcutKey == VrKeys.BACK || _menuOpen.value)) {
            if (action == VrKeys.ACTION_UP && !event.isCanceled) {
                if (_menuOpen.value) setMenuOpen(false) else setEnabled(false)
            }
            return true
        }
        val command = router.onKey(
            shortcutKey, action, isGamepad = true, timeMs = event.eventTime,
            gameActive = game, deviceId = event.deviceId, canceled = event.isCanceled,
        )
        val wasOpen = _menuOpen.value
        val consumed = handle(command, event)
        scheduleKeyHold()
        return consumed || wasOpen
    }

    private fun cancelAxes(deviceId: Int) {
        axesByPad.remove(deviceId)
        router.cancelAxes(deviceId)
        if (triggerOwner == deviceId) cancelTriggerHold()
        onAxesCanceled?.invoke(deviceId)
    }

    fun onMotionEvent(event: MotionEvent): Boolean {
        if (!_enabled.value) return false
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancelAxes(event.deviceId)
            return router.menuOpen || _content.value != VrContent.GAME
        }
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return router.menuOpen
        val axes = axesByPad.getOrPut(event.deviceId) { VrNavigationAxes() }
        // Android batches joystick events. A quick release and re-press can put the only
        // neutral sample inside the history. Do not replay historical moves to the new UI.
        if (axes.waitingForCenter) {
            for (i in 0 until event.historySize) {
                axes.update(
                    event.getHistoricalAxisValue(VrKeys.AXIS_X, i), event.getHistoricalAxisValue(VrKeys.AXIS_Y, i),
                    event.getHistoricalAxisValue(VrKeys.AXIS_HAT_X, i), event.getHistoricalAxisValue(VrKeys.AXIS_HAT_Y, i),
                    router.deadZone,
                )
            }
        }
        axes.update(
            event.getAxisValue(VrKeys.AXIS_X), event.getAxisValue(VrKeys.AXIS_Y),
            event.getAxisValue(VrKeys.AXIS_HAT_X), event.getAxisValue(VrKeys.AXIS_HAT_Y), router.deadZone,
        )
        if (isGamepadSource(event.source)) {
            pads.onAxes(event.deviceId, axes.x, axes.y, axes.hatX, axes.hatY, router.deadZone)
        }
        // No source gate while the VR menu is open: some pads report axes from a keyboard-ish
        // source, which used to make the left stick silently do nothing.
        if (!router.menuOpen) return false
        // A lot of Bluetooth pads send the physical D-pad as AXIS_HAT_Y, not KEYCODE_DPAD_*.
        // Since MainActivity deliberately stops forwarding generic motion to the 2D Compose UI
        // while VR is on, those events must be handled HERE or the D-pad looks completely dead.
        val hat = router.onHat(axes.hatY, event.deviceId)
        val command = if (kotlin.math.abs(axes.hatY) >= .5f || kotlin.math.abs(axes.hatX) >= .5f) hat
            else router.onAxis(axes.x, axes.y, event.eventTime, event.deviceId)
        return handle(command)
    }

    /**
     * Analogue L2/R2 (LT/RT) long-press, called from MainActivity.dispatchGenericMotionEvent().
     *
     * Most pads report the triggers as MotionEvent axes, NOT as KEYCODE_BUTTON_L2/R2. Unlike OS
     * key-repeat, a held analogue axis may stop producing events once it bottoms out, so the 500 ms
     * hold is兑现 by a main-looper delayed runnable rather than by waiting for another input event.
     * Fires exactly ONE TogglePassthrough per deliberate hold; releasing either trigger, opening
     * the settings menu or leaving VR cancels the pending toggle. The MotionEvent itself is NOT
     * consumed — the game still receives its triggers unchanged.
     *
     * A pad that emits BOTH keycodes and axes is handled by the debounce in handle().
     */
    fun onTriggerEvent(l2: Float, r2: Float, deviceId: Int) {
        if (!_enabled.value || _menuOpen.value || keyboardKey != null) {
            cancelTriggerHold()
            return
        }
        if (triggerOwner != null && triggerOwner != deviceId) return
        if (!router.passthroughTriggersHeld(l2, r2)) {
            cancelTriggerHold()
            return
        }
        if (triggerHoldArmed || triggerHoldConsumed) return
        triggerOwner = deviceId
        triggerHoldArmed = true
        val runnable = Runnable {
            triggerHoldArmed = false
            triggerHoldConsumed = true
            triggerHoldRunnable = null
            if (_enabled.value && !_menuOpen.value) handle(VrCommand.TogglePassthrough)
        }
        triggerHoldRunnable = runnable
        mainHandler.postDelayed(runnable, VrKeys.PASSTHROUGH_LONG_PRESS_MS)
    }

    private fun cancelTriggerHold() {
        triggerOwner = null
        triggerHoldArmed = false
        triggerHoldConsumed = false
        // Only touch the (lazy, Android-only) Handler when a runnable actually exists — which can
        // only happen after onTriggerEvent() ran on a real device. Keeps JVM tests Android-free.
        triggerHoldRunnable?.let {
            mainHandler.removeCallbacks(it)
            triggerHoldRunnable = null
        }
    }

    private fun releaseGameTap(deviceId: Int) {
        val release = gameReleases.remove(deviceId) ?: return
        mainHandler.removeCallbacks(release)
        release.run()
    }

    private fun releaseGameTaps() {
        if (gameReleases.isNotEmpty()) gameReleases.keys.toList().forEach(::releaseGameTap)
    }

    private fun sendGameTap(deviceId: Int, keyCode: Int) {
        val send = sendGameKey ?: return
        // Never overlap sequential START and SELECT taps on a pad: the stream treats that
        // snapshot as Guide. Keep the original pad slot and the normalized controller code.
        releaseGameTap(deviceId)
        val downTime = SystemClock.uptimeMillis()
        fun edge(action: Int) = KeyEvent(
            downTime, SystemClock.uptimeMillis(), action, keyCode,
            0, 0, deviceId, 0, 0, VrKeys.SOURCE_GAMEPAD,
        )
        val release = Runnable {
            gameReleases.remove(deviceId)
            send(edge(KeyEvent.ACTION_UP))
        }
        // Simultaneous DOWN/UP snapshots can both arrive between two remote game polls.
        // Even a failed send must clear any locally recorded button state.
        if (send(edge(KeyEvent.ACTION_DOWN))) {
            gameReleases[deviceId] = release
            if (mainHandler.postDelayed(release, VrKeys.GAME_TAP_MS)) return
        }
        release.run()
    }

    private fun handle(command: VrCommand, event: KeyEvent? = null): Boolean = when (command) {
        VrCommand.PassThrough -> false
        VrCommand.Consumed -> true
        is VrCommand.GameTap, VrCommand.GameGuideTap -> {
            val key = if (command is VrCommand.GameTap) command.keyCode else VrKeys.BUTTON_MODE
            if (event != null) sendGameTap(event.deviceId, key)
            true
        }
        VrCommand.OpenStreamControls -> {
            showStreamControls()
            true
        }
        VrCommand.ToggleVrMode -> {
            // L1+R1 is ENTRY-ONLY (user request). Exiting must be explicit: the phone's system
            // BACK key, or the "退出 VR" ACTION row in the settings panel. A slipped shoulder
            // combo can therefore never terminate a running session.
            if (!_enabled.value) toggle()
            true
        }
        VrCommand.TogglePassthrough -> {
            // L2+R2 long-press is ONLY an ON/OFF switch (user request). The layout mode is a
            // pure setting and is deliberately left untouched by this shortcut.
            // Debounce: a pad may emit BOTH keycodes (VrGamepadRouter.onKey) and analogue axes
            // (onTriggerEvent) for the same hold. Without this the two paths would each flip the
            // switch once and cancel each other out (no visible change).
            val now = SystemClock.uptimeMillis()
            if (now - lastPassthroughToggleMs >= VrKeys.PASSTHROUGH_TOGGLE_DEBOUNCE_MS) {
                lastPassthroughToggleMs = now
                val current = _settings.value
                updateSettings(current.copy(passthroughEnabled = !current.passthroughEnabled))
            }
            true
        }
        VrCommand.ToggleMenu -> { setMenuOpen(!_menuOpen.value); true }
        VrCommand.CloseMenu -> { setMenuOpen(false); true }
        VrCommand.Confirm -> { confirmSelected(); true }
        is VrCommand.MoveSelection -> {
            setSelectedIndex(_selectedIndex.value + command.delta)
            true
        }
        is VrCommand.ChangePage -> {
            changePage(command.delta)
            true
        }
        is VrCommand.Adjust -> {
            // Numeric values move ONLY while A has armed editing (see VrMenuModel.adjustIfEditing).
            // While disarmed the gate returns the SAME object, so we skip the SharedPreferences
            // write entirely instead of hammering disk with every analogue-stick motion event.
            val before = _settings.value
            val id = VrMenuModel.items[_selectedIndex.value].id
            val after = VrMenuModel.adjustIfEditing(before, id, command.steps, _editMode.value)
            if (after !== before && after != before) updateSettings(after)
            true
        }
    }

    private fun showStreamControls() {
        if (_content.value != VrContent.GAME || openStreamControls?.invoke() != true) return
        // Claim input now. Compose republishes the panel state on the next frame, after
        // another Android repeat or release may already have arrived.
        setStreamContent(ready = true, overlayOpen = true)
        if (_menuOpen.value) setMenuOpen(false)
    }

    private fun confirmSelected() {
        val id = VrMenuModel.items[_selectedIndex.value].id
        when (id) {
            // These two have host side effects; the rest are pure settings changes.
            VrMenuItemId.STREAM_CONTROLS -> showStreamControls()
            VrMenuItemId.SCAN_QR -> { onScanQr?.invoke(); return }
            VrMenuItemId.EXIT_VR -> { setEnabled(false); return }
            else -> {
                val result = VrMenuModel.confirm(_settings.value, id, _editMode.value)
                updateSettings(result.settings)
                setEditMode(result.editing)
            }
        }
    }

    private fun syncRouter() {
        router.deadZone = _settings.value.gamepadDeadZone
        router.repeatMs = _settings.value.menuRepeatMs
    }

    private fun isGamepadSource(source: Int): Boolean =
        (source and VrKeys.SOURCE_GAMEPAD) == VrKeys.SOURCE_GAMEPAD ||
            (source and VrKeys.SOURCE_JOYSTICK) == VrKeys.SOURCE_JOYSTICK ||
            (source and VrKeys.SOURCE_DPAD) == VrKeys.SOURCE_DPAD
}
