package com.opencloudgaming.opennow.vr

import java.util.Locale

/** Every adjustable/actionable row of the in-VR settings panel (gamepad-driven only). */
enum class VrMenuItemId {
    // 画面
    SCREEN_SCALE,
    SCREEN_DISTANCE,
    BRIGHTNESS,
    CURVATURE,
    VERTICAL_OFFSET,
    IPD_SCALE,
    EYE_WINDOW_SPACING,
    SCREEN_FILL_MODE,
    ZOOM_SCALE,
    HORIZONTAL_MIRROR,
    VERTICAL_FLIP,
    // 观看
    VIEWER_MODE,
    HEAD_TRACKING,
    HEAD_SENSITIVITY,
    CENTER_ALIGN_LINE,
    RECENTER,
    // 操作
    GAMEPAD_DEAD_ZONE,
    MENU_REPEAT,
    SHOW_STATUS,
    // 性能面板
    STREAM_MONITOR_DISPLAY,
    STREAM_MONITOR_POSITION,
    STREAM_MONITOR_OFFSET_X,
    STREAM_MONITOR_OFFSET_Y,
    STREAM_MONITOR_DEPTH_OFFSET,
    STREAM_MONITOR_SCALE,
    STREAM_MONITOR_METRIC_FPS,
    STREAM_MONITOR_METRIC_LATENCY,
    STREAM_MONITOR_METRIC_BITRATE,
    STREAM_MONITOR_METRIC_BATTERY,
    STREAM_MONITOR_METRIC_RESOLUTION,
    STREAM_MONITOR_METRIC_CODEC,
    STREAM_MONITOR_METRIC_JITTER,
    STREAM_MONITOR_METRIC_PACKET_LOSS,
    STREAM_MONITOR_METRIC_GAME_FPS,
    STREAM_MONITOR_METRIC_RECEIVED_DECODED_FPS,
    STREAM_MONITOR_METRIC_DECODE_TIME,
    // 环境
    BACKGROUND,
    BACKGROUND_BRIGHTNESS,
    PASSTHROUGH,
    PASSTHROUGH_FACING,
    PASSTHROUGH_OPACITY,
    PASSTHROUGH_WINDOW,
    PASSTHROUGH_ASPECT,
    PASSTHROUGH_MODE,
    PASSTHROUGH_RESOLUTION,
    PASSTHROUGH_FPS,
    PASSTHROUGH_ROTATION,
    PASSTHROUGH_MIRROR,
    PASSTHROUGH_HEAD_LOCKED,
    // 快捷
    STREAM_CONTROLS,
    SCAN_QR,
    RESET_DEFAULTS,
    EXIT_VR,
}

enum class VrMenuItemKind { RANGE, TOGGLE, ENUM, ACTION }

data class VrMenuItem(
    val id: VrMenuItemId,
    val label: String,
    val kind: VrMenuItemKind,
    val min: Float = 0f,
    val max: Float = 0f,
    val step: Float = 0f,
)

/** One second-level page (category chip) of the in-VR settings panel. */
data class VrMenuPage(
    val id: String,
    val title: String,
    val subtitle: String,
)

/** Outcome of pressing A on a row: the new settings and whether value-editing is now armed. */
data class VrConfirmResult(val settings: VrSettings, val editing: Boolean)

object VrMenuModel {
    private data class MonitorMetric(
        val read: (VrStreamMonitorMetrics) -> Boolean,
        val write: (VrStreamMonitorMetrics, Boolean) -> VrStreamMonitorMetrics,
    )

