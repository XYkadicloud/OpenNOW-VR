package com.opencloudgaming.opennow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
        BoxWithConstraints(Modifier.fillMaxSize().lockedFocusGroup().testTag("vr-game-details")) {
            val compact = maxHeight < 360.dp || maxWidth < 708.dp
            val short = maxHeight < 300.dp
            SpaceSceneBackdrop(gameTvBannerImageUrl(LocalContext.current, game))
            Column(
                Modifier.fillMaxSize().background(SpaceInk.copy(.56f))
                    .padding(horizontal = 22.dp, vertical = if (short) 6.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SpaceBackButton(onClick = viewModel::clearSelectedGame)
                    VrControl("2D", Icons.Outlined.Smartphone, surface = true) { VrSession.setEnabled(false) }
                }
                Row(
                    Modifier.fillMaxWidth().weight(1f).padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    UrlImage(
                        catalogCardImageUrl(game, tvProfile = true, requestWidth = 512),
                        modifier = Modifier.widthIn(max = if (compact) 134.dp else 180.dp)
                            .aspectRatio(628f / 888f).clip(RoundedCornerShape(14.dp)),
                        fallbackUrl = game.tvBannerUrl ?: game.screenshotUrl,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 8.dp)) {
                        // The full maintenance notice is shown by the shared launch gate. A single
                        // status line here keeps actions reachable with long titles on short screens.
                        val subtitle = when (game.availability(defaultVariant)) {
                            GameAvailability.Maintenance -> stringResource(R.string.game_status_maintenance_title)
                            GameAvailability.Patching -> stringResource(R.string.game_status_patching_title)
                            GameAvailability.Available -> (listOfNotNull(game.publisherName) + game.genres.take(2))
                                .filter { it.isNotBlank() }.joinToString("  ·  ")
                        }
                        if (subtitle.isNotBlank()) Text(subtitle, color = VrAccent, fontSize = 18.sp, lineHeight = 22.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(game.title, color = SpaceWhite, fontSize = if (compact) 30.sp else 36.sp,
                            lineHeight = if (compact) 35.sp else 41.sp, fontWeight = FontWeight.Bold,
                            maxLines = if (short) 1 else 2, overflow = TextOverflow.Ellipsis)
                        if (!short) Box(Modifier.weight(1f, fill = false)) {
                            gameDescriptionForDetails(game)?.let {
                                Text(it, color = SpaceWhite.copy(.92f), fontSize = 18.sp, lineHeight = 24.sp,
                                    maxLines = if (compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VrControl(
                                stringResource(if (game.requiresMembershipUpgrade()) R.string.catalog_upgrade_to_play else R.string.action_play),
                                Icons.Outlined.PlayArrow, Modifier.focusRequester(play).weight(1.25f),
                                selected = true,
                            ) { launch(GameDetailsLaunchAction.Play) }
                            VrControl(
                                stringResource(if (favorite) R.string.controller_action_unfavorite else R.string.controller_action_favorite),
                                if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                selected = favorite, iconOnly = true, surface = true,
                            ) { viewModel.updateFavorites(game.id) }
                            if (launchableGameVariants(game.variants).size > 1) {
                                VrControl(stringResource(R.string.store_selector_choose_launcher), Icons.Outlined.Storefront,
                                    Modifier.weight(1.45f), surface = true) { launch(GameDetailsLaunchAction.ChooseStore) }
                            }
                            VrControl(stringResource(R.string.common_details), Icons.Outlined.Info,
                                if (compact) Modifier else Modifier.weight(1f),
                                iconOnly = compact, surface = true) { expanded = true }
                        }
                    }
                }
            }
        }
    }
}
