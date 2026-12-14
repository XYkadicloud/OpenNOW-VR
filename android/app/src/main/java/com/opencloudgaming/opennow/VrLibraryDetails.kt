package com.opencloudgaming.opennow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencloudgaming.opennow.vr.VrSession

/** Keep launch controls in view at a 320 dp scene height. The full hub retains gallery and management actions. */
@Composable
internal fun VrLibraryDetails(
    state: OpenNowUiState,
    game: GameInfo,
    viewModel: OpenNowViewModel,
    fullHub: @Composable () -> Unit,
) {
    var expanded by remember(game.id) { mutableStateOf(false) }
    LaunchedEffect(game.id, expanded) { resetVrPageInput() }
    BackHandler(enabled = expanded) { expanded = false }
    SpaceUiTheme(physicalControllerConnected = true) {
        if (expanded) {
            fullHub()
            return@SpaceUiTheme
        }
        val favorite = game.id in state.settings.favoriteGameIds
        val defaultVariant = state.settings.defaultGameVariantIds[game.id]
        val launch = rememberGameDetailsLaunchActions(
            game, defaultVariant, viewModel::play, viewModel::chooseStore,
            viewModel::playOnLocalTv, viewModel::clearSelectedGame,
        )
        val play = remember { FocusRequester() }
        LaunchedEffect(game.id) { requestFocusWithRetry(play, initialDelayMs = 0) }
        BoxWithConstraints(Modifier.fillMaxSize().background(SpaceInk).lockedFocusGroup().testTag("vr-game-details")) {
            val compact = maxHeight < 350.dp || maxWidth < 800.dp
            val hasLaunchers = launchableGameVariants(game.variants).size > 1
            val compactDetails = hasLaunchers && maxWidth < 660.dp
            val overArt = Modifier.background(SpaceInk.copy(.74f), RoundedCornerShape(22.dp))
            VrDetailsArtwork(game, Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.70f))
            Column(
                Modifier.fillMaxSize().padding(horizontal = if (compact) 26.dp else 36.dp,
                    vertical = if (maxHeight < 300.dp) 10.dp else if (compact) 16.dp else 22.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    VrControl(stringResource(R.string.space_ui_back), Icons.AutoMirrored.Outlined.ArrowBack,
                        iconOnly = true, surface = true, onClick = viewModel::clearSelectedGame)
                    VrPadHints(overArt.padding(horizontal = 14.dp, vertical = 7.dp))
                    VrControl("2D", Icons.Outlined.Smartphone, overArt.width(84.dp), surface = true) {
                        VrSession.setEnabled(false)
                    }
                }
                VrDetailsSummary(game, game.availability(defaultVariant), compact,
                    Modifier.weight(1f).fillMaxWidth(.60f))
                Row(
                    Modifier.widthIn(max = if (hasLaunchers) 620.dp else 404.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    VrControl(
                        stringResource(if (game.requiresMembershipUpgrade()) R.string.catalog_upgrade_to_play else R.string.action_play),
                        Icons.Outlined.PlayArrow, Modifier.focusRequester(play).weight(1f), selected = true,
                    ) { launch(GameDetailsLaunchAction.Play) }
                    VrControl(
                        stringResource(if (favorite) R.string.controller_action_unfavorite else R.string.controller_action_favorite),
                        if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        iconOnly = true, surface = true,
                    ) { viewModel.updateFavorites(game.id) }
                    if (hasLaunchers) {
                        VrControl(stringResource(R.string.store_selector_choose_launcher), Icons.Outlined.Storefront,
                            overArt.weight(1f), surface = true) { launch(GameDetailsLaunchAction.ChooseStore) }
                    }
                    VrControl(stringResource(R.string.common_details), Icons.Outlined.Info,
                        if (compactDetails) overArt else overArt.weight(.64f),
                        iconOnly = compactDetails, surface = true) { expanded = true }
                }
            }
        }
    }
}

@Composable
private fun VrDetailsSummary(game: GameInfo, availability: GameAvailability, compact: Boolean, modifier: Modifier) {
    val subtitle = when (availability) {
        GameAvailability.Maintenance -> stringResource(R.string.game_status_maintenance_title)
        GameAvailability.Patching -> stringResource(R.string.game_status_patching_title)
        GameAvailability.Available -> (listOfNotNull(game.publisherName) + game.genres.take(2))
            .filter { it.isNotBlank() }.joinToString("  ·  ")
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        // Reserve both control rows first. Yield description lines before truncating the title.
        val titleHeight = if (compact) 42.sp else 50.sp
        val density = LocalDensity.current
        val room = maxHeight - if (subtitle.isBlank()) 0.dp else with(density) { 22.sp.toDp() } + 8.dp
        val line = with(density) { titleHeight.toDp() }
        val titleLines = if (room >= line * 2) 2 else 1
        val descriptionLines = ((room - line * titleLines - 16.dp) / with(density) { 24.sp.toDp() })
            .toInt().coerceIn(0, 2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = VrAccent, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(game.title, color = SpaceWhite, fontSize = if (compact) 36.sp else 44.sp,
                lineHeight = titleHeight, fontWeight = FontWeight.Bold, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            if (descriptionLines > 0) gameDescriptionForDetails(game)?.let {
                Text(it, color = SpaceWhite.copy(.88f), fontSize = 18.sp, lineHeight = 24.sp,
                    maxLines = descriptionLines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun VrDetailsArtwork(game: GameInfo, modifier: Modifier) {
    val banner = gameTvBannerImageUrl(LocalContext.current, game)
    val fallback = game.screenshotUrl?.takeIf { !game.tvBannerUrl.isNullOrBlank() && it.isNotBlank() && it != game.tvBannerUrl }
        ?.let { optimizedNvidiaImageUrl(it, 1280) }
        ?: catalogCardImageUrl(game, tvProfile = true, requestWidth = 512)
    UrlImage(banner, modifier.drawWithCache {
        // Fade the edge facing the text, keeping the subject at the far side in full colour.
        val rtl = layoutDirection == LayoutDirection.Rtl
        val shade = Brush.horizontalGradient(
            0f to SpaceInk, .25f to SpaceInk.copy(.89f), .41f to SpaceInk.copy(.67f),
            .58f to SpaceInk.copy(.09f), .72f to Color.Transparent,
            startX = if (rtl) size.width else 0f, endX = if (rtl) 0f else size.width,
        )
        val lower = Brush.verticalGradient(.65f to Color.Transparent, 1f to SpaceInk.copy(.76f))
        onDrawWithContent {
            drawContent()
            drawRect(shade)
            drawRect(lower)
        }
    }, fallbackUrl = fallback)
}