    private val monitorMetrics = mapOf(
        VrMenuItemId.STREAM_MONITOR_METRIC_FPS to MonitorMetric({ it.fps }, { m, v -> m.copy(fps = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_LATENCY to MonitorMetric({ it.latency }, { m, v -> m.copy(latency = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_BITRATE to MonitorMetric({ it.bitrate }, { m, v -> m.copy(bitrate = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_BATTERY to MonitorMetric({ it.battery }, { m, v -> m.copy(battery = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_RESOLUTION to MonitorMetric({ it.resolution }, { m, v -> m.copy(resolution = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_CODEC to MonitorMetric({ it.codec }, { m, v -> m.copy(codec = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_JITTER to MonitorMetric({ it.jitter }, { m, v -> m.copy(jitter = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_PACKET_LOSS to MonitorMetric({ it.packetLoss }, { m, v -> m.copy(packetLoss = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_GAME_FPS to MonitorMetric({ it.gameFps }, { m, v -> m.copy(gameFps = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_RECEIVED_DECODED_FPS to MonitorMetric(
            { it.receivedDecodedFps }, { m, v -> m.copy(receivedDecodedFps = v) }),
        VrMenuItemId.STREAM_MONITOR_METRIC_DECODE_TIME to MonitorMetric({ it.decodeTime }, { m, v -> m.copy(decodeTime = v) }),
    )

    val pages: List<VrMenuPage> = listOf(
        VrMenuPage("display", "画面", "幕布几何、亮度与填充方式"),
        VrMenuPage("view", "观看", "视角模式、头部追踪与辅助线"),
        VrMenuPage("input", "操作", "手柄与菜单响应"),
        VrMenuPage("performance", "性能", "性能面板样式、位置与显示内容"),
        VrMenuPage("env", "环境", "360° 背景与摄像头透视"),
        VrMenuPage("quick", "快捷", "串流控制、校准、恢复默认与退出"),
    )

    /**
     * Flat list, grouped by [pages] in order. Kept flat because VrSession.selectedIndex is a
     * global index; [pageRanges] maps it back onto the second-level pages.
     */
    val items: List<VrMenuItem> = listOf(
        // 画面
        VrMenuItem(VrMenuItemId.SCREEN_SCALE, "串流窗口大小", VrMenuItemKind.RANGE,
            VrRanges.SCREEN_SCALE_MIN, VrRanges.SCREEN_SCALE_MAX, VrRanges.SCREEN_SCALE_STEP),
        VrMenuItem(VrMenuItemId.SCREEN_DISTANCE, "幕布距离", VrMenuItemKind.RANGE,
            VrRanges.DISTANCE_MIN, VrRanges.DISTANCE_MAX, VrRanges.DISTANCE_STEP),
        VrMenuItem(VrMenuItemId.BRIGHTNESS, "画面亮度", VrMenuItemKind.RANGE,
            VrRanges.BRIGHTNESS_MIN, VrRanges.BRIGHTNESS_MAX, VrRanges.BRIGHTNESS_STEP),
        VrMenuItem(VrMenuItemId.CURVATURE, "幕布曲率", VrMenuItemKind.RANGE,
            VrRanges.CURVATURE_MIN, VrRanges.CURVATURE_MAX, VrRanges.CURVATURE_STEP),
        VrMenuItem(VrMenuItemId.VERTICAL_OFFSET, "画面高低", VrMenuItemKind.RANGE,
            VrRanges.VERTICAL_OFFSET_MIN, VrRanges.VERTICAL_OFFSET_MAX, VrRanges.VERTICAL_OFFSET_STEP),
        VrMenuItem(VrMenuItemId.IPD_SCALE, "瞳距 / IPD", VrMenuItemKind.RANGE,
            VrRanges.IPD_SCALE_MIN, VrRanges.IPD_SCALE_MAX, VrRanges.IPD_SCALE_STEP),
        VrMenuItem(VrMenuItemId.EYE_WINDOW_SPACING, "左右眼窗口间距", VrMenuItemKind.RANGE,
            VrRanges.EYE_WINDOW_SPACING_MIN, VrRanges.EYE_WINDOW_SPACING_MAX,
            VrRanges.EYE_WINDOW_SPACING_STEP),
        VrMenuItem(VrMenuItemId.SCREEN_FILL_MODE, "画面填充", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.ZOOM_SCALE, "整体放大", VrMenuItemKind.RANGE,
            VrRanges.ZOOM_MIN, VrRanges.ZOOM_MAX, VrRanges.ZOOM_STEP),
        VrMenuItem(VrMenuItemId.HORIZONTAL_MIRROR, "串流左右镜像", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.VERTICAL_FLIP, "串流上下翻转", VrMenuItemKind.TOGGLE),
        // 观看
        VrMenuItem(VrMenuItemId.VIEWER_MODE, "视角模式", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.HEAD_TRACKING, "头部追踪", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.HEAD_SENSITIVITY, "追踪灵敏度", VrMenuItemKind.RANGE,
            VrRanges.HEAD_SENSITIVITY_MIN, VrRanges.HEAD_SENSITIVITY_MAX, VrRanges.HEAD_SENSITIVITY_STEP),
        VrMenuItem(VrMenuItemId.CENTER_ALIGN_LINE, "中心辅助线", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.RECENTER, "重置中心点", VrMenuItemKind.ACTION),
        // 操作
        VrMenuItem(VrMenuItemId.GAMEPAD_DEAD_ZONE, "手柄死区", VrMenuItemKind.RANGE,
            VrRanges.DEAD_ZONE_MIN, VrRanges.DEAD_ZONE_MAX, VrRanges.DEAD_ZONE_STEP),
        VrMenuItem(VrMenuItemId.MENU_REPEAT, "摇杆重复间隔", VrMenuItemKind.RANGE,
            VrRanges.REPEAT_MIN_MS.toFloat(), VrRanges.REPEAT_MAX_MS.toFloat(), VrRanges.REPEAT_STEP_MS.toFloat()),
        VrMenuItem(VrMenuItemId.SHOW_STATUS, "显示状态", VrMenuItemKind.TOGGLE),
        // 性能面板
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_DISPLAY, "性能面板显示方式", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_POSITION, "性能面板位置", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_OFFSET_X, "性能面板左右位置", VrMenuItemKind.RANGE,
            VrRanges.STREAM_MONITOR_OFFSET_MIN, VrRanges.STREAM_MONITOR_OFFSET_MAX,
            VrRanges.STREAM_MONITOR_OFFSET_STEP),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_OFFSET_Y, "性能面板上下位置", VrMenuItemKind.RANGE,
            VrRanges.STREAM_MONITOR_OFFSET_MIN, VrRanges.STREAM_MONITOR_OFFSET_MAX,
            VrRanges.STREAM_MONITOR_OFFSET_STEP),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_DEPTH_OFFSET, "性能面板深度", VrMenuItemKind.RANGE,
            VrRanges.STREAM_MONITOR_DEPTH_MIN, VrRanges.STREAM_MONITOR_DEPTH_MAX,
            VrRanges.STREAM_MONITOR_DEPTH_STEP),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_SCALE, "性能面板大小", VrMenuItemKind.RANGE,
            VrRanges.STREAM_MONITOR_SCALE_MIN, VrRanges.STREAM_MONITOR_SCALE_MAX,
            VrRanges.STREAM_MONITOR_SCALE_STEP),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_FPS, "显示帧率", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_LATENCY, "显示延迟", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_BITRATE, "显示码率", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_BATTERY, "显示电量", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_RESOLUTION, "显示分辨率", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_CODEC, "显示编码格式", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_JITTER, "显示网络抖动", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_PACKET_LOSS, "显示丢包率", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_GAME_FPS, "显示游戏帧率", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_RECEIVED_DECODED_FPS, "显示接收 / 解码帧率", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.STREAM_MONITOR_METRIC_DECODE_TIME, "显示解码耗时", VrMenuItemKind.TOGGLE),
        // 环境
        VrMenuItem(VrMenuItemId.BACKGROUND, "360° 背景图", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.BACKGROUND_BRIGHTNESS, "背景亮度", VrMenuItemKind.RANGE,
            VrRanges.BACKGROUND_BRIGHTNESS_MIN, VrRanges.BACKGROUND_BRIGHTNESS_MAX,
            VrRanges.BACKGROUND_BRIGHTNESS_STEP),
        VrMenuItem(VrMenuItemId.PASSTHROUGH, "摄像头透视", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_FACING, "透视摄像头", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_OPACITY, "透视可见度", VrMenuItemKind.RANGE,
            VrRanges.PASSTHROUGH_OPACITY_MIN, VrRanges.PASSTHROUGH_OPACITY_MAX,
            VrRanges.PASSTHROUGH_OPACITY_STEP),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_WINDOW, "透视窗口大小", VrMenuItemKind.RANGE,
            VrRanges.PASSTHROUGH_WINDOW_MIN, VrRanges.PASSTHROUGH_WINDOW_MAX,
            VrRanges.PASSTHROUGH_WINDOW_STEP),
        // Phone sensors are natively 4:3; 16:9 is a crop. Default 4:3, switchable per device.
        VrMenuItem(VrMenuItemId.PASSTHROUGH_ASPECT, "透视窗口比例", VrMenuItemKind.ENUM),
        // Layout is a SETTING, never a shortcut step: L2+R2 long-press only flips the ON/OFF
        // switch above. A cycles these three styles here and on the phone-side settings page.
        VrMenuItem(VrMenuItemId.PASSTHROUGH_MODE, "透视布局", VrMenuItemKind.ENUM),
        // Resolution / frame rate / orientation are per-device camera controls (user request).
        VrMenuItem(VrMenuItemId.PASSTHROUGH_RESOLUTION, "透视分辨率", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_FPS, "透视帧率", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_ROTATION, "透视画面旋转", VrMenuItemKind.ENUM),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_MIRROR, "透视左右镜像", VrMenuItemKind.TOGGLE),
        VrMenuItem(VrMenuItemId.PASSTHROUGH_HEAD_LOCKED, "透视窗口位置", VrMenuItemKind.TOGGLE),
        // 快捷
        VrMenuItem(VrMenuItemId.STREAM_CONTROLS, "串流控制", VrMenuItemKind.ACTION),
        VrMenuItem(VrMenuItemId.SCAN_QR, "纸盒扫码校准", VrMenuItemKind.ACTION),
        VrMenuItem(VrMenuItemId.RESET_DEFAULTS, "恢复默认", VrMenuItemKind.ACTION),
        VrMenuItem(VrMenuItemId.EXIT_VR, "退出 VR", VrMenuItemKind.ACTION),
    )

    /** Derive page slices from each section's first row so adding rows cannot shift fixed offsets. */
    private val pageStartItemIds = listOf(
        VrMenuItemId.SCREEN_SCALE,
        VrMenuItemId.VIEWER_MODE,
        VrMenuItemId.GAMEPAD_DEAD_ZONE,
        VrMenuItemId.STREAM_MONITOR_DISPLAY,
        VrMenuItemId.BACKGROUND,
        VrMenuItemId.STREAM_CONTROLS,
    )
    private val pageRanges: List<IntRange> = pageStartItemIds.mapIndexed { index, startId ->
        val start = items.indexOfFirst { it.id == startId }
        val endExclusive = pageStartItemIds.getOrNull(index + 1)?.let { nextId ->
            items.indexOfFirst { it.id == nextId }
        } ?: items.size
        require(start >= 0 && endExclusive > start) { "invalid page start $startId" }
        start until endExclusive
    }

    init {
        require(pageRanges.size == pages.size) { "page count mismatch" }
        require(pageRanges.first().first == 0 && pageRanges.last().last == items.lastIndex) {
            "page ranges must cover exactly all items"
        }
        for (i in 1 until pageRanges.size) {
            require(pageRanges[i].first == pageRanges[i - 1].last + 1) { "page ranges must be contiguous" }
        }
    }

    fun pageIndex(page: VrMenuPage): Int = pages.indexOf(page).coerceAtLeast(0)

    fun itemsFor(page: VrMenuPage): List<VrMenuItem> {
        val range = pageRanges[pageIndex(page)]
        return items.subList(range.first, range.last + 1)
    }

    fun firstIndexOf(page: VrMenuPage): Int = pageRanges[pageIndex(page)].first

    fun lastIndexOf(page: VrMenuPage): Int = pageRanges[pageIndex(page)].last

    /** Clamps a global selection index into the given page, so D-pad never jumps categories. */
    fun clampToPage(index: Int, page: VrMenuPage): Int =
        index.coerceIn(firstIndexOf(page), lastIndexOf(page))

    /** Five full-size rows between the title and controller hints on the 768 × 432 panel. */
    const val VISIBLE_ROWS = 5

    /**
     * Pure, STATELESS scroll window for the active page, expressed as ROW indices relative to
     * [itemsFor] (0-based). The window only moves down when the selected row passes its bottom
     * edge, and never past the point where the final row is visible — exactly like a normal list.
     *
     * Stateless is deliberate: there is no scroll offset to persist across page switches, VR
     * exit/re-enter or process death, and the selected row is ALWAYS drawn. It also means an
     * arbitrarily long page (20, 50, 200 rows) still works without any layout change.
     */
    fun visibleWindowFor(
        page: VrMenuPage,
        selectedIndex: Int,
        visibleRows: Int = VISIBLE_ROWS,
    ): IntRange {
        require(visibleRows > 0) { "visibleRows must be positive" }
        val count = itemsFor(page).size
        val rows = minOf(visibleRows, count)
        val selectedRow = (selectedIndex - firstIndexOf(page)).coerceIn(0, count - 1)
        val maxStart = (count - rows).coerceAtLeast(0)
        val start = (selectedRow - (rows - 1)).coerceIn(0, maxStart)
        return start until (start + rows)
    }

    fun rawValue(settings: VrSettings, id: VrMenuItemId): Float = when (id) {
        VrMenuItemId.SCREEN_SCALE -> settings.screenScale
        VrMenuItemId.SCREEN_DISTANCE -> settings.screenDistanceMeters
        VrMenuItemId.BRIGHTNESS -> settings.brightness
        VrMenuItemId.CURVATURE -> settings.curvature
        VrMenuItemId.VERTICAL_OFFSET -> settings.screenVerticalOffset
        VrMenuItemId.IPD_SCALE -> settings.ipdScale
        VrMenuItemId.EYE_WINDOW_SPACING -> settings.eyeWindowSpacing
        VrMenuItemId.STREAM_MONITOR_DISPLAY -> settings.streamMonitorDisplay.ordinal.toFloat() /
            (VrStreamMonitorDisplay.values().size - 1).toFloat()
        VrMenuItemId.STREAM_MONITOR_POSITION -> settings.streamMonitorPosition.ordinal.toFloat() /
            (VrStreamMonitorPosition.values().size - 1).toFloat()
        VrMenuItemId.STREAM_MONITOR_OFFSET_X -> settings.streamMonitorOffsetX
        VrMenuItemId.STREAM_MONITOR_OFFSET_Y -> settings.streamMonitorOffsetY
        VrMenuItemId.STREAM_MONITOR_DEPTH_OFFSET -> settings.streamMonitorDepthOffset
        VrMenuItemId.STREAM_MONITOR_SCALE -> settings.streamMonitorScale
        VrMenuItemId.SCREEN_FILL_MODE -> if (settings.screenFillMode == VrScreenFillMode.FILL) 1f else 0f
        VrMenuItemId.ZOOM_SCALE -> settings.zoomScale
        VrMenuItemId.VIEWER_MODE -> if (settings.viewerMode == VrViewerMode.CARDBOARD) 0f else 1f
        VrMenuItemId.HEAD_TRACKING -> if (settings.headTrackingEnabled) 1f else 0f
        VrMenuItemId.HEAD_SENSITIVITY -> settings.headTrackingSensitivity
        VrMenuItemId.GAMEPAD_DEAD_ZONE -> settings.gamepadDeadZone
        VrMenuItemId.MENU_REPEAT -> settings.menuRepeatMs.toFloat()
        VrMenuItemId.SHOW_STATUS -> if (settings.showStatus) 1f else 0f
        VrMenuItemId.HORIZONTAL_MIRROR -> if (settings.horizontalMirror) 1f else 0f
        VrMenuItemId.VERTICAL_FLIP -> if (settings.verticalFlip) 1f else 0f
        VrMenuItemId.CENTER_ALIGN_LINE -> if (settings.showCenterAlignmentLine) 1f else 0f
        VrMenuItemId.BACKGROUND -> if (settings.backgroundEnabled) 1f else 0f
        VrMenuItemId.BACKGROUND_BRIGHTNESS -> settings.backgroundBrightness
        VrMenuItemId.PASSTHROUGH -> if (settings.passthroughEnabled) 1f else 0f
        VrMenuItemId.PASSTHROUGH_FACING -> if (settings.passthroughCameraFacing == VrPassthroughFacing.BACK) 0f else 1f
        VrMenuItemId.PASSTHROUGH_OPACITY -> settings.passthroughOpacity
        VrMenuItemId.PASSTHROUGH_WINDOW -> settings.passthroughWindowScale
        VrMenuItemId.PASSTHROUGH_ASPECT ->
            if (settings.passthroughAspect == VrPassthroughAspect.FOUR_THREE) 0f else 1f
        VrMenuItemId.PASSTHROUGH_MODE -> when (settings.passthroughMode) {
            VrPassthroughMode.OVERLAY -> 0f
            VrPassthroughMode.CAMERA_MAIN -> 0.5f
            VrPassthroughMode.SIDE_BY_SIDE -> 1f
        }
        VrMenuItemId.PASSTHROUGH_RESOLUTION ->
            settings.passthroughResolution.ordinal.toFloat() /
                (VrPassthroughResolution.values().size - 1).toFloat()
        VrMenuItemId.PASSTHROUGH_FPS ->
            settings.passthroughFrameRate.ordinal.toFloat() /
                (VrPassthroughFrameRate.values().size - 1).toFloat()
        VrMenuItemId.PASSTHROUGH_ROTATION ->
            settings.passthroughRotation.ordinal.toFloat() /
                (VrPassthroughRotation.values().size - 1).toFloat()
        VrMenuItemId.PASSTHROUGH_MIRROR -> if (settings.passthroughMirror) 1f else 0f
        VrMenuItemId.PASSTHROUGH_HEAD_LOCKED -> if (settings.passthroughHeadLocked) 1f else 0f
        else -> if (monitorMetrics[id]?.read?.invoke(settings.streamMonitorMetrics) == true) 1f else 0f
    }

    fun display(settings: VrSettings, id: VrMenuItemId, confirm: String = "A"): String = when (id) {
        VrMenuItemId.SCREEN_SCALE -> String.format(Locale.US, "%.1f x", settings.screenScale)
        VrMenuItemId.SCREEN_DISTANCE -> String.format(Locale.US, "%.1f m", settings.screenDistanceMeters)
        VrMenuItemId.BRIGHTNESS -> String.format(Locale.US, "%.2f", settings.brightness)
        VrMenuItemId.CURVATURE -> String.format(Locale.US, "%.1f", settings.curvature)
        VrMenuItemId.VERTICAL_OFFSET -> String.format(Locale.US, "%+.1f m", settings.screenVerticalOffset)
        VrMenuItemId.IPD_SCALE -> String.format(Locale.US, "%.2f x", settings.ipdScale)
        VrMenuItemId.EYE_WINDOW_SPACING -> String.format(Locale.US, "%.2f x", settings.eyeWindowSpacing)
        VrMenuItemId.STREAM_MONITOR_DISPLAY -> when (settings.streamMonitorDisplay) {
            VrStreamMonitorDisplay.OFF -> "关闭"
            VrStreamMonitorDisplay.COMPACT -> "紧凑"
            VrStreamMonitorDisplay.DETAILED -> "详细"
        }
        VrMenuItemId.STREAM_MONITOR_POSITION -> when (settings.streamMonitorPosition) {
            VrStreamMonitorPosition.TOP -> "上方"
            VrStreamMonitorPosition.RIGHT -> "右侧"
        }
        VrMenuItemId.STREAM_MONITOR_OFFSET_X -> String.format(Locale.US, "%+.2f m", settings.streamMonitorOffsetX)
        VrMenuItemId.STREAM_MONITOR_OFFSET_Y -> String.format(Locale.US, "%+.2f m", settings.streamMonitorOffsetY)
        VrMenuItemId.STREAM_MONITOR_DEPTH_OFFSET ->
            String.format(Locale.US, "%+.2f m", settings.streamMonitorDepthOffset)
        VrMenuItemId.STREAM_MONITOR_SCALE -> String.format(Locale.US, "%.2f x", settings.streamMonitorScale)
        VrMenuItemId.STREAM_MONITOR_METRIC_FPS,
        VrMenuItemId.STREAM_MONITOR_METRIC_LATENCY,
        VrMenuItemId.STREAM_MONITOR_METRIC_BITRATE,
        VrMenuItemId.STREAM_MONITOR_METRIC_BATTERY,
        VrMenuItemId.STREAM_MONITOR_METRIC_RESOLUTION,
        VrMenuItemId.STREAM_MONITOR_METRIC_CODEC,
        VrMenuItemId.STREAM_MONITOR_METRIC_JITTER,
        VrMenuItemId.STREAM_MONITOR_METRIC_PACKET_LOSS,
        VrMenuItemId.STREAM_MONITOR_METRIC_GAME_FPS,
        VrMenuItemId.STREAM_MONITOR_METRIC_RECEIVED_DECODED_FPS,
        VrMenuItemId.STREAM_MONITOR_METRIC_DECODE_TIME -> if (rawValue(settings, id) > 0f) "开" else "关"
        VrMenuItemId.SCREEN_FILL_MODE -> if (settings.screenFillMode == VrScreenFillMode.FILL) {
            "上下填满"
        } else {
            "原始比例"
        }
        VrMenuItemId.ZOOM_SCALE -> String.format(Locale.US, "%.2f x", settings.zoomScale)
        VrMenuItemId.VIEWER_MODE -> if (settings.viewerMode == VrViewerMode.CARDBOARD) "纸盒立体" else "裸眼单屏"
        VrMenuItemId.HEAD_TRACKING -> if (settings.headTrackingEnabled) "开" else "关"
        VrMenuItemId.HEAD_SENSITIVITY -> String.format(Locale.US, "%.1f", settings.headTrackingSensitivity)
        VrMenuItemId.GAMEPAD_DEAD_ZONE -> String.format(Locale.US, "%.2f", settings.gamepadDeadZone)
        VrMenuItemId.MENU_REPEAT -> "${settings.menuRepeatMs} ms"
        VrMenuItemId.SHOW_STATUS -> if (settings.showStatus) "开" else "关"
        VrMenuItemId.HORIZONTAL_MIRROR -> if (settings.horizontalMirror) "开" else "关"
        VrMenuItemId.VERTICAL_FLIP -> if (settings.verticalFlip) "开" else "关"
        VrMenuItemId.CENTER_ALIGN_LINE -> if (settings.showCenterAlignmentLine) "开" else "关"
        VrMenuItemId.BACKGROUND -> if (settings.backgroundEnabled) "开" else "关"
        VrMenuItemId.BACKGROUND_BRIGHTNESS -> String.format(Locale.US, "%.2f", settings.backgroundBrightness)
        VrMenuItemId.PASSTHROUGH -> if (settings.passthroughEnabled) "开" else "关"
        VrMenuItemId.PASSTHROUGH_FACING -> if (settings.passthroughCameraFacing == VrPassthroughFacing.BACK) {
            "后置"
        } else {
            "前置"
        }
        VrMenuItemId.PASSTHROUGH_OPACITY -> String.format(Locale.US, "%.2f", settings.passthroughOpacity)
        VrMenuItemId.PASSTHROUGH_WINDOW -> String.format(Locale.US, "%.2f x", settings.passthroughWindowScale)
        VrMenuItemId.PASSTHROUGH_ASPECT ->
            if (settings.passthroughAspect == VrPassthroughAspect.FOUR_THREE) "4:3（原生）" else "16:9"
        VrMenuItemId.PASSTHROUGH_MODE -> when (settings.passthroughMode) {
            VrPassthroughMode.OVERLAY -> "游戏在前"
            VrPassthroughMode.CAMERA_MAIN -> "游戏小窗"
            VrPassthroughMode.SIDE_BY_SIDE -> "双窗口并排"
        }
        VrMenuItemId.PASSTHROUGH_RESOLUTION -> when (settings.passthroughResolution) {
            VrPassthroughResolution.P360 -> "360P"
            VrPassthroughResolution.P480 -> "480P"
            VrPassthroughResolution.P720 -> "720P"
            VrPassthroughResolution.P1080 -> "1080P"
        }
        VrMenuItemId.PASSTHROUGH_FPS -> when (settings.passthroughFrameRate) {
            VrPassthroughFrameRate.FPS_15 -> "15 帧"
            VrPassthroughFrameRate.FPS_30 -> "30 帧"
            VrPassthroughFrameRate.FPS_60 -> "60 帧"
        }
        VrMenuItemId.PASSTHROUGH_ROTATION -> when (settings.passthroughRotation) {
            VrPassthroughRotation.AUTO -> "自动"
            VrPassthroughRotation.R0 -> "0°"
            VrPassthroughRotation.R90 -> "90°"
            VrPassthroughRotation.R180 -> "180°"
            VrPassthroughRotation.R270 -> "270°"
        }
        VrMenuItemId.PASSTHROUGH_MIRROR -> if (settings.passthroughMirror) "开" else "关"
        VrMenuItemId.PASSTHROUGH_HEAD_LOCKED ->
            if (settings.passthroughHeadLocked) "固定在眼前" else "跟随幕布"
        VrMenuItemId.STREAM_CONTROLS -> when (VrSession.content.value) {
            VrContent.GAME -> "按 $confirm 打开"
            VrContent.GAME_UI -> "请先关闭弹窗"
            VrContent.APP -> "串流时可用"
        }
        VrMenuItemId.RECENTER, VrMenuItemId.SCAN_QR,
        VrMenuItemId.RESET_DEFAULTS, VrMenuItemId.EXIT_VR -> "按 $confirm 执行"
    }

    /**
     * Applies a relative change. `steps` is usually +/-1; +/-5 is used for the stick's vertical
     * axis. Values are always clamped by VrSettings.sanitized().
     */
    fun adjust(settings: VrSettings, id: VrMenuItemId, steps: Int): VrSettings {
        if (steps == 0) return settings
        val item = items.first { it.id == id }
        return when (item.kind) {
            VrMenuItemKind.RANGE -> {
                val next = rawValue(settings, id) + steps * item.step
                withValue(settings, id, next)
            }
            VrMenuItemKind.TOGGLE, VrMenuItemKind.ENUM -> toggle(settings, id)
            VrMenuItemKind.ACTION -> settings
        }.sanitized()
    }

    /**
     * The user's rule: numeric values may ONLY be changed after A has armed editing, and only by
     * the left stick. This pure function is the single gate, so JVM tests can lock the contract.
     */
    fun adjustIfEditing(settings: VrSettings, id: VrMenuItemId, steps: Int, editing: Boolean): VrSettings {
        if (!editing) return settings
        val item = items.first { it.id == id }
        if (item.kind != VrMenuItemKind.RANGE) return settings
        return adjust(settings, id, steps)
    }

    /**
     * The user's rule for A: on a RANGE row it arms/disarms value editing (no value change), on a
     * TOGGLE/ENUM row it flips immediately, on an ACTION row it executes. Pure and testable.
     */
    fun confirm(settings: VrSettings, id: VrMenuItemId, editing: Boolean): VrConfirmResult {
        val item = items.first { it.id == id }
        return when (item.kind) {
            VrMenuItemKind.RANGE -> VrConfirmResult(settings, !editing)
            VrMenuItemKind.TOGGLE, VrMenuItemKind.ENUM, VrMenuItemKind.ACTION ->
                VrConfirmResult(activate(settings, id), false)
        }
    }

    /** ACTION rows are executed here, never from gaze, timers or head pose. */
    fun activate(settings: VrSettings, id: VrMenuItemId): VrSettings = when (id) {
        VrMenuItemId.RESET_DEFAULTS -> VrSettings.DEFAULT
        VrMenuItemId.RECENTER -> { VrSession.recenter(); settings }
        else -> when (items.first { it.id == id }.kind) {
            VrMenuItemKind.TOGGLE, VrMenuItemKind.ENUM -> toggle(settings, id)
            VrMenuItemKind.RANGE, VrMenuItemKind.ACTION -> settings
        }
    }.sanitized()

    private fun toggle(settings: VrSettings, id: VrMenuItemId): VrSettings = when (id) {
        VrMenuItemId.STREAM_MONITOR_DISPLAY -> {
            val next = VrStreamMonitorDisplay.values()[
                (settings.streamMonitorDisplay.ordinal + 1) % VrStreamMonitorDisplay.values().size
            ]
            settings.copy(streamMonitorDisplay = next, showStreamMonitor = next != VrStreamMonitorDisplay.OFF)
        }
        VrMenuItemId.STREAM_MONITOR_POSITION -> settings.copy(
            streamMonitorPosition = if (settings.streamMonitorPosition == VrStreamMonitorPosition.TOP) {
                VrStreamMonitorPosition.RIGHT
            } else VrStreamMonitorPosition.TOP,
        )
        VrMenuItemId.VIEWER_MODE -> settings.copy(
            viewerMode = if (settings.viewerMode == VrViewerMode.CARDBOARD) {
                VrViewerMode.SIMULATION
            } else {
                VrViewerMode.CARDBOARD
            },
        )
        VrMenuItemId.SCREEN_FILL_MODE -> settings.copy(
            screenFillMode = if (settings.screenFillMode == VrScreenFillMode.FILL) {
                VrScreenFillMode.DISTORTED
            } else {
                VrScreenFillMode.FILL
            },
        )
        VrMenuItemId.HEAD_TRACKING -> settings.copy(headTrackingEnabled = !settings.headTrackingEnabled)
        VrMenuItemId.SHOW_STATUS -> settings.copy(showStatus = !settings.showStatus)
        VrMenuItemId.HORIZONTAL_MIRROR -> settings.copy(horizontalMirror = !settings.horizontalMirror)
        VrMenuItemId.VERTICAL_FLIP -> settings.copy(verticalFlip = !settings.verticalFlip)
        VrMenuItemId.CENTER_ALIGN_LINE -> settings.copy(showCenterAlignmentLine = !settings.showCenterAlignmentLine)
        VrMenuItemId.BACKGROUND -> settings.copy(backgroundEnabled = !settings.backgroundEnabled)
        VrMenuItemId.PASSTHROUGH -> settings.copy(passthroughEnabled = !settings.passthroughEnabled)
        VrMenuItemId.PASSTHROUGH_FACING -> settings.copy(
            passthroughCameraFacing = if (settings.passthroughCameraFacing == VrPassthroughFacing.BACK) {
                VrPassthroughFacing.FRONT
            } else {
                VrPassthroughFacing.BACK
            },
        )
        VrMenuItemId.PASSTHROUGH_ASPECT -> settings.copy(
            passthroughAspect = if (settings.passthroughAspect == VrPassthroughAspect.FOUR_THREE) {
                VrPassthroughAspect.SIXTEEN_NINE
            } else {
                VrPassthroughAspect.FOUR_THREE
            },
        )
        // Three styles, cycled by A here and by the phone-side button. The L2+R2 shortcut does
        // NOT cycle this — it only flips passthroughEnabled.
        VrMenuItemId.PASSTHROUGH_MODE -> settings.copy(
            passthroughMode = when (settings.passthroughMode) {
                VrPassthroughMode.OVERLAY -> VrPassthroughMode.CAMERA_MAIN
                VrPassthroughMode.CAMERA_MAIN -> VrPassthroughMode.SIDE_BY_SIDE
                VrPassthroughMode.SIDE_BY_SIDE -> VrPassthroughMode.OVERLAY
            },
        )
        // Camera controls: A cycles each ENUM, flips the extra mirror TOGGLE. These are pure
        // settings — the L2+R2 shortcut never touches them.
        VrMenuItemId.PASSTHROUGH_RESOLUTION -> settings.copy(
            passthroughResolution = VrPassthroughResolution.values()[
                (settings.passthroughResolution.ordinal + 1) % VrPassthroughResolution.values().size
            ],
        )
        VrMenuItemId.PASSTHROUGH_FPS -> settings.copy(
            passthroughFrameRate = VrPassthroughFrameRate.values()[
                (settings.passthroughFrameRate.ordinal + 1) % VrPassthroughFrameRate.values().size
            ],
        )
        VrMenuItemId.PASSTHROUGH_ROTATION -> settings.copy(
            passthroughRotation = VrPassthroughRotation.values()[
                (settings.passthroughRotation.ordinal + 1) % VrPassthroughRotation.values().size
            ],
        )
        VrMenuItemId.PASSTHROUGH_MIRROR -> settings.copy(passthroughMirror = !settings.passthroughMirror)
        VrMenuItemId.PASSTHROUGH_HEAD_LOCKED ->
            settings.copy(passthroughHeadLocked = !settings.passthroughHeadLocked)
        else -> monitorMetrics[id]?.let { metric ->
            val current = settings.streamMonitorMetrics
            settings.copy(streamMonitorMetrics = metric.write(current, !metric.read(current)))
        } ?: settings
    }

    private fun withValue(settings: VrSettings, id: VrMenuItemId, value: Float): VrSettings = when (id) {
        VrMenuItemId.SCREEN_SCALE -> settings.copy(screenScale = value)
        VrMenuItemId.SCREEN_DISTANCE -> settings.copy(screenDistanceMeters = value)
        VrMenuItemId.BRIGHTNESS -> settings.copy(brightness = value)
        VrMenuItemId.CURVATURE -> settings.copy(curvature = value)
        VrMenuItemId.VERTICAL_OFFSET -> settings.copy(screenVerticalOffset = value)
        VrMenuItemId.IPD_SCALE -> settings.copy(ipdScale = value)
        VrMenuItemId.EYE_WINDOW_SPACING -> settings.copy(eyeWindowSpacing = value)
        VrMenuItemId.STREAM_MONITOR_OFFSET_X -> settings.copy(streamMonitorOffsetX = value)
        VrMenuItemId.STREAM_MONITOR_OFFSET_Y -> settings.copy(streamMonitorOffsetY = value)
        VrMenuItemId.STREAM_MONITOR_DEPTH_OFFSET -> settings.copy(streamMonitorDepthOffset = value)
        VrMenuItemId.STREAM_MONITOR_SCALE -> settings.copy(streamMonitorScale = value)
        VrMenuItemId.ZOOM_SCALE -> settings.copy(zoomScale = value)
        VrMenuItemId.HEAD_SENSITIVITY -> settings.copy(headTrackingSensitivity = value)
        VrMenuItemId.GAMEPAD_DEAD_ZONE -> settings.copy(gamepadDeadZone = value)
        VrMenuItemId.MENU_REPEAT -> settings.copy(menuRepeatMs = value.toLong())
        VrMenuItemId.BACKGROUND_BRIGHTNESS -> settings.copy(backgroundBrightness = value)
        VrMenuItemId.PASSTHROUGH_OPACITY -> settings.copy(passthroughOpacity = value)
        VrMenuItemId.PASSTHROUGH_WINDOW -> settings.copy(passthroughWindowScale = value)
        else -> settings
    }
}
