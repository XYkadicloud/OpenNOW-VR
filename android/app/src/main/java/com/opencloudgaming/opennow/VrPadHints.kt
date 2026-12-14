package com.opencloudgaming.opennow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencloudgaming.opennow.vr.vrPadLabels

/** Non-focusable hints. Only advertise actions the current page accepts. */
@Composable
internal fun VrPadHints(
    modifier: Modifier = Modifier,
    shelf: VrShelf? = null,
    confirmLabel: String = stringResource(R.string.action_ok),
    backLabel: String? = stringResource(R.string.action_back),
    navigateDown: Boolean = false,
) {
    val pad = vrPadLabels()
    val mint = Color(0xFF87EDBD)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (shelf == null) 16.dp else 24.dp)) {
        if (navigateDown) {
            VrButtonHint("↓", "选择操作", VrAccent)
        } else {
            VrButtonHint(pad.a, confirmLabel, if (pad.isPlayStation) Color(0xFF9DBFFF) else mint)
        }
        if (backLabel != null) VrButtonHint(pad.b, backLabel, Color(0xFFFF9CA6))
        if (shelf != null) {
            VrButtonHint(pad.x, stringResource(R.string.setup_play_fake_menu),
                if (pad.isPlayStation) Color(0xFFFFA6D8) else VrAccent)
            if (shelf != VrShelf.Settings) {
                VrButtonHint(pad.y, stringResource(R.string.nav_search),
                    if (pad.isPlayStation) mint else Color(0xFFFFDA86))
            }
        }
    }
}

@Composable
private fun VrButtonHint(button: String, label: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
            Text(button, color = SpaceInk, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = SpaceWhite, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 1)
    }
}

@Composable
internal fun VrKeyboardHints(submitLabel: String, modifier: Modifier = Modifier) {
    val pad = vrPadLabels()
    Text(
        "${pad.a} 输入   ${pad.x} 删除   ${pad.y} 大小写\n${pad.b} 收起    ${pad.start} $submitLabel",
        color = VrAccent, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium,
        modifier = modifier,
    )
}
