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
) {
    val compact = style == StreamStatsStyle.Compact
    val context = LocalContext.current.applicationContext
    var battery by remember(context) { mutableStateOf(AndroidBatteryStatus(null, false)) }
    LaunchedEffect(context, compact) {
        if (compact) while (true) {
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
                Row(
                    modifier = Modifier.fillMaxSize().background(gradient, RoundedCornerShape(18.dp))
                        .border(1.dp, VrAccent.copy(alpha = .48f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { CompactMetric("FPS", stats.fps?.let { "$it" } ?: MISSING) }
                    Box(Modifier.weight(1f)) { CompactMetric("延迟", stats.pingMs?.let { "$it ms" } ?: MISSING) }
                    Box(Modifier.weight(1f)) { CompactMetric("码率", stats.bitrateKbps?.let(::formatRuntimeBitrate) ?: MISSING) }
                    Box(Modifier.weight(1f)) {
                        CompactMetric("电量", battery.percent?.let { "$it%" } ?: MISSING,
                            if (battery.charging) "充电中" else null)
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
                    Text(stats.codec?.trim()?.takeIf { it.isNotEmpty() } ?: MISSING,
                        Modifier.widthIn(max = 112.dp).background(VrAccent.copy(.12f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        color = VrAccent, style = OpenNowNumericStyle, fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val resolution = stats.resolution?.takeIf { it.isNotBlank() }
                    ?.let(::formatRuntimeResolution)?.replace('x', '×')
                Text(resolution ?: MISSING, color = SpaceWhite, style = OpenNowNumericStyle,
                    fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                val fps = stats.fps?.takeIf { it >= 0 }
                val ping = stats.pingMs?.takeIf { it >= 0 }
                Row(Modifier.fillMaxWidth()) {
                    Highlight("串流帧率", fps?.let { "$it FPS" }, fps?.let {
                        StreamQuality.frameRate(it.toDouble(), targetFps)
                    }, Modifier.weight(1f))
                    Highlight("往返延迟", ping?.let { "$it ms" }, ping?.let(StreamQuality::latency),
                        Modifier.weight(1f))
                }
                Rule()
                Metric("接收码率", stats.bitrateKbps?.takeIf { it >= 0 }?.let(::formatRuntimeBitrate))
                Metric("网络抖动", stats.jitterMs.reading("%.1f ms"), stats.jitterMs?.let(StreamQuality::jitter))
                Metric("丢包率", stats.packetLossPct.reading("%.2f%%"), stats.packetLossPct?.let(StreamQuality::packetLoss))
                Rule()
                Metric("游戏帧率", stats.gameFps?.takeIf { it >= 0 }?.let { "$it FPS" })
                val received = stats.receivedFps?.takeIf { it >= 0 }
                val decoded = stats.decodedFps?.takeIf { it >= 0 }
                Metric("接收 / 解码", if (received == null && decoded == null) null else
                    "${received ?: MISSING} / ${decoded ?: MISSING} FPS")
                Metric("解码耗时", stats.decodeMs.reading("%.1f ms"), stats.decodeMs?.let {
                    StreamQuality.decode(it, targetFps, fps?.toDouble())
                })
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
