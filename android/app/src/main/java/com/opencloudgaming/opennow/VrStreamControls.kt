package com.opencloudgaming.opennow

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opencloudgaming.opennow.vr.VrMenuItemId
import com.opencloudgaming.opennow.vr.VrMenuModel
import com.opencloudgaming.opennow.vr.VrSession
import com.opencloudgaming.opennow.vr.vrControlsBounds

/** Only the quick actions own focus here. Keep the phone panel out of composition until requested. */
@Composable
internal fun VrStreamControls(
    gameTitle: String,
    stats: StreamRuntimeStats,
    statsVisible: Boolean,
    onKeyboard: () -> Unit,
    onStatsToggle: () -> Unit,
    onFullControls: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = remember { FocusRequester() }
    LaunchedEffect(keyboard) { requestFocusWithRetry(keyboard, initialDelayMs = 0) }
    SpaceUiTheme(physicalControllerConnected = true) {
        val radius = 22.dp
        val shape = RoundedCornerShape(radius)
        Column(
            modifier.widthIn(max = 500.dp).fillMaxWidth()
                .vrControlsBounds(cornerRadius = radius).testTag("vr-stream-controls").lockedFocusGroup()
                .background(Color(0xFF101E30), shape).border(1.dp, VrAccent.copy(.32f), shape)
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(gameTitle, modifier = Modifier.weight(1f), color = SpaceWhite, fontSize = 21.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                VrPadHints(confirmLabel = "确认", backLabel = "继续游戏")
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${stats.fps ?: "–"} FPS    ·    ${stats.pingMs ?: "–"} ms    ·    ${formatRuntimeBitrate(stats.bitrateKbps)}",
                    modifier = Modifier.weight(1f), color = SpaceMuted, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (statsVisible) Text("返回游戏后显示右侧窗", color = VrAccent, fontSize = 16.sp, maxLines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VrControl("软键盘", Icons.Outlined.Keyboard, Modifier.weight(1f).focusRequester(keyboard),
                    surface = true, onClick = onKeyboard)
                VrControl("视角回正", Icons.Outlined.CenterFocusStrong, Modifier.weight(1f), surface = true) {
                    VrSession.recenter()
                    onResume()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VrControl(if (statsVisible) "性能统计 · 开" else "性能统计 · 关", Icons.Outlined.Speed,
                    Modifier.weight(1f), selected = statsVisible, surface = true, onClick = onStatsToggle)
                VrControl("画面与 VR 设置", Icons.Outlined.Settings, Modifier.weight(1f), surface = true) {
                    VrSession.setMenuPage(VrMenuModel.pages.first())
                    VrSession.setMenuOpen(true)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VrControl("完整串流菜单", Icons.Outlined.Tune, Modifier.weight(1f),
                    surface = true, onClick = onFullControls)
                val settings by VrSession.settings.collectAsStateWithLifecycle()
                val camera = VrMenuItemId.PASSTHROUGH
                VrControl("摄像头透视 · ${VrMenuModel.display(settings, camera)}", Icons.Outlined.Videocam,
                    Modifier.weight(1f), selected = settings.passthroughEnabled, surface = true) {
                    VrSession.updateSettings(VrMenuModel.activate(VrSession.settings.value, camera))
                }
            }
        }
    }
}
