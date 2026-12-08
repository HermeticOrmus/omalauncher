package dev.omalauncher

import dev.omalauncher.OrmusVirtues.Item
import dev.omalauncher.OrmusVirtues.Move
import dev.omalauncher.widgets.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Omalauncher Ormus: the one move from the workboards to the nine spaces, on a copy of his real home (names and cells only). */
class OrmusVirtuesTest {
    private fun tile(
        key: String,
        page: Int,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        widget: Boolean = true,
    ) = Item(key, page, Cell(x, y, w, h), widget)

    /** His grid's columns. */
    private val columns = 5

    private val webapk = "app:org.chromium.webapk.a5b9048c67b71286a_v2"

    /** His home under the workboards (2026-12-08): two faces left of now's page 1, then the tile pages. */
    private val his =
        listOf(
            Item("45-imagine.owl", -1, null, face = true), Item("market-face-devbitx-app-browser.owl", 0, null, face = true),
            tile("32-decisions.owl", 1, 0, 0, 5, 9),
            tile("12-comms.owl", 2, 0, 0, 5, 4), tile("80-today.owl", 2, 0, 4, 5, 2),
            tile("35-omi-manage.owl", 3, 0, 0, 5, 9),
            tile("72-usage.owl", 4, 0, 0, 5, 4), tile("70-fleet.owl", 4, 0, 4, 5, 3), tile("05-sun.owl", 4, 0, 7, 3, 1),
            tile(webapk, 4, 3, 7, 1, 1, widget = false),
            tile("33-decisions-omi.owl", 5, 0, 1, 5, 7),
            tile("75-raven.owl", 101, 0, 0, 5, 7),
            tile("45-kiosk.owl", 501, 0, 0, 5, 4), tile("40-trainer.owl", 501, 0, 4, 5, 6),
            tile("33-omi.owl", 601, 0, 0, 5, 2), tile("34-todo.owl", 601, 0, 2, 5, 6),
        )

    /** Where each of his tiles belongs (Ormus, 2026-12-08: "Use this map"; the browser face and the app by their old space, now). */
    private val spaces =
        mapOf(
            "45-imagine.owl" to "knowledge", "market-face-devbitx-app-browser.owl" to "now",
            "32-decisions.owl" to "now", "12-comms.owl" to "now", "80-today.owl" to "now", "35-omi-manage.owl" to "now",
            "72-usage.owl" to "continence", "70-fleet.owl" to "truth", "05-sun.owl" to "truth", webapk to "now",
            "33-decisions-omi.owl" to "now", "75-raven.owl" to "justice", "45-kiosk.owl" to "knowledge", "40-trainer.owl" to "knowledge",
            "33-omi.owl" to "truth", "34-todo.owl" to "now",
        )

    private fun spaceOf(move: Move) = Ormus.SPACES[Ormus.spaceOf(move.page)]

    /** Each of [items] moves once, to its space, a face as a face, with its column and size: nothing is removed. */
    private fun assertEachLandsInItsSpace(
        items: List<Item>,
        moves: List<Move>,
    ) {
        assertEquals("every tile moves, once", items.map { it.key }.sorted(), moves.map { it.key }.sorted())
        val by = moves.associateBy { it.key }
        for (item in items) {
            val move = by.getValue(item.key)
            assertEquals(item.key, spaces.getValue(item.key), spaceOf(move))
            assertEquals("${item.key}: a face stays a face, a tile a tile", item.face, Ormus.isFacePage(move.page))
            item.cell?.let { c -> assertEquals("${item.key} keeps its column and size", listOf(c.x, c.w, c.h), move.cell!!.let { listOf(it.x, it.w, it.h) }) }
        }
    }

    /** No two of [moves] on a page overlap, and none leaves his grid. */
    private fun assertApartInTheGrid(moves: List<Move>) {
        for ((page, onPage) in moves.filter { it.cell != null }.groupBy { it.page }) {
            val cells = onPage.map { it.cell!! }
            for ((i, c) in cells.withIndex()) {
                assertTrue("page $page: ${onPage[i].key} at $c is outside the grid", c.x >= 0 && c.y >= 0 && c.right <= columns && c.bottom <= OrmusVirtues.ROWS)
                for (j in i + 1 until cells.size) assertFalse("page $page: ${onPage[i].key} over ${onPage[j].key}", c.overlaps(cells[j]))
            }
        }
    }

