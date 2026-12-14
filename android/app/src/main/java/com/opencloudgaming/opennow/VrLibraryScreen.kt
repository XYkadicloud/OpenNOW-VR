package com.opencloudgaming.opennow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opencloudgaming.opennow.vr.VrSession
import com.opencloudgaming.opennow.vr.vrDockBounds

internal val VrAccent = Color(0xFF64E3FF)
private val VrPanel = Color(0xFF132437)
private val VrBackdrop = Brush.linearGradient(listOf(Color(0xFF12293F), SpaceInk, Color(0xFF07101F)))

@Composable
internal fun VrLibraryScreen(
    state: OpenNowUiState,
    viewModel: OpenNowViewModel,
    inputEnabled: Boolean,
    showMinimizedQueue: Boolean,
    onNavigate: (AppPage) -> Unit,
    catalogControls: @Composable () -> Unit,
) {
    var homeShelf by rememberSaveable { mutableStateOf(VrShelf.Store) }
    val shelf = VrShelf.forPage(state.page, homeShelf)
    val dock = remember { FocusRequester() }
    val content = remember(shelf) { FocusRequester() }
    var dockFocused by remember { mutableStateOf(false) }
    var editing by remember(shelf) { mutableStateOf(false) }
    val shelves = rememberSaveableStateHolder()
    LaunchedEffect(inputEnabled) {
        if (inputEnabled) resetVrPageInput()
    }
    fun navigate(target: VrShelf) {
        editing = false
        homeShelf = if (target.personal) target else VrShelf.Store
        onNavigate(target.page)
    }

    BackHandler(enabled = inputEnabled) {
        when {
            shelf != VrShelf.Store -> navigate(VrShelf.Store)
            !dockFocused -> dock.requestFocus()
            else -> Unit
        }
    }
    SpaceUiTheme(physicalControllerConnected = true) {
        Column(
            Modifier.fillMaxSize().background(VrBackdrop).testTag("vr-library")
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .onPreviewKeyEvent { event ->
                    if (!inputEnabled || editing) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.ButtonX -> {
                            if (event.type == KeyEventType.KeyUp) {
                                if (dockFocused) content.requestFocus() else dock.requestFocus()
                            }
                            true
                        }
                        event.key == Key.ButtonY && shelf != VrShelf.Settings -> {
                            if (event.type == KeyEventType.KeyUp) editing = true
                            true
                        }
                        else -> false
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shelf == VrShelf.Settings) {
                    VrSettingsHub(state, viewModel, inputEnabled, content, dock)
                } else {
                    shelves.SaveableStateProvider(shelf.name) {
                        VrLibraryGrid(
                            state, viewModel, inputEnabled, shelf, showMinimizedQueue, dock, content,
                            editing = editing, onEditingChange = { editing = it },
                            onSettings = { navigate(VrShelf.Settings) }, catalogControls = catalogControls,
                        )
                    }
                }
            }
            if (!editing) Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                VrButtonHint("A", stringResource(R.string.action_ok))
                VrButtonHint("B", stringResource(R.string.action_back))
                VrButtonHint("X", stringResource(R.string.setup_play_fake_menu))
                if (shelf != VrShelf.Settings) VrButtonHint("Y", stringResource(R.string.nav_search))
            }
            Row(
                Modifier.widthIn(max = 900.dp).fillMaxWidth()
                    .then(if (inputEnabled && !editing) Modifier.vrDockBounds() else Modifier)
                    .onFocusChanged { dockFocused = it.hasFocus }.focusGroup()
                    .background(VrPanel, RoundedCornerShape(26.dp))
                    .border(1.dp, SpaceWhite.copy(.12f), RoundedCornerShape(26.dp))
                    .padding(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                VrShelf.entries.forEach { target ->
                    val (label, icon) = when (target) {
                        VrShelf.Store -> R.string.nav_store to Icons.Outlined.Explore
                        VrShelf.Library -> R.string.nav_library to Icons.Outlined.VideoLibrary
                        VrShelf.Recent -> R.string.library_sort_recent to Icons.Outlined.History
                        VrShelf.Favorites -> R.string.store_favorites to Icons.Outlined.FavoriteBorder
                        VrShelf.Settings -> R.string.nav_settings to Icons.Outlined.Settings
                    }
                    VrControl(
                        label = stringResource(label), icon = icon, selected = shelf == target,
                        modifier = Modifier.weight(if (target == VrShelf.Recent) 1.46f else 1f)
                            .focusProperties { if (!editing) up = content }
                            .then(if (shelf == target) Modifier.focusRequester(dock) else Modifier),
                        onClick = { if (shelf == target) content.requestFocus() else navigate(target) },
                    )
                }
                Box(Modifier.width(1.dp).height(22.dp).background(SpaceWhite.copy(.18f)))
                VrControl("2D", Icons.Outlined.Smartphone, Modifier.width(76.dp)) { VrSession.setEnabled(false) }
            }
        }
    }
}

