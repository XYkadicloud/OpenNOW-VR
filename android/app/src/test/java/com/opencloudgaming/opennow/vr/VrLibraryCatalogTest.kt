package com.opencloudgaming.opennow.vr

import com.opencloudgaming.opennow.AppPage
import com.opencloudgaming.opennow.AppSettings
import com.opencloudgaming.opennow.CatalogBrowseResult
import com.opencloudgaming.opennow.GameInfo
import com.opencloudgaming.opennow.OpenNowUiState
import com.opencloudgaming.opennow.VrShelf
import com.opencloudgaming.opennow.VrShelfPage
import com.opencloudgaming.opennow.vrShelfGames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VrLibraryCatalogTest {
    private val racing = GameInfo(id = "race", title = "Motor Race", genres = listOf("Sports"),
        lastPlayed = "2026-10-01T12:00:00Z")
    private val sailing = GameInfo(id = "sail", title = "Sailing", lastPlayed = "2026-11-01T12:00:00Z")

    @Test fun shelfTracksSharedPageAndOnlyRestoresPersonalViewsOnHome() {
        assertEquals(VrShelf.Library, VrShelf.forPage(AppPage.Library, VrShelf.Favorites))
        assertEquals(VrShelf.Settings, VrShelf.forPage(AppPage.Settings, VrShelf.Recent))
        assertEquals(VrShelf.Recent, VrShelf.forPage(AppPage.Home, VrShelf.Recent))
        assertEquals(VrShelf.Store, VrShelf.forPage(AppPage.Home, VrShelf.Settings))
    }

    @Test fun pagingClampsAfterRemovalOrColumnChange() {
        for (columns in 3..4) {
            val page = VrShelfPage(count = columns * 2 + 1, columns = columns, requested = 5)
            assertEquals(2, page.pageCount)
            assertEquals(1, page.index)
            assertEquals(columns * 2, page.start)
            assertEquals(1, page.size)
            assertEquals(0, page.focusSlot(6))

            val previous = VrShelfPage(count = columns * 2, columns = columns, requested = page.index)
            assertEquals(0, previous.index)
            assertEquals(columns * 2, previous.size)
            assertEquals(columns * 2 - 1, previous.focusSlot(7))
        }
    }

    @Test fun emptyPageHasNoCardAndKeepsDockFallbackInBounds() {
        val page = VrShelfPage(count = 0, columns = 4, requested = -1)
        assertEquals(0, page.start)
        assertEquals(0, page.size)
        assertEquals(0, page.focusSlot(-1))
    }

    @Test fun shortLandscapeUsesOneRowAndPreservesFocusThroughResize() {
        val focusedIndex = 10
        val short = VrShelfPage.forGrid(15, 716, 166, focusedIndex)
        val tall = VrShelfPage.forGrid(15, 900, 260, focusedIndex)
        assertEquals(1, short.rows)
        assertEquals(3, short.capacity)
        assertEquals(2, tall.rows)
        assertEquals(8, tall.capacity)
        for (page in listOf(short, tall)) {
            val slot = page.focusSlot(focusedIndex - page.start)
            assertEquals(focusedIndex, page.start + slot)
        }
    }

    @Test fun filteredGridBoundsTheFocusAndPageTogether() {
        val last = VrShelfPage.forGrid(5, 880, 200, focusedIndex = 20)
        assertEquals(1, last.index)
        assertEquals(1, last.size)
        assertEquals(4, last.start + last.focusSlot(20 - last.start))
        assertEquals(0, VrShelfPage.forGrid(0, 680, 165, focusedIndex = 20).size)
    }

    @Test fun expandedShelfShowsSixGamesAndRestoresTheSecondRowAfterSearch() {
        val expanded = VrShelfPage.forGrid(360, 760, 348, focusedIndex = 5)
        assertEquals(3, expanded.columns)
        assertEquals(2, expanded.rows)
        assertEquals(60, expanded.pageCount)
        assertEquals(6, expanded.size)
        for (column in 0..2) {
            assertEquals(column + 3, expanded.slotBelow(column))
            assertNull(expanded.slotBelow(column + 3))
        }
        val compact = VrShelfPage.forGrid(360, 760, 155, focusedIndex = 5)
        val selected = compact.start + compact.focusSlot(5 - compact.start)
        assertEquals(1, compact.index)
        assertEquals(5, expanded.focusSlot(selected - expanded.start))
    }

    @Test fun downVisitsTheClosestLastRowCardBeforeTheDock() {
        for (remaining in 1..5) {
            val page = VrShelfPage.forGrid(6 + remaining, 760, 348, focusedIndex = 6)
            assertEquals(6, page.start)
            assertEquals(remaining, page.size)
            for (slot in 0 until remaining) {
                if (slot < 3 && remaining > 3) {
                    assertEquals(minOf(slot + 3, remaining - 1), page.slotBelow(slot))
                } else {
                    assertNull(page.slotBelow(slot))
                }
            }
        }
    }

    @Test fun favoritesIncludeRecentlyPlayedAndPreferLibraryRecord() {
        val state = OpenNowUiState(
            games = listOf(racing.copy(title = "Old title"), sailing),
            libraryGames = listOf(racing),
            settings = AppSettings(favoriteGameIds = listOf(racing.id, sailing.id)),
        )
        assertEquals(listOf(racing, sailing), vrShelfGames(state, VrShelf.Favorites, ""))
        assertEquals(listOf(racing), vrShelfGames(state, VrShelf.Favorites, " MOTOR   sports "))
        assertTrue(vrShelfGames(state, VrShelf.Favorites, "motor sailing").isEmpty())
    }

    @Test fun recentUsesCachedCatalogAndRespectsDismissalsUntilPlayedAgain() {
        val state = OpenNowUiState(catalogResult = CatalogBrowseResult(listOf(racing, sailing)))
        assertEquals(listOf(sailing, racing), vrShelfGames(state, VrShelf.Recent, ""))
        val hidden = state.copy(dismissedContinuePlaying = mapOf(sailing.id to requireNotNull(sailing.lastPlayed)))
        assertEquals(listOf(racing), vrShelfGames(hidden, VrShelf.Recent, ""))
        val replayed = sailing.copy(lastPlayed = "2026-12-01T12:00:00Z")
        assertEquals(listOf(replayed), vrShelfGames(hidden.copy(games = listOf(replayed)), VrShelf.Recent, "sail"))
    }

    @Test fun librarySearchUsesOriginalQueryAndNeverReturnsStoreOnlyGames() {
        val state = OpenNowUiState(page = AppPage.Library, games = listOf(sailing), libraryGames = listOf(racing),
            librarySearch = "sports")
        assertEquals(listOf(racing), vrShelfGames(state, VrShelf.Library, "ignored"))
        assertTrue(vrShelfGames(state.copy(librarySearch = "sail"), VrShelf.Library, "").isEmpty())
    }
}
