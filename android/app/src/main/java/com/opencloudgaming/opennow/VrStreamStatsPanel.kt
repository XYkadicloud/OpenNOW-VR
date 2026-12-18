package com.opencloudgaming.opennow

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencloudgaming.opennow.ui.theme.OpenNowNumericStyle
import com.opencloudgaming.opennow.ui.theme.tint
import com.opencloudgaming.opennow.vr.vrStatsBounds
import com.opencloudgaming.opennow.vr.VrWindowGeometry.STATS_HEIGHT
import com.opencloudgaming.opennow.vr.VrWindowGeometry.STATS_RADIUS
import com.opencloudgaming.opennow.vr.VrWindowGeometry.STATS_WIDTH
import com.opencloudgaming.opennow.vr.VrWindowGeometry.COMPACT_STATS_WIDTH
import com.opencloudgaming.opennow.vr.VrWindowGeometry.COMPACT_STATS_HEIGHT
import com.opencloudgaming.opennow.vr.VrStreamMonitorMetrics
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val MISSING = "—"

/** Read-only texture. Only the surrounding controls can acquire focus or change visibility. */
@Composable
internal fun VrStreamStatsPanel(
    stats: StreamRuntimeStats,
    targetFps: Int,
    modifier: Modifier = Modifier,
    style: StreamStatsStyle = StreamStatsStyle.Detailed,
    monitorMetrics: VrStreamMonitorMetrics = VrStreamMonitorMetrics(),
) {
    val compact = style == StreamStatsStyle.Compact
    val context = LocalContext.current.applicationContext
    var battery by remember(context) { mutableStateOf(AndroidBatteryStatus(null, false)) }
    LaunchedEffect(context, monitorMetrics.battery) {
        if (monitorMetrics.battery) while (true) {
            battery = withContext(Dispatchers.IO) { AndroidRuntimeDiagnostics.batteryStatus(context) }
            delay(8_000L)
        }
    }
    BoxWithConstraints(
        modifier.widthIn(max = (if (compact) COMPACT_STATS_WIDTH else STATS_WIDTH).dp)
            .aspectRatio(if (compact) COMPACT_STATS_WIDTH.toFloat() / COMPACT_STATS_HEIGHT
                else STATS_WIDTH.toFloat() / STATS_HEIGHT)
            .vrStatsBounds().testTag("vr-stream-stats"),
    ) {
        // The renderer sizes the physical panel. Scale the whole texture on short screens so
        // accessibility font scaling on the phone cannot push the bottom rows out of the crop.
        val width = constraints.maxWidth
        if (width < 2) return@BoxWithConstraints
        CompositionLocalProvider(LocalDensity provides Density(width.toFloat() /
            (if (compact) COMPACT_STATS_WIDTH else STATS_WIDTH), 1f)) {
            val shape = RoundedCornerShape(STATS_RADIUS.dp)
            val gradient = Brush.verticalGradient(listOf(Color(0xFF163047), Color(0xFF0A1524)))
            if (compact) {
                val readings = buildList {
                    if (monitorMetrics.fps) add("FPS" to (stats.fps?.takeIf { it >= 0 }?.let { "$it" } ?: MISSING))
                    if (monitorMetrics.latency) add("延迟" to (stats.pingMs?.takeIf { it >= 0 }?.let { "$it ms" } ?: MISSING))
                    if (monitorMetrics.bitrate) add("码率" to (stats.bitrateKbps?.takeIf { it >= 0 }?.let(::formatRuntimeBitrate) ?: MISSING))
                    if (monitorMetrics.battery) add("电量" to (battery.percent?.let { "$it%" } ?: MISSING))
                }
                Row(
                    modifier = Modifier.fillMaxSize().background(gradient, RoundedCornerShape(18.dp))
                        .border(1.dp, VrAccent.copy(alpha = .48f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (readings.size > 2) 8.dp else 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (readings.isEmpty()) {
                        Text("未选择监控项目", Modifier.weight(1f), color = SpaceMuted,
                            fontSize = 14.sp, maxLines = 1)
                    } else readings.forEach { (label, value) ->
                        Box(Modifier.weight(1f)) {
                            CompactMetric(label, value, if (label == "电量" && battery.charging) "充电中" else null)
                        }
                    }
                }
            } else Column(
                modifier = Modifier.fillMaxSize().background(gradient, shape)
                    .border(1.dp, VrAccent.copy(alpha = .40f), shape)
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("串流信息", Modifier.weight(1f), color = VrAccent, fontWeight = FontWeight.Bold,
                        fontSize = 18.sp, lineHeight = 24.sp, maxLines = 1)
                    if (monitorMetrics.codec) Text(stats.codec?.trim()?.takeIf { it.isNotEmpty() } ?: MISSING,
                        Modifier.widthIn(max = 112.dp).background(VrAccent.copy(.12f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        color = VrAccent, style = OpenNowNumericStyle, fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (monitorMetrics.resolution) {
                    val resolution = stats.resolution?.takeIf { it.isNotBlank() }
                        ?.let(::formatRuntimeResolution)?.replace('x', '×')
                    Text(resolution ?: MISSING, color = SpaceWhite, style = OpenNowNumericStyle,
                        fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                val fps = stats.fps?.takeIf { it >= 0 }
                val ping = stats.pingMs?.takeIf { it >= 0 }
                val showFps = monitorMetrics.fps
                val showLatency = monitorMetrics.latency
                if (showFps || showLatency) Row(Modifier.fillMaxWidth()) {
                    if (showFps) Highlight("串流帧率", fps?.let { "$it FPS" }, fps?.let {
                        StreamQuality.frameRate(it.toDouble(), targetFps)
                    }, Modifier.weight(1f))
                    if (showLatency) Highlight("往返延迟", ping?.let { "$it ms" }, ping?.let(StreamQuality::latency),
                        Modifier.weight(1f))
                }
                val detailCount = listOf(monitorMetrics.bitrate, monitorMetrics.jitter,
                    monitorMetrics.packetLoss, monitorMetrics.gameFps, monitorMetrics.receivedDecodedFps,
                    monitorMetrics.decodeTime, monitorMetrics.battery).count { it }
                if (detailCount > 0) Rule()
                if (monitorMetrics.bitrate) Metric("接收码率", stats.bitrateKbps?.takeIf { it >= 0 }?.let(::formatRuntimeBitrate))
                if (monitorMetrics.jitter) Metric("网络抖动", stats.jitterMs.reading("%.1f ms"), stats.jitterMs?.let(StreamQuality::jitter))
                if (monitorMetrics.packetLoss) Metric("丢包率", stats.packetLossPct.reading("%.2f%%"), stats.packetLossPct?.let(StreamQuality::packetLoss))
                if (monitorMetrics.gameFps) Metric("游戏帧率", stats.gameFps?.takeIf { it >= 0 }?.let { "$it FPS" })
                if (monitorMetrics.receivedDecodedFps) {
                    val received = stats.receivedFps?.takeIf { it >= 0 }
                    val decoded = stats.decodedFps?.takeIf { it >= 0 }
                    Metric("接收 / 解码", if (received == null && decoded == null) null else
                        (received ?: MISSING).toString() + " / " + (decoded ?: MISSING) + " FPS")
                }
                if (monitorMetrics.decodeTime) Metric("解码耗时", stats.decodeMs.reading("%.1f ms"), stats.decodeMs?.let {
                    StreamQuality.decode(it, targetFps, fps?.toDouble())
                })
                if (monitorMetrics.battery) Metric("电量", battery.percent?.let {
                    if (battery.charging) "$it% · 充电中" else "$it%"
                })
                if (!showFps && !showLatency && detailCount == 0 && !monitorMetrics.codec && !monitorMetrics.resolution) {
                    Text("未选择监控项目", color = SpaceMuted, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun CompactMetric(label: String, value: String, detail: String? = null) {
    Column {
        Text(label, color = SpaceMuted, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(value, color = VrAccent, style = OpenNowNumericStyle,
                fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1)
            detail?.let { Text(it, color = SpaceMuted, fontSize = 12.sp, maxLines = 1) }
        }
    }
}

private fun Double?.reading(format: String) = this?.takeIf { it.isFinite() && it >= 0.0 }
    ?.let { format.format(Locale.US, it) }

@Composable
private fun Rule() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(VrAccent.copy(alpha = .24f)))
}

@Composable
private fun Highlight(label: String, value: String?, quality: StreamQualityLevel?, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = SpaceMuted, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1)
        Text(value ?: MISSING, color = quality?.tint() ?: VrAccent, style = OpenNowNumericStyle,
            fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp, maxLines = 1)
    }
}

@Composable
private fun Metric(label: String, value: String?, quality: StreamQualityLevel? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = SpaceMuted, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 1)
        Text(value ?: MISSING, color = if (value == null) SpaceMuted else quality?.tint() ?: SpaceWhite,
            style = OpenNowNumericStyle, fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp, lineHeight = 23.sp, maxLines = 1)
    }
}
