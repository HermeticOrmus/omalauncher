package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The to-do tile (34-todo.owl) run on made-up reads of sg's todo feed: the open items, the keys a tap shows, what a key
 * sends, and that an item never leaves the tile by a tap, only when the feed drops it. Every to-do here is invented.
 */
class OrmusTodoTileTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/34-todo.owl").readText())
    private val now = 1_794_166_000.0

    private fun item(
        n: Int,
        text: String,
        waiting: Boolean = false,
        done: String = "omi-proposal todo-$n done",
        later: String = "omi-proposal todo-$n later",
    ) = """{"id": "todo-$n", "text": "$text", "sig": "aaaaaaaaaaa$n", "created_at": ${now.toLong() - 7200}, "waiting": $waiting,
        "choices": [{"n": 1, "label": "Done", "reply": "$done"}, {"n": 2, "label": "Later", "reply": "$later"}]}"""

    private val bank = item(1, "Call the bank")
    private val quote = item(2, "Send the quote")

    private fun feed(
        vararg items: String,
        count: Int = items.size,
        generatedAgo: Int = 10,
    ) = Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${now.toLong() - generatedAgo}, "errors": 0, "count": $count, "items": [${items.joinToString(",")}]}}""")

    private fun tile(f: Value) = TileHost(program, f, now = now, runWhen = true)

    /** The tile with the keys of the item that reads [text] shown, and the clock past the 0.7 s wait. */
    private fun shown(
        t: TileHost,
        text: String = "Call the bank",
    ): TileHost {
        t.clock = 10.0
        t.tap(program.root, "$text kept 2h ago")
        t.clock = 11.0
        return t
    }

    private fun TileHost.has(line: String) = line in lines(program.root)

    private fun answer(
        t: TileHost,
        r: String,
    ) = t.fire("reply", Str("""{"n": ${(t.let("mark") as Num).v.toLong()}, "r": $r, "x": 0}"""))

    @Test fun theOpenItemsInTheFeedsOrderWithTheirCountAndAge() {
        val lines = tile(feed(bank, quote)).lines(program.root)
        assertTrue("$lines", "2 to do" in lines)
        assertTrue("$lines", lines.indexOf("Call the bank") < lines.indexOf("Send the quote"))
        assertTrue("$lines", "kept 2h ago" in lines)
        assertFalse("no key until an item is tapped: $lines", "done" in lines || "later" in lines)
    }

    @Test fun anEmptyListSaysSoAndAnUnreadableOneNever() {
        assertTrue(tile(feed()).has("nothing to do"))
        for (bad in listOf("""{"ok": true, "code": 200, "out": {"generated": 1, "errors": 1, "count": null, "items": null}}""", """{"ok": false, "code": 500, "out": null}""")) {
            val t = tile(Json.parse(bad))
            assertFalse("$bad", t.has("nothing to do"))
            assertTrue("$bad ${t.lines(program.root)}", t.has("list not readable") || t.has("sg doesn't answer"))
        }
    }

    @Test fun aStaleFeedSaysItsAge() {
        assertTrue(tile(feed(bank, generatedAgo = 600)).has("as of 10m ago"))
    }

    @Test fun aTapOnAnItemShowsItsKeysWithTheLinesSgWillTypeAndSendsNothing() {
        val t = tile(feed(bank, quote))
        t.clock = 10.0
        assertTrue(t.tap(program.root, "Call the bank kept 2h ago").isEmpty())
        val lines = t.lines(program.root)
        assertTrue("$lines", "done" in lines && "later" in lines)
        assertTrue("$lines", "omi-proposal todo-1 done" in lines && "omi-proposal todo-1 later" in lines)
        assertFalse("only the tapped item has keys: $lines", "omi-proposal todo-2 done" in lines)
    }

    @Test fun doneAndLaterSendTheirOwnNumberWithTheSourceAndSig() {
        for ((word, n) in listOf("done" to 1, "later" to 2)) {
            val t = shown(tile(feed(bank, quote)))
            val sent = t.tap(program.root, word).single { it.startsWith("run ") }
            assertTrue(sent, sent.contains("sg projects/ormus-feeds/bin/decide -"))
            assertTrue(sent, sent.contains("""'{"src":"TODO","id":"todo-1","n":$n,"sig":"aaaaaaaaaaa1"}'"""))
            assertFalse("no text of the to-do travels: $sent", sent.contains("bank"))
        }
    }

    private fun List<String>.buzzedAndSentNothing() = any { it.startsWith("haptic") } && none { it.startsWith("run ") }

    @Test fun aKeyDoesNothingRightAfterItIsShownAndATapTooSoonStartsTheWaitAgain() {
        val t = tile(feed(bank))
        t.clock = 10.0
        t.tap(program.root, "Call the bank kept 2h ago")
        t.clock = 10.3
        assertTrue(t.tap(program.root, "done").buzzedAndSentNothing())
        t.clock = 10.8 // past the first wait, not past the one the early tap started
        assertTrue(t.tap(program.root, "done").buzzedAndSentNothing())
        t.clock = 11.6
        assertTrue(t.tap(program.root, "done").any { it.startsWith("run ") })
    }

    @Test fun theKeysWaitAgainWhenTheTileComesBackIntoView() {
        val t = tile(feed(bank))
        t.shown = Bool(true)
        shown(t)
        t.clock = 60.0
        t.shown = Bool(false)
        t.clock = 100.0
        t.shown = Bool(true)
        t.clock = 100.2
        assertTrue(t.tap(program.root, "done").buzzedAndSentNothing())
        t.clock = 101.0
        assertTrue(t.tap(program.root, "done").any { it.startsWith("run ") })
    }

    @Test fun theTileRunsNoFrameClock() {
        assertFalse(program.animated)
    }

    @Test fun aReadThatMovesTheListMakesTheKeysWaitAgain() {
        val t = shown(tile(feed(bank, quote)), "Send the quote")
        t.clock = 30.0 // long after the keys were shown: only the read can start a wait now
        t.set("f", feed(quote))
        t.clock = 30.3
        assertTrue(t.tap(program.root, "done").buzzedAndSentNothing())
        t.clock = 31.1
        assertTrue(t.tap(program.root, "done").any { it.contains("todo-2") })
    }

    @Test fun oneSendAtATime() {
        val t = shown(tile(feed(bank, quote)))
        t.tap(program.root, "done")
        assertTrue(t.tap(program.root, "later").none { it.startsWith("run ") })
        assertTrue("the other item opens no keys while one is on its way", t.tap(program.root, "Send the quote kept 2h ago").isEmpty())
        assertFalse(t.has("omi-proposal todo-2 done"))
    }

    @Test fun aSentItemStaysDimmedAndWaitingWithNoKeys() {
        val t = shown(tile(feed(bank, quote)))
        t.tap(program.root, "done")
        answer(t, """{"ok": true, "r": "sent"}""")
        assertTrue("it reads the feed again: ${t.actions}", t.actions.any { it.startsWith("refresh") })
        val lines = t.lines(program.root)
        assertTrue("it stays until sg's list drops it: $lines", "Call the bank" in lines && "2 to do" in lines)
        assertTrue("$lines", "sent: waiting for omi-orch" in lines)
        assertFalse("$lines", "done" in lines)
        t.tap(program.root, "Call the bank sent: waiting for omi-orch")
        assertFalse(t.has("done"))
    }

    @Test fun anItemTheFeedMarksWaitingHasNoKeys() {
        val t = tile(feed(item(1, "Call the bank", waiting = true)))
        t.clock = 10.0
        t.tap(program.root, "Call the bank sent: waiting for omi-orch")
        assertFalse(t.has("done"))
    }

    @Test fun anItemLeavesWhenTheFeedDropsIt() {
        val t = tile(feed(bank, quote))
        t.set("f", feed(quote))
        assertFalse(t.has("Call the bank"))
        assertTrue(t.has("1 to do"))
    }

    @Test fun aRefusalIsSaidAndTheItemKeepsItsKeys() {
        val t = shown(tile(feed(bank)))
        t.tap(program.root, "done")
        answer(t, """{"ok": false, "r": "refused", "why": "no agent in the terminal"}""")
        assertTrue("${t.lines(program.root)}", t.has("not sent: no agent in the terminal"))
        assertEquals("red", t.colorOfText(program.root, "not sent: no agent in the terminal"))
        assertFalse(t.has("sent: waiting for omi-orch"))
        shown(t)
        assertTrue(t.tap(program.root, "done").any { it.startsWith("run ") })
    }

    @Test fun aDroppedSshIsNeverReadAsSent() {
        val t = shown(tile(feed(bank)))
        t.tap(program.root, "done")
        answer(t, "null")
        assertTrue(t.has("no answer: sg may have it, look again"))
        assertFalse(t.has("sent: waiting for omi-orch"))
    }

    @Test fun anotherSendsLateAnswerChangesNothing() {
        val t = shown(tile(feed(bank)))
        t.tap(program.root, "done")
        t.fire("reply", Str("""{"n": ${(t.let("mark") as Num).v.toLong() + 1}, "r": {"ok": true, "r": "sent"}, "x": 0}"""))
        assertFalse(t.has("sent: waiting for omi-orch"))
        assertTrue(t.has("sending…"))
    }

    @Test fun aReplyThatIsNotTheItemsOwnLineGetsNoKey() {
        val t = tile(feed(item(1, "Call the bank", done = "rm everything", later = "omi-proposal todo-2 later")))
        shown(t)
        val lines = t.lines(program.root)
        assertFalse("$lines", "done" in lines || "later" in lines || "rm everything" in lines)
    }

    @Test fun theItemsPastTheShownOnesAreCounted() {
        val t = tile(feed(bank, quote, count = 53))
        assertTrue("${t.lines(program.root)}", t.has("53 to do") && t.has("51 more after these"))
    }
}
