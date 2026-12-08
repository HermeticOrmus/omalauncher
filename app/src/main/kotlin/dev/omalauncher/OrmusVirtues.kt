package dev.omalauncher

import android.util.Log
import dev.omalauncher.widgets.Cell
import java.io.File

/**
 * Omalauncher Ormus: home's spaces went from the workboards (now, raven, ormus, alqvimia, clients, mercury, more) to the
 * nine of [Ormus.SPACES] (now, knowledge, happiness, continence, perseverance, justice, generosity, truth, good). A home
 * laid out under the workboards is moved over once, at the first start of a build with the nine ([start], from the
 * widget engine): every tile stays on home and keeps its size and its page mates. A phone from before the workboards
 * (now, money, work, mind, world) is read with the workboards' numbering too: their move is gone from this build, and
 * his phone had it (its marker, .workboards-2, was on the phone). Pure but for the marker: [plan] says where everything
 * goes; the engine moves it.
 */
object OrmusVirtues {
    /** The marker file in widgets/ once the move is done; a build that changes the spaces again takes another name. */
    const val DONE = ".virtues-1"

    /** The workboards' spaces, in their order, each a hundred pages from its first: the numbering the move reads. */
    val OLD_SPACES = listOf("now", "raven", "ormus", "alqvimia", "clients", "mercury", "more")

    /**
     * The spaces of every build before this one but now, which each of them has: the areas of life (money, work, mind,
     * world), then the workboards'. A layout.toml that names one is from such a build (HomeFile.namesOldSpaces).
     */
    val RETIRED = listOf("money", "work", "mind", "world") + OLD_SPACES.drop(1)

    /**
     * Rows of his home grid, when the engine does not know the grid yet: a page's tiles are stacked within them. A tile
     * with a cell is never moved by the engine, so on a grid with fewer rows a stacked tile could sit past the bottom;
     * his layout reaches row 10.
     */
    const val ROWS = 10

    /** Where a widget goes, by its file (Ormus, 2026-12-08: "Use this map"). */
    private val HOMES: Map<String, String> =
        mapOf(
            "now" to
                listOf(
                    "32-decisions.owl", "33-decisions-omi.owl", "35-omi-manage.owl", "12-comms.owl", "80-today.owl", "34-todo.owl",
                    "15-waiting.owl", "20-notifications.owl", "31-needs.owl",
                ),
            "knowledge" to listOf("45-imagine.owl", "40-trainer.owl", "45-kiosk.owl", "30-mercurio.owl", "market-kingdompaulo-ai-stars.owl"),
            "happiness" to listOf("10-now-playing.owl"),
            "continence" to listOf("72-usage.owl"),
            "perseverance" to listOf("10-sessions.owl", "16-projects.owl", "77-prs.owl", "11-board-ormus.owl", "13-comms-ormus.owl"),
            "justice" to listOf("75-raven.owl", "11-board-raven.owl", "13-comms-raven.owl", "11-board-clients.owl", "13-comms-clients.owl"),
            "generosity" to listOf("50-pass.owl"),
            "truth" to listOf("70-fleet.owl", "05-sun.owl", "33-omi.owl"),
            "good" to listOf("11-board-alqvimia.owl", "13-comms-alqvimia.owl"),
        ).flatMap { (space, files) -> files.map { it to space } }.toMap()

    /** Where anything [HOMES] does not name goes (an app, a folder, a face or widget of his own): by its workboard space. */
    private val BY_OLD_SPACE =
        mapOf(
            "now" to "now", "more" to "now", "raven" to "justice", "clients" to "justice", "ormus" to "perseverance",
            "alqvimia" to "good", "mercury" to "knowledge",
        )

    /**
     * A tile on home before the move: a widget's file name or an app's or folder's key, its page, its cell when it has
     * one, and whether it was put where it is on the phone. A tile he placed (and every app and folder) has the page the
     * phone saved, in the workboards' numbering. A shipped widget he never placed takes its page from its own file, and
     * the upgrade writes an unedited shipped file again with this build's `page:` before the widgets load: its page is
     * already in the nine spaces' numbering. Such a tile goes by its name ([HOMES] names every shipped widget); one the
     * map does not name is a file the upgrade did not change (an agent's own, or upstream's on page 1 or 2 in both builds).
     */
    data class Item(
        val key: String,
        val page: Int,
        val cell: Cell?,
        val widget: Boolean = true,
        val face: Boolean = false,
        val placed: Boolean = true,
    )

