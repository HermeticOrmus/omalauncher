package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decisions tile and its copy for one source (Ormus, 2026-12-05: "Omi actions should be in a separate widget to the
 * main wait on you widget"). Both read sg's one decisions feed: 32-decisions.owl shows every source but OMI, and
 * 33-decisions-omi.owl (the same file with four lines changed, pinned in OrmusWidgetsTest) shows OMI alone. Each says
 * only its own sources' asks, errors, digests and documents, and only the decisions tile posts sg's notices.
 */
class OrmusDecisionsSourcesTest {
    private val dir = java.io.File("../app/src/main/assets/ormus/widgets")
    private val main = Compiler.compile(java.io.File(dir, "32-decisions.owl").readText())
    private val omi = Compiler.compile(java.io.File(dir, "33-decisions-omi.owl").readText())
    private val now = 1_794_166_000.0

    private fun ask(
        src: String,
        id: String,
        question: String,
        sig: String,
    ) = """{"src": "$src", "id": "$id", "question": "$question", "recommended": null, "rank": null, "sig": "$sig", "review": false,
        "choices": [{"n": 1, "label": "Yes", "reply": "omi-proposal yes"}, {"n": 2, "label": "No", "reply": "omi-proposal no"}]}"""

    private val tms = ask("TMS", "d1", "Ship the ledger first?", "aaaaaaaaaaaa")
    private val omi1 = ask("OMI", "rec1:1", "Draft the note to the crew?", "bbbbbbbbbbbb")
    private val omi2 = ask("OMI", "rec1:2", "Put the call in the calendar?", "cccccccccccc")

    private fun feed(
        vararg asks: String,
        more: String = "",
        errors: Int = 0,
    ) = Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${(now - 10).toLong()}, "errors": $errors, "remarkable": [], "digests": []$more, "asks": [${asks.joinToString(",")}]}}""")

    /** The tile on a feed with its triggers run, one second after its ask came: a key answers at the first tap. */
    private fun tile(
        program: Program,
        f: Value,
        height: Int? = null,
    ) = TileHost(program, f, width = 360, height = height, now = now, runWhen = true).also {
        it.lines(program.root)
        it.clock = 1.0
    }

    private fun runs(taps: List<String>) = taps.filter { it.startsWith("run") }

    @Test fun eachTileShowsItsOwnSourcesAsksAndCountsOnlyThose() {
        val f = feed(omi1, tms, omi2)
        val a = tile(main, f).lines(main.root)
        assertTrue("$a", "1 waits on you" in a && "Ship the ledger first?" in a)
        assertTrue("no Omi card on the decisions tile: $a", a.none { "Draft the note" in it || "calendar" in it || it == "OMI" })
        val b = tile(omi, f).lines(omi.root)
        assertTrue("$b", "2 Omi actions" in b && "Draft the note to the crew?" in b && "1 of 2" in b && "OMI" in b)
        assertTrue("no decision of an agent on the Omi tile: $b", b.none { "ledger" in it || it == "TMS" })
        // A source that comes later, with no tile of its own, is on the decisions tile.
        val later = feed(ask("HOVER", "h1", "Send the quote?", "dddddddddddd"), omi1)
        assertTrue("${tile(main, later).lines(main.root)}", "Send the quote?" in tile(main, later).lines(main.root))
        assertTrue("${tile(omi, later).lines(omi.root)}", "Send the quote?" !in tile(omi, later).lines(omi.root) && "1 Omi action" in tile(omi, later).lines(omi.root))
    }

    @Test fun noKeyOfOneTileAnswersAnAskOfTheOther() {
        val f = feed(omi1, tms, omi2)
        val a = tile(main, f)
        val sentMain = runs(a.tapAll(main.root))
        assertTrue("$sentMain", sentMain.isNotEmpty() && sentMain.all { it.contains(""""src":"TMS"""") })
        val b = tile(omi, f)
        val sent = runs(b.tap(omi.root, "1 Yes")).single()
        assertTrue("one tap on the Omi tile answers the Omi card on screen, by its id and sig: $sent", sent.contains("""'{"src":"OMI","id":"rec1:1","n":1,"sig":"bbbbbbbbbbbb"}'""") && sent.contains("sg projects/ormus-feeds/bin/decide -"))
        val c = tile(omi, f)
        assertTrue("and no other key of it sends for another source", runs(c.tapAll(omi.root)).all { it.contains(""""src":"OMI"""") })
    }

    @Test fun withNoAskOfItsOwnEachTileSaysSoInItsOwnWords() {
        val a = tile(main, feed(omi1)).lines(main.root)
        assertTrue("$a", "decisions" in a && "nothing waits on you" in a)
        val b = tile(omi, feed(tms)).lines(omi.root)
        assertTrue("$b", "Omi actions" in b && "no action to look at" in b)
        assertTrue("nothing to answer", runs(tile(omi, feed(tms)).tapAll(omi.root)).isEmpty() && runs(tile(main, feed(omi1)).tapAll(main.root)).isEmpty())
    }

    @Test fun theOmiHeadlineIsNeverRedAndTheDecisionsHeadlineIsWhileSomethingWaits() {
        val waits = tile(main, feed(tms))
        val none = tile(main, feed())
        assertNotEquals("red while a decision waits", none.colorOfText(main.root, "decisions"), waits.colorOfText(main.root, "1 waits on you"))
        val cards = tile(omi, feed(omi1))
        val empty = tile(omi, feed())
        assertEquals("a proposal is not a question that blocks an agent", empty.colorOfText(omi.root, "Omi actions"), cards.colorOfText(omi.root, "1 Omi action"))
        assertEquals("the plain headline colour of the decisions tile", none.colorOfText(main.root, "decisions"), cards.colorOfText(omi.root, "1 Omi action"))
    }

    @Test fun eachTileSaysOnlyItsOwnSourcesErrors() {
        fun rows(
            t: Int,
            o: Int,
        ) = """, "source_errors": [{"src": "TMS", "errors": $t}, {"src": "OMI", "errors": $o}]"""
        val tmsBad = feed(tms, omi1, more = rows(3, 0), errors = 3)
        assertTrue("${tile(main, tmsBad).lines(main.root)}", "3 unreadable" in tile(main, tmsBad).lines(main.root))
        assertTrue("a bad ask in the TMS file is no error of the Omi tile: ${tile(omi, tmsBad).lines(omi.root)}", tile(omi, tmsBad).lines(omi.root).none { "unreadable" in it })
        val both = feed(tms, omi1, more = rows(3, 2), errors = 5)
        assertTrue("${tile(omi, both).lines(omi.root)}", "2 unreadable" in tile(omi, both).lines(omi.root))
        assertTrue("${tile(main, both).lines(main.root)}", "3 unreadable" in tile(main, both).lines(main.root))
        // The decisions tile counts every source that has no tile of its own.
        val third = feed(tms, more = """, "source_errors": [{"src": "TMS", "errors": 1}, {"src": "OMI", "errors": 4}, {"src": "HOVER", "errors": 2}]""", errors = 7)
        assertTrue("${tile(main, third).lines(main.root)}", "3 unreadable" in tile(main, third).lines(main.root))
    }

    @Test fun theDescriptionIsTrueOfBothTiles() {
        // The copy holds the same description line (the four-line pin): it must not say of itself that the Omi cards are elsewhere.
        for (name in listOf("32-decisions.owl", "33-decisions-omi.owl")) {
            val meta = java.io.File(dir, name).readLines().single { it.trimStart().startsWith("meta {") }
            assertFalse("$name: $meta", "are not here" in meta)
            assertTrue("$name names the tile of the Omi cards", "33-decisions-omi.owl" in meta)
        }
    }

    @Test fun aFeedWithoutTheRowsOrWithOddOnesNeverHidesAnErrorOnTheDecisionsTile() {
        // An older feed has no rows: both tiles say the whole count, as the decisions tile always did.
        val old = feed(tms, omi1, errors = 4)
        assertTrue("${tile(main, old).lines(main.root)}", "4 unreadable" in tile(main, old).lines(main.root))
        assertTrue("${tile(omi, old).lines(omi.root)}", "4 unreadable" in tile(omi, old).lines(omi.root))
        for (odd in listOf("null", "{}", "7", "\"text\"")) {
            val f = feed(tms, omi1, more = """, "source_errors": $odd""", errors = 4)
            assertTrue("$odd: ${tile(main, f).lines(main.root)}", "4 unreadable" in tile(main, f).lines(main.root))
        }
        // The decisions tile says the feed's whole count less the rows of the sources that have a tile of their own, so a
        // row that is no row, or rows that do not add up, never hide an error there (the review of c7785293 measured 0).
        for (odd in listOf("[3]", "[\"TMS\"]", "[null]", "[]", "[{\"src\": \"TMS\"}]")) {
            val f = feed(tms, omi1, more = """, "source_errors": $odd""", errors = 2)
            assertTrue("$odd: ${tile(main, f).lines(main.root)}", "2 unreadable" in tile(main, f).lines(main.root))
        }
        val rows = feed(tms, omi1, more = """, "source_errors": [null, 5, "x", {"src": "OMI"}, {"errors": 2}, {"src": "TMS", "errors": "many"}, {"src": "OMI", "errors": 1}]""", errors = 9)
        assertTrue("its own row only: ${tile(omi, rows).lines(omi.root)}", "1 unreadable" in tile(omi, rows).lines(omi.root))
        assertTrue("${tile(main, rows).lines(main.root)}", "8 unreadable" in tile(main, rows).lines(main.root) && "Ship the ledger first?" in tile(main, rows).lines(main.root))
        // Rows of the other tile's sources that say more than the whole count give none, never a count below zero.
        val over = feed(tms, omi1, more = """, "source_errors": [{"src": "OMI", "errors": 5}]""", errors = 2)
        assertTrue("${tile(main, over).lines(main.root)}", tile(main, over).lines(main.root).none { "unreadable" in it })
    }

    @Test fun onlyTheDecisionsTilePostsSgsNotices() {
        val notice = Json.parse("""{"n": 4, "kind": "rank1", "title": "TMS: decision d1 is rank 1", "text": "2 open decisions"}""")
        val a = tile(main, feed(tms, omi1))
        a.fire("alert", notice)
        assertEquals("${a.actions}", 1, a.actions.count { it.startsWith("notify ") })
        val b = tile(omi, feed(tms, omi1))
        b.fire("alert", notice)
        assertTrue("a copy never posts a notice twice: ${b.actions}", b.actions.none { it.startsWith("notify") })
    }

    @Test fun theReMarkableLineAndTheDigestLineAreOfTheTilesOwnSources() {
        val more = """, "remarkable": [{"src": "OMI", "doc": "Omi notes", "sent": null, "review": 1}, {"src": "TMS", "doc": "Replay plan", "sent": null, "review": 2}], "digests": [{"src": "OMI", "events": [{"at": ${(now - 60).toLong()}, "ok": false}]}, {"src": "TMS", "events": [{"at": ${(now - 300).toLong()}, "ok": true}]}]"""
        val f = Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${(now - 10).toLong()}, "errors": 0$more, "asks": [$tms, $omi1]}}""")
        val a = tile(main, f, height = 760).lines(main.root)
        assertTrue("$a", a.any { it.startsWith("On your reMarkable: Replay plan") } && a.none { "Omi notes" in it })
        assertTrue("the digest line is the TMS log's, not the failed one of another source: $a", a.any { Regex("last digest \\d\\d:\\d\\d · 5m ago").matches(it) } && a.none { "failed" in it })
        val b = tile(omi, f, height = 760).lines(omi.root)
        assertTrue("$b", b.any { it.startsWith("On your reMarkable: Omi notes") } && b.none { "Replay plan" in it })
        assertTrue("$b", b.any { it.startsWith("digest upload failed") })
    }

    @Test fun theOmiTileKeepsItsOwnIgnoredAndDeskMarksWhateverTheOtherSourcesDo() {
        val t = tile(omi, feed(tms, omi1, omi2)).also { it.clock = 5.0 }
        t.tap(omi.root, "ignore")
        assertEquals(1, (t.let("ignored") as Lst).items.size)
        assertTrue("${t.lines(omi.root)}", "1 Omi action" in t.lines(omi.root) && "1 ignored" in t.lines(omi.root) && "Put the call in the calendar?" in t.lines(omi.root))
        // The TMS ask leaves the feed: nothing of the Omi tile changes. The ignored Omi card leaves: its mark goes.
        t.fire("f", feed(omi1, omi2))
        assertEquals(1, (t.let("ignored") as Lst).items.size)
        t.fire("f", feed(tms, omi2))
        assertEquals(0, (t.let("ignored") as Lst).items.size)
    }

    @Test fun inItsPlaceUnderTodayNothingOfTheOmiCardIsCutAndNoKeyIsSqueezed() {
        // A 5x3 tile on Saturn (rows of about 85 dp, 412 dp wide): about 376 x 170 dp of content; and the same on a
        // 360 dp phone. The card scrolls inside it, so its children are as tall as they are.
        for ((width, height) in listOf(324 to 150.0, 376 to 170.0)) {
            for (scale in listOf(1.0, 1.3)) {
                val t = tile(omi, feed(tms, omi1, omi2))
                val model = LayoutModel(t, omi, scale)
                val tall = model.hits(width)
                assertEquals("width $width, scale $scale: a key is squeezed or moved", tall, model.hits(width, height))
                assertTrue("width $width, scale $scale: ${model.cuts}", model.cuts.isEmpty())
                assertTrue("width $width, scale $scale: ${tall.map { it.label }}", tall.map { it.label }.containsAll(listOf("1 Yes", "2 No", "next", "at my desk", "ignore")))
            }
        }
    }
}