    @Test fun eachOfHisTilesLandsInItsSpaceWithItsSizeAndNothingIsRemoved() {
        assertEachLandsInItsSpace(his, OrmusVirtues.plan(his))
    }

    @Test fun tilesThatSharedAPageAndASpaceStillShareOneAsTheyStood() {
        val by = OrmusVirtues.plan(his).associateBy { it.key }
        val groups = his.filter { !it.face }.groupBy { it.page to spaces.getValue(it.key) }.values
        assertTrue("the fixture has groups of more than one", groups.count { it.size > 1 } >= 3)
        for (group in groups) {
            assertEquals("$group share a page", 1, group.map { by.getValue(it.key).page }.toSet().size)
            val first = group.first()
            for (item in group) {
                assertEquals("${item.key} keeps its rows from ${first.key}", item.cell!!.y - first.cell!!.y, by.getValue(item.key).cell!!.y - by.getValue(first.key).cell!!.y)
            }
        }
    }

    @Test fun noTwoTilesOnAPageOverlapAndNoneLeavesTheGrid() {
        assertApartInTheGrid(OrmusVirtues.plan(his))
    }

    /**
     * His home as the move sees it after the upgrade: the shipped files he never placed were written again with this
     * build's page: lines before the widgets loaded, so the Omi page says 4 and the to-do tile 5, in the nine spaces'
     * numbering, beside tiles he placed under the workboards' (the review of e2b12d74).
     */
    private val hisUpgraded =
        his.map {
            when (it.key) {
                "35-omi-manage.owl" -> it.copy(page = 4, placed = false)
                "34-todo.owl" -> it.copy(page = 5, placed = false)
                else -> it
            }
        }

    @Test fun aShippedTileHeNeverPlacedSharesAPageWithNoOneAndComesAfterTheOnesHePlaced() {
        val moves = OrmusVirtues.plan(hisUpgraded)
        assertEachLandsInItsSpace(hisUpgraded, moves)
        assertApartInTheGrid(moves)
        val by = moves.associateBy { it.key }
        for (loose in hisUpgraded.filter { !it.placed }) {
            val space = spaces.getValue(loose.key)
            val placed = hisUpgraded.filter { it.placed && !it.face && spaces.getValue(it.key) == space }.maxOf { by.getValue(it.key).page }
            assertTrue("${loose.key} after the tiles he placed in $space", by.getValue(loose.key).page >= placed)
        }
    }

    @Test fun eachSpacesTilesFillItsPagesFromItsFirstWithNoGap() {
        val moves = OrmusVirtues.plan(his).filter { !Ormus.isFacePage(it.page) }
        for ((space, onSpace) in moves.groupBy(::spaceOf)) {
            val pages = onSpace.map { it.page }.toSortedSet().toList()
            val first = Ormus.firstPage(Ormus.SPACES.indexOf(space))
            assertEquals(space, (first until first + pages.size).toList(), pages)
        }
    }

    @Test fun theImagineFaceIsLeftOfKnowledgesFirstPageAndTheBrowserLeftOfNows() {
        val by = OrmusVirtues.plan(his).associateBy { it.key }
        assertEquals(Ormus.firstPage(Ormus.SPACES.indexOf("knowledge")) - 1, by.getValue("45-imagine.owl").page)
        assertEquals(Ormus.firstPage(Ormus.SPACES.indexOf("now")) - 1, by.getValue("market-face-devbitx-app-browser.owl").page)
    }

    @Test fun anythingNotNamedGoesByItsWorkboardSpaceAndANamedWidgetByItsName() {
        val byOldPage =
            listOf(
                1 to "now", 0 to "now", 101 to "justice", 100 to "justice", 201 to "perseverance", 301 to "good",
                401 to "justice", 501 to "knowledge", 601 to "now", 1000 to "now",
            )
        for ((page, space) in byOldPage) {
            assertEquals("an app on page $page", space, OrmusVirtues.home(Item("app:x", page, Cell(0, 0, 1, 1), widget = false)))
            assertEquals("a widget of his own on page $page", space, OrmusVirtues.home(Item("mine.owl", page, Cell(0, 0, 5, 2))))
        }
        assertEquals("knowledge", OrmusVirtues.home(Item("45-kiosk.owl", 601, Cell(0, 0, 5, 4))))
        assertEquals("an app is never read as a widget file", "now", OrmusVirtues.home(Item("50-pass.owl", 1, Cell(0, 0, 1, 1), widget = false)))
    }

