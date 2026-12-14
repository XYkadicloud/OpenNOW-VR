package com.opencloudgaming.opennow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencloudgaming.opennow.vr.VrMenuModel
import com.opencloudgaming.opennow.vr.VrSession

@Composable
internal fun VrSettingsHub(
    state: OpenNowUiState,
    viewModel: OpenNowViewModel,
    inputEnabled: Boolean,
    content: FocusRequester,
    dock: FocusRequester,
) {
    val pages = VrMenuModel.pages
    var full by rememberSaveable { mutableStateOf(state.settingsRouteTarget != null) }
    var focused by rememberSaveable { mutableIntStateOf(if (full) pages.size else 0) }
    // Account and stream shortcuts can target a specific section even while this tab is open.
    LaunchedEffect(state.settingsRouteTarget) {
        if (state.settingsRouteTarget != null) {
            focused = pages.size
            full = true
        }
    }
    LaunchedEffect(inputEnabled, full) {
        if (inputEnabled) requestFocusWithRetry(content, initialDelayMs = 0)
    }
    BackHandler(enabled = inputEnabled && full) { full = false }

    val density = LocalDensity.current
    val settingsDensity = remember(density, full) {
        Density(density.density, maxOf(density.fontScale, if (full) 1.25f else 1.33f))
    }
    CompositionLocalProvider(LocalDensity provides settingsDensity) {
        if (full) {
            Box(Modifier.fillMaxSize().focusRequester(content).focusGroup()) {
                SettingsScreen(
                    state = state, viewModel = viewModel, tvProfile = state.androidTvProfile,
                    searchRequested = false, searchQuery = "", backRequestToken = 0,
                    onSearchQueryChange = {}, onDetailRouteChange = {}, spacePresentation = true,
                )
            }
        } else {
            VrSettingsGrid(content, dock, focused, onFocus = { focused = it }, onFullSettings = { full = true })
        }
    }
}

@Composable
private fun VrSettingsGrid(
    content: FocusRequester,
    dock: FocusRequester,
    focused: Int,
    onFocus: (Int) -> Unit,
    onFullSettings: () -> Unit,
) {
    val pages = VrMenuModel.pages
    val count = pages.size + 1
    BoxWithConstraints(Modifier.fillMaxSize().testTag("vr-settings-hub"), contentAlignment = Alignment.Center) {
        val gap = 12.dp
        val density = LocalDensity.current
        // Space for five characters, the icon, and the gaps between adjacent controls.
        val minWidth = with(density) { 18.sp.toDp() * 5 + 64.dp }
        val columns = (maxWidth / minWidth).toInt().coerceIn(1, 3)
        val rows = (count + columns - 1) / columns
        val header = with(density) { 30.sp.toDp() } + gap
        val height = ((maxHeight - header) / rows - gap).coerceIn(56.dp, 96.dp)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(gap / 2),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("VR 设置", color = VrAccent, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                Text(pages.getOrNull(focused)?.subtitle ?: "账号、串流和应用偏好",
                    color = SpaceWhite, fontSize = 16.sp, lineHeight = 22.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            repeat(rows) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (column in 0 until columns) {
                        val index = row * columns + column
                        if (index >= count) {
                            Spacer(Modifier.weight(1f))
                            continue
                        }
                        val page = pages.getOrNull(index)
                        val (label, icon) = when (page?.id) {
                            "display" -> "画面与亮度" to Icons.Outlined.Tv
                            "view" -> "视角与头追" to Icons.Outlined.CenterFocusStrong
                            "input" -> "手柄操作" to Icons.Outlined.SportsEsports
                            "env" -> "背景与透视" to Icons.Outlined.Panorama
                            "quick" -> "校准与退出" to Icons.Outlined.Tune
                            else -> (page?.title ?: "完整设置") to Icons.Outlined.Settings
                        }
                        VrControl(
                            label, icon, Modifier.weight(1f).height(height)
                                .testTag("vr-settings-${page?.id ?: "full"}")
                                .then(if (focused == index) Modifier.focusRequester(content) else Modifier)
                                .onFocusChanged { if (it.isFocused) onFocus(index) }
                                .focusProperties { if (index + columns >= count) down = dock },
                            surface = true,
                        ) {
                            if (page == null) {
                                onFullSettings()
                            } else {
                                VrSession.setMenuPage(page)
                                VrSession.setMenuOpen(true)
                            }
                        }
                    }
                }
            }
        }
    }
}
