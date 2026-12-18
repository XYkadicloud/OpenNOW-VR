package com.opencloudgaming.opennow

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import android.util.Rational
import android.view.Display
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.opencloudgaming.opennow.vr.VrContent
import com.opencloudgaming.opennow.vr.VrKeys
import com.opencloudgaming.opennow.vr.VrUiStick
import com.opencloudgaming.opennow.vr.VrWorkspace
import com.opencloudgaming.opennow.vr.VrDialogHost
import com.opencloudgaming.opennow.vr.VrKeyboardHost
import com.opencloudgaming.opennow.vr.VrSession
import com.opencloudgaming.opennow.vr.vrShortcutKey
import com.opencloudgaming.opennow.vr.vrUiKey

class MainActivity : ComponentActivity() {
    private val viewModel: OpenNowViewModel by viewModels()
    private val mascotActivity = MascotActivityTracker()
    private val queueStatusNotifier by lazy { AndroidQueueStatusNotifier(this) }
    private val streamKeepAliveNotifier by lazy { AndroidStreamKeepAliveNotifier(this) }
    private var notificationPermissionRequested = false
    private var lastHatXKeyCode: Int? = null
    private var lastHatYKeyCode: Int? = null
    private val vrStick = VrUiStick()
    private var vrRepeatJob: Job? = null
    private var streamSystemUiActive = false
    /** True while VR is on: forces landscape and hides status/navigation bars. */
    private var vrFullscreenActive = false
    /** Tap-to-recenter gesture state while VR owns the screen (see handleVrTapRecenter). */
    private var vrTapDownX = 0f
    private var vrTapDownY = 0f
    private var vrTapCancelled = false
    private var spaceUiSystemBarsHidden = false
    private var spaceUiAppearanceActive = false
    private var defaultLightStatusBars = false
    private var defaultLightNavigationBars = false
    private var streamDisplayRefreshActive = false
    private var streamDisplayRefreshFps = 60
    private var streamSystemUiEnforcerJob: Job? = null
    private var lastStreamSystemUiInputReapplyMs = 0L
    private var externalMousePointerCaptureEnabled = false
    private var pendingExternalMousePointerCapture: Runnable? = null
    private var nextExternalMousePointerCaptureRequestMs = 0L
    private var defaultRequestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    private var phoneStreamOrientationLocked = false
    private var spaceUiOrientationLocked = false
    private var streamPanelExpanded = false
    private var streamPictureInPictureReady = false
    private var streamPictureInPictureAspectRatio = Rational(16, 9)
    private var systemWallpaperWindowVisible: Boolean? = null
    private var startupDataReady = false
    private var pendingExternalLaunchIntent: Intent? = null
    private var handledGameShortcutIntent = false
    private var pendingLocalNetworkIntent: Intent? = null
    private val localNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pendingIntent = pendingLocalNetworkIntent
        pendingLocalNetworkIntent = null
        if (granted && startupDataReady && pendingIntent != null) {
            viewModel.handleExternalLaunchIntent(pendingIntent)
        }
    }

    /**
     * Single CAMERA permission request for the VR passthrough feature. VrSession calls the
     * registered callback on EVERY OFF -> ON edge of passthroughEnabled, so the 2D settings page,
     * the in-VR 环境 menu and the L2+R2 shortcut all get permission without duplicating dialogs.
     * A denial restores the switch to off (the renderer then falls back to pure black), and the
     * OFF -> ON edge is not re-entered, so there is no retry loop.
     */
    private val vrCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            VrSession.updateSettings(VrSession.settings.value.copy(passthroughEnabled = false))
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(localizedAndroidContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).let {
            defaultLightStatusBars = it.isAppearanceLightStatusBars
            defaultLightNavigationBars = it.isAppearanceLightNavigationBars
        }
        defaultRequestedOrientation = requestedOrientation
        addOnMultiWindowModeChangedListener {
            applyPhoneStreamOrientationLock(phoneStreamOrientationLocked)
        }
        volumeControlStream = AudioManager.STREAM_MUSIC
        val openNowApplication = application as OpenNowApplication
        // VR is an in-Activity overlay; load persisted settings before Compose starts.
        VrSession.attach(this)
        VrSession.requestCameraPermission = {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                vrCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
        handledGameShortcutIntent = savedInstanceState?.getBoolean(STATE_GAME_SHORTCUT_HANDLED) == true
        pendingExternalLaunchIntent = intent.takeUnless {
            GameHomeShortcut.isLaunchIntent(it) &&
                (handledGameShortcutIntent || it.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0)
        }
        setContent {
            var ready by remember { mutableStateOf(false) }
            LaunchedEffect(openNowApplication) {
                openNowApplication.awaitStartupData()
                ready = true
            }
            VrWorkspace(window) {
                if (ready) {
                    CompositionLocalProvider(LocalMascotActivity provides mascotActivity) {
                        VrKeyboardHost {
                            VrDialogHost {
                                OpenNowApp(
                                    viewModel = viewModel,
                                    onMicrophoneCaptureActiveChange = streamKeepAliveNotifier::setMicrophoneCaptureActive,
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color(0xFF05070B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Color(0xFF69E6FF))
                    }
                }
            }
        }
        // VR needs forced landscape + immersive fullscreen. The VR GL SurfaceView is promoted with
        // setZOrderOnTop(true), so no 2D View can cover it: hiding the system bars is the only way
        // to remove the status/navigation bar from the VR picture. Both are restored on VR exit.
        lifecycleScope.launch {
            VrSession.enabled.collect { active ->
                applyVrFullscreen(active)
            }
        }
        VrSession.openStreamControls = NativeStreamInputRouter::openVrStreamControls
        VrSession.sendGameKey = NativeStreamInputRouter::dispatchVrGameKey
        VrSession.sendKeyboardKey = NativeStreamInputRouter::dispatchVrKeyboardKey
        VrSession.onAxesCanceled = { deviceId ->
            if (vrStick.cancel(deviceId)) vrRepeatJob?.cancel()
        }
        VrSession.onInputOwnerChanged = {
            vrRepeatJob?.cancel()
            vrStick.reset()
            lastHatXKeyCode = null
            lastHatYKeyCode = null
            NativeStreamInputRouter.releaseVrInput()
        }
        lifecycleScope.launch {
            openNowApplication.awaitStartupData()
            startupDataReady = true
            viewModel.setAndroidPictureInPictureActive(isAndroidPictureInPictureActive())
            pendingExternalLaunchIntent?.let(::handleExternalLaunchIntent)
            pendingExternalLaunchIntent = null
            viewModel.screenState.collect { state ->
                requestQueueNotificationPermissionIfNeeded(state)
                queueStatusNotifier.update(state)
                streamKeepAliveNotifier.update(state)
                val streamActive = state.page == AppPage.Stream && state.streamStatus != "idle"
                applySystemWallpaperWindow(
                    shouldShowSystemWallpaperBackground(
                        settings = state.settings,
                        inStream = state.page == AppPage.Stream,
                    ),
                )
                spaceUiOrientationLocked = state.settings.experimentalSpaceUi
                applyPhoneStreamOrientationLock(
                    shouldLockPhoneStreamLandscape(state, resources.configuration.smallestScreenWidthDp),
                )
                updateStreamPictureInPicture(
                    ready = state.page == AppPage.Stream &&
                        state.streamStatus == "streaming" &&
                        state.streamSession?.isReadyForStream() == true,
                    settings = state.activeStreamSettings ?: state.settings.stream,
                )
                updateSpaceUiSystemBars(state)
                applyStreamSystemUi(streamActive)
                applyStreamDisplayRefreshRate(streamActive, state.activeStreamSettings?.fps ?: state.settings.stream.fps)
            }
        }
    }

    /**
     * Lets Android's wallpaper service remain the owner of static, live, and motion wallpapers.
     * Copying a wallpaper bitmap here would freeze live/4D effects and can consume significant
     * memory, so OpenNOW instead makes only its app-shell window transparent. The theme keeps the
     * window surface transparent from creation; changing its pixel format after Compose has attached
     * does not reliably recreate the surface on OEM Android builds.
     */
    private fun applySystemWallpaperWindow(visible: Boolean) {
        if (systemWallpaperWindowVisible == visible) return
        systemWallpaperWindowVisible = visible
        if (visible) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handledGameShortcutIntent = false
        if (startupDataReady) {
            handleExternalLaunchIntent(intent)
        } else {
            pendingExternalLaunchIntent = intent
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_GAME_SHORTCUT_HANDLED, handledGameShortcutIntent)
    }

    private fun handleExternalLaunchIntent(intent: Intent) {
        // A pinned game icon is one of the GameShortcut<n> activity aliases; the alias carries no
        // data of its own, so the game id comes from the slot mapping written when it was pinned.
        val shortcutGameId = GameShortcuts.gameIdForLaunchComponent(this, intent.component)
        if (shortcutGameId != null) {
            viewModel.handleExternalLaunchIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("opennow://launch/$shortcutGameId")).apply {
                    putExtra("id", shortcutGameId)
                },
            )
            return
        }
        if (GameHomeShortcut.isLaunchIntent(intent)) {
            handledGameShortcutIntent = true
            GameHomeShortcut.fromIntent(intent, packageName)?.let(viewModel::launchFromGameHomeShortcut)
            return
        }
        if (isLocalTvPairUri(intent.data) && !hasAndroidLocalNetworkAccess()) {
            pendingLocalNetworkIntent = intent
            localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            return
        }
        viewModel.handleExternalLaunchIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (startupDataReady) updateSpaceUiSystemBars(viewModel.screenState.value, newConfig)
    }

    private fun updateSpaceUiSystemBars(state: OpenNowUiState, config: Configuration = resources.configuration) {
        val enabled = state.settings.experimentalSpaceUi && state.hasCloudAccount && !shouldShowSetupFlow(state.settings)
        if (spaceUiAppearanceActive != enabled) {
            spaceUiAppearanceActive = enabled
            WindowCompat.getInsetsController(window, window.decorView).let {
                it.isAppearanceLightStatusBars = if (enabled) false else defaultLightStatusBars
                it.isAppearanceLightNavigationBars = if (enabled) false else defaultLightNavigationBars
            }
        }
        val hidden = shouldHideSpaceUiSystemBars(
            enabled = enabled,
            landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE,
            page = state.page,
        )
        // While VR owns the screen, always re-apply (the immersive bars must not be resurrected
        // by an unrelated configuration change).
        if (spaceUiSystemBarsHidden == hidden && !vrFullscreenActive) return
        spaceUiSystemBarsHidden = hidden
        applyStreamSystemBars(streamSystemUiActive)
    }

    override fun onResume() {
        super.onResume()
        mascotActivity.updateResumed(true)
        if (startupDataReady) {
            viewModel.setAndroidPictureInPictureActive(isAndroidPictureInPictureActive())
            // A process that was frozen or killed by an aggressive OEM memory manager comes back
            // with dead sockets and possibly stale tokens. The catalogue is fetched once at
            // startup and never again, so without this the Store stays empty until a manual pull.
            viewModel.onAppForegrounded()
        }
        if (streamSystemUiActive) {
            applyStreamSystemUi(true, force = true)
            applyStreamDisplayRefreshRate(streamDisplayRefreshActive, streamDisplayRefreshFps, force = true)
        } else if (spaceUiSystemBarsHidden || vrFullscreenActive) {
            applyStreamSystemBars(active = false)
        }
        if (phoneStreamOrientationLocked || spaceUiOrientationLocked || vrFullscreenActive) {
            applyPhoneStreamOrientationLock(phoneStreamOrientationLocked)
        }
    }

    override fun onPause() {
        mascotActivity.updateResumed(false)
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        mascotActivity.onKey(event)
        val controllerAlias = (VrSession.enabled.value || VrSession.drainingButtons) &&
            vrShortcutKey(event.keyCode, controller = true) != event.keyCode &&
            AndroidControllerInput.isControllerEvent(event.source, event.deviceId)
        if (VrSession.enabled.value && event.isAndroidVolumeKey()) return super.dispatchKeyEvent(event)
        // Older pads send MENU/BACK for START/SELECT. Share the normalization with the
        // VR keyboard and navigation, while retaining the original event for game input.
        val shortcutKey = vrShortcutKey(event.keyCode, controllerAlias)
        if (VrSession.onKeyEvent(event, shortcutKey)) return true
        if (VrSession.enabled.value) {
            if (VrSession.content.value == VrContent.GAME) {
                // The stream editor's soft keyboard is drawn over the game while content remains
                // GAME. Give its controller navigation first refusal so D-pad/A/X/Y reach the
                // keyboard instead of being sent to the remote game underneath it.
                if (VrSession.keyboardKey?.invoke(vrUiKey(shortcutKey), event.action, event.repeatCount) == true) {
                    return true
                }
                NativeStreamInputRouter.dispatchVrGameKey(event)
            } else {
                dispatchVrUiKey(event, shortcutKey)
            }
            return true
        }
        if (streamSystemUiActive && event.action == KeyEvent.ACTION_DOWN && event.shouldReapplyStreamSystemUi()) {
            enforceStreamSystemUiFromInput()
        }
        if (streamSystemUiActive && event.isAndroidVolumeKey()) {
            return super.dispatchKeyEvent(event)
        }
        if ((startupDataReady && viewModel.dispatchBoosteroidKey(event)) || NativeStreamInputRouter.dispatchKey(event)) {
            return true
        }
        val normalizedStreamUiKeyCode = NativeStreamInputRouter.normalizedStreamUiKeyCode(event)
        if (normalizedStreamUiKeyCode != null && normalizedStreamUiKeyCode != event.keyCode) {
            return dispatchSyntheticStreamUiKey(normalizedStreamUiKeyCode, event)
        }
        if (NativeStreamInputRouter.isControllerAppBackKey(event)) {
            // Invoke ComponentActivity's Back dispatcher so Compose's nearest BackHandler gets
            // first refusal. Synthesizing KEYCODE_BACK through the Window can finish the Activity
            // without visiting the nested settings handler on some Android builds.
            if (event.action == KeyEvent.ACTION_UP) {
                onBackPressedDispatcher.onBackPressed()
            }
            return true
        }
        if (event.shouldVirtualizeControllerUiNavigation()) {
            // Android TV keyboards reliably accept virtual D-pad events (the same shape remotes
            // emit), while several IMEs ignore navigation events from a physical gamepad device.
            return dispatchSyntheticStreamUiKey(event.keyCode, event)
        }
        val normalizedAppUiKeyCode = NativeStreamInputRouter.normalizedAppUiKeyCode(event)
        if (normalizedAppUiKeyCode != null && normalizedAppUiKeyCode != event.keyCode) {
            return dispatchSyntheticStreamUiKey(normalizedAppUiKeyCode, event)
        }
        return super.dispatchKeyEvent(event)
    }

    /** Enter Compose directly. Falling through to Activity.dispatchKeyEvent would re-enter VR. */
    private fun dispatchVrUiKey(event: KeyEvent, shortcutKey: Int = event.keyCode) {
        val key = vrUiKey(shortcutKey)
        if (VrSession.keyboardKey?.invoke(key, event.action, event.repeatCount) == true) return
        if (!VrSession.dialogOpen && VrSession.layoutKey?.invoke(key, event.action, event.repeatCount) == true) return
        when (key) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> {
                // Never ask the framework to finish the Activity at the root of the back stack.
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled &&
                    onBackPressedDispatcher.hasEnabledCallbacks()
                ) onBackPressedDispatcher.onBackPressed()
            }
            KeyEvent.KEYCODE_BUTTON_A -> dispatchSyntheticStreamUiKey(KeyEvent.KEYCODE_DPAD_CENTER, event)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> dispatchSyntheticStreamUiKey(key, event)
            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun dispatchVrStick(event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_MOVE || !event.isControllerMotionEvent()) return
        val axes = VrSession.navigationAxes(event.deviceId) ?: return
        if (!vrStick.update(
                event.deviceId, axes.hatX, axes.hatY, axes.x, axes.y,
                VrSession.settings.value.gamepadDeadZone,
            )
        ) return
        vrRepeatJob?.cancel()
        val direction = vrStick.key ?: return
        val device = event.deviceId
        fun step() {
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, direction, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD)
            dispatchVrUiKey(down)
            if (vrStick.key == direction) dispatchVrUiKey(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        }
        step()
        vrRepeatJob = lifecycleScope.launch {
            delay(360L)
            while (vrStick.key == direction && hasWindowFocus() && InputDevice.getDevice(device) != null) {
                step()
                delay(VrSession.settings.value.menuRepeatMs)
            }
            // A disconnected pad cannot send the neutral report that releases stick ownership.
            if (vrStick.key == direction) vrStick.reset()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        enterStreamPictureInPictureIfReady()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (startupDataReady) {
            viewModel.setAndroidPictureInPictureActive(isInPictureInPictureMode)
        }
        NativeStreamInputRouter.releaseInputForLifecycle("picture-in-picture-changed")
    }

    private fun isAndroidPictureInPictureActive(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode

    override fun onStop() {
        super.onStop()
        // Backgrounding mid-tap gives us no UP or CANCEL, so without this the host keeps the mouse
        // button held down. PiP does not stop the activity, hence the separate call above.
        NativeStreamInputRouter.releaseInputForLifecycle("activity-stopped")
        if (startupDataReady) viewModel.releaseBoosteroidInput()
    }

    private fun KeyEvent.isAndroidVolumeKey(): Boolean =
        keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE

    private fun KeyEvent.shouldVirtualizeControllerUiNavigation(): Boolean {
        if (!AndroidControllerInput.isControllerEvent(source, deviceId)) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            -> true
            else -> false
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        mascotActivity.onMotion(event)
        // A DualShock touchpad can share the gamepad's device id. Its X/Y coordinates are
        // pointer pixels, not stick values, and a touch must not cancel a pending trigger hold.
        if (VrSession.enabled.value && isVrStreamMousePointerSource(event.source)) {
            if (!VrSession.menuOpen.value && VrSession.content.value == VrContent.GAME) {
                NativeStreamInputRouter.dispatchVrGameMotion(event)
            }
            return true
        }
        // The VR menu owns navigation even when an app dialog is visible underneath.
        if (VrSession.onMotionEvent(event)) return true
        if (VrSession.enabled.value) {
            // Analogue LT/RT: long-press BOTH to toggle camera passthrough. Most pads report
            // triggers as MotionEvent axes (AXIS_LTRIGGER/RTRIGGER, or legacy BRAKE/GAS), NOT as
            // KEYCODE_BUTTON_L2/R2. This does NOT consume the event — the game still receives its
            // triggers unchanged. The 500 ms hold is兑现 by VrSession's delayed runnable.
            val l2 = maxOf(
                event.getAxisValue(VrKeys.AXIS_LTRIGGER),
                event.getAxisValue(VrKeys.AXIS_BRAKE),
            )
            val r2 = maxOf(
                event.getAxisValue(VrKeys.AXIS_RTRIGGER),
                event.getAxisValue(VrKeys.AXIS_GAS),
            )
            if (event.actionMasked == MotionEvent.ACTION_MOVE) VrSession.onTriggerEvent(l2, r2, event.deviceId)
            if (VrSession.content.value == VrContent.GAME) {
                if (VrSession.keyboardKey != null) dispatchVrStick(event)
                else NativeStreamInputRouter.dispatchVrGameMotion(event)
            } else {
                dispatchVrStick(event)
            }
            return true
        }
        val mouseLikePointer = event.isMouseLikePointerEvent()
        if (streamSystemUiActive && (mouseLikePointer || event.isControllerMotionEvent())) {
            enforceStreamSystemUiFromInput()
            if (mouseLikePointer) {
                requestExternalMousePointerCaptureIfNeeded(event)
            }
        }
        return (startupDataReady && viewModel.dispatchBoosteroidMotion(event)) ||
            NativeStreamInputRouter.dispatchMotion(event) ||
            dispatchGamepadHatNavigation(event) ||
            super.dispatchGenericMotionEvent(event)
    }

    private fun requestExternalMousePointerCaptureIfNeeded(event: MotionEvent) =
        requestExternalMousePointerCaptureIfNeeded(source = event.source, deviceId = event.deviceId)

    // Recheck the live state for queued requests and late grants, before Compose can recompose.
    private fun vrBlocksStreamPointer() = vrBlocksStreamPointer(
        VrSession.enabled.value, VrSession.menuOpen.value, VrSession.content.value,
    )

    internal fun setExternalMousePointerCaptureEnabled(enabled: Boolean) {
        if (externalMousePointerCaptureEnabled == enabled) return
        externalMousePointerCaptureEnabled = enabled
        if (enabled) requestExternalMousePointerCaptureIfNeeded() else cancelExternalMousePointerCapture()
    }

    private fun requestExternalMousePointerCaptureIfNeeded(source: Int? = null, deviceId: Int? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        // Android 8–11 make a synchronous InputManager call. Only request capture on
        // those versions when an actual mouse event needs it.
        if (deviceId == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (pendingExternalMousePointerCapture != null ||
            SystemClock.uptimeMillis() < nextExternalMousePointerCaptureRequestMs
        ) return
        val decorView = window?.decorView ?: return
        fun canRequest(): Boolean =
            decorView.isAttachedToWindow && shouldRequestAndroidMousePointerCapture(
                streamActive = streamSystemUiActive,
                captureEnabled = externalMousePointerCaptureEnabled && !vrBlocksStreamPointer(),
                windowFocused = decorView.hasWindowFocus(),
                hasPointerCapture = AndroidPointerCapture.hasCapture(decorView),
                mouseLikePointer = true,
            )
        if (!canRequest()) return
        fun hasPhysicalPointer(): Boolean = if (deviceId != null) {
            // The event was already classified as mouse-like. Allow built-in trackpads
            // to request capture from input as well as USB and Bluetooth mice.
            InputDevice.getDevice(deviceId)?.isVirtual == false
        } else {
            connectedPhysicalKeyboardMouse().mouseConnected
        }
        val requestOrigin = if (source != null && deviceId != null) {
            "source=$source device=$deviceId"
        } else {
            "stream-ready-or-window-focus"
        }
        val request = Runnable {
            pendingExternalMousePointerCapture = null
            if (!canRequest() || !hasPhysicalPointer()) return@Runnable
            val target = streamPointerCaptureTarget(decorView, VrSession.enabled.value)
            // Compose/SurfaceView can move focus to a descendant after capture starts. Refresh the
            // listener across the current tree so the focused child keeps forwarding deltas.
            AndroidPointerCapture.installRecursively(decorView, ::dispatchCapturedStreamPointer)
            val result = runCatching { AndroidPointerCapture.request(target) }
            // A grant arrives asynchronously. Keep high-rate motion from retrying while
            // that grant is in flight or the system is declining the request.
            nextExternalMousePointerCaptureRequestMs = SystemClock.uptimeMillis() + POINTER_CAPTURE_RETRY_INTERVAL_MS
            result
                .onSuccess {
                    NativeInputDiagnostics.addRetained(
                        key = "mouse.pointer-capture",
                        message = "external mouse pointer capture requested origin=$requestOrigin",
                    )
                }
                .onFailure { error ->
                    NativeInputDiagnostics.addRetained(
                        key = "mouse.pointer-capture",
                        message = "external mouse pointer capture request failed origin=$requestOrigin error=${error.javaClass.simpleName}",
                    )
                }
        }
        pendingExternalMousePointerCapture = request
        if (!decorView.post(request)) pendingExternalMousePointerCapture = null
    }

    private fun cancelPendingExternalMousePointerCapture() {
        val decorView = window.peekDecorView()
        pendingExternalMousePointerCapture?.let { decorView?.removeCallbacks(it) }
        pendingExternalMousePointerCapture = null
        nextExternalMousePointerCaptureRequestMs = 0L
    }

    private fun cancelExternalMousePointerCapture() {
        cancelPendingExternalMousePointerCapture()
        val decorView = window.peekDecorView()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            decorView != null && AndroidPointerCapture.hasCapture(decorView)
        ) {
            runCatching { AndroidPointerCapture.release(decorView) }.onFailure { error ->
                NativeInputDiagnostics.addRetained(
                    key = "mouse.pointer-capture",
                    message = "external mouse pointer capture release failed error=${error.javaClass.simpleName}",
                )
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        mascotActivity.onTouch(event)
        // OpenNOW-VR INPUT ISOLATION. The 2D phone UI is still composed behind the top-most VR
        // GL SurfaceView. A stray touch on the phone (or the headset touchpad) would otherwise
        // open a dialog / toggle a control that is completely invisible under the VR picture.
        // Swallow the whole gesture BEFORE the original stream touch router and before super;
        // with VR off everything below keeps its original behaviour, untouched.
        if (VrSession.enabled.value) {
            when (vrTouchInputRoute(event.source)) {
                VrTouchInputRoute.STREAM_MOUSE -> {
                    if (!VrSession.menuOpen.value && VrSession.content.value == VrContent.GAME) {
                        NativeStreamInputRouter.dispatchVrGameMotion(event)
                    }
                }
                VrTouchInputRoute.RECENTER -> handleVrTapRecenter(event)
                VrTouchInputRoute.IGNORE, VrTouchInputRoute.HOST -> Unit
            }
            return true
        }
        try {
            val decorView = window?.decorView
            if (streamSystemUiActive && event.isMouseLikePointerEvent()) {
                enforceStreamSystemUiFromInput()
                requestExternalMousePointerCaptureIfNeeded(event)
            }
            if (NativeStreamInputRouter.shouldConsumeUiTransitionTouchBeforeViews(event)) return true
            if (decorView != null && NativeStreamInputRouter.dispatchExternalMouseTouch(event, decorView.width, decorView.height)) return true
            val forwardedBeforeViews = if (decorView != null && NativeStreamInputRouter.shouldForwardTouchBeforeViews(event, decorView.width, decorView.height)) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    NativeInputDiagnostics.retainTouchRoute("activity.forward-before-views") {
                        "activity touch forwardBeforeViews size=${decorView.width}x${decorView.height}"
                    }
                }
                val forwarded = NativeStreamInputRouter.dispatchTouch(event, decorView.width, decorView.height)
                if (forwarded && NativeStreamInputRouter.shouldCaptureForwardedTouch(event)) {
                    return true
                }
                forwarded
            } else {
                null
            }
            val handled = super.dispatchTouchEvent(event)
            if (handled) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    NativeInputDiagnostics.retainTouchRoute("activity.consumed-by-view") {
                        "activity touch consumedByView action=${event.actionMasked}"
                    }
                }
                return true
            }
            if (forwardedBeforeViews != null) return forwardedBeforeViews
            return if (decorView != null) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    NativeInputDiagnostics.retainTouchRoute("activity.fallback") {
                        "activity touch fallback size=${decorView.width}x${decorView.height}"
                    }
                }
                NativeStreamInputRouter.dispatchTouch(event, decorView.width, decorView.height)
            } else {
                false
            }
        } finally {
            NativeStreamInputRouter.postDispatchTouch(event)
        }
    }

    /**
     * A short tap anywhere on the screen resets the head-tracking centre while VR owns the
     * display ("点击屏幕自动重新修正中心点 / 重置视角"). The gesture is STILL fully swallowed so
     * the invisible 2D UI behind the headset never receives it. Only a deliberate tap (short,
     * almost no movement) triggers [VrSession.recenter]; sliding the phone or adjusting the
     * headset must not silently rotate the view.
     */
    private fun handleVrTapRecenter(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                vrTapDownX = event.x
                vrTapDownY = event.y
                vrTapCancelled = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(event.x - vrTapDownX) > VR_TAP_SLOP_PX ||
                    kotlin.math.abs(event.y - vrTapDownY) > VR_TAP_SLOP_PX
                ) {
                    vrTapCancelled = true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!vrTapCancelled &&
                    event.eventTime - event.downTime <= VR_TAP_TIMEOUT_MS &&
                    kotlin.math.abs(event.x - vrTapDownX) <= VR_TAP_SLOP_PX &&
                    kotlin.math.abs(event.y - vrTapDownY) <= VR_TAP_SLOP_PX
                ) {
                    VrSession.recenter()
                }
                vrTapCancelled = false
            }
            MotionEvent.ACTION_CANCEL -> vrTapCancelled = false
        }
    }

    override fun onDestroy() {
        // VrSession is an app-wide singleton: drop the Activity-bound callbacks so they never
        // retain a destroyed Activity (both were registered in onCreate).
        if (!isChangingConfigurations) VrSession.setEnabled(false)
        VrSession.detachPads()
        VrSession.requestCameraPermission = null
        VrSession.openStreamControls = null
        VrSession.sendGameKey = null
        VrSession.sendKeyboardKey = null
        VrSession.onAxesCanceled = null
        VrSession.onInputOwnerChanged = null
        vrRepeatJob?.cancel()
        externalMousePointerCaptureEnabled = false
        cancelExternalMousePointerCapture()
        if (isFinishing) {
            queueStatusNotifier.cancel()
            // Keep the foreground service alive long enough for onTaskRemoved()
            // to end the exact cloud session. Normal in-app exits already move
            // stream state to idle and cancel the service through update().
            if (!startupDataReady || !shouldKeepAndroidStreamAlive(viewModel.state.value)) {
                streamKeepAliveNotifier.cancel()
            }
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        mascotActivity.updateFocused(hasFocus)
        // Returning from Recents can restore focus without another onResume callback.
        if (hasFocus && startupDataReady) {
            viewModel.setAndroidPictureInPictureActive(isAndroidPictureInPictureActive())
        }
        if (!hasFocus) {
            cancelPendingExternalMousePointerCapture()
            // Pixel desktop and other freeform environments can intercept a shortcut after its
            // DOWN event (for example Alt+Tab), so no matching UP reaches this window.
            if (VrSession.enabled.value) {
                VrSession.resetInputOwner()
            } else {
                VrSession.resetLocalInput()
                NativeStreamInputRouter.releaseInputForLifecycle("window-focus-lost")
            }
            if (startupDataReady) viewModel.releaseBoosteroidInput()
        } else if (streamSystemUiActive) {
            applyStreamSystemUi(true, force = true)
            applyStreamDisplayRefreshRate(streamDisplayRefreshActive, streamDisplayRefreshFps, force = true)
            requestExternalMousePointerCaptureIfNeeded()
        } else if (spaceUiSystemBarsHidden || vrFullscreenActive) {
            applyStreamSystemBars(active = false)
        }
    }

    override fun onPointerCaptureChanged(hasCapture: Boolean) {
        super.onPointerCaptureChanged(hasCapture)
        if (hasCapture && (!streamSystemUiActive || !externalMousePointerCaptureEnabled ||
                !hasWindowFocus() || vrBlocksStreamPointer())
        ) {
            cancelExternalMousePointerCapture()
        }
        if (!streamSystemUiActive && !hasCapture) return
        val decorView = window?.decorView
        NativeInputDiagnostics.addRetained(
            key = "mouse.pointer-capture-state",
            message = "external mouse pointer capture changed granted=$hasCapture " +
                "streamActive=$streamSystemUiActive " +
                "enabled=$externalMousePointerCaptureEnabled " +
                "windowFocused=${decorView?.hasWindowFocus() == true}",
        )
    }

    fun enforceStreamSystemUiFromInput() {
        if (!streamSystemUiActive) return
        val now = SystemClock.uptimeMillis()
        if (now - lastStreamSystemUiInputReapplyMs < STREAM_SYSTEM_UI_INPUT_REAPPLY_MS) return
        lastStreamSystemUiInputReapplyMs = now
        applyStreamSystemBars(active = true)
    }

    private fun applyStreamSystemUi(active: Boolean, force: Boolean = false) {
        if (!force && streamSystemUiActive == active) {
            applyStreamKeepAwake(active)
            updateStreamSystemUiEnforcer(active)
            return
        }
        streamSystemUiActive = active
        applyStreamKeepAwake(active)
        updateStreamSystemUiEnforcer(active)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val decorView = window.decorView
            if (active) {
                AndroidPointerCapture.installRecursively(decorView, ::dispatchCapturedStreamPointer)
                requestExternalMousePointerCaptureIfNeeded()
            } else {
                AndroidPointerCapture.clearRecursively(decorView)
                cancelExternalMousePointerCapture()
            }
        }

        applyStreamSystemBars(active)
    }

    /** Capture is delivered to the focused view, which can change while the request is pending. */
    private fun dispatchCapturedStreamPointer(event: MotionEvent): Boolean {
        if (vrBlocksStreamPointer()) return true
        if (!externalMousePointerCaptureEnabled ||
            !shouldRouteCapturedAndroidMousePointer(streamSystemUiActive, event.isMouseLikePointerEvent())
        ) {
            return false
        }
        NativeInputDiagnostics.retainThrottled(
            key = "mouse.captured-route",
            minimumIntervalMs = 250L,
        ) {
            "captured mouse routed source=${event.source} device=${event.deviceId} " +
                "relativeX=${event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)} " +
                "relativeY=${event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)}"
        }
        enforceStreamSystemUiFromInput()
        return NativeStreamInputRouter.dispatchMotion(event)
    }

    /** Reapplies only immersive bars; pointer-icon traversal and window flags are state changes. */
    private fun applyStreamSystemBars(active: Boolean) {
        val immersive = if (active) !streamPanelExpanded else spaceUiSystemBarsHidden
        // VR always owns the whole screen: the status bar / navigation bar must never appear on
        // top of the Cardboard GL surface (which is setZOrderOnTop(true)).
        applyOpenNowSystemBars(window, immersive || vrFullscreenActive)
    }

    /**
     * Forces a landscape, fully immersive window while VR is rendering, and restores the previous
     * orientation / system-bar behaviour as soon as VR exits. Driven by the VrSession.enabled flow.
     */
    private fun applyVrFullscreen(active: Boolean) {
        if (vrFullscreenActive == active) return
        vrFullscreenActive = active
        // Allow window content to extend into status bar, navigation bar, gesture area, and display cutout.
        if (active) {
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
        applyPhoneStreamOrientationLock(phoneStreamOrientationLocked)
        applyStreamSystemBars(streamSystemUiActive)
    }

    private fun updateStreamPictureInPicture(ready: Boolean, settings: StreamSettings) {
        val aspectRatio = pictureInPictureAspectRatioFor(settings)
        val shouldUpdateParams = streamPictureInPictureReady != ready ||
            streamPictureInPictureAspectRatio != aspectRatio
        streamPictureInPictureReady = ready
        streamPictureInPictureAspectRatio = aspectRatio
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && shouldUpdateParams) {
            runCatching {
                setPictureInPictureParams(buildStreamPictureInPictureParams())
            }.onFailure { error ->
                Log.w(MAIN_ACTIVITY_LOG_TAG, "Unable to update stream picture-in-picture params", error)
            }
        }
    }

    private fun enterStreamPictureInPictureIfReady() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!streamPictureInPictureReady || isInPictureInPictureMode) return
        runCatching {
            enterPictureInPictureMode(buildStreamPictureInPictureParams())
        }.onFailure { error ->
            Log.w(MAIN_ACTIVITY_LOG_TAG, "Unable to enter stream picture-in-picture", error)
        }
    }

    // Both callers gate on SDK_INT >= O; the annotation is what lets lint see that.
    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildStreamPictureInPictureParams(): PictureInPictureParams =
        PictureInPictureParams.Builder()
            .setAspectRatio(streamPictureInPictureAspectRatio)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(streamPictureInPictureReady)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()

    private fun pictureInPictureAspectRatioFor(settings: StreamSettings): Rational {
        val (width, height) = streamResolutionPixels(settings)
        if (width <= 0 || height <= 0) return Rational(16, 9)
        val ratio = width.toFloat() / height.toFloat()
        return if (ratio in MIN_PIP_ASPECT_RATIO..MAX_PIP_ASPECT_RATIO) {
            Rational(width, height)
        } else {
            Rational(16, 9)
        }
    }

    private fun applyStreamKeepAwake(active: Boolean) {
        if (active) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun applyPhoneStreamOrientationLock(active: Boolean) {
        phoneStreamOrientationLocked = active
        // VR takes priority over every other orientation rule: a headset is always landscape.
        val nextOrientation = if (vrFullscreenActive && !isInMultiWindowMode) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            openNowRequestedOrientation(defaultRequestedOrientation, active,
                streamPanelExpanded, spaceUiOrientationLocked, isInMultiWindowMode)
        }
        if (requestedOrientation != nextOrientation) requestedOrientation = nextOrientation
    }

    internal fun setStreamPanelExpanded(expanded: Boolean) {
        if (streamPanelExpanded == expanded) return
        streamPanelExpanded = expanded
        applyPhoneStreamOrientationLock(phoneStreamOrientationLocked)
        applyStreamSystemBars(streamSystemUiActive)
    }

    private fun updateStreamSystemUiEnforcer(active: Boolean) {
        if (!active) {
            streamSystemUiEnforcerJob?.cancel()
            streamSystemUiEnforcerJob = null
            return
        }
        if (streamSystemUiEnforcerJob?.isActive == true) return
        streamSystemUiEnforcerJob = lifecycleScope.launch {
            while (streamSystemUiActive) {
                delay(STREAM_SYSTEM_UI_ENFORCE_INTERVAL_MS)
                val navigationBarsVisible = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.navigationBars()) == true
                } else {
                    false
                }
                if (
                    shouldPeriodicallyEnforceStreamSystemUi(
                        streamActive = streamSystemUiActive,
                        panelExpanded = streamPanelExpanded,
                        navigationBarsVisible = navigationBarsVisible,
                        pointerLockEnabled = externalMousePointerCaptureEnabled,
                    )
                ) {
                    // Keep the immersive fallback without repeatedly walking the complete View
                    // hierarchy to reapply pointer icons or rewriting unchanged window flags.
                    applyStreamSystemBars(active = true)
                }
            }
        }
    }

    private fun applyStreamDisplayRefreshRate(active: Boolean, requestedFps: Int, force: Boolean = false) {
        streamDisplayRefreshActive = active
        streamDisplayRefreshFps = requestedFps
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            DisplayRefreshDiagnostics.update(
                active = active,
                requestedFps = requestedFps,
                currentMode = null,
                selectedMode = null,
                supportedModes = emptyList(),
                preferredModeId = 0,
                preferredRefreshRate = 0f,
                applied = false,
            )
            return
        }

        val display = window.decorView.display
        val supportedModes = display?.supportedModes.orEmpty().map { it.toDisplayRefreshMode() }
        val currentMode = display?.mode?.toDisplayRefreshMode()
        val selectedMode = if (active) {
            selectStreamDisplayMode(
                supportedModes = supportedModes,
                currentMode = currentMode,
                requestedFps = requestedFps,
            )
        } else {
            null
        }
        val preferredModeId = selectedMode?.id ?: 0
        val preferredRefreshRate = selectedMode?.refreshRate ?: if (active) normalizedStreamDisplayFps(requestedFps) else 0f
        val attributes = window.attributes
        if (!force &&
            attributes.preferredDisplayModeId == preferredModeId &&
            kotlin.math.abs(attributes.preferredRefreshRate - preferredRefreshRate) < 0.01f
        ) {
            DisplayRefreshDiagnostics.update(
                active = active,
                requestedFps = requestedFps,
                currentMode = currentMode,
                selectedMode = selectedMode,
                supportedModes = supportedModes,
                preferredModeId = preferredModeId,
                preferredRefreshRate = preferredRefreshRate,
                applied = true,
            )
            return
        }
        var applied = false
        var failure: Throwable? = null
        runCatching {
            window.attributes = attributes.apply {
                preferredDisplayModeId = preferredModeId
                this.preferredRefreshRate = preferredRefreshRate
            }
            applied = true
        }.onFailure { error ->
            failure = error
            Log.w(MAIN_ACTIVITY_LOG_TAG, "Unable to apply stream display refresh preference", error)
        }
        DisplayRefreshDiagnostics.update(
            active = active,
            requestedFps = requestedFps,
            currentMode = currentMode,
            selectedMode = selectedMode,
            supportedModes = supportedModes,
            preferredModeId = preferredModeId,
            preferredRefreshRate = preferredRefreshRate,
            applied = applied,
            error = failure,
        )
    }

    private fun Display.Mode.toDisplayRefreshMode(): DisplayRefreshMode =
        DisplayRefreshMode(
            id = modeId,
            refreshRate = refreshRate,
            physicalWidth = physicalWidth,
            physicalHeight = physicalHeight,
        )

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 4210 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            queueStatusNotifier.update(viewModel.state.value)
        }
    }

    private fun requestQueueNotificationPermissionIfNeeded(state: OpenNowUiState) {
        if (notificationPermissionRequested) return
        if (!shouldShowQueueLaunchStatus(state)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermissionRequested = true
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4210)
    }

    private fun dispatchGamepadHatNavigation(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return false
        if ((event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return false

        val nextX = when {
            event.getAxisValue(MotionEvent.AXIS_HAT_X) <= -0.5f -> KeyEvent.KEYCODE_DPAD_LEFT
            event.getAxisValue(MotionEvent.AXIS_HAT_X) >= 0.5f -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> null
        }
        val nextY = when {
            event.getAxisValue(MotionEvent.AXIS_HAT_Y) <= -0.5f -> KeyEvent.KEYCODE_DPAD_UP
            event.getAxisValue(MotionEvent.AXIS_HAT_Y) >= 0.5f -> KeyEvent.KEYCODE_DPAD_DOWN
            else -> null
        }

        val handledX = updateSyntheticDpadKey(lastHatXKeyCode, nextX, event)
        val handledY = updateSyntheticDpadKey(lastHatYKeyCode, nextY, event)
        lastHatXKeyCode = nextX
        lastHatYKeyCode = nextY
        return handledX || handledY
    }

    private fun updateSyntheticDpadKey(previous: Int?, next: Int?, sourceEvent: MotionEvent): Boolean {
        var handled = false
        if (previous != null && previous != next) {
            handled = dispatchSyntheticDpadKey(previous, KeyEvent.ACTION_UP, sourceEvent) || handled
        }
        if (next != null && previous != next) {
            handled = dispatchSyntheticDpadKey(next, KeyEvent.ACTION_DOWN, sourceEvent) || handled
        }
        return handled
    }

    private fun dispatchSyntheticDpadKey(keyCode: Int, action: Int, sourceEvent: MotionEvent): Boolean {
        val event = KeyEvent(
            sourceEvent.downTime,
            sourceEvent.eventTime,
            action,
            keyCode,
            0,
            sourceEvent.metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            0,
            InputDevice.SOURCE_DPAD,
        )
        return super.dispatchKeyEvent(event)
    }

    private fun dispatchSyntheticStreamUiKey(keyCode: Int, sourceEvent: KeyEvent): Boolean {
        val event = KeyEvent(
            sourceEvent.downTime,
            sourceEvent.eventTime,
            sourceEvent.action,
            keyCode,
            sourceEvent.repeatCount,
            sourceEvent.metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            sourceEvent.scanCode,
            sourceEvent.flags,
            InputDevice.SOURCE_DPAD,
        )
        return super.dispatchKeyEvent(event)
    }

    private fun MotionEvent.isMouseLikePointerEvent(): Boolean {
        val controllerSource =
            AndroidControllerInput.hasControllerSource(source) ||
                AndroidControllerInput.isControllerEvent(source, deviceId)
        return (source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
            (source and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE ||
            ((source and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD && !controllerSource)
    }

    private fun MotionEvent.isControllerMotionEvent(): Boolean =
        AndroidControllerInput.isControllerEvent(source, deviceId)

    private fun KeyEvent.shouldReapplyStreamSystemUi(): Boolean =
        keyCode == KeyEvent.KEYCODE_MENU ||
            AndroidControllerInput.isControllerEvent(source, deviceId) ||
            keyCode in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE

    private companion object {
        private const val MAIN_ACTIVITY_LOG_TAG = "OpenNOWMainActivity"
        private const val STATE_GAME_SHORTCUT_HANDLED = "gameShortcutHandled"
        private const val STREAM_SYSTEM_UI_ENFORCE_INTERVAL_MS = 500L
        private const val STREAM_SYSTEM_UI_INPUT_REAPPLY_MS = 250L
        /** A VR tap-to-recenter must be short and nearly stationary (dp-independent pixel slop). */
        private const val VR_TAP_SLOP_PX = 24f
        private const val VR_TAP_TIMEOUT_MS = 400L
        private const val POINTER_CAPTURE_RETRY_INTERVAL_MS = 1_000L
        private const val MIN_PIP_ASPECT_RATIO = 1f / 2.39f
        private const val MAX_PIP_ASPECT_RATIO = 2.39f
    }
}

internal enum class VrTouchInputRoute { HOST, RECENTER, STREAM_MOUSE, IGNORE }

/** Distinguishes a pointer event from controller axes on composite pad devices. */
internal fun isVrStreamMousePointerSource(source: Int): Boolean {
    val mouse = (source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
        (source and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
    val touchpad = (source and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD
    // Pointer-capable controller devices (DualShock touchpads) use the same device id as the
    // sticks. An explicit pointer source takes precedence over composite controller capabilities.
    return mouse || touchpad
}

internal fun vrTouchInputRoute(source: Int, inVr: Boolean = true): VrTouchInputRoute {
    if (!inVr) return VrTouchInputRoute.HOST
    if (isVrStreamMousePointerSource(source)) return VrTouchInputRoute.STREAM_MOUSE
    return if ((source and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) {
        VrTouchInputRoute.RECENTER
    } else {
        VrTouchInputRoute.IGNORE
    }
}

internal fun shouldPeriodicallyEnforceStreamSystemUi(
    streamActive: Boolean,
    panelExpanded: Boolean = false,
    navigationBarsVisible: Boolean,
    pointerLockEnabled: Boolean,
): Boolean = streamActive && !panelExpanded && (pointerLockEnabled || !navigationBarsVisible)

internal fun streamPointerCaptureTarget(decorView: View, inVr: Boolean): View {
    // A focus request on the decor view would evict the VR gamepad's Compose focus target.
    if (inVr) return decorView.findFocus() ?: decorView
    decorView.isFocusable = true
    decorView.isFocusableInTouchMode = true
    decorView.requestFocus()
    return decorView
}

internal fun shouldRouteCapturedAndroidMousePointer(
    streamActive: Boolean,
    mouseLikePointer: Boolean,
): Boolean = streamActive && mouseLikePointer

internal fun shouldRequestAndroidMousePointerCapture(
    streamActive: Boolean,
    captureEnabled: Boolean,
    windowFocused: Boolean,
    hasPointerCapture: Boolean,
    mouseLikePointer: Boolean,
): Boolean =
    streamActive &&
        captureEnabled &&
        windowFocused &&
        !hasPointerCapture &&
        mouseLikePointer