/** The library, details and queue all share VrContent.APP. Drain held keys between them. */
internal fun resetVrPageInput() {
    if (VrSession.enabled.value && !VrSession.menuOpen.value) VrSession.resetInputOwner()
}

@Composable
private fun VrButtonHint(button: String, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(button, color = VrAccent, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
        Text(label, color = SpaceWhite, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 1)
    }
}

@Composable
private fun VrLibraryGrid(
    state: OpenNowUiState,
    viewModel: OpenNowViewModel,
    inputEnabled: Boolean,
    shelf: VrShelf,
    showMinimizedQueue: Boolean,
    dock: FocusRequester,
    content: FocusRequester,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    onSettings: () -> Unit,
    catalogControls: @Composable () -> Unit,
) {
    var personalQuery by rememberSaveable { mutableStateOf("") }
    val query = when (shelf) {
        VrShelf.Library -> state.librarySearch
        VrShelf.Store -> state.catalogSearch
        else -> personalQuery
    }
    fun search(text: String) {
        when (shelf) {
            VrShelf.Store -> viewModel.setCatalogSearch(text)
            VrShelf.Library -> viewModel.setLibrarySearch(text)
            else -> personalQuery = text
        }
    }
    val games = remember(
        shelf, query, IdentityKey(state.games.ifEmpty { state.catalogResult.games }), IdentityKey(state.libraryGames),
        state.settings.favoriteGameIds, state.queuedGameKeys, state.dismissedContinuePlaying, state.settings.demoMode,
        state.catalogFilterIds, state.libraryFilterIds, state.librarySortId,
    ) { vrShelfGames(state, shelf, personalQuery) }
    val loading = state.loadingGames || (shelf == VrShelf.Store && state.catalogQueryLoading)
    val field = remember { FocusRequester() }
    val profile = remember { FocusRequester() }
    var focusedIndex by rememberSaveable(query, state.catalogFilterIds, state.libraryFilterIds,
        state.catalogSortId, state.librarySortId) { mutableIntStateOf(0) }

    BackHandler(enabled = inputEnabled && (editing || query.isNotEmpty())) {
        if (editing) onEditingChange(false) else search("")
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val toolbarHeight = 48.dp
        val gap = 10.dp
        val page = VrShelfPage.forGrid(games.size, maxWidth.value.toInt(),
            (maxHeight - toolbarHeight - gap).value.toInt(), focusedIndex)
        val slot = page.focusSlot(focusedIndex - page.start)
        val hasSession = showMinimizedQueue || state.activeSession != null
        val showBrand = !editing && maxWidth >= (if (hasSession) 880.dp else 720.dp)
        fun turnPage(offset: Int) {
            val next = (page.index + offset).coerceIn(0, page.pageCount - 1)
            if (next != page.index) focusedIndex = next * page.capacity
        }
        LaunchedEffect(inputEnabled, editing, page.start, page.capacity, page.size, query) {
            if (!inputEnabled) return@LaunchedEffect
            requestFocusWithRetry(if (editing) field else content, initialDelayMs = 0)
        }
        Column(
            Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                if (!inputEnabled || editing) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.ButtonL1, Key.ButtonR1 -> {
                        if (event.type == KeyEventType.KeyUp) {
                            turnPage(if (event.key == Key.ButtonL1) -1 else 1)
                        }
                        true
                    }
                    else -> false
                }
            },
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(Modifier.fillMaxWidth().height(toolbarHeight), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (showBrand) {
                    Text("OpenNOW", fontSize = 22.sp, color = SpaceWhite, fontWeight = FontWeight.Bold)
                    Text("VR", fontSize = 22.sp, color = VrAccent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                }
                val hint = stringResource(R.string.search_games)
                if (editing) {
                    var hadFocus by remember { mutableStateOf(false) }
                    BasicTextField(
                        value = query, onValueChange = ::search, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onEditingChange(false) }),
                        textStyle = TextStyle(color = SpaceWhite, fontSize = 21.sp, lineHeight = 26.sp),
                        cursorBrush = SolidColor(VrAccent),
                        modifier = Modifier.weight(1f).testTag("vr-search-field").focusRequester(field)
                            .onFocusChanged {
                                // The in-scene keyboard closes on B by clearing focus directly.
                                if (hadFocus && !it.isFocused) onEditingChange(false)
                                hadFocus = it.isFocused
                            }
                            .border(2.dp, VrAccent, RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                        decorationBox = { input ->
                            Box {
                                if (query.isEmpty()) Text(hint, color = SpaceMuted, fontSize = 21.sp, maxLines = 1)
                                input()
                            }
                        },
                    )
                } else {
                    VrControl(query.ifBlank { hint }, Icons.Outlined.Search,
                        Modifier.weight(1f).testTag("vr-search")
                            .then(if (page.size == 0) Modifier.focusRequester(content) else Modifier), surface = true) {
                        onEditingChange(true)
                    }
                }
                if (editing) return@Row
                if (query.isNotEmpty()) {
                    VrControl(stringResource(R.string.search_clear), Icons.Outlined.Close, iconOnly = true) { search("") }
                }
                if (!shelf.personal) catalogControls()
                if (hasSession) {
                    val position = queueDisplayPosition(state).takeIf { showMinimizedQueue }
                    VrControl(
                        if (position != null) stringResource(R.string.queue_short_position, position)
                        else stringResource(if (showMinimizedQueue) R.string.store_in_queue else R.string.action_resume),
                        if (showMinimizedQueue) Icons.Outlined.HourglassEmpty else Icons.Outlined.PlayArrow,
                        Modifier.widthIn(max = 154.dp), selected = true,
                    ) {
                        if (showMinimizedQueue) viewModel.restoreStreamLaunch() else viewModel.resumeActiveSession()
                    }
                }
                if (loading) CircularProgressIndicator(Modifier.size(19.dp), color = VrAccent, strokeWidth = 2.dp)
                if (page.pageCount > 1) {
                    VrControl(stringResource(R.string.action_back), Icons.Outlined.ChevronLeft,
                        iconOnly = true, enabled = page.index > 0) { turnPage(-1) }
                    Text("${page.index + 1}/${page.pageCount}", fontSize = 17.sp, color = SpaceWhite, maxLines = 1)
                    VrControl(stringResource(R.string.action_next), Icons.Outlined.ChevronRight,
                        iconOnly = true, enabled = page.index + 1 < page.pageCount) { turnPage(1) }
                }
                TopBarProfileMenu(state, profile, null, onSettings, viewModel::openInterfaceSettings,
                    viewModel::setSpaceUiEnabled)
            }
            if (page.size == 0) {
                Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!loading) {
                        val emptyLabel = when {
                            query.isBlank() -> R.string.no_games_loaded
                            shelf == VrShelf.Library -> R.string.library_empty_search_title
                            else -> R.string.store_empty_search_title
                        }
                        Text(state.error ?: stringResource(emptyLabel), color = SpaceWhite, fontSize = 19.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        VrControl(stringResource(R.string.action_refresh), Icons.Outlined.Refresh,
                            selected = true, onClick = viewModel::refreshGames)
                    }
                }
            } else {
                repeat(page.rows) { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(page.columns) { col ->
                            val index = row * page.columns + col
                            if (index < page.size) {
                                val game = games[page.start + index]
                                key(index) {
                                    VrCover(
                                        game, favorite = game.id in state.settings.favoriteGameIds,
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                            .then(if (index == slot) Modifier.focusRequester(content) else Modifier)
                                            .onFocusChanged { if (it.isFocused) focusedIndex = page.start + index }
                                            .focusProperties { if (index + page.columns >= page.size) down = dock },
                                    ) {
                                        focusedIndex = page.start + index
                                        viewModel.selectGame(game, if (shelf == VrShelf.Recent) StorePersonalRail.ContinuePlaying else null)
                                    }
                                }
                            } else Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VrCover(game: GameInfo, favorite: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    var focused by remember { mutableStateOf(false) }
    val interaction = rememberSpaceInteraction(focused, tile = true)
    val active = focused || interaction.hovered
    val wide = (game.tvBannerUrl?.takeIf { it.isNotBlank() } ?: game.screenshotUrl)
        ?.let { optimizedNvidiaImageUrl(it, 512) }
    Box(
        modifier.then(interaction.modifier).onFocusChanged { focused = it.isFocused }
            .border(if (active) 4.dp else 1.dp, if (active) VrAccent else SpaceWhite.copy(.18f), shape)
            .clip(shape).background(VrPanel).hoverable(interaction.source)
            .clickable(interactionSource = interaction.source, indication = null, onClick = onClick),
    ) {
        UrlImage(wide, Modifier.fillMaxSize(), fallbackUrl = catalogCardImageUrl(game, tvProfile = true, requestWidth = 384))
        Box(Modifier.matchParentSize().background(
            Brush.verticalGradient(.3f to Color.Transparent, .8f to Color(0xDA040B14), 1f to Color(0xFF040B14)),
        ))
        Text(game.title, modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp),
            fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = SpaceWhite,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (favorite) {
            Icon(Icons.Filled.Favorite, stringResource(R.string.store_favorites),
                Modifier.align(Alignment.TopEnd).padding(8.dp).background(SpaceInk.copy(.8f), RoundedCornerShape(16.dp))
                    .padding(5.dp).size(22.dp), tint = VrAccent)
        }
    }
}

@Composable
internal fun VrControl(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    iconOnly: Boolean = false,
    surface: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    var focused by remember { mutableStateOf(false) }
    val interaction = rememberSpaceInteraction(focused, enabled = enabled, showFocusOutline = false)
    val active = enabled && (focused || interaction.hovered)
    val foreground = when {
        !enabled -> SpaceMuted.copy(.36f)
        active -> SpaceInk
        selected -> VrAccent
        else -> SpaceWhite
    }
    val background = when {
        active -> VrAccent
        selected -> VrAccent.copy(.14f)
        surface -> SpaceWhite.copy(.08f)
        else -> Color.Transparent
    }
    Row(
        modifier.height(48.dp).then(if (iconOnly) Modifier.width(48.dp) else Modifier)
            .then(interaction.modifier).onFocusChanged { focused = it.isFocused }
            .clip(shape).background(background).hoverable(interaction.source)
            .clickable(interactionSource = interaction.source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (iconOnly) 0.dp else 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, if (iconOnly) label else null, Modifier.size(26.dp), tint = foreground)
        if (!iconOnly) Text(label, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = foreground,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