    data class Move(
        val key: String,
        val page: Int,
        val cell: Cell?,
    )

    private fun oldSpaceOf(page: Int) = Math.floorDiv(page - 1 + Ormus.FACE_PAGES, Ormus.SPACE_PAGES).coerceIn(0, OLD_SPACES.lastIndex)

    private fun firstPage(space: String) = Ormus.firstPage(Ormus.SPACES.indexOf(space))

    /** The space [item] goes to: its file's when [HOMES] names it, else its workboard space's. */
    fun home(item: Item): String {
        if (item.widget) HOMES[item.key]?.let { return it }
        return BY_OLD_SPACE.getValue(OLD_SPACES[oldSpaceOf(item.page)])
    }

    /**
     * The move for [items], the tiles on home under the workboards; nothing leaves home. A page's tiles that he placed
     * and that go to one space stay together, moved up so the first starts at row 0, and stack under what is on their
     * new page when they fit in [rows]; else they take the next page. A group with a tile that has no cell takes a page
     * of its own. A shipped tile he never placed has a page in the other numbering (see [Item]): it shares a group with
     * no one and follows, in its file's page order, the tiles he placed. Faces keep their order and take the pages left
     * of their space's first page: within a space, the ones he placed nearest it, those of the earlier workboard space
     * first (now's before more's, raven's before clients'), then the shipped ones he never placed.
     */
    fun plan(
        items: List<Item>,
        rows: Int = ROWS,
    ): List<Move> {
        val moves = ArrayList<Move>()
        val used = HashMap<Int, Int>() // page -> rows taken
        val last = HashMap<String, Int>() // space -> the page its tiles last went to
        val faces = HashMap<String, Int>() // space -> faces placed
        for (face in items.filter { it.face }.sortedWith(compareBy({ !it.placed }, { if (it.placed) oldSpaceOf(it.page) else 0 }, { -it.page }))) {
            val space = home(face)
            val n = faces.getOrDefault(space, 0)
            faces[space] = n + 1
            moves += Move(face.key, firstPage(space) - 1 - n, null)
        }
        val onPages = items.filter { !it.face }
        val groups =
            onPages.filter { it.placed }.groupBy { it.page }.toSortedMap().values.flatMap { page ->
                page.groupBy(::home).entries.map { it.key to it.value }
            } + onPages.filter { !it.placed }.sortedBy { it.page }.map { home(it) to listOf(it) }
        for ((space, tiles) in groups) {
            val top = tiles.mapNotNull { it.cell?.y }.minOrNull() ?: 0
            val shifted = tiles.map { it to it.cell?.let { c -> c.copy(y = c.y - top) } }
            val allCells = tiles.all { it.cell != null }
            val height = if (allCells) shifted.maxOf { (_, c) -> c!!.y + c.h } else rows
            var page = last[space] ?: firstPage(space)
            if (used.getOrDefault(page, 0) > 0 && (!allCells || used.getValue(page) + height > rows)) page += 1
            val offset = used.getOrDefault(page, 0)
            for ((item, c) in shifted) moves += Move(item.key, page, c?.copy(y = c.y + offset))
            used[page] = offset + height
            last[space] = page
        }
        return moves
    }

    /**
     * The move at a start, once per phone: [dir] is widgets/, where the marker goes, and [items] home's tiles as listed.
     * Returns the moves for the engine to make, or null when there is nothing to do. The first listing can be empty or
     * partial: without a widget in it there is nothing to move yet, and the marker waits for a start that sees them. The
     * marker goes first: a move that ran twice would read the new page numbers as the workboards'. A marker that cannot
     * be written means no move at all, not one on every start. A home with no tile placed on the phone (a first install)
     * has nothing to move: the shipped files' own pages are already the nine spaces'.
     */
    fun start(
        dir: File,
        items: List<Item>,
        rows: Int = ROWS,
    ): List<Move>? {
        val done = File(dir, DONE)
        if (done.exists() || items.none { it.widget }) return null
        if (!runCatching { done.createNewFile() }.getOrElse { Log.w("ormus", "virtues marker", it); false }) return null
        runCatching { done.writeText(Ormus.SPACES.joinToString(" ") + "\n") }.onFailure { Log.w("ormus", "virtues marker", it) }
        return if (items.any { it.placed }) plan(items, rows) else null
    }
}
