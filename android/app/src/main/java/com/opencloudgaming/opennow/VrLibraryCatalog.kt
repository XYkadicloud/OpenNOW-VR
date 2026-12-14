package com.opencloudgaming.opennow

/** Personal shelves are VR-local views. Changing the presentation keeps the underlying app page. */
internal enum class VrShelf(val page: AppPage) {
    Store(AppPage.Home),
    Library(AppPage.Library),
    Recent(AppPage.Home),
    Favorites(AppPage.Home),
    Settings(AppPage.Settings);

    val personal get() = this == Recent || this == Favorites

    companion object {
        fun forPage(page: AppPage, homeShelf: VrShelf): VrShelf = when (page) {
            AppPage.Settings -> Settings
            AppPage.Library -> Library
            else -> homeShelf.takeIf { it.personal } ?: Store
        }
    }
}

internal fun vrShelfGames(state: OpenNowUiState, shelf: VrShelf, personalSearch: String): List<GameInfo> {
    if (shelf == VrShelf.Settings) return emptyList()
    if (!shelf.personal) return spaceUiGames(state)
    val catalog = state.games.ifEmpty { state.catalogResult.games }
    val favorites = state.settings.favoriteGameIds
    val games = if (shelf == VrShelf.Recent) {
        storeStartRailGroups(
            catalog, state.libraryGames, favorites, state.queuedGameKeys, state.dismissedContinuePlaying,
        ).continuePlaying
    } else {
        // A favorite can also be recently played. Never suppress it on its dedicated shelf.
        val ids = favorites.toSet()
        (state.libraryGames + catalog).filter { it.id in ids }.distinctBy { it.id }
    }
    val terms = searchTermsFor(personalSearch)
    return if (terms.isEmpty()) games else games.filter { gameMatchesSearch(it, terms) }
}

/** A fixed two-row viewport keeps the dock within one downward move from the bottom row. */
internal class VrShelfPage(count: Int, val columns: Int, requested: Int) {
    val capacity = columns * 2
    val pageCount = ((count + capacity - 1) / capacity).coerceAtLeast(1)
    val index = requested.coerceIn(0, pageCount - 1)
    val start = index * capacity
    val size = (count - start).coerceAtMost(capacity)

    fun focusSlot(requestedSlot: Int) = requestedSlot.coerceIn(0, (size - 1).coerceAtLeast(0))
}
