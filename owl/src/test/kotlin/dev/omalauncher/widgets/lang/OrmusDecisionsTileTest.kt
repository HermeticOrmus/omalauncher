package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decisions tile (32-decisions.owl) run on made-up reads of sg's decisions feed: which ask it shows, which keys it
 * offers and in what order, what a key sends (the ask's src, id, sig and the choice's number, nothing typed on the
 * phone), and what each answer of sg's decide tool says on the tile.
 */
class OrmusDecisionsTileTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/32-decisions.owl").readText())
    private val now = 1_794_166_000.0

    private fun ask(
        id: String,
        question: String,
        sig: String,
        recommended: Int? = null,
        review: Boolean = false,
        labels: List<String> = listOf("keep", "drop"),
        replies: List<String> = labels.map { "send $it" },
        rank: Int? = null,
    ) = """{"src": "TMS", "id": "$id", "question": "$question", "recommended": ${recommended ?: "null"}, "rank": ${rank ?: "null"}, "sig": "$sig",
        "review": $review, "choices": [${labels.mapIndexed { i, l -> """{"n": ${i + 1}, "label": "$l", "reply": "${replies[i]}"}""" }.joinToString(",")}]}"""

    private fun feed(
        vararg asks: String,
        remarkable: String = "[]",
        generated: Double = now - 10,
        errors: Int = 0,
        digests: String = "[]",
    ) = Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${generated.toLong()}, "errors": $errors, "remarkable": $remarkable, "digests": $digests, "asks": [${asks.joinToString(",")}]}}""")

    private val first = ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", recommended = 2)
    private val second = ask("d2", "Which host runs the replay?", "bbbbbbbbbbbb", labels = listOf("sg", "Sun", "Mars"))
    private val keyFirst = "TMS|d1|aaaaaaaaaaaa|2"
    private val keySecond = "TMS|d2|bbbbbbbbbbbb|0"

    /**
     * The tile on a feed, with its triggers run. [waited]: the ask on screen started its 0.7 s wait as it came (clock 0),
     * and the test starts one second later, so a key answers at the first tap; a test of the wait itself passes false.
     * [kept]: the states the launcher kept from before a restart, there before the tile first reads its feed.
     */
    private fun tile(
        f: Value,
        pick: String? = keyFirst,
        width: Int = 360,
        height: Int? = null,
        waited: Boolean = true,
        kept: Map<String, Value> = emptyMap(),
    ) = TileHost(program, f, width = width, height = height, now = now, runWhen = true).also {
        for ((name, v) in kept) it.set(name, v)
        if (pick != null) it.set("pick", Str(pick))
        it.lines(program.root)
        if (waited) it.clock = 1.0
    }

    private fun answer(
        r: String,
        n: Int = 5,
    ) = Str("""{"n": $n, "r": $r, "x": 0}""")

    @Test fun oneAskAtATimeOldestFirstWithItsSourceAndCount() {
        val t = tile(feed(first, second))
        val lines = t.lines(program.root)
        assertTrue("$lines", "2 wait on you" in lines)
        assertTrue("$lines", "TMS" in lines && "1 of 2" in lines)
        assertTrue("$lines", "Ship the ledger first?" in lines)
        assertFalse("only one ask is on screen: $lines", "Which host runs the replay?" in lines)
    }

    @Test fun theHeadlineCountsOneNoneAndMany() {
        assertTrue("${tile(feed(first)).lines(program.root)}", "1 waits on you" in tile(feed(first)).lines(program.root))
        val none = tile(feed(), pick = null).lines(program.root)
        assertTrue("$none", "decisions" in none && "nothing waits on you" in none)
    }

    @Test fun theRecommendedChoiceIsFirstAndTheOnlyAccentedKey() {
        val t = tile(feed(first))
        val lines = t.lines(program.root)
        assertTrue("$lines", lines.indexOf("2 drop") in 0 until lines.indexOf("1 keep"))
        assertNotEquals("the recommended key reads on gold, the other does not", t.colorOfText(program.root, "2 drop"), t.colorOfText(program.root, "1 keep"))
        val plain = tile(feed(second), pick = keySecond)
        assertEquals("with no recommendation the keys keep the feed's order", listOf("1 sg", "2 Sun", "3 Mars"), plain.lines(program.root).filter { it in listOf("1 sg", "2 Sun", "3 Mars") })
        assertEquals("and none is gold", 1, listOf("1 sg", "2 Sun", "3 Mars").map { plain.colorOfText(program.root, it) }.toSet().size)
    }

    @Test fun aKeySendsOnlyTheAsksNameAndTheChoicesNumberOverSsh() {
        val t = tile(feed(first))
        val sent = t.tap(program.root, "2 drop").single()
        assertTrue(sent, sent.contains("ssh -o BatchMode=yes -o ConnectTimeout=8 -o ServerAliveInterval=5 -o ServerAliveCountMax=3 sg projects/ormus-feeds/bin/decide -"))
        assertTrue("stdin is exactly {src, id, n, sig}: $sent", sent.contains("""'{"src":"TMS","id":"d1","n":2,"sig":"aaaaaaaaaaaa"}'"""))
        assertFalse("no question or label travels: $sent", sent.contains("Ship the ledger") || sent.contains("drop\""))
    }

    @Test fun theChoiceNumberIsTheFeedsNotThePlaceOnTheScreen() {
        val t = tile(feed(first))
        val sent = t.tap(program.root, "1 keep").single()
        assertTrue("the second key on screen is choice 1: $sent", sent.contains(""""n":1,"""))
    }

    @Test fun oneAnswerAtATimeAndTheKeyShowsItIsBusy() {
        val t = tile(feed(first))
        val sends = t.tapAll(program.root).filter { it.startsWith("run") }
        assertEquals("taps every key in order: the first sends, the second waits: $sends", 1, sends.size)
        assertTrue("a busy tile says it is sending: ${t.lines(program.root)}", "sending…" in t.lines(program.root))
        assertEquals(keyFirst, t.text("busy"))
    }

    @Test fun anAskTheTriggersDidNotSeeIsPickedByTheFirstTapWhichSendsNothing() {
        // A flow that missed a change leaves `cardSeen` behind the card on screen: the first tap is then the change.
        val t = tile(feed(first))
        t.set("cardSeen", Str("TMS|gone|zzzzzzzzzzzz|0|0"))
        t.clock = 10.0
        val taps = t.tap(program.root, "2 drop")
        assertTrue("$taps", taps.none { it.startsWith("run") } && taps.any { it.startsWith("haptic") })
        t.clock = 10.3
        assertTrue("the wait started with that tap", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 11.1
        assertEquals("the keys are never dead", 1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        // The same when no trigger ran at all (this host runs none): the pick is of an ask that is gone.
        val u = TileHost(program, feed(first), now = now)
        u.set("pick", Str("TMS|gone|zzzzzzzzzzzz|0"))
        u.clock = 10.0
        assertTrue(u.tap(program.root, "2 drop").none { it.startsWith("run") })
        assertEquals("the tap picked the ask on screen", keyFirst, u.text("pick"))
        u.clock = 11.0
        assertEquals(1, u.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    @Test fun aRewrittenAskWithANewSigIsNotAnsweredWithTheKeysOfTheOldOne() {
        val t = tile(feed(first))
        t.clock = 10.0
        t.set("f", feed(ask("d1", "Ship the ledger first, now with the audit?", "cccccccccccc", recommended = 2)))
        assertEquals("the same ask, in its new version", "TMS|d1|cccccccccccc|2", t.text("pick"))
        t.clock = 10.2
        assertTrue("a tap meant for the old text sends nothing", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 11.0
        val sent = t.tap(program.root, "2 drop").single { it.startsWith("run") }
        assertTrue("and a later one answers the new text only: $sent", sent.contains(""""sig":"cccccccccccc""""))
    }

    @Test fun sentClosesTheAskAndTheNextOneShowsAndItsKeysWait() {
        val t = tile(feed(first, second))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": true, "r": "sent"}"""))
        assertEquals("", t.text("busy"))
        val lines = t.lines(program.root)
        assertTrue("the headline says it went: $lines", "sent" in lines)
        assertTrue("$lines", "Which host runs the replay?" in lines && "1 waits on you" in lines)
        assertTrue("a haptic tick", t.actions.any { it.startsWith("haptic") })
        assertTrue("the next ask's keys wait: a tap meant for the ask that left sends nothing", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.clock += 0.8
        assertEquals("and answer it after the wait", 1, t.tap(program.root, "1 sg").count { it.startsWith("run") })
    }

    @Test fun changedAndGoneEachSayOneLineAndLeaveTheListOfAsks() {
        for ((outcome, line) in mapOf("changed" to "it changed: the new one is next", "gone" to "already answered or closed")) {
            val t = tile(feed(first, second))
            t.set("sentFor", Str(keyFirst))
            t.set("sentMark", Num(5.0))
            t.set("busy", Str(keyFirst))
            t.set("busyAt", Num(now))
            t.fire("reply", answer("""{"ok": false, "r": "$outcome", "why": "x"}"""))
            val lines = t.lines(program.root)
            assertTrue("$outcome: $lines", line in lines)
            assertFalse("$outcome: the dead ask is not shown again: $lines", "Ship the ledger first?" in lines)
            assertTrue("$outcome: $lines", "Which host runs the replay?" in lines)
        }
    }

    @Test fun aFailedChoiceKeepsTheAskWithTheReasonAndLiveKeys() {
        val t = tile(feed(first, second))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": false, "r": "failed", "why": "tool crashed"}"""))
        val lines = t.lines(program.root)
        val line = "did not go through: tool crashed"
        assertTrue("$lines", line in lines)
        assertTrue("the ask stays with its keys: $lines", "Ship the ledger first?" in lines && "2 drop" in lines)
        assertTrue("the line is red, not the quiet color", t.colorOfText(program.root, line) != t.colorOfText(program.root, "TMS"))
    }

    /** sg refused a choice (the terminal shows a dialog, an error, no agent): the ask steps aside for 10 minutes, and the headline counts it. */
    @Test fun aRefusedChoiceStepsAsideForTenMinutesAndTheHeadlineCountsIt() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        assertFalse("a choice, not a text", (t.let("sayText") as Bool).v)
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = mark))
        val lines = t.lines(program.root)
        assertTrue("the reason: $lines", "refused: no agent in the terminal" in lines)
        assertFalse("the ask is off the tile: $lines", "Ship the ledger first?" in lines)
        assertTrue("the next one is on screen: $lines", "Which host runs the replay?" in lines)
        assertTrue("the line is red, not the quiet color", t.colorOfText(program.root, "refused: no agent in the terminal") != t.colorOfText(program.root, "TMS"))
        // The feed lists it still (sg records nothing for a refusal). Past the 120 s of the reason, the headline counts it.
        t.set("now", Num(now + 200))
        t.set("f", feed(first, second, generated = now + 190))
        val later = t.lines(program.root)
        assertFalse("still hidden: $later", "Ship the ledger first?" in later)
        assertTrue("counted while hidden: $later", "1 refused: answer in the terminal" in later)
        // After 10 minutes from the refusal it is a normal ask again, and the count is gone.
        t.set("now", Num(now + 700))
        t.set("f", feed(first, second, generated = now + 690))
        val back = t.lines(program.root)
        assertTrue("no count any more: $back", back.none { it.contains("refused: answer") })
        assertEquals("both asks wait again", 2.0, (t.let("waiting") as Num).v, 0.0)
    }

    /** A listed refused ask still waits on him: the count and the red stay, and the empty card never says all clear. */
    @Test fun aRefusedAskStillCountsAsWaitingAndTheEmptyCardNeverSaysAllClear() {
        val t = tile(feed(first))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = mark))
        t.set("now", Num(now + 200))
        t.set("f", feed(first, generated = now + 190))
        val lines = t.lines(program.root)
        assertTrue("$lines", "1 waits on you" in lines)
        assertTrue("$lines", "1 refused: answer it in the terminal" in lines)
        assertFalse("never all clear: $lines", "nothing waits on you" in lines)
        val red = t.colorOfText(program.root, "1 waits on you")
        assertEquals("the headline is red, as the card's count is", t.colorOfText(program.root, "1 refused: answer it in the terminal"), red)
        // The feed drops it: now nothing waits, and the headline and the card are not red.
        t.set("f", feed(generated = now + 195))
        assertTrue("${t.lines(program.root)}", "nothing waits on you" in t.lines(program.root))
        assertTrue("the plain headline is not red", t.colorOfText(program.root, "decisions") != red)
        assertTrue("all clear is not red", t.colorOfText(program.root, "nothing waits on you") != red)
    }

    /** The old reason does not come back with the ask, and a clock set back does not keep it hidden. */
    @Test fun theReturnedAskShowsNoOldReasonAndAClockSetBackEndsTheHide() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = mark))
        t.set("now", Num(now + 700))
        t.set("f", feed(first, second, generated = now + 690))
        t.set("pick", Str(keyFirst))
        val back = t.lines(program.root)
        assertTrue("the ask is back: $back", "Ship the ledger first?" in back)
        assertTrue("no old reason: $back", back.none { it.startsWith("refused") })
        // A clock set back before the refusal: the hide ends, it does not last the jump plus 10 minutes.
        val u = tile(feed(first, second))
        assertEquals(1, u.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark2 = (u.let("sentMark") as Num).v.toInt()
        u.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = mark2))
        u.set("now", Num(now - 3600))
        u.set("f", feed(first, second, generated = now - 3610))
        assertEquals("both wait again", 2.0, (u.let("waiting") as Num).v, 0.0)
        u.set("pick", Str(keyFirst))
        assertTrue("no old reason under the live keys: ${u.lines(program.root)}", u.lines(program.root).none { it.startsWith("refused") })
    }

    /** An ask that came back from a refusal shows its new failed and no-answer lines under the keys, as on the base. */
    @Test fun aNewFailureOnAnAskThatCameBackFromARefusalShowsItsLine() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = (t.let("sentMark") as Num).v.toInt()))
        t.set("now", Num(now + 700))
        t.set("f", feed(first, second, generated = now + 690))
        t.set("pick", Str(keyFirst))
        t.clock += 2.0
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        t.fire("reply", answer("""{"ok": false, "r": "failed", "why": "tool crashed"}""", n = (t.let("sentMark") as Num).v.toInt()))
        assertTrue("${t.lines(program.root)}", "did not go through: tool crashed" in t.lines(program.root))
        t.clock += 2.0
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        t.fire("reply", answer("null", n = (t.let("sentMark") as Num).v.toInt()))
        assertTrue("${t.lines(program.root)}", "no answer: sg may have it, look again" in t.lines(program.root))
    }

    /** A refused ask marked at his desk does not change the waiting count while it is hidden. */
    @Test fun aRefusedAskAtTheDeskLeavesTheCountAsItWas() {
        val t = tile(feed(first, second), kept = mapOf("desk" to Lst(listOf(Str(keyFirst)))))
        t.set("pick", Str(keyFirst))
        val before = (t.let("waiting") as Num).v
        t.clock += 2.0
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = (t.let("sentMark") as Num).v.toInt()))
        assertEquals("while hidden", before, (t.let("waiting") as Num).v, 0.0)
        t.set("now", Num(now + 700))
        t.set("f", feed(first, second, generated = now + 690))
        assertEquals("after the hide", before, (t.let("waiting") as Num).v, 0.0)
    }

    /** The empty card carries the full reason while the refusal is fresh, and the count line after. */
    @Test fun theEmptyCardSaysTheFullReasonWhileFreshThenTheCount() {
        val t = tile(feed(first))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "the agent shows 'blocked': answer it in the terminal"}""", n = (t.let("sentMark") as Num).v.toInt()))
        val reason = "refused: the agent shows 'blocked': answer it in the terminal"
        // The headline's status and the empty card each say it: twice in the drawn lines.
        assertEquals("${t.lines(program.root)}", 2, t.lines(program.root).count { it == reason })
        t.set("now", Num(now + 200))
        t.set("f", feed(first, generated = now + 190))
        assertTrue("${t.lines(program.root)}", "1 refused: answer it in the terminal" in t.lines(program.root))
    }

    /** The headline row: the count has its natural width, the status takes the rest and is cut. Both tiles. */
    @Test fun theHeadlineCountHasNoWeightAndTheStatusHasWeightAndAlign() {
        for (file in listOf("32-decisions.owl", "33-decisions-omi.owl")) {
            val prog = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/$file").readText())
            val t = TileHost(prog, feed(first, errors = 2), now = now, runWhen = true)
            val lines = t.lines(prog.root)
            val count = if (file == "32-decisions.owl") "1 waits on you" else "Omi actions"
            val shown = lines.first { it == count || it == "decisions" }
            assertTrue("$file: $lines", "2 unreadable" in lines)
            assertFalse("$file: the count has no weight", t.textHasProp(prog.root, shown, "weight"))
            assertTrue("$file: the status has weight", t.textHasProp(prog.root, "2 unreadable", "weight"))
            assertTrue("$file: the status has align", t.textHasProp(prog.root, "2 unreadable", "align"))
        }
    }

    /** A spoken text sent on an ask that came back from a refusal clears its entry: a clock put right does not hide it again. */
    @Test fun aSpokenTextSendOnAReturnedAskClearsItsRefusedEntry() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = (t.let("sentMark") as Num).v.toInt()))
        t.set("now", Num(now - 3600))
        t.set("f", feed(first, second, generated = now - 3610))
        t.set("pick", Str(keyFirst))
        speakTo(t, "ship it")
        t.clock = 6.0
        t.tap(program.root, "send")
        t.fire("reply", answer("""{"ok": false, "r": "failed", "why": "tool crashed"}""", n = (t.let("sentMark") as Num).v.toInt()))
        assertTrue("${t.lines(program.root)}", "did not go through: tool crashed" in t.lines(program.root))
        // The clock is put right, inside the old 10 minutes: the ask he just worked on stays.
        t.set("now", Num(now + 100))
        t.set("f", feed(first, second, generated = now + 90))
        assertTrue("${t.lines(program.root)}", "Ship the ledger first?" in t.lines(program.root))
        assertTrue("no refused ask is hidden", t.lines(program.root).none { it.contains("refused: answer") })
    }

    /** As on the base: a failed answer's line stays under the keys of its ask, minutes after the tap. */
    @Test fun aFailedLineStaysUnderTheKeysAtThreeMinutes() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.fire("reply", answer("""{"ok": false, "r": "failed", "why": "tool crashed"}""", n = mark))
        t.set("now", Num(now + 180))
        t.set("f", feed(first, second, generated = now + 170))
        assertTrue("${t.lines(program.root)}", "did not go through: tool crashed" in t.lines(program.root))
    }

    /** A refused ask that the feed drops leaves the count. */
    @Test fun aRefusedAskTheFeedDropsLeavesTheCount() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = mark))
        t.set("now", Num(now + 200))
        t.set("f", feed(first, second, generated = now + 190))
        assertTrue("${t.lines(program.root)}", "1 refused: answer in the terminal" in t.lines(program.root))
        t.set("f", feed(second, generated = now + 195))
        assertTrue("${t.lines(program.root)}", t.lines(program.root).none { it.contains("refused: answer") })
    }

    /** Hiding a refused ask ends a dictation on it, as an answer that goes does; a failed choice keeps the take. */
    @Test fun aRefusedChoiceEndsATakeOnItsAsk() {
        val t = tile(feed(first, second))
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.actions.clear()
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}"""))
        assertTrue("the mic goes off with the hidden ask: ${t.actions}", "speech cancel" in t.actions)
        assertEquals("", t.text("voiceFor"))
    }

    /** After a refusal the keys wait 0.7 s, then a tap sends for the next ask on screen. */
    @Test fun aTapAfterARefusalWaitsThenSendsForTheNextAsk() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.clock = 3.2
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no agent in the terminal"}""", n = mark))
        assertEquals(keySecond, t.text("pick"))
        t.clock = 3.3
        assertTrue("0.1 s after", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.clock = 4.1
        assertTrue("after the wait, for the next ask", t.tap(program.root, "1 sg").single { it.startsWith("run") }.contains(""""id":"d2""""))
    }

    /** A refused spoken text keeps its ask: he can say it again. */
    @Test fun aRefusedSpokenTextKeepsTheAsk() {
        val t = tile(feed(first, second))
        t.set("sayText", Bool(true))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "text not sendable"}"""))
        val lines = t.lines(program.root)
        assertTrue("$lines", "refused: text not sendable" in lines)
        assertTrue("the ask stays with its keys: $lines", "Ship the ledger first?" in lines && "2 drop" in lines)
    }

    /** An answer for an older send (not the last one's mark) changes nothing, a refusal too. */
    @Test fun aLateRefusalForAnotherSendChangesNothing() {
        val t = tile(feed(first, second))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "not yours"}""", n = 9))
        val lines = t.lines(program.root)
        assertTrue("the ask stays: $lines", "Ship the ledger first?" in lines)
        assertTrue("no line: $lines", lines.none { it.startsWith("refused") })
        assertEquals("the send still waits", keyFirst, t.text("busy"))
    }

    @Test fun aDroppedSshIsNeverTakenForNothingSent() {
        val t = tile(feed(first))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", Str("""{"n": 5, "r": null, "x": 255}"""))
        val lines = t.lines(program.root)
        assertTrue("$lines", "no answer: sg may have it, look again" in lines)
        assertTrue("the ask stays: $lines", "Ship the ledger first?" in lines && "2 drop" in lines)
    }

    @Test fun aReplyForAnAskNoLongerOnScreenDoesNotTouchTheOneThatIs() {
        // He sent for the first ask, swiped to the second, and the first one's refusal comes in.
        val t = tile(feed(first, second), pick = keySecond)
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "not yours"}"""))
        assertEquals("the keys of the ask on screen are live again", "", t.text("busy"))
        val card = t.lines(program.root)
        assertTrue("$card", "Which host runs the replay?" in card && "1 sg" in card)
        assertEquals("the reason is in the headline, not on this ask's card", "refused: not yours", card.single { it.startsWith("refused") })
        assertTrue("the keys went live with the answer: they wait from then", t.tap(program.root, "2 Sun").none { it.startsWith("run") })
        t.clock += 0.8
        assertEquals("a tap after the wait sends for the ask on screen only", """"id":"d2"""", Regex(""""id":"d\d"""").find(t.tap(program.root, "2 Sun").single { it.startsWith("run") })!!.value)
    }

    /**
     * The review of c7785293 (measured): while a send waits for sg the keys are dim and a tap on one neither buzzes nor
     * starts the wait again. A feed read can put the next ask on screen during the send; when the answer comes its keys
     * go live, and the next tap of a burst aimed at the ask that left answered it. The keys wait 0.7 s from the answer.
     */
    @Test fun aBurstOfTapsDuringASendNeverAnswersTheAskThatIsThereWhenTheAnswerComes() {
        val t = tile(feed(first, second))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        val mark = (t.let("sentMark") as Num).v.toInt()
        t.clock = 2.0
        t.set("f", feed(second))
        for (at in listOf(2.2, 2.5, 2.8, 3.0)) {
            t.clock = at
            assertTrue("$at: a send is on its way", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        }
        t.clock = 3.2
        t.fire("reply", answer("""{"ok": true, "r": "sent"}""", n = mark))
        t.clock = 3.3
        val early = t.tap(program.root, "1 sg")
        assertTrue("0.1 s after the answer: $early", early.none { it.startsWith("run") } && early.any { it.startsWith("haptic") })
        t.clock = 3.6
        assertTrue("the early tap started the wait again", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.clock = 4.4
        assertTrue(t.tap(program.root, "1 sg").single { it.startsWith("run") }.contains(""""id":"d2""""))
        // The same when the ask he answered was rewritten during the send and sg says "changed".
        val u = tile(feed(first, second))
        u.tap(program.root, "2 drop")
        val mark2 = (u.let("sentMark") as Num).v.toInt()
        u.clock = 2.0
        u.set("f", feed(ask("d1", "Ship the ledger first, now with the audit?", "cccccccccccc", recommended = 2), second))
        u.clock = 3.2
        u.fire("reply", answer("""{"ok": false, "r": "changed"}""", n = mark2))
        u.clock = 3.3
        assertTrue("the new version is not answered by the tap that follows", u.tapAll(program.root).none { it.startsWith("run") })
    }

    /**
     * The second review (of f558e237) moved the stamp so that only some kinds of answer set the wait, and no test
     * failed. Every answer that frees the keys starts the wait: one with no word from sg (a dropped ssh, an empty or a
     * non-JSON output), and a failure for the ask that is still on screen (a refusal hides its ask: aTapAfterARefusalWaitsThenSendsForTheNextAsk).
     */
    @Test fun everyKindOfAnswerThatFreesTheKeysStartsTheWait() {
        // The next ask came on screen during the send; the answer holds no word from sg.
        for (reply in listOf<(Int) -> Value>({ m -> answer("null", n = m) }, { m -> Str("""{"n": $m, "r": null, "x": 255}""") }, { _ -> Str("ssh: connect to host sg: timed out") }, { _ -> Str("") })) {
            val t = tile(feed(first, second))
            assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
            val mark = (t.let("sentMark") as Num).v.toInt()
            t.clock = 2.0
            t.set("f", feed(second))
            t.clock = 3.2
            val value = reply(mark)
            t.fire("reply", value)
            assertEquals("$value frees the keys", "", t.text("busy"))
            t.clock = 3.3
            val early = t.tap(program.root, "1 sg")
            assertTrue("$value, 0.1 s after: $early", early.none { it.startsWith("run") })
            t.clock = 4.1
            assertTrue("$value, after the wait", t.tap(program.root, "1 sg").single { it.startsWith("run") }.contains(""""id":"d2""""))
        }
        // The ask he answered is still on screen and sg said nothing or failed with a reason: a second tap of a double tap sends nothing.
        for (r in listOf("""{"ok": false, "r": "failed", "why": "tool crashed"}""", "null")) {
            val t = tile(feed(first, second))
            assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
            val mark = (t.let("sentMark") as Num).v.toInt()
            t.clock = 3.2
            t.fire("reply", answer(r, n = mark))
            assertEquals(keyFirst, t.text("pick"))
            t.clock = 3.3
            assertTrue("$r, 0.1 s after", t.tap(program.root, "2 drop").none { it.startsWith("run") })
            t.clock = 4.1
            assertEquals("$r, after the wait", 1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
        }
    }

    /**
     * The reMarkable line under the card is one or two lines long, and its length changes by itself (the document's
     * name, the count, "sent 9m ago" to "sent 10m ago"). The card's room must not: a card scrolled to its end would
     * move under the finger with no wait (the second review). So what is out of view is the same for both lengths.
     */
    @Test fun theCardsRoomDoesNotDependOnTheLengthOfTheRemarkableLine() {
        fun doc(
            name: String,
            review: Int,
        ) = """[{"src": "TMS", "doc": "$name", "sent": ${(now - 540).toLong()}, "review": $review}]"""
        val long = "The replay plan for the ledger with the audit trail and every host"
        var cutSome = false
        for (scale in listOf(1.0, 1.3)) {
            for (height in 150..420 step 6) {
                fun outOfView(
                    name: String,
                    review: Int,
                ): List<String> {
                    val t = tile(feed(first, second, remarkable = doc(name, review)), width = 324, height = height)
                    val model = LayoutModel(t, program, scale)
                    model.hits(324, height.toDouble())
                    return model.hidden.toList()
                }
                // "On your reMarkable: Plan" is one line at this width; the long one with its count is two.
                val a = outOfView("Plan", 0)
                assertEquals("scale $scale, height $height", a, outOfView(long, 2))
                if (a.isNotEmpty()) cutSome = true
            }
        }
        assertTrue("some height puts a key out of view, or the test compares nothing", cutSome)
    }

    @Test fun whenTheClockFreesTheKeysOfASendWithNoAnswerTheyWaitFromThen() {
        val t = tile(feed(first))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.clock = 50.0
        t.fire("now", Num(tick1 + 120))
        assertEquals("", t.text("busy"))
        t.clock = 50.3
        assertTrue("0.3 s after the keys came back", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 51.1
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    /** Each change that moves the choices of the same ask starts the wait: the mark, the bring-back row, the reMarkable line. */
    @Test fun aReadThatMovesTheChoicesOfTheSameAskStartsTheWait() {
        fun waits(
            name: String,
            t: TileHost,
            key: String,
        ) {
            t.clock = 20.3
            assertTrue("$name: 0.3 s after", t.tap(program.root, key).none { it.startsWith("run") })
            t.clock = 21.1
            assertEquals("$name: after the wait", 1, t.tap(program.root, key).count { it.startsWith("run") })
        }
        // The reMarkable mark comes on the ask on screen: a row above its choices. The signature does not change.
        val marked = tile(feed(first))
        marked.clock = 20.0
        marked.fire("f", feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", recommended = 2, review = true)))
        assertEquals(keyFirst, marked.text("pick"))
        waits("the mark", marked, "2 drop")
        // The last ignored ask leaves the feed: the bring-back row goes, and a card scrolled to its end moves down.
        val row = deskTile(first, second)
        row.tap(program.root, ignore)
        row.clock = 20.0
        row.fire("f", feed(second))
        assertTrue("${row.lines(program.root)}", row.lines(program.root).none { it.startsWith("show") })
        waits("the bring-back row", row, "1 sg")
        // The reMarkable line under the card goes or comes: the card's room grows or shrinks.
        val doc = """[{"src": "TMS", "doc": "Replay plan", "sent": null, "review": 0}]"""
        val goes = tile(feed(first, remarkable = doc))
        goes.clock = 20.0
        goes.fire("f", feed(first))
        waits("the reMarkable line goes", goes, "2 drop")
        val comes = tile(feed(first))
        comes.clock = 20.0
        comes.fire("f", feed(first, remarkable = doc))
        waits("the reMarkable line comes", comes, "2 drop")
    }

    @Test fun anAnswerOfAnOlderSendThatComesLateChangesNothing() {
        val t = tile(feed(first, second))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": true, "r": "sent"}""", n = 4))
        assertEquals("still waiting for its own answer", keyFirst, t.text("busy"))
        assertTrue("${t.lines(program.root)}", "Ship the ledger first?" in t.lines(program.root))
        assertEquals("", t.text("said"))
    }

    // The minute clock ticks when `now` is a multiple of 60; the test's `now` is 40 s past one, so +20 is the next boundary.
    private val tick1 = now + 20

    @Test fun anAnswerThatNeverComesFreesTheKeysOnlyOnABoundaryTickAtLeast90SecondsLater() {
        // busyAt is the last boundary or the tap itself, so a tick can come at once: the first ticks after a tap must not
        // free the keys while ssh may still be connecting.
        val t = tile(feed(first))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("now", Num(tick1))
        assertEquals("not yet", keyFirst, t.text("busy"))
        t.fire("now", Num(tick1 + 60))
        assertEquals("the second tick (80 s) is still no proof of a lost answer", keyFirst, t.text("busy"))
        t.fire("now", Num(tick1 + 120))
        assertEquals("", t.text("busy"))
        assertTrue("${t.lines(program.root)}", "no answer: sg may have it, look again" in t.lines(program.root))
    }

    @Test fun aReadOfTheClockOffTheBoundaryNeverFreesTheKeys() {
        // refresh() and a haptic's 500 ms re-read give `now` between ticks: a swipe 31 s after a late tap is not a minute clock.
        val t = tile(feed(first))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("now", Num(now + 90))
        assertEquals("90 s on but off the boundary", keyFirst, t.text("busy"))
        t.fire("now", Num(tick1 + 120))
        assertEquals("", t.text("busy"))
    }

    @Test fun aLostAnswerIsSaidEvenWhenHeSwipedToAnotherAsk() {
        val t = tile(feed(first, second))
        t.clock = 1.0
        assertTrue(t.tap(program.root, "2 drop").any { it.startsWith("run") })
        t.tap(program.root, "next")
        t.fire("now", Num(tick1))
        t.fire("now", Num(tick1 + 60))
        assertTrue("still sending: ${t.lines(program.root)}", "sending…" in t.lines(program.root))
        t.fire("now", Num(tick1 + 120))
        assertEquals("", t.text("busy"))
        assertTrue("the notice is not lost on the tick that frees the keys: ${t.lines(program.root)}", "no answer: sg may have it, look again" in t.lines(program.root))
    }

    @Test fun nextSkipsWithoutSendingAndWrapsToTheFirst() {
        val t = tile(feed(first, second))
        val taps = t.tap(program.root, "next")
        assertTrue("$taps", taps.none { it.startsWith("run") })
        assertEquals(keySecond, t.text("pick"))
        // Every ask that comes on screen waits, so a tap meant for the ask that left cannot answer this one.
        assertTrue("the skipped-to ask's keys wait: ${t.lines(program.root)}", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.tap(program.root, "next")
        assertEquals("wraps", keyFirst, t.text("pick"))
        assertFalse("one ask has no next key", tile(feed(first)).hasKey(program.root, "next"))
    }

    @Test fun aSwipeSkipsWithoutSendingAndTheAskItLandsOnWaits() {
        val t = tile(feed(first, second))
        t.clock = 10.0
        t.drag(program.root, -100.0)
        t.dragEnd(program.root, vx = 0.0)
        assertEquals(keySecond, t.text("pick"))
        t.clock = 10.3
        assertTrue("${t.lines(program.root)}", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.clock = 20.0
        t.drag(program.root, 100.0)
        t.dragEnd(program.root, vx = 0.0)
        assertEquals("a swipe back", keyFirst, t.text("pick"))
        t.clock = 20.3
        assertTrue("and that ask waits too: ${t.lines(program.root)}", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 21.1
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    @Test fun theFirstAskAfterAnEmptyListIsPickedAndItsKeysWait() {
        val t = tile(feed(), pick = null)
        assertTrue("nothing to answer", t.tapAll(program.root).none { it.startsWith("run") })
        t.clock = 50.0
        t.set("f", feed(first))
        assertEquals("the ask on screen is picked as the list comes in", keyFirst, t.text("pick"))
        t.clock = 50.3
        assertTrue("its keys wait, as for any ask that comes: ${t.lines(program.root)}", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 51.1
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    @Test fun oneTapOnAChoiceAnswersAndNoShowKeyIsDrawn() {
        // Ormus, 2026-12-05: "the show buttn can be removed so i can just one tap directly on the option".
        val t = tile(feed(first, second))
        assertTrue("${t.lines(program.root)}", t.lines(program.root).none { it.startsWith("show") })
        assertTrue("the choices are keys from the start", t.hasKey(program.root, "2 drop") && t.hasKey(program.root, "1 keep"))
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    @Test fun theFirstAskTheTileShowsWaitsToo() {
        // After a launcher restart the first list comes under a thumb as any other: no first card without the wait.
        val t = tile(feed(first), pick = null, waited = false)
        t.clock = 0.3
        assertTrue(t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 1.1
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    @Test fun anOldFeedSaysHowOldAndAFeedWithErrorsSaysSo() {
        val old = tile(feed(first, generated = now - 300)).lines(program.root)
        assertTrue("$old", "as of 5m ago" in old)
        val errors = tile(feed(first, errors = 2)).lines(program.root)
        assertTrue("$errors", "2 unreadable" in errors)
        val fresh = tile(feed(first)).lines(program.root)
        assertTrue("no stale line on a fresh feed: $fresh", fresh.none { it.startsWith("as of") || it.endsWith("unreadable") })
    }

    @Test fun anSgThatDoesNotAnswerIsNeverABlankTile() {
        val down = tile(Json.parse("""{"ok": false, "code": -1, "out": null}"""), pick = null).lines(program.root)
        assertTrue("$down", "sg doesn't answer" in down && "no list to answer from" in down)
        assertFalse("$down", "nothing waits on you" in down)
        val loading = tile(Null, pick = null).lines(program.root)
        assertTrue("loading is a quiet …: $loading", "…" in loading)
        assertFalse("$loading", "no list to answer from" in loading || "nothing waits on you" in loading)
        assertEquals("loading is not red", tile(Null, pick = null).colorOfText(program.root, "…"), tile(feed(first)).colorOfText(program.root, "TMS"))
    }

    @Test fun aReviewAskCarriesTheThinMarkAndOtherAsksDoNot() {
        assertTrue("${tile(feed(ask("d1", "Read the plan", "aaaaaaaaaaaa", review = true))).lines(program.root)}", "read on reMarkable" in tile(feed(ask("d1", "Read the plan", "aaaaaaaaaaaa", review = true))).lines(program.root))
        assertFalse("read on reMarkable" in tile(feed(first)).lines(program.root))
    }

    @Test fun theRemarkableLineNamesTheDocTheCountAndHowLongAgo() {
        val row = """[{"src": "TMS", "doc": "Replay plan", "sent": ${(now - 7200).toLong()}, "review": 3}]"""
        val lines = tile(feed(first, remarkable = row)).lines(program.root)
        assertTrue("$lines", "On your reMarkable: Replay plan · 3 need a longer read" in lines)
        assertTrue("$lines", "sent 2h ago" in lines)
        val unsent = tile(feed(first, remarkable = """[{"src": "TMS", "doc": "Replay plan", "sent": null, "review": 1}]""")).lines(program.root)
        assertTrue("$unsent", "On your reMarkable: Replay plan · 1 needs a longer read" in unsent && unsent.none { it.startsWith("sent ") })
    }

    @Test fun noRemarkableRowNoRemarkableLine() {
        assertTrue(tile(feed(first)).lines(program.root).none { it.startsWith("On your reMarkable") })
        assertTrue(tile(feed(remarkable = """[{"src": "TMS", "doc": "Plan", "sent": null, "review": 2}]"""), pick = null).lines(program.root).any { it.startsWith("On your reMarkable") })
    }

    @Test fun aBurstOfTapsOnAnAskThatJustCameNeverGetsThrough() {
        val t = tile(feed(first, second))
        t.clock = 10.0
        t.tap(program.root, "next")
        for (i in 1..10) {
            t.clock = 10.0 + i * 0.3
            val taps = t.tap(program.root, "1 sg")
            assertTrue("tap $i: $taps", taps.none { it.startsWith("run") } && taps.any { it.startsWith("haptic") })
        }
        t.clock = 13.8
        assertEquals("a tap after he stopped and looked sends", 1, t.tap(program.root, "1 sg").count { it.startsWith("run") })
    }

    @Test fun aFeedReadThatChangesTheRecommendationStartsTheWaitBeforeAnyKeySends() {
        val t = tile(feed(first))
        t.clock = 10.0
        t.set("f", feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", recommended = 1)))
        assertTrue("the keys were reordered under the thumb: ${t.lines(program.root)}", t.tapAll(program.root).none { it.startsWith("run") })
        t.clock = 11.0
        assertTrue("after the wait a tap answers what the key reads now", t.tap(program.root, "1 keep").single { it.startsWith("run") }.contains(""""n":1,"""))
    }

    @Test fun heldIsNeitherSentNorARetryAndLeavesTheAskToTheTerminal() {
        val t = tile(feed(first, second))
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.fire("reply", answer("""{"ok": false, "r": "held"}"""))
        val lines = t.lines(program.root)
        assertTrue("its own short line: $lines", "held: answer it in the terminal" in lines)
        assertFalse("not the word for a send that went: $lines", "sent" in lines)
        assertFalse("the ask is not kept with live keys that would send it again: $lines", "Ship the ledger first?" in lines || t.hasKey(program.root, "2 drop"))
        assertTrue("no haptic tick for a send that did not confirm", t.actions.none { it.startsWith("haptic") })
        assertTrue("and nothing was run again", t.actions.none { it.startsWith("run") })
        assertTrue("the line is red, not the quiet color", t.colorOfText(program.root, "held: answer it in the terminal") != t.colorOfText(program.root, "TMS"))
    }

    private fun raw(asks: String) = Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${(now - 10).toLong()}, "errors": 0, "remarkable": [], "asks": $asks}}""")

    private fun rawAsk(
        sig: String = "\"aaaaaaaaaaaa\"",
        choices: String = """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "send drop"}]""",
    ) = """{"src": "TMS", "id": "d1", "question": "Ship the ledger first?", "recommended": null, "sig": $sig, "review": false, "choices": $choices}"""

    /** The ask on screen picked and past its wait, whatever its name is, so only the row's own faults can keep a key from sending. */
    private fun onScreen(f: Value): TileHost {
        val t = tile(f, pick = null, waited = false)
        val name = (t.let("keys") as Lst).items[0] as Str
        t.set("pick", name)
        t.clock = 1.0
        return t
    }

    @Test fun asksGivenAsAMapIsUnreadableNotAnAllClear() {
        val lines = tile(raw("""{"d1": 1}"""), pick = null).lines(program.root)
        assertFalse("a false all-clear: $lines", "nothing waits on you" in lines)
        assertTrue("$lines", "no list to answer from" in lines)
    }

    @Test fun anAskWithNoChoicesShowsTheQuestionAWhyAndNoKeys() {
        for (choices in listOf("[]", """{"1": "keep"}""")) {
            val t = onScreen(raw("[${rawAsk(choices = choices)}]"))
            val lines = t.lines(program.root)
            assertTrue("$choices: $lines", "Ship the ledger first?" in lines && "no choices: answer it in the terminal" in lines)
            assertFalse("$choices: no key to press: $lines", lines.any { it.startsWith("show") } || t.hasKey(program.root, "1 keep"))
            assertTrue("$choices", t.tapAll(program.root).none { it.startsWith("run") })
        }
    }

    @Test fun anAskWithNoSigHasNoAnswerKeysAndSendsNothing() {
        for (sig in listOf("null", "\"\"")) {
            val t = onScreen(raw("[${rawAsk(sig = sig)}]"))
            val lines = t.lines(program.root)
            assertTrue("$sig: $lines", "no signature: answer it in the terminal" in lines)
            assertFalse("$sig: no key at all", t.hasKey(program.root, "1 keep") || t.hasKey(program.root, "2 drop"))
            assertTrue("$sig", t.tapAll(program.root).none { it.startsWith("run") })
        }
    }

    @Test fun twoChoicesWithTheSameNumberDrawOneKeyForIt() {
        val t = onScreen(raw("""[${rawAsk(choices = """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 1, "label": "also keep", "reply": "send also keep"}, {"n": 2, "label": "drop", "reply": "send drop"}]""")}]"""))
        assertTrue("${t.lines(program.root)}", t.hasKey(program.root, "1 keep") && t.hasKey(program.root, "2 drop"))
        assertFalse("a second key that sends 1 again", t.hasKey(program.root, "1 also keep"))
    }

    @Test fun theRemarkableLineLeavesOutWhatIsMissingAndAgreesWithTheCount() {
        fun line(row: String) = tile(feed(first, remarkable = "[$row]")).lines(program.root).single { it.startsWith("On your reMarkable") }
        val noDoc = line("""{"src": "TMS", "doc": "", "sent": null, "review": 2}""")
        assertFalse("an empty document name leaves no bare separator: $noDoc", noDoc.contains(":  ") || noDoc.contains(": ·"))
        assertTrue(noDoc, "2 need a longer read" in noDoc)
        val noCount = line("""{"src": "TMS", "doc": "Plan", "sent": null, "review": null}""")
        assertFalse("a missing count is not drawn as an ellipsis: $noCount", noCount.contains("…") || noCount.contains("need"))
        assertTrue(noCount, "Plan" in noCount)
        assertTrue("one document needs, several need", "1 needs a longer read" in line("""{"src": "TMS", "doc": "Plan", "sent": null, "review": 1}"""))
    }

    @Test fun anAnswerKeyDoesNothingForSevenTenthsOfASecondAfterItsAskCame() {
        val t = tile(feed(), pick = null)
        t.clock = 10.0
        t.set("f", feed(first))
        t.clock = 10.2
        val early = t.tap(program.root, "2 drop")
        assertTrue("a tap meant for what was there before: $early", early.none { it.startsWith("run") })
        assertTrue("it buzzes, so he looks", early.any { it.startsWith("haptic") })
        assertEquals("nothing went busy", "", t.text("busy"))
        t.clock = 10.6
        assertTrue("the early tap started the wait again", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 11.4
        assertEquals("a tap meant as one sends", 1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    @Test fun anAskTheFeedPutsInPlaceOfAnotherWaitsAndStaysOnScreen() {
        val d1 = ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa")
        val d2 = ask("d2", "Which host runs the replay?", "bbbbbbbbbbbb")
        val t = tile(feed(d1, d2), pick = null)
        t.clock = 10.0
        t.set("f", feed(d2))
        assertEquals("the card the feed leaves is the new one", "TMS|d2|bbbbbbbbbbbb|0", t.text("pick"))
        t.clock = 10.3
        assertTrue("d2 took d1's place under the thumb: ${t.lines(program.root)}", t.tap(program.root, "1 keep").none { it.startsWith("run") })
        t.set("f", feed(d1, d2))
        assertEquals("the card has not jumped back to d1", "TMS|d2|bbbbbbbbbbbb|0", t.text("pick"))
        t.clock = 11.2
        val sent = t.tap(program.root, "1 keep").single { it.startsWith("run") }
        assertTrue("a tap after the wait answers the ask on screen: $sent", sent.contains(""""id":"d2""""))
    }

    @Test fun badListIsNotADeadFeed() {
        val lines = tile(raw("""{"d1": 1}"""), pick = null).lines(program.root)
        assertTrue("$lines", "no list to answer from" in lines)
        assertFalse("the feed answered, so sg is not silent: $lines", "sg doesn't answer" in lines)
    }

    @Test fun nothingReadsTheFrameClockNotADrawNorATap() {
        // `time` restarts with each frame clock, and a read of it while drawing keeps that clock running 60 times a second.
        // The waits count `uptime`, the phone's seconds. This evaluates everything drawing evaluates, in four states, then
        // taps every key, and counts the reads of `time`.
        fun states(): Map<String, TileHost> {
            val one = tile(feed(first))
            val busy = tile(feed(first)).also { it.tap(program.root, "2 drop") }
            val two = tile(feed(first, second))
            val none = tile(feed(), pick = null)
            return mapOf("one ask" to one, "busy" to busy, "two asks" to two, "no ask" to none)
        }
        for ((name, t) in states()) {
            t.timeReads = 0
            t.drawEverything(program.root)
            t.lines(program.root)
            assertEquals("$name: drawing read time", 0, t.timeReads)
            t.tapAll(program.root)
            assertEquals("$name: a tap read time", 0, t.timeReads)
        }
    }

    @Test fun aKeyThatIsBusyMovesNothingUnderTheThumb() {
        val cases = mapOf("2 long" to listOf("a".repeat(30), "b".repeat(30)), "4 choices" to List(4) { "choice $it" }, "2 short" to listOf("keep", "drop"))
        for ((name, labels) in cases) {
            val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = labels)), pick = null)
            val model = LayoutModel(t, program)
            val before = model.hits(324)
            val key = before.first { !it.label.startsWith("next") }
            assertTrue("$name: it sends", t.tap(program.root, key.label).any { it.startsWith("run") })
            assertEquals("$name: the keys sit where they sat while one waits for sg", before, model.hits(324))
            assertTrue("$name: the wait is said somewhere: ${t.lines(program.root)}", t.lines(program.root).any { it.contains("…") })
            val others = before.filter { !it.label.startsWith("next") && it != key }
            assertTrue("$name: a key that cannot send is dimmed", others.all { (t.opacityOf(program.root, it.label) ?: 1.0) < 1.0 })
            val sent = t.opacityOf(program.root, key.label) ?: 1.0
            assertTrue("$name: the sent key is dimmed too, but marked apart from the others", sent < 1.0 && others.all { sent > (t.opacityOf(program.root, it.label) ?: 1.0) })
        }
    }

    @Test fun aQuietKeyAndALiveKeyDifferOnlyInTheirOpacity() {
        val source = java.io.File("../app/src/main/assets/ormus/widgets/32-decisions.owl").readText()
        assertTrue("the markers this test cuts at are in the widget", source.contains("component Key(") && source.contains("  component Answer"))
        val key = source.substringAfter("component Key(").substringBefore("  component Answer")
        val body = key.lines().drop(1).filterNot { it.trimStart().startsWith("//") }
        val quiet = body.filter { it.contains("quiet") }
        assertTrue("quiet is read: $quiet", quiet.isNotEmpty())
        assertTrue("size, padding and text props never depend on quiet: $quiet", quiet.all { it.trimStart().startsWith("opacity:") })
    }

    private val long500 = "abcdefghij".repeat(50)

    @Test fun eachChoiceShowsItsReplyAsTextUnderItsKey() {
        val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = listOf("keep", "drop"), replies = listOf("yes, ship it as planned", "no, hold the ledger"))), pick = null)
        val lines = t.lines(program.root)
        assertTrue("both replies are read before a tap: $lines", "yes, ship it as planned" in lines && "no, hold the ledger" in lines)
        assertTrue("each under its own key: $lines", lines.indexOf("1 keep") < lines.indexOf("yes, ship it as planned") && lines.indexOf("yes, ship it as planned") < lines.indexOf("2 drop"))
        assertFalse("a reply is text, not a key", t.hasKey(program.root, "yes, ship it as planned") || t.hasKey(program.root, "1 keep yes, ship it as planned"))
    }

    @Test fun aReplyIsDrawnWholeNeverCut() {
        // He reads exactly what is sent in his name: a cut would hide the tail of what goes.
        for (reply in listOf(long500, "r".repeat(130), "short one")) {
            val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = listOf("keep", "drop"), replies = listOf(reply, "ok"))), pick = null)
            val lines = t.lines(program.root)
            assertTrue("${reply.length} chars whole, no mark: ${lines.filter { it.startsWith(reply.take(5)) }.map { it.length }}", reply in lines)
            assertFalse("${reply.length}: no ellipsis anywhere in the reply", lines.single { it.startsWith(reply.take(5)) }.contains("…"))
            assertFalse("${reply.length}: no maxLines on the reply text", t.textHasProp(program.root, reply, "maxLines"))
        }
    }

    private fun replyCases() = mapOf(
        "1 choice, short reply" to (listOf("ship") to listOf("ship it")),
        "2 short" to (listOf("keep", "drop") to listOf("yes keep it", "no drop it")),
        "2 long, wrapping replies" to (listOf("a".repeat(30), "b".repeat(30)) to listOf("c".repeat(200), "d".repeat(200))),
        "1 choice, 120-char label, 500-char reply" to (listOf("l".repeat(120)) to listOf(long500)),
        "4 choices, 500-char replies" to (List(4) { "choice $it" } to List(4) { long500 }),
        "9 choices, 120-char replies" to (List(9) { "choice $it" } to List(9) { "r".repeat(120) }),
    )

    @Test fun withRepliesEveryChoiceIsAKeyAndTheRowBelowStaysPutWhileOneWaitsForSg() {
        for ((name, pair) in replyCases()) {
            val (labels, replies) = pair
            for (width in listOf(324, 376)) {
                for (scale in listOf(1.0, 1.3)) {
                    val where = "$name, width $width, font scale $scale"
                    val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = labels, replies = replies), second), pick = null, width = width)
                    val model = LayoutModel(t, program, scale)
                    val hits = model.hits(width)
                    val below = setOf("next", desk, ignore, "🎤 speak")
                    val live = hits.filter { it.label !in below }
                    assertEquals("$where: every choice is a key", labels.size, live.size)
                    for (k in live) assertTrue("$where: $k meets another key", hits.none { it != k && it.meets(k) })
                    val rowBefore = hits.filter { it.label in below }
                    assertEquals("$where: next, the desk key, the ignore key and the speak key", 4, rowBefore.size)
                    assertTrue("$where: it sends", t.tap(program.root, live.first().label).any { it.startsWith("run") })
                    assertEquals("$where: nothing below the choices moves while one waits for sg", rowBefore, model.hits(width).filter { it.label in below })
                }
            }
        }
    }

    @Test fun aChoiceWithoutAReplyIsShownWithItsLabelAndNoLiveKeys() {
        val variants = mapOf(
            "missing" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop"}]""",
            "a number" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": 5}]""",
            "empty" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": ""}]""",
            "null" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": null}]""",
            "a newline" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "line one\nline two"}]""",
            "a tab" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "a\tb"}]""",
            "a control character" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "a\u0001b"}]""",
            "a C1 control" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "a\u0085b"}]""",
            "a line separator" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "a\u2028b"}]""",
            "over 500" to """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": "${long500}${long500}"}]""",
        )
        for ((name, choices) in variants) {
            val t = onScreen(raw("[${rawAsk(choices = choices)}]"))
            val lines = t.lines(program.root)
            assertTrue("$name: $lines", "reply not shown: answer it in the terminal" in lines)
            assertTrue("$name: the labels are still read: $lines", "1 keep" in lines && "2 drop" in lines && "Ship the ledger first?" in lines)
            assertFalse("$name: no key", lines.any { it.startsWith("show") } || t.hasKey(program.root, "1 keep") || t.hasKey(program.root, "2 drop"))
            assertTrue("$name: nothing sends", t.tapAll(program.root).none { it.startsWith("run") })
        }
    }

    @Test fun inARealTileNothingIsCutAndNoKeyIsSqueezed() {
        // The tile is a fixed-size column that clips what does not fit, and a Text that does not fit ends in an ellipsis. The
        // content of a 6x4 tile is about 324 x 206 dp on a 360 dp phone and 376 x 241 on a 412 dp phone. The card must be
        // in a scrolling column, which lets its children be as tall as they are: every Text whole, every key full height.
        val median = listOf("keep", "drop") to listOf("a".repeat(47), "b".repeat(47))
        val cases = replyCases() + ("median live ask" to median)
        for ((name, pair) in cases) {
            val (labels, replies) = pair
            for ((width, height) in listOf(324 to 206.0, 376 to 241.0)) {
                for (scale in listOf(1.0, 1.3)) {
                    val where = "$name, content ${width}x${height.toInt()}, font scale $scale"
                    val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = labels, replies = replies), second, remarkable = """[{"src": "TMS", "doc": "Replay plan", "sent": null, "review": 2}]"""), pick = null, width = width + 24)
                    val model = LayoutModel(t, program, scale)
                    val tall = model.hits(width)
                    val real = model.hits(width, height)
                    assertTrue("$where: a text is cut: ${model.cuts.map { it.take(20) }}", model.cuts.isEmpty())
                    assertEquals("$where: a key is squeezed or moved", tall, real)
                    assertEquals("$where: every choice is a key", labels.size, tall.count { h -> labels.withIndex().any { (i, l) -> h.label == "${i + 1} $l" } })
                }
            }
        }
    }

    private fun replyVariant(reply: String) = """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "drop", "reply": $reply}]"""

    @Test fun aReplyThatCouldHideWhatIsTypedGivesNoLiveKeys() {
        // sg refuses these; the phone repeats the rule so it never shows text that differs from what is typed.
        val bad = mapOf(
            "a list" to """["send keep"]""",
            "an object" to """{"a": 1}""",
            "spaces at both ends" to "\"  send drop  \"",
            "a leading space" to "\" send drop\"",
            "a trailing space" to "\"send drop \"",
            "a zero width space" to "\"send\\u200bdrop\"",
            "a right-to-left override" to "\"send\\u202edrop\"",
            "a bidi isolate" to "\"send\\u2066drop\\u2069\"",
            "a byte order mark" to "\"send\\ufeffdrop\"",
            "a no-break space" to "\"send\\u00a0drop\"",
            "a variation selector run" to "\"send${"\\ufe0f".repeat(24)}\"",
            "a hangul filler" to "\"send\\u3164drop\"",
            "a halfwidth hangul filler" to "\"send\\uffa0drop\"",
            "a braille blank" to "\"send\\u2800drop\"",
            "a khmer vowel inherent" to "\"send\\u17b4drop\"",
            "a combining mark" to "\"send\\u0301drop\"",
            "an enclosing mark" to "\"send\\u20ddrop\"",
            "an ideographic space" to "\"send\\u3000drop\"",
            "a hebrew letter" to "\"send \\u05d0\"",
            "an arabic letter" to "\"send \\u0627\"",
            "a syriac letter" to "\"send \\u0710\"",
            "a thaana letter" to "\"send \\u0780\"",
            "an nko letter" to "\"send \\u07ca\"",
            "a cjk letter" to "\"send \\u65e5\"",
            "a cyrillic look-alike a" to "\"s\\u0435nd\"",
            "a greek omicron" to "\"d\\u03bfne\"",
            "a fullwidth latin letter" to "\"send \\uff21\"",
            "a modifier letter" to "\"send \\u02b0\"",
            "a mathematical letter" to "\"send \\ud835\\udc00\"",
            "a fullwidth digit" to "\"send \\uff11\"",
            "a mathematical digit" to "\"send \\ud835\\udfce\"",
        )
        for ((name, reply) in bad) {
            val t = onScreen(raw("[${rawAsk(choices = replyVariant(reply))}]"))
            val lines = t.lines(program.root)
            assertTrue("$name: $lines", "reply not shown: answer it in the terminal" in lines)
            assertFalse("$name: no key", lines.any { it.startsWith("show") } || t.hasKey(program.root, "1 keep") || t.hasKey(program.root, "2 drop"))
            assertTrue("$name: nothing sends", t.tapAll(program.root).none { it.startsWith("run") })
        }
    }

    @Test fun anOrdinaryReplyIsNotRefused() {
        for (reply in listOf("Yes: ship it, as planned (café)", "Ship it: 100% (ok) #1 \\u2013 done", "1.\\u00ba y 2.\\u00aa opci\\u00f3n", "50 \\u00b5m", "emoji \\ud83d\\udc4d", "say \\\"go\\\" now", "tab-free — dash", "1. first 2. second")) {
            val t = tile(raw("[${rawAsk(choices = replyVariant("\"$reply\""))}]"), pick = null)
            assertTrue("$reply: its keys are offered: ${t.lines(program.root)}", t.hasKey(program.root, "1 keep") && t.hasKey(program.root, "2 drop"))
            assertTrue("$reply is shown whole", t.lines(program.root).any { it == Json.parse("\"$reply\"").let { v -> (v as Str).v } })
        }
    }

    @Test fun aLabelThatCouldLookLikeAnotherGivesNoLiveKeys() {
        val bad = mapOf(
            "a hangul filler" to "Hold\\u3164",
            "a cyrillic look-alike" to "H\\u043eld",
            "a leading space" to " Hold",
            "a zero width space" to "Ho\\u200bld",
            "a right-to-left letter" to "\\u05d0",
        )
        for ((name, label) in bad) {
            val choices = """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": "$label", "reply": "send drop"}]"""
            val t = onScreen(raw("[${rawAsk(choices = choices)}]"))
            val lines = t.lines(program.root)
            assertTrue("$name: $lines", "label not shown: answer it in the terminal" in lines)
            assertFalse("$name: no key", lines.any { it.startsWith("show") } || t.hasKey(program.root, "1 keep"))
            assertTrue("$name: nothing sends", t.tapAll(program.root).none { it.startsWith("run") })
        }
        val noLabel = onScreen(raw("[${rawAsk(choices = """[{"n": 1, "reply": "send keep"}]""")}]"))
        assertTrue("a missing label is refused too: ${noLabel.lines(program.root)}", noLabel.tapAll(program.root).none { it.startsWith("run") } && noLabel.lines(program.root).none { it.startsWith("show") })
    }

    @Test fun eachAskScrollsFromItsOwnTop() {
        // The scroll position lives in the slot of the scrolling Column; a `for` keyed by the ask's full name gives each ask a
        // slot of its own, so the next ask opens at its question, not where the last one was scrolled to. Only a device or
        // the emulator shows the scroll resetting itself.
        val onFirst = tile(feed(first, second), pick = keyFirst).scrollKeys(program.root)
        val onSecond = tile(feed(first, second), pick = keySecond).scrollKeys(program.root)
        assertEquals("one scrolling slot, keyed by the ask's full name", listOf(keyFirst), onFirst)
        assertEquals(listOf(keySecond), onSecond)
    }

    private val sgReadable: Set<Int> by lazy {
        java.io.File("src/test/resources/sg-readable.txt").readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.trim().toInt(16) }.toSet()
    }

    private fun tilePattern(name: String = "badChars") = Regex(tile(feed(first)).text(name))

    @Test fun theListOfSgsCodePointsIsTheOneItsHeaderDescribes() {
        val lines = java.io.File("src/test/resources/sg-readable.txt").readLines()
        val header = lines.filter { it.startsWith("#") }.joinToString("\n")
        val body = lines.filterNot { it.startsWith("#") }.joinToString("") { it + "\n" }
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).joinToString("") { "%02x".format(it) }
        assertTrue("the header names the sha256 of the body ($sha): regenerate with gen-sg-readable.py\n$header", sha in header)
        assertTrue("and the ormus-feeds commit it was made from: $header", Regex("ormus-feeds [0-9a-f]{40}").containsMatchIn(header))
        assertFalse("sg refuses the null notehead", 0x1D159 in sgReadable)
    }

    @Test fun theTilesPatternRefusesEveryCodePointSgRefuses() {
        // sg's rule is the allow-list `readable` (ormus-feeds feeds/decisions.py); sg-readable.txt lists every code point it
        // accepts (gen-sg-readable.py next to it). The tile must accept nothing sg refuses.
        for (name in listOf("badChars", "replyBad", "labelBad")) {
            val bad = tilePattern(name)
            val letsThrough = ArrayList<String>()
            for (cp in 0..0x10FFFF) {
                if (cp in 0xD800..0xDFFF || cp in sgReadable) continue
                if (!bad.containsMatchIn("x" + String(Character.toChars(cp)) + "x")) letsThrough += "U+%04X %s".format(cp, Character.getName(cp))
            }
            assertTrue("$name: ${letsThrough.size} code points sg refuses that the tile lets through: ${letsThrough.take(400)}", letsThrough.isEmpty())
        }
    }

    @Test fun theTileRefusesWhatSgWillRefuseAndAllowsWhatSgAllows() {
        val bad = tilePattern()
        assertTrue("the null notehead draws as nothing: sg refuses it too", bad.containsMatchIn("x\uD834\uDD59x"))
        for (c in "\u00aa\u00ba\u00b5") assertFalse("U+%04X is allowed (Spanish ordinals, micro)".format(c.code), bad.containsMatchIn("x${c}x"))
        val everyday = "¿¡«»“”‘’‚„–—…€£\$¢°•·×÷±§¶©®™ñÑáéíóúüÁÉÍÓÚÜçÇàèìòùâêîôûäëïöÿ@#%&*()[]{}<>|~^_+=:;,.!?'\"/`¨´¸ªº¹²³½¼¾"
        for (c in everyday) assertFalse("$c is everyday text", bad.containsMatchIn("x${c}x"))
    }

    @Test fun aReplyThatStartsWithACommandCharacterOrEndsWithABackslashGivesNoLiveKeys() {
        for ((name, reply) in mapOf("a dash" to "-rf", "a slash" to "/clear", "a bang" to "!ls", "a hash" to "#note", "an at" to "@file", "a question mark" to "?help", "a trailing backslash" to "go on\\\\")) {
            val t = onScreen(raw("[${rawAsk(choices = replyVariant("\"$reply\""))}]"))
            val lines = t.lines(program.root)
            assertTrue("$name: $lines", "reply not shown: answer it in the terminal" in lines)
            assertTrue("$name: nothing sends", t.tapAll(program.root).none { it.startsWith("run") })
        }
    }

    @Test fun aMarkAloneRefusesAReply() {
        // U+1D16D is a spacing combining mark in a script the tile otherwise passes: only the mark rule catches it.
        val t = onScreen(raw("[${rawAsk(choices = replyVariant("\"send\\ud834\\udd6ddrop\""))}]"))
        assertTrue("${t.lines(program.root)}", "reply not shown: answer it in the terminal" in t.lines(program.root))
    }

    @Test fun aLabelMustBeATextWithNoSpaceAtEitherEndAndNoDoubleSpace() {
        for ((name, label) in mapOf("empty" to "\"\"", "a number" to "5", "a trailing space" to "\"Hold \"", "a double space" to "\"Ho  ld\"", "only a space" to "\" \"")) {
            val choices = """[{"n": 1, "label": "keep", "reply": "send keep"}, {"n": 2, "label": $label, "reply": "send drop"}]"""
            val t = onScreen(raw("[${rawAsk(choices = choices)}]"))
            val lines = t.lines(program.root)
            assertTrue("$name: $lines", "label not shown: answer it in the terminal" in lines)
            assertFalse("$name: no key", lines.any { it.startsWith("show") } || t.hasKey(program.root, "1 keep"))
            assertTrue("$name: nothing sends", t.tapAll(program.root).none { it.startsWith("run") })
        }
    }

    @Test fun aLongLabelIsDrawnWholeNotCutAtTwoLines() {
        val label = "l".repeat(120)
        val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = listOf(label, "drop"))), pick = null)
        assertFalse("no maxLines on a label's text", t.textHasProp(program.root, "1 $label", "maxLines"))
        val model = LayoutModel(t, program)
        model.hits(324, 206.0)
        assertTrue("a maxLines cut is reported: ${model.cuts.map { it.take(10) }}", model.cuts.isEmpty())
    }

    private val third = ask("d3", "Who reviews it?", "cccccccccccc", labels = listOf("Ana", "Luis"))

    @Test fun aDragCutOffByACardChangeDoesNotMoveOrTurnTheNextCard() {
        // When the card changes, the keyed group drops the drag Box and no end or cancel of the drag ever runs.
        val t = tile(feed(first, second, third), pick = keyFirst)
        t.drag(program.root, -90.0)
        assertEquals(-90.0, (t.let("dragX") as Num).v, 0.0)
        t.set("f", feed(second, third))
        t.lines(program.root)
        assertEquals("the new card is not drawn shifted: the drag was for the old one", 0.0, (t.let("dragX") as Num).v, 0.0)
        t.drag(program.root, 10.0)
        t.dragEnd(program.root, vx = 0.0)
        assertEquals("a small drag on the new card does not turn it", keySecond, t.text("pick"))
    }

    @Test fun aLongLabelOnAnAskWhoseReplyIsRefusedIsDrawnWholeToo() {
        val label = "l".repeat(120)
        val t = tile(feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", labels = listOf(label, "drop"), replies = listOf("-rf", "ok"))), pick = null)
        assertTrue("the ask has no keys: ${t.lines(program.root)}", t.lines(program.root).any { it == "reply not shown: answer it in the terminal" })
        assertFalse("no maxLines on the plain label", t.textHasProp(program.root, "1 $label", "maxLines"))
        val model = LayoutModel(t, program)
        model.hits(324, 206.0)
        assertTrue("nothing cut: ${model.cuts.map { it.take(10) }}", model.cuts.isEmpty())
    }

    @Test fun aLongQuestionIsDrawnWholeBecauseTheCardScrolls() {
        val question = "q".repeat(2000)
        val t = tile(feed(ask("d1", question, "aaaaaaaaaaaa")), pick = null)
        assertTrue(question in t.lines(program.root))
        assertFalse("no maxLines on the question", t.textHasProp(program.root, question, "maxLines"))
        val model = LayoutModel(t, program)
        model.hits(324, 206.0)
        assertTrue("nothing cut: ${model.cuts.map { it.take(10) }}", model.cuts.isEmpty())
    }

    @Test fun anAskThatGetsANewSigStaysOnScreenAndItsKeysWait() {
        val t = tile(feed(first, second), pick = keySecond)
        t.clock = 5.0
        t.set("f", feed(first, ask("d2", "Which host runs the replay?", "dddddddddddd", labels = listOf("sg", "Sun", "Mars"))))
        assertEquals("the same ask, in its new version", "TMS|d2|dddddddddddd|0", t.text("pick"))
        t.clock = 5.3
        assertTrue("it changed, so its keys wait again: ${t.lines(program.root)}", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.clock = 6.1
        assertTrue(t.tap(program.root, "1 sg").single { it.startsWith("run") }.contains(""""sig":"dddddddddddd""""))
    }

    // The large tile, first on home (Ormus, 2026-11-30): the top three, the count and the last digest above the card.
    // A 5x9 tile on Saturn (1080x2400 at 420 dpi, rows of about 85 dp) is about 757 dp tall; a 5x8 about 672 and a 5x6
    // about 502 keep the small layout, where the card has the room.
    private val tallTile = 760

    private fun many(
        n: Int,
        word: String = "Question",
    ) = Array(n) { i -> ask("m$i", "$word $i", "%012x".format(i + 1), rank = if (i == 0) 1 else null) }

    private fun events(vararg e: Pair<Int, Boolean>) = """[{"src": "TMS", "events": [${e.joinToString { (ago, ok) -> """{"at": ${(now - ago).toLong()}, "ok": $ok}""" }}]}]"""

    @Test fun aTallTileListsTheFirstThreeAsksAndASmallOneOnlyTheCard() {
        val f = feed(*many(5))
        val tall = tile(f, pick = null, height = tallTile).lines(program.root)
        assertTrue("$tall", "5 wait on you" in tall && "rank 1" in tall)
        assertEquals("the card and the list: $tall", 2, tall.count { it == "Question 0" })
        assertTrue("$tall", "Question 1" in tall && "Question 2" in tall && "Question 3" !in tall)
        for (height in listOf(null, 230, 600, 680)) {
            val small = tile(f, pick = null, height = height).lines(program.root)
            assertTrue("$height: $small", "Question 0" in small && "Question 1" !in small)
        }
    }

    @Test fun aTapOnARowShowsThatAskSendsNothingAndItsKeysWait() {
        val t = tile(feed(*many(4)), pick = null, height = tallTile)
        t.clock = 10.0
        val did = t.tap(program.root, "Question 2")
        assertTrue("$did", did.none { it.startsWith("run") })
        assertEquals("TMS|m2|000000000003|0", t.text("pick"))
        t.clock = 10.3
        assertTrue("the ask that came waits", t.tap(program.root, "1 keep").none { it.startsWith("run") })
        t.clock = 11.1
        assertTrue(t.tap(program.root, "1 keep").single { it.startsWith("run") }.contains(""""id":"m2""""))
    }

    @Test fun theCardAndItsKeysStayInPlaceWhateverTheListAndTheDigestLineHold() {
        val long = "A long question that goes on ".repeat(12)
        val digests = listOf("[]", events(60 to true), events(90_000 to true, 60 to false), "null", "{}")
        for (width in listOf(324, 376)) {
            for (scale in listOf(1.0, 1.3)) {
                val first = ask("m0", "Question 0", "000000000001", rank = 1)
                val keys = HashSet<List<LayoutModel.Hit>>()
                for (others in listOf(emptyArray(), many(2).drop(1).toTypedArray(), many(3, long).drop(1).toTypedArray(), many(9, long).drop(1).toTypedArray())) {
                    for (d in digests) {
                        val t = tile(feed(first, *others, digests = d), pick = "TMS|m0|000000000001|0", width = width, height = tallTile)
                        keys += LayoutModel(t, program, scale).hits(width).filter { it.label.startsWith("1 keep") || it.label.startsWith("2 drop") }
                    }
                }
                assertEquals("width $width, font scale $scale: the live keys moved: $keys", 1, keys.size)
                assertEquals(2, keys.single().size)
            }
        }
    }

    @Test fun eachRowIsAFullTouchTargetAndMeetsNoOtherKey() {
        val t = tile(feed(*many(4)), pick = null, height = tallTile)
        val hits = LayoutModel(t, program).hits(360)
        val rows = hits.filter { it.label.endsWith("Question 0") || it.label == "Question 1" || it.label == "Question 2" }
        assertEquals("$hits", 3, rows.size)
        assertTrue("$rows", rows.all { it.y1 - it.y0 >= 48 })
        for (r in rows) assertTrue("$r", hits.none { it != r && it.meets(r) })
    }

    @Test fun inATallTileNoTextOfTheCardIsCutAndNoKeyIsSqueezed() {
        val digests = listOf(events(60 to true), events(90_000 to true, 30 to false), events(30 to false))
        for ((width, height) in listOf(324 to 676.0, 376 to 733.0)) {
            for (scale in listOf(1.0, 1.3)) {
                for (d in digests) {
                    val t = tile(feed(*many(4), digests = d), pick = "TMS|m0|000000000001|0", width = width, height = tallTile)
                    val model = LayoutModel(t, program, scale)
                    assertEquals("width $width, scale $scale", model.hits(width), model.hits(width, height))
                    assertTrue("width $width, scale $scale, $d: ${model.cuts}", model.cuts.isEmpty())
                }
            }
        }
    }

    @Test fun inTheSmallestTallTileATypicalAsksChoicesAreInViewWithoutAScroll() {
        // A question of two lines and three choices with short replies: what most asks are.
        val typical = ask("m0", "Which of the three hosts should run the nightly replay of the ledger?", "000000000001", rank = 1, labels = listOf("sg", "Sun", "Mars"))
        val choices = listOf("1 sg", "2 Sun", "3 Mars")
        // At font scale 1.0 (Saturn's, measured 2026-11-30) in the smallest tall tile on both widths, and at 1.3 in Saturn's
        // own 5x9 (376 x 733 dp of content).
        for ((width, height, scale) in listOf(Triple(324, 676.0, 1.0), Triple(376, 676.0, 1.0), Triple(376, 733.0, 1.3))) {
            run {
                val t = tile(feed(typical, *many(3).drop(1).toTypedArray(), digests = events(90_000 to true, 30 to false), remarkable = """[{"src": "TMS", "doc": "Replay plan", "sent": null, "review": 2}]"""), pick = null, width = width, height = 700)
                val model = LayoutModel(t, program, scale)
                val hits = model.hits(width, height)
                assertTrue("width $width, scale $scale: ${hits.map { it.label }}", hits.map { it.label }.containsAll(choices))
                assertTrue("width $width, scale $scale: out of view: ${model.hidden}", model.hidden.none { it in choices })
            }
        }
    }

    @Test fun anEventOfTheLastMinuteIsJustNow() {
        fun line(digests: String) = tile(feed(first, digests = digests), height = tallTile).lines(program.root).single { "digest" in it || "upload" in it }
        assertTrue(line(events(30 to true)), Regex("last digest \\d\\d:\\d\\d · just now").matches(line(events(30 to true))))
        assertEquals("digest upload failed just now", line(events(30 to false)))
        assertTrue(line(events(-120 to true)), line(events(-120 to true)).endsWith(" · just now"))
        assertTrue(line(events(-900 to true)), line(events(-900 to true)).endsWith(" · ahead of this phone's clock"))
    }

    @Test fun aSendOfAnotherDayNamesTheDay() {
        val t = tile(feed(first, digests = events(90_000 to true, 300 to false)), height = tallTile)
        val l = t.lines(program.root).single { "upload" in it }
        assertTrue(l, Regex("digest upload failed 5m ago · last sent \\S+ \\d\\d:\\d\\d").matches(l))
    }

    @Test fun aNoticeFromSgIsOneNotificationAndNothingElseIs() {
        val t = tile(feed(first))
        t.drawEverything(program.root)
        assertTrue("${t.actions}", t.actions.isEmpty())
        t.fire("alert", Json.parse("""{"n": 4, "kind": "rank1", "title": "TMS: decision d1 is rank 1", "text": "2 open decisions"}"""))
        assertEquals(1, t.actions.size)
        assertTrue("${t.actions}", t.actions.single().startsWith("notify ") && "TMS: decision d1 is rank 1" in t.actions.single() && "2 open decisions" in t.actions.single())
        t.actions.clear()
        for (odd in listOf("""{"n": 5}""", """{"n": 6, "title": null}""", """{"n": 7, "title": 7}""", "7", "[]", "\"text\"")) t.fire("alert", Json.parse(odd))
        assertTrue("${t.actions}", t.actions.isEmpty())
        assertEquals("a notice sends nothing and picks nothing", "", t.text("busy"))
        assertEquals(keyFirst, t.text("pick"))
    }

    @Test fun theDigestLineSaysWhenTheLastOneWentAndWhenAnUploadFailed() {
        fun line(
            digests: String,
            height: Int? = tallTile,
        ) = tile(feed(first, digests = digests), height = height).lines(program.root).filter { "digest" in it }
        assertTrue("${line(events(7200 to true, 300 to true))}", Regex("last digest \\d\\d:\\d\\d · 5m ago").matches(line(events(7200 to true, 300 to true)).single()))
        assertTrue("${line(events(7200 to true, 300 to false))}", Regex("digest upload failed 5m ago · last sent \\d\\d:\\d\\d").matches(line(events(7200 to true, 300 to false)).single()))
        assertEquals(listOf("digest upload failed 5m ago"), line(events(300 to false)))
        for (none in listOf("[]", "null", "{}", "7", """[{"src": "TMS"}]""", """[{"src": "TMS", "events": {}}]""", """[{"src": "TMS", "events": []}]""")) assertEquals(none, listOf("no digest yet"), line(none))
        assertEquals(emptyList<String>(), line(events(300 to true), height = null))
        val t = tile(feed(first, digests = events(300 to false)), height = tallTile)
        val ok = tile(feed(first, digests = events(300 to true)), height = tallTile)
        assertNotEquals("a failure stands out", t.colorOfText(program.root, line(events(300 to false)).single()), ok.colorOfText(program.root, line(events(300 to true)).single()))
    }

    // At my desk (Ormus, 2026-11-30: "an option that allows me to mark it as a blockage I can only do at my computer so it
    // doesnt keep coming back as the first option"): a key on the card marks the ask, which goes to the end of the order
    // until he takes the mark off or the ask changes. The mark lives on the phone, kept across restarts; nothing is sent.
    private val desk = "at my desk"
    private val top = "back to the top"

    private fun deskTile(vararg asks: String) = tile(feed(*asks)).also { it.clock = 5.0 }

    @Test fun theDeskKeyPutsTheAskLastAndShowsTheNextOneAndSendsNothing() {
        val t = deskTile(first, second)
        val taps = t.tap(program.root, desk)
        assertTrue("nothing sent: $taps", taps.none { it.startsWith("run") || it.startsWith("post") })
        assertEquals("the next ask is on the card", keySecond, t.text("pick"))
        val lines = t.lines(program.root)
        assertTrue("$lines", "Which host runs the replay?" in lines && "Ship the ledger first?" !in lines)
        assertTrue("the headline counts what still waits, the status how many wait at the desk: $lines", "1 waits on you" in lines && "1 at your desk" in lines)
        t.tap(program.root, "next")
        val back = t.lines(program.root)
        assertTrue("the marked ask comes after the others, and says so: $back", "Ship the ledger first?" in back && "at your desk" in back && t.hasKey(program.root, top))
    }

    @Test fun aMarkedAskIsLastOnEveryReadUntilBackToTheTop() {
        val t = deskTile(first, second)
        t.tap(program.root, desk)
        // A new tile reading the same feed with the mark kept (a restart): the unmarked ask is first.
        val u = tile(feed(first, second), pick = null, kept = mapOf("desk" to t.let("desk")))
        assertEquals("Which host runs the replay?", u.lines(program.root).first { it.endsWith("?") })
        u.set("pick", Str(keyFirst))
        u.clock = 5.0
        u.tap(program.root, top)
        assertEquals("the mark is off", 0, (u.let("desk") as Lst).items.size)
        val v = tile(feed(first, second), pick = null, kept = mapOf("desk" to u.let("desk")))
        assertEquals("Ship the ledger first?", v.lines(program.root).first { it.endsWith("?") })
    }

    @Test fun theMarkIsKeptAcrossRestarts() {
        val g = program.globals.single { it.name == "desk" }
        assertTrue("desk is a persist state: $g", g is Global.State && g.persist)
    }

    /** The mark holds the ask's signature: an agent that changes the ask puts it back at the top. */
    @Test fun anAskThatChangedComesBackToTheTop() {
        val t = deskTile(first, second)
        t.tap(program.root, desk)
        val changed = ask("d1", "Ship the ledger first, with the audit?", "cccccccccccc", recommended = 2)
        val u = tile(feed(changed, second), pick = null, kept = mapOf("desk" to t.let("desk")))
        assertEquals("Ship the ledger first, with the audit?", u.lines(program.root).first { it.endsWith("?") })
    }

    /** A second tap of a double tap lands on the next ask's desk key: it must not mark that one too. */
    @Test fun aDoubleTapOnTheDeskKeyMarksOneAsk() {
        val t = deskTile(first, second, ask("d3", "Third?", "dddddddddddd"))
        t.tap(program.root, desk)
        t.clock = 5.2
        t.tap(program.root, desk)
        assertEquals("one mark: ${t.let("desk")}", 1, (t.let("desk") as Lst).items.size)
        t.clock = 6.0
        t.tap(program.root, desk)
        assertEquals(2, (t.let("desk") as Lst).items.size)
    }

    @Test fun aMarkForAnAskThatIsGoneIsDroppedOnTheNextRead() {
        val t = deskTile(first, second)
        t.tap(program.root, desk)
        t.fire("f", feed(second))
        assertEquals(0, (t.let("desk") as Lst).items.size)
        // A read that fails keeps the marks: no list is not an empty list.
        val u = deskTile(first, second)
        u.tap(program.root, desk)
        u.fire("f", Json.parse("""{"ok": false, "code": 0, "out": null}"""))
        assertEquals(1, (u.let("desk") as Lst).items.size)
    }

    /** While a send waits for sg, the desk key is dimmed and does nothing: the card the answer is for stays on screen. */
    @Test fun theDeskKeyWaitsWhileASendIsOnItsWay() {
        val t = deskTile(first, second)
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.tap(program.root, desk)
        assertEquals(0, (t.let("desk") as Lst).items.size)
        assertEquals(keyFirst, t.text("pick"))
        assertTrue((t.opacityOf(program.root, desk) ?: 1.0) < 1.0)
    }

    /**
     * When sg cannot read one orchestrator's asks file (mid-edit, a JSON slip), the feed still answers, with that source in
     * `unread` and none of its asks: its marks must stay (the review of 73ea119b measured them all wiped).
     */
    @Test fun aSourceSgCouldNotReadKeepsItsMarks() {
        val t = deskTile(first, second)
        t.tap(program.root, desk)
        t.fire("f", Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${(now - 10).toLong()}, "errors": 1, "unread": ["TMS"], "remarkable": [], "digests": [], "asks": []}}"""))
        assertEquals("the TMS mark stays", 1, (t.let("desk") as Lst).items.size)
        t.fire("f", feed(first, second))
        assertEquals("and holds on the next good read", 1, (t.let("desk") as Lst).items.size)
    }

    /** A double tap on the desk key changes one mark, once: never on and off again, never two asks. */
    @Test fun aDoubleTapOnTheDeskKeyChangesOneMarkOnce() {
        val only = deskTile(first)
        only.tap(program.root, desk)
        only.clock = 5.2
        // The key reads "back to the top" now: the second tap of the double tap lands on it.
        only.tap(program.root, top)
        assertEquals("the only ask stays marked", 1, (only.let("desk") as Lst).items.size)
        val t = deskTile(first, second)
        t.tap(program.root, desk)
        t.clock = 7.0
        t.tap(program.root, "next")
        assertEquals(keyFirst, t.text("pick"))
        t.clock = 9.0
        t.tap(program.root, top)
        t.clock = 9.2
        t.tap(program.root, desk)
        assertEquals("the mark is off and stays off", 0, (t.let("desk") as Lst).items.size)
        assertEquals("the same ask on screen", keyFirst, t.text("pick"))
    }

    /** With one ask left, the desk key keeps its half of the row: a tap meant for next never lands on it. */
    @Test fun theDeskKeyKeepsItsPlaceWithOneAskOrMore() {
        for (width in listOf(324, 360, 376)) {
            val one = LayoutModel(deskTile(first), program).hits(width).single { it.label == desk }
            val two = LayoutModel(deskTile(first, second), program).hits(width).single { it.label == desk }
            assertEquals("width $width", two, one)
        }
    }

    /** Marking an ask shows the one after it (round to the first), as next does: one he skipped does not come back. */
    @Test fun markingAnAskShowsTheOneAfterIt() {
        val third = ask("d3", "Third?", "dddddddddddd")
        val keyThird = "TMS|d3|dddddddddddd|0"
        val t = tile(feed(first, second, third), pick = keySecond).also { it.clock = 5.0 }
        t.tap(program.root, desk)
        assertEquals(keyThird, t.text("pick"))
        t.clock = 7.0
        t.tap(program.root, desk)
        assertEquals("from the last, round to the first", keyFirst, t.text("pick"))
    }

    @Test fun nextTheDeskKeyAndTheIgnoreKeyShareOneRowAndMeetNoOtherKey() {
        for (width in listOf(324, 376)) {
            for (scale in listOf(1.0, 1.3)) {
                val hits = LayoutModel(tile(feed(first, second), pick = null, width = width), program, scale).hits(width)
                val row = listOf("next", desk, ignore).map { l -> hits.single { it.label == l } }
                assertEquals("width $width, scale $scale: one row: $row", 1, row.map { it.y0 }.toSet().size)
                for (k in row) assertTrue("width $width, scale $scale: $k meets ${hits.filter { it != k && it.meets(k) }}", hits.none { it != k && it.meets(k) })
                assertTrue("width $width, scale $scale: $row", row.all { it.x1 - it.x0 >= 48 })
            }
        }
        // A marked ask's desk key reads "back to the top", the longest word of the row: whole wherever it was whole with
        // two keys in the row (not on a 360 dp phone at font scale 1.3, where it was cut before too).
        for ((width, scale) in listOf(324 to 1.0, 376 to 1.0, 376 to 1.3)) {
            val marked = tile(feed(first, second), pick = keyFirst, width = width, kept = mapOf("desk" to Lst(listOf(Str(keyFirst)))))
            val model = LayoutModel(marked, program, scale)
            assertTrue("width $width, scale $scale", model.hits(width).any { it.label == top })
            assertTrue("width $width, scale $scale: ${model.cuts}", model.cuts.isEmpty())
        }
    }

    // Ignore (Ormus, 2026-12-05: "the wait on you widget needs a skip or ignore option"): a key on the card takes the ask
    // off the tile without an answer. It stays off, on the phone only and across restarts, until the ask changes or is
    // gone; nothing is sent and no agent is told. When nothing else waits, a key brings the ignored asks back.
    private val ignore = "ignore"
    private val bringBack = "show 1 ignored"

    private fun ignoredOf(t: TileHost) = (t.let("ignored") as Lst).items.size

    @Test fun theIgnoreKeyTakesTheAskOffTheTileShowsTheNextOneAndSendsNothing() {
        val t = deskTile(first, second)
        val taps = t.tap(program.root, ignore)
        assertTrue("nothing sent: $taps", taps.none { it.startsWith("run") || it.startsWith("post") })
        assertEquals("the next ask is on the card", keySecond, t.text("pick"))
        val lines = t.lines(program.root)
        assertTrue("$lines", "Which host runs the replay?" in lines && "Ship the ledger first?" !in lines)
        assertTrue("the headline counts what still waits, the status how many he ignored: $lines", "1 waits on you" in lines && "1 ignored" in lines)
        assertFalse("one ask is left: there is no next to go to", t.hasKey(program.root, "next"))
        t.clock = 5.3
        assertTrue("the ask that came waits", t.tap(program.root, "1 sg").none { it.startsWith("run") })
    }

    @Test fun ignoringAnAskShowsTheOneAfterItAsNextDoes() {
        val t = tile(feed(first, second, third), pick = keySecond).also { it.clock = 5.0 }
        t.tap(program.root, ignore)
        assertEquals("the ask after the ignored one, not the first", "TMS|d3|cccccccccccc|0", t.text("pick"))
        t.clock = 7.0
        t.tap(program.root, ignore)
        assertEquals("from the last, round to the first", keyFirst, t.text("pick"))
    }

    @Test fun aTakesSendKeyWaitsWhenTheBringBackRowAboveItLeaves() {
        val t = deskTile(first, second)
        t.tap(program.root, ignore)
        speakTo(t, "ship it", stopAt = 9.0)
        assertEquals(keySecond, t.text("voiceFor"))
        t.clock = 20.0
        t.tap(program.root, bringBack)
        assertEquals(0, ignoredOf(t))
        t.clock = 20.3
        assertTrue("the speak row moved up: ${t.actions}", t.tap(program.root, "send").none { it.startsWith("run") })
        assertEquals("the shown text stays", "ship it", t.text("spoken"))
        t.clock = 20.8
        assertEquals(1, t.tap(program.root, "send").count { it.startsWith("run") })
    }

    @Test fun anIgnoredAskStaysOffAcrossRestartsUntilItChanges() {
        val g = program.globals.single { it.name == "ignored" }
        assertTrue("ignored is a persist state: $g", g is Global.State && g.persist)
        val t = deskTile(first, second)
        t.tap(program.root, ignore)
        // A new tile reading the same feed with the list kept (a restart).
        val u = tile(feed(first, second), pick = null, kept = mapOf("ignored" to t.let("ignored")))
        assertTrue("${u.lines(program.root)}", "Ship the ledger first?" !in u.lines(program.root) && "1 ignored" in u.lines(program.root))
        assertTrue("and no tap answers it", u.tapAll(program.root).none { it.contains(""""id":"d1"""") })
        val changed = ask("d1", "Ship the ledger first, with the audit?", "cccccccccccc", recommended = 2)
        val v = tile(feed(changed, second), pick = null, kept = mapOf("ignored" to t.let("ignored")))
        assertEquals("an ask an agent changed comes back", "Ship the ledger first, with the audit?", v.lines(program.root).first { it.endsWith("?") })
    }

    /** A second tap of a double tap lands on the next ask's ignore key, or on its desk key: it must change nothing. */
    @Test fun aDoubleTapOnTheIgnoreKeyIgnoresOneAsk() {
        val t = deskTile(first, second, ask("d3", "Third?", "dddddddddddd"))
        t.tap(program.root, ignore)
        t.clock = 5.2
        t.tap(program.root, ignore)
        assertEquals("one ask ignored: ${t.let("ignored")}", 1, ignoredOf(t))
        t.tap(program.root, desk)
        assertEquals("nor is the next one marked", 0, (t.let("desk") as Lst).items.size)
        t.clock = 6.0
        t.tap(program.root, ignore)
        assertEquals(2, ignoredOf(t))
    }

    @Test fun theIgnoreKeyWaitsWhileASendIsOnItsWayAndAfterAnotherAskCame() {
        val t = deskTile(first, second)
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.tap(program.root, ignore)
        assertEquals("the card the answer is for stays", 0, ignoredOf(t))
        assertEquals(keyFirst, t.text("pick"))
        assertTrue((t.opacityOf(program.root, ignore) ?: 1.0) < 1.0)
        val u = tile(feed(first, second))
        u.clock = 10.0
        u.tap(program.root, "next")
        u.clock = 10.3
        u.tap(program.root, ignore)
        assertEquals("a double tap on next never ignores the next ask", 0, ignoredOf(u))
        u.clock = 10.8
        u.tap(program.root, ignore)
        assertEquals(1, ignoredOf(u))
    }

    @Test fun whenNothingElseWaitsAKeyBringsTheIgnoredAsksBackAndTheirKeysWait() {
        val t = deskTile(first)
        t.tap(program.root, ignore)
        val lines = t.lines(program.root)
        assertTrue("$lines", "decisions" in lines && "nothing waits on you" in lines && t.hasKey(program.root, bringBack))
        t.clock = 5.3
        t.tap(program.root, bringBack)
        assertEquals("the second tap of a double tap on ignore does not bring it back", 1, ignoredOf(t))
        t.clock = 9.0
        val taps = t.tap(program.root, bringBack)
        assertTrue("nothing sent: $taps", taps.none { it.startsWith("run") || it.startsWith("post") })
        assertEquals(0, ignoredOf(t))
        assertTrue("${t.lines(program.root)}", "Ship the ledger first?" in t.lines(program.root) && "1 waits on you" in t.lines(program.root))
        t.clock = 9.3
        assertTrue("the ask that came back waits", t.tap(program.root, "2 drop").none { it.startsWith("run") })
        t.clock = 10.1
        assertEquals(1, t.tap(program.root, "2 drop").count { it.startsWith("run") })
    }

    /** An ask ignored by a slip is never lost while others wait: the key is on every card while one is ignored. */
    @Test fun whileOthersWaitTheSameKeyIsOnTheCardAndTheAskComesBackAtItsPlace() {
        val t = deskTile(first, second, third)
        assertFalse("nothing ignored, no key: ${t.lines(program.root)}", t.lines(program.root).any { it.startsWith("show") })
        t.tap(program.root, ignore)
        assertEquals(keySecond, t.text("pick"))
        assertTrue("${t.lines(program.root)}", t.hasKey(program.root, bringBack) && "1 of 2" in t.lines(program.root))
        t.clock = 5.3
        t.tap(program.root, bringBack)
        assertEquals("the second tap of a double tap on ignore lands on it and does nothing", 1, ignoredOf(t))
        t.clock = 9.0
        val taps = t.tap(program.root, bringBack)
        assertTrue("nothing sent: $taps", taps.none { it.startsWith("run") || it.startsWith("post") })
        assertEquals(0, ignoredOf(t))
        val lines = t.lines(program.root)
        assertEquals("the card he was on stays", keySecond, t.text("pick"))
        assertTrue("and the ask is back before it, where the feed lists it: $lines", "2 of 3" in lines && "3 wait on you" in lines && lines.none { it.startsWith("show") })
        // The row left, and the speak row moved up under the thumb: the mic, the choices and the keys beside it wait.
        t.clock = 9.3
        assertTrue("the mic", t.tap(program.root, mic).none { it.startsWith("speech") })
        assertTrue("a choice", t.tap(program.root, "1 sg").none { it.startsWith("run") })
        t.tap(program.root, ignore)
        assertEquals("the ignore key", 0, ignoredOf(t))
        // While a send waits for sg it is dimmed and does nothing.
        val u = deskTile(first, second)
        u.tap(program.root, ignore)
        u.clock = 9.0
        u.set("busy", Str(keySecond))
        u.set("busyAt", Num(now))
        u.tap(program.root, bringBack)
        assertEquals(1, ignoredOf(u))
        assertTrue((u.opacityOf(program.root, bringBack) ?: 1.0) < 1.0)
    }

    @Test fun theBringBackKeyIsAFullTouchTargetAboveTheSpeakRowAndMovesNothingAboveIt() {
        for (width in listOf(324, 376)) {
            for (scale in listOf(1.0, 1.3)) {
                val plain = LayoutModel(tile(feed(second, third), pick = keySecond, width = width), program, scale).hits(width)
                val t = tile(feed(first, second, third), pick = keySecond, width = width, kept = mapOf("ignored" to Lst(listOf(Str(keyFirst)))))
                val model = LayoutModel(t, program, scale)
                val hits = model.hits(width)
                val key = hits.single { it.label == bringBack }
                assertTrue("width $width, scale $scale: $key", key.y1 - key.y0 >= 32 && key.x1 - key.x0 >= 200 && hits.none { it != key && it.meets(key) })
                assertTrue("under the row of next, above the speak row", key.y0 >= hits.single { it.label == ignore }.y1 && key.y1 <= hits.single { it.label == mic }.y0)
                val above = setOf("1 sg", "2 Sun", "3 Mars", "next", desk, ignore)
                assertEquals("width $width, scale $scale: nothing above it moves", plain.filter { it.label in above }, hits.filter { it.label in above })
                assertTrue("width $width, scale $scale: ${model.cuts}", model.cuts.isEmpty())
            }
        }
    }

    @Test fun anIgnoredAskThatIsGoneIsDroppedOnTheNextGoodReadOnly() {
        val t = deskTile(first, second)
        t.tap(program.root, ignore)
        t.fire("f", feed(second))
        assertEquals(0, ignoredOf(t))
        // A read that fails keeps the list: no list is not an empty list.
        val u = deskTile(first, second)
        u.tap(program.root, ignore)
        u.fire("f", Json.parse("""{"ok": false, "code": 0, "out": null}"""))
        assertEquals(1, ignoredOf(u))
        // A source sg could not read this time sends no asks, which is no sign they are gone.
        val v = deskTile(first, second)
        v.tap(program.root, ignore)
        v.fire("f", Json.parse("""{"ok": true, "code": 200, "out": {"generated": ${(now - 10).toLong()}, "errors": 1, "unread": ["TMS"], "remarkable": [], "digests": [], "asks": []}}"""))
        assertEquals(1, ignoredOf(v))
        v.fire("f", feed(first, second))
        assertEquals("and holds on the next good read", 1, ignoredOf(v))
    }

    @Test fun anIgnoredAskIsNotCountedNotListedAndSaidBesideTheDeskCount() {
        val t = tile(feed(*many(4)), pick = null, height = tallTile).also { it.clock = 5.0 }
        t.tap(program.root, ignore)
        val lines = t.lines(program.root)
        assertTrue("$lines", "3 wait on you" in lines && "Question 0" !in lines)
        assertEquals("the list holds the next three: $lines", listOf("Question 1", "Question 2", "Question 3"), lines.filter { it.startsWith("Question") }.distinct())
        t.clock = 7.0
        t.tap(program.root, desk)
        // The status has room for one count: the desk count there, the ignored count on the bring-back key.
        assertTrue("${t.lines(program.root)}", "1 at your desk" in t.lines(program.root) && "show 1 ignored" in t.lines(program.root) && "2 wait on you" in t.lines(program.root))
    }

    /** The status beside the headline is no longer than it was, so the headline is whole (the review of c7785293 measured it cut). */
    @Test fun withADeskMarkAndAnIgnoredAskTheHeadlineIsWhole() {
        for ((width, scale) in listOf(324 to 1.0, 376 to 1.0, 376 to 1.3)) {
            val t = tile(feed(first, second, third, ask("d4", "Fourth?", "eeeeeeeeeeee")), pick = "TMS|d3|cccccccccccc|0", width = width, kept = mapOf("desk" to Lst(listOf(Str(keyFirst))), "ignored" to Lst(listOf(Str(keySecond)))))
            val model = LayoutModel(t, program, scale)
            model.hits(width)
            assertTrue("${t.lines(program.root)}", "2 wait on you" in t.lines(program.root) && "1 at your desk" in t.lines(program.root) && "show 1 ignored" in t.lines(program.root))
            assertTrue("width $width, scale $scale: ${model.cuts}", model.cuts.isEmpty())
        }
    }

    // The speak row (Ormus, 2026-11-30: "add another option for all cards where I can speak into it"): a key that starts
    // the launcher's own dictation for the ask on screen, the whole text shown, and a send key that only his tap works.
    // sg's decide tool takes {src, id, sig, text} (ormus-feeds PR #44) and answers as for a choice.
    private val mic = "🎤 speak"
    private val stop = "⏹ stop"

    /** He taps the mic, speaks, taps stop at [stopAt] and sg's voice answers with [said]: what the launcher does, step by step. */
    private fun speakTo(
        t: TileHost,
        said: String,
        stopAt: Double = 5.0,
    ) {
        t.clock = stopAt - 2.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        t.clock = stopAt
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        t.dictated("voice", said)
    }

    private fun sends(t: TileHost) = t.actions.filter { it.startsWith("run") }

    @Test fun anAskWithASigOffersTheSpeakKeyAndOneWithoutDoesNot() {
        val t = tile(feed(first))
        assertTrue("${t.lines(program.root)}", t.hasKey(program.root, mic))
        val unsigned = tile(feed(ask("d9", "No sig?", "")), pick = "TMS|d9||0")
        assertFalse("an ask the tool would refuse has no speak key: ${unsigned.lines(program.root)}", unsigned.hasKey(program.root, mic))
    }

    @Test fun theSpeakKeyIsMercuriosVoiceKeyNodeNotATextKey() {
        val t = tile(feed(first))
        assertEquals(1, t.voiceKeys(program.root))
        val key = LayoutModel(t, program).hits(324).single { it.label == mic }
        assertEquals("48 dp wide, 46 tall: $key", 48.0, key.x1 - key.x0, 0.01)
        assertEquals(46.0, key.y1 - key.y0, 0.01)
        assertTrue("it reads the dictation's state: ${program.commands}", program.commands.any { it.contains("microphone") })
        assertEquals("no speak row on an ask the tool would refuse", 0, tile(feed(ask("d9", "No sig?", "")), pick = "TMS|d9||0").voiceKeys(program.root))
    }

    @Test fun aFailedTakeIsOneRedLineWithDismissThatClearsItAndCancels() {
        val t = tile(feed(first))
        t.tap(program.root, mic)
        t.hear("voice", error = "sg doesn't answer")
        val lines = t.lines(program.root)
        assertTrue("$lines", "sg doesn't answer" in lines && t.hasKey(program.root, "dismiss"))
        assertNotEquals(t.colorOfText(program.root, "TMS"), t.colorOfText(program.root, "sg doesn't answer"))
        t.actions.clear()
        assertEquals(listOf("speech cancel"), t.tap(program.root, "dismiss"))
        assertEquals("", t.text("voiceFor"))
    }

    @Test fun theMicKeyStartsTheDictationAndTheSameKeyStopsIt() {
        val t = tile(feed(first))
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
        t.hear("voice", listening = true, text = "ship the led")
        val lines = t.lines(program.root)
        assertTrue("the key reads stop while it listens: $lines", stop in lines && mic !in lines)
        assertTrue("the live text shows under it, muted: $lines", "ship the led" in lines)
        assertEquals(t.colorOfText(program.root, "TMS"), t.colorOfText(program.root, "ship the led"))
        t.clock = 5.0
        assertEquals(listOf("speech stop"), t.tap(program.root, stop))
    }

    @Test fun theWholeFinalTextShowsJoinedByOneSpaceAndTrimmedThenSendAndCancel() {
        val t = tile(feed(first))
        speakTo(t, "  ship it\n\n  tonight \n")
        val lines = t.lines(program.root)
        assertTrue("the line sg will type, joined and trimmed: $lines", "Answer to d1: ship it tonight" in lines)
        assertTrue("$lines", t.hasKey(program.root, "send") && t.hasKey(program.root, "cancel"))
        assertTrue("nothing went by the dictation itself: ${t.actions}", sends(t).isEmpty())
    }

    @Test fun theSendKeyRunsTheDecideToolWithSrcIdSigAndTheShownText() {
        val t = tile(feed(first))
        speakTo(t, "ship it\ntonight")
        t.clock = 6.0
        val sent = t.tap(program.root, "send").single()
        assertTrue(sent, sent.contains("sg projects/ormus-feeds/bin/decide -"))
        assertTrue("stdin is exactly {src, id, sig, text}: $sent", sent.contains("""'{"src":"TMS","id":"d1","sig":"aaaaaaaaaaaa","text":"ship it tonight"}'"""))
        assertEquals("one send at a time, and it is this ask's", keyFirst, t.text("busy"))
        assertTrue("the key shows it is on its way: ${t.lines(program.root)}", "…" in t.lines(program.root))
        assertTrue("a second tap sends nothing", sends(t).size == 1 && t.tap(program.root, "…").none { it.startsWith("run") })
        assertTrue("and no choice goes meanwhile", t.tap(program.root, "2 drop").none { it.startsWith("run") })
    }

    @Test fun aSendKeyTappedWithinSevenTenthsOfASecondOfTheStopTapDoesNothing() {
        val t = tile(feed(first))
        speakTo(t, "ship it", stopAt = 5.0)
        t.clock = 5.5
        assertTrue("0.5 s", t.tap(program.root, "send").none { it.startsWith("run") })
        t.clock = 5.8
        assertEquals("0.7 s: it sends", 1, t.tap(program.root, "send").count { it.startsWith("run") })
    }

    @Test fun theSendKeyNeverSitsWhereTheStopKeyWasAndTheTextIsBetween() {
        val t = tile(feed(first))
        t.tap(program.root, mic)
        t.hear("voice", listening = true)
        for ((width, scale) in listOf(324 to 1.0, 376 to 1.3)) {
            val stopKey = LayoutModel(t, program, scale).hits(width).single { it.label == stop }
            val u = tile(feed(first))
            speakTo(u, "ship it")
            val hits = LayoutModel(u, program, scale).hits(width)
            val send = hits.single { it.label == "send" }
            assertFalse("width $width, scale $scale: $stopKey $send", stopKey.meets(send))
            assertTrue("the shown text is between: $stopKey $send", send.y0 >= stopKey.y1 + 8)
            assertFalse("nor the cancel key", stopKey.meets(hits.single { it.label == "cancel" }))
            assertEquals("the mic key is where the stop key was", stopKey.copy(label = mic), hits.single { it.label == mic })
        }
    }

    @Test fun nothingAboveTheSpeakRowMovesInAnyOfItsStates() {
        val above = setOf("1 keep", "2 drop", "next")
        val t = tile(feed(first, second))
        val idle = LayoutModel(t, program).hits(324)
        assertEquals(3, idle.count { it.label in above })
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "a long live text ".repeat(6))
        val listening = LayoutModel(t, program).hits(324)
        t.clock = 5.0
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        t.dictated("voice", "ship it tonight, and say why ".repeat(5))
        val shown = LayoutModel(t, program).hits(324)
        t.clock = 6.0
        t.tap(program.root, "send")
        val sending = LayoutModel(t, program).hits(324)
        t.fire("reply", answer("""{"ok": false, "r": "refused", "why": "no"}""", n = (t.let("sentMark") as Num).v.toInt()))
        val told = LayoutModel(t, program).hits(324)
        for ((name, hits) in mapOf("listening" to listening, "text shown" to shown, "sending" to sending, "the answer back" to told)) {
            assertEquals("$name: the keys above the speak row moved", idle.filter { it.label in above }, hits.filter { it.label in above })
        }
        assertEquals("the speak key stays where it was in every state", idle.single { it.label == mic }.copy(label = ""), listening.single { it.label == stop }.copy(label = ""))
        assertEquals("while he reads how it went the send key stays put", shown.single { it.label == "send" }, told.single { it.label == "send" })
    }

    @Test fun aDictationBelongsToItsAskAndAnotherCardOnScreenDropsTheTextAndCancelsIt() {
        for (leave in listOf("next", "swipe", "feed")) {
            val t = tile(feed(first, second))
            speakTo(t, "ship it")
            assertEquals(keyFirst, t.text("voiceFor"))
            t.actions.clear()
            when (leave) {
                "next" -> t.tap(program.root, "next")
                "swipe" -> { t.drag(program.root, -100.0); t.dragEnd(program.root, vx = 0.0) }
                else -> t.set("f", feed(second))
            }
            val lines = t.lines(program.root)
            assertFalse("$leave: the words stay with the ask they were spoken on: $lines", "Answer to d1: ship it" in lines || t.hasKey(program.root, "send"))
            assertTrue("$leave: the dictation is cancelled: ${t.actions}", "speech cancel" in t.actions)
            assertEquals("", t.text("voiceFor"))
        }
        // Back on the first ask, nothing of it is left.
        val t = tile(feed(first, second))
        speakTo(t, "ship it")
        t.tap(program.root, "next")
        t.set("pick", Str(keyFirst))
        assertFalse(t.hasKey(program.root, "send"))
    }

    @Test fun aSendDrawnForOneAskNeverGoesForAnotherOneAFeedReadPutInItsPlace() {
        val t = tile(feed(first, second))
        speakTo(t, "ship it")
        t.clock = 6.0
        val send = t.drawnNow(program.root, "send")
        t.set("f", feed(second))
        assertTrue("it did not send for the ask that is on screen now: ${send()}", sends(t).isEmpty())
        // The same when the ask only got a new sig.
        val u = tile(feed(first))
        speakTo(u, "ship it")
        u.clock = 6.0
        val send2 = u.drawnNow(program.root, "send")
        u.set("f", feed(ask("d1", "Ship the ledger first, now with the audit?", "cccccccccccc", recommended = 2)))
        assertTrue("${send2()}", sends(u).isEmpty())
    }

    @Test fun aFinalTextThatComesForAnotherAskIsDroppedAndNothingSendsByATrigger() {
        val t = tile(feed(first, second))
        t.tap(program.root, mic)
        t.hear("voice", listening = true)
        t.tap(program.root, "next")
        t.clock = 5.0
        t.dictated("voice", "late words")
        assertFalse("${t.lines(program.root)}", "late words" in t.lines(program.root))
        assertEquals("", t.text("spoken"))
        // A final text with no dictation started from a key (voiceFor empty) shows nowhere either.
        val u = tile(feed(first))
        u.dictated("voice", "words from nowhere")
        assertFalse("${u.lines(program.root)}", "words from nowhere" in u.lines(program.root))
        assertTrue("${u.actions}", sends(u).isEmpty())
    }

    @Test fun cancelDropsTheTextAndASecondDictationReplacesIt() {
        val t = tile(feed(first))
        speakTo(t, "ship it")
        assertEquals(listOf("speech cancel"), t.tap(program.root, "cancel"))
        assertEquals("", t.text("spoken"))
        assertFalse(t.hasKey(program.root, "send"))
        speakTo(t, "first take", stopAt = 9.0)
        t.clock = 20.0
        t.tap(program.root, mic)
        assertFalse("a new take clears the old text: ${t.lines(program.root)}", "Answer to d1: first take" in t.lines(program.root))
    }

    @Test fun aTextTheToolWouldRefuseIsShownWithTheReasonAndHasNoSendKey() {
        val reason = "this text cannot be sent: say it again, or answer in the terminal"
        for (bad in listOf("a".repeat(487), "ends with a slash \\", "right to left \u202e")) {
            val t = tile(feed(first))
            speakTo(t, bad)
            val lines = t.lines(program.root)
            assertTrue("${bad.take(20)}: $lines", reason in lines)
            assertFalse("${bad.take(20)}: no send key", t.hasKey(program.root, "send"))
            assertTrue("${bad.take(20)}: but he can still cancel it", t.hasKey(program.root, "cancel"))
            t.clock = 6.0
            assertTrue(sends(t).isEmpty())
        }
        val edge = tile(feed(first))
        speakTo(edge, "a".repeat(486))
        assertTrue("500 characters in all go", edge.hasKey(program.root, "send"))
        // The check is on the whole line sg types, "Answer to d1: " and the text: 14 + 486 = 500; one more is refused.
        // sg checks the bare text as well (bin/decide:121), so a text that starts with a command character is refused
        // even behind the prefix: shown with the reason, no send key. The JSON carries the bare text.
        val slash = tile(feed(first))
        speakTo(slash, "/clear it")
        assertTrue("${slash.lines(program.root)}", "Answer to d1: /clear it" in slash.lines(program.root) && reason in slash.lines(program.root))
        assertFalse(slash.hasKey(program.root, "send"))
        val plain = tile(feed(first))
        speakTo(plain, "clear it/")
        plain.clock = 6.0
        assertTrue(plain.tap(program.root, "send").single().contains(""""text":"clear it/"}'"""))
        // The voice service can start a text with a space: it is trimmed before it shows.
        val spaced = tile(feed(first))
        speakTo(spaced, " \n hello there")
        assertTrue("${spaced.lines(program.root)}", "Answer to d1: hello there" in spaced.lines(program.root))
        val empty = tile(feed(first))
        speakTo(empty, " \n ")
        assertFalse("nothing heard, nothing to send: ${empty.lines(program.root)}", empty.hasKey(program.root, "send"))
    }

    /** An ask answered by a choice key while the mic is on leaves the screen with its speak key: the take ends with it. */
    @Test fun aChoiceSentWhileItListensEndsTheTakeAsTheAskCloses() {
        val t = tile(feed(first, second))
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        // The choice key's send, as sentClosesTheAskAndTheNextOneShowsAndItsKeysWait sets it.
        t.set("sentFor", Str(keyFirst))
        t.set("sentMark", Num(5.0))
        t.set("busy", Str(keyFirst))
        t.set("busyAt", Num(now))
        t.actions.clear()
        t.fire("reply", answer("""{"ok": true, "r": "sent"}"""))
        assertTrue("the mic goes off with the ask: ${t.actions}", "speech cancel" in t.actions)
        assertEquals("", t.text("voiceFor"))
        // A choice that did not go keeps the ask, its speak key and the take.
        val u = tile(feed(first, second))
        u.tap(program.root, mic)
        u.hear("voice", listening = true, text = "so far")
        u.set("sentFor", Str(keyFirst))
        u.set("sentMark", Num(5.0))
        u.set("busy", Str(keyFirst))
        u.set("busyAt", Num(now))
        u.actions.clear()
        u.fire("reply", answer("""{"ok": false, "r": "failed", "why": "tool crashed"}"""))
        assertFalse("${u.actions}", "speech cancel" in u.actions)
        assertEquals(keyFirst, u.text("voiceFor"))
    }

    /**
     * sg's decide tool checks the bare text with its sendable rule as well as the whole line (ormus-feeds bin/decide:121):
     * the line "Answer to d1: -x" passes the line check, the bare "-x" does not, and sg refuses it.
     */
    @Test fun aTextSgWouldRefuseByItselfHasNoSendKeyEvenBehindThePrefix() {
        val reason = "this text cannot be sent: say it again, or answer in the terminal"
        for (bad in listOf("-rf all of it", "! now", "# heading", "@claude ship", "? why")) {
            val t = tile(feed(first))
            speakTo(t, bad)
            val lines = t.lines(program.root)
            assertTrue("$bad: $lines", reason in lines)
            assertFalse("$bad: no send key", t.hasKey(program.root, "send"))
            assertTrue("$bad: but he can still cancel it", t.hasKey(program.root, "cancel"))
            assertTrue("$bad: ${t.actions}", sends(t).isEmpty())
        }
    }

    /**
     * The send key does nothing for 0.7 s after the text shows, however long sg took: the text moves what was under the
     * speak key, and a tap meant for that lands on nothing (the review of b2c6abb1).
     */
    @Test fun aSendTapWithinSevenTenthsOfASecondOfTheTextShowingDoesNothing() {
        val t = tile(feed(first))
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        t.clock = 5.0
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        t.clock = 9.0
        t.dictated("voice", "ship it")
        t.clock = 9.3
        assertTrue("0.3 s after the text showed: ${t.actions}", t.tap(program.root, "send").none { it.startsWith("run") })
        t.clock = 9.8
        assertEquals(1, t.tap(program.root, "send").count { it.startsWith("run") })
    }

    /** A double tap on next must not start the next ask's mic: the mic waits 0.7 s after another ask shows. */
    @Test fun aMicTappedWithinSevenTenthsOfASecondOfAnotherAskShowingStartsNothing() {
        val t = tile(feed(first, second))
        t.clock = 10.0
        t.tap(program.root, "next")
        assertEquals(keySecond, t.text("pick"))
        t.clock = 10.3
        assertTrue("a double tap on next: ${t.actions}", t.tap(program.root, mic).none { it.startsWith("speech") })
        t.clock = 10.8
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
    }

    /** A good answer that comes late for another ask (the clock freed the keys) leaves a take on the ask on screen alone. */
    @Test fun aLateGoodAnswerForAnotherAskLeavesATakeOnThisOneAlone() {
        val t = tile(feed(first, second))
        t.set("sentFor", Str(keySecond))
        t.set("sentMark", Num(5.0))
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        t.actions.clear()
        t.fire("reply", answer("""{"ok": true, "r": "sent"}"""))
        assertFalse("${t.actions}", "speech cancel" in t.actions)
        assertEquals(keyFirst, t.text("voiceFor"))
    }

    /** Whatever changes the card while a take is shown (a feed read, a choice's answer) makes the send key wait 0.7 s. */
    @Test fun aFeedReadOrAChoicesAnswerMakesTheTakesSendKeyWait() {
        for (what in listOf("read", "failed")) {
            val t = tile(feed(first))
            speakTo(t, "ship it")
            t.clock = 20.0
            if (what == "read") {
                t.fire("f", feed(ask("d1", "Ship the ledger first?", "aaaaaaaaaaaa", recommended = 2, review = true)))
            } else {
                t.set("sentFor", Str(keyFirst))
                t.set("sentMark", Num(5.0))
                t.set("busy", Str(keyFirst))
                t.set("busyAt", Num(now))
                t.fire("reply", answer("""{"ok": false, "r": "failed", "why": "tool crashed"}"""))
            }
            t.actions.clear()
            t.clock = 20.3
            assertTrue("$what: 0.3 s after: ${t.actions}", t.tap(program.root, "send").none { it.startsWith("run") })
            t.clock = 20.8
            assertEquals(what, 1, t.tap(program.root, "send").count { it.startsWith("run") })
        }
    }

    /**
     * The tile comes back into view (its page, or home after the drawer or a panel): a feed read may have put another ask
     * there while nobody looked. The choices, the mic and a take's send key wait 0.7 s from then.
     */
    @Test fun theTileComingBackIntoViewMakesTheChoicesTheMicAndATakesSendKeyWait() {
        // It left ten seconds before it comes back: the wait that holds the tap is the one of the coming back.
        fun back(t: TileHost) {
            t.clock = 10.0
            t.shown = Bool(false)
            t.clock = 20.0
            t.shown = Bool(true)
            t.clock = 20.3
        }
        val a = tile(feed(first))
        back(a)
        assertTrue("a choice, 0.3 s after", a.tap(program.root, "2 drop").none { it.startsWith("run") })
        a.clock = 21.1
        assertEquals(1, a.tap(program.root, "2 drop").count { it.startsWith("run") })
        val b = tile(feed(first))
        back(b)
        assertTrue("the mic, 0.3 s after", b.tap(program.root, mic).none { it.startsWith("speech") })
        b.clock = 20.8
        assertEquals(listOf("speech start"), b.tap(program.root, mic))
        val c = tile(feed(first))
        speakTo(c, "ship it")
        back(c)
        assertTrue("a take's send key, 0.3 s after", c.tap(program.root, "send").none { it.startsWith("run") })
        assertEquals("the shown text stays", "ship it", c.text("spoken"))
        c.clock = 20.8
        assertEquals(1, c.tap(program.root, "send").count { it.startsWith("run") })
        // Leaving the view starts the wait too: a tap that lands as the page turns away answers nothing.
        val d = tile(feed(first))
        d.clock = 30.0
        d.shown = Bool(true)
        d.clock = 40.0
        d.shown = Bool(false)
        d.clock = 40.3
        assertTrue(d.tap(program.root, "2 drop").none { it.startsWith("run") })
        val e = tile(feed(first))
        speakTo(e, "ship it")
        e.clock = 30.0
        e.shown = Bool(true)
        e.clock = 40.0
        e.shown = Bool(false)
        e.clock = 40.3
        assertTrue("a take's send key as the tile leaves", e.tap(program.root, "send").none { it.startsWith("run") })
        e.clock = 40.8
        assertEquals(1, e.tap(program.root, "send").count { it.startsWith("run") })
    }

    @Test fun aClockTickThatChangesNothingLeavesTheSendKeyLive() {
        val t = tile(feed(first))
        speakTo(t, "ship it")
        t.clock = 20.0
        t.fire("now", Num(now + 60))
        t.clock = 20.3
        assertEquals(1, t.tap(program.root, "send").count { it.startsWith("run") })
    }

    @Test fun eachAnswerOfTheToolReadsAsForAChoiceAndASentTextClosesTheAsk() {
        for ((outcome, line) in mapOf("sent" to "sent", "changed" to "it changed: the new one is next", "gone" to "already answered or closed", "held" to "held: answer it in the terminal")) {
            val t = tile(feed(first, second))
            speakTo(t, "ship it")
            t.clock = 6.0
            t.tap(program.root, "send")
            val ok = outcome == "sent"
            t.fire("reply", answer("""{"ok": $ok, "r": "$outcome"}""", n = (t.let("sentMark") as Num).v.toInt()))
            val lines = t.lines(program.root)
            assertTrue("$outcome: $lines", line in lines)
            assertTrue("$outcome: the ask leaves and the next shows: $lines", "Ship the ledger first?" !in lines && "Which host runs the replay?" in lines)
            assertEquals("$outcome: the words leave with it", "", t.text("spoken"))
        }
        for ((outcome, line) in mapOf("refused" to "refused: not yours", "failed" to "did not go through: tool crashed")) {
            val t = tile(feed(first, second))
            speakTo(t, "ship it")
            t.clock = 6.0
            t.tap(program.root, "send")
            t.fire("reply", answer("""{"ok": false, "r": "$outcome", "why": "${if (outcome == "refused") "not yours" else "tool crashed"}"}""", n = (t.let("sentMark") as Num).v.toInt()))
            val lines = t.lines(program.root)
            assertTrue("$outcome: one line says so: $lines", line in lines)
            assertTrue("$outcome: the ask and his words stay, the send key is live again: $lines", "Ship the ledger first?" in lines && t.hasKey(program.root, "send"))
        }
    }

    @Test fun noDrawingOfTheSpeakRowReadsTime() {
        for (name in listOf("idle", "listening", "text", "sending")) {
            val t = tile(feed(first))
            when (name) {
                "listening" -> { t.tap(program.root, mic); t.hear("voice", listening = true, text = "so") }
                "text" -> speakTo(t, "ship it")
                "sending" -> { speakTo(t, "ship it"); t.clock = 6.0; t.tap(program.root, "send") }
            }
            t.timeReads = 0
            t.drawEverything(program.root)
            t.lines(program.root)
            assertEquals("$name: drawing read time", 0, t.timeReads)
        }
    }

    @Test fun aMicWithNothingToListenWithOrASendInFlightStartsNothing() {
        val off = tile(feed(first))
        off.hear("voice", available = false)
        assertTrue("${off.lines(program.root)}", "no mic" in off.lines(program.root))
        assertTrue("${off.tap(program.root, "no mic")}", off.tap(program.root, "no mic").none { it.startsWith("speech") })
        val t = tile(feed(first))
        t.clock = 1.0
        t.tap(program.root, "2 drop")
        assertTrue("a choice is on its way: the mic waits", t.tap(program.root, mic).none { it.startsWith("speech") })
        val u = tile(feed(first))
        u.tap(program.root, mic)
        u.hear("voice", listening = true)
        u.clock = 5.0
        u.tap(program.root, stop)
        u.hear("voice", busy = true)
        assertTrue("sg is working on the take: a second tap on the key does not start another", u.tap(program.root, "…").none { it.startsWith("speech") })
        u.hear("voice")
        u.clock = 5.3
        assertTrue("a double tap on stop must not start a new take", u.tap(program.root, mic).none { it.startsWith("speech") })
    }
}