    /** now takes more's faces too: now's own stay nearest its first page, in their order, and more's go left of them. */
    @Test fun facesKeepTheirOrderAndAMergedSpacesFacesGoFurtherLeft() {
        val plan = OrmusVirtues.plan(listOf(Item("more-face.owl", 600, null, face = true), Item("near.owl", 0, null, face = true), Item("far.owl", -1, null, face = true)))
        assertEquals(setOf(Move("near.owl", 0, null), Move("far.owl", -1, null), Move("more-face.owl", -2, null)), plan.toSet())
        // A shipped face he never placed already says this build's page (the Imagine face: 100): it goes by its name, left
        // of the faces he placed in its space, whatever the other numbering would read its page as.
        val knowledge = OrmusVirtues.plan(listOf(Item("45-imagine.owl", 100, null, face = true, placed = false), Item("mercury-face.owl", 500, null, face = true)))
        assertEquals(setOf(Move("mercury-face.owl", 100, null), Move("45-imagine.owl", 99, null)), knowledge.toSet())
    }

    @Test fun aGroupThatDoesNotFitUnderThePageTakesTheNextAndATileWithNoCellAPageOfItsOwn() {
        val tiles = listOf(tile("40-trainer.owl", 1, 0, 0, 5, 6), tile("45-kiosk.owl", 501, 0, 0, 5, 6))
        assertEquals(listOf(101, 102), OrmusVirtues.plan(tiles, rows = 10).map { it.page })
        assertEquals("they fit in 12 rows: one page, the kiosk under the trainer", listOf(Move("40-trainer.owl", 101, Cell(0, 0, 5, 6)), Move("45-kiosk.owl", 101, Cell(0, 6, 5, 6))), OrmusVirtues.plan(tiles, rows = 12))
        val loose = OrmusVirtues.plan(listOf(tile("32-decisions.owl", 1, 0, 0, 5, 2), Item("loose.owl", 2, null), tile("12-comms.owl", 3, 0, 0, 5, 2)))
        assertEquals(listOf(1, 2, 3), loose.map { it.page })
        assertNull(loose[1].cell)
    }

    /** Every widget the build ships is in the map, and its own page: (its first placement on a fresh install) is in its space. */
    @Test fun everyShippedWidgetHasAHomeAndItsPageIsInThatSpace() {
        val files = File("src/main/assets/ormus/widgets").listFiles().orEmpty().filter { it.extension == "owl" && it.name != File(Ormus.KEYBAR_ASSET).name }
        assertTrue("the shipped widgets", files.size > 20)
        val pageLine = Regex("""^\s*page:\s*(-?\d+)\s*$""", RegexOption.MULTILINE)
        for (f in files) {
            val page = pageLine.find(f.readText())?.groupValues?.get(1)?.toInt() ?: error("${f.name}: no page:")
            val space = OrmusVirtues.home(Item(f.name, 1, null))
            assertEquals("${f.name} is named in the map, so its old page does not matter", space, OrmusVirtues.home(Item(f.name, 101, null)))
            assertEquals("${f.name}: page $page is in $space", space, Ormus.SPACES[Ormus.spaceOf(page)])
        }
    }

    private fun inTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("virtues").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun aFirstInstallMovesNothingAndWritesTheMarkerAndASecondStartDoesNotMoveAgain() {
        inTempDir { dir ->
            val shipped = his.filter { it.widget }.map { it.copy(placed = false) }
            assertNull("no tile placed on the phone: nothing to move", OrmusVirtues.start(dir, shipped))
            assertTrue("the marker", File(dir, OrmusVirtues.DONE).isFile)
            assertNull("a second start, with tiles placed since, moves nothing", OrmusVirtues.start(dir, his))
        }
    }

    @Test fun theMoveWaitsForAListingWithAWidgetThenRunsOnce() {
        inTempDir { dir ->
            assertNull(OrmusVirtues.start(dir, emptyList()))
            assertNull(OrmusVirtues.start(dir, his.filter { !it.widget }))
            assertFalse("no marker before a widget is listed", File(dir, OrmusVirtues.DONE).exists())
            assertEquals(OrmusVirtues.plan(his), OrmusVirtues.start(dir, his))
            assertTrue("the marker", File(dir, OrmusVirtues.DONE).isFile)
            assertNull("a second start does not move again", OrmusVirtues.start(dir, his))
        }
    }
}
