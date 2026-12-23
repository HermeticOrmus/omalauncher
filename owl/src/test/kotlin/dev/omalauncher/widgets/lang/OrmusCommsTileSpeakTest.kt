package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The speak key on the comms tile's card (12-comms.owl). Ormus, 2026-12-01: "add voice to text responses for the WhatsApp
 * response widget". Before, the speak row was on the card's screen only, and the tile's card (Saturn's 5x4 tile) had
 * none. Now the tile's card has a speak row too, under its quick replies, where the card fits with it; the take comes
 * beside the speak key, and only his tap on send sends it. These words go to a person: he reads all of them first, and
 * no tap meant for one key lands on another.
 */
class OrmusCommsTileSpeakTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/12-comms.owl").readText())
    private val replies = """[{"n": 1, "label": "On it."}, {"n": 2, "label": "Yes."}]"""
    private val card = "aaaaaaaaaaaa|can you look?"
    private val mic = "🎤 speak"
    private val stop = "⏹ stop"

    private fun chat(
        k: String = "aaaaaaaaaaaa",
        name: String = "Ana",
        text: String = "can you look?",
        extra: String = """, "send": true, "sig": "3f9a1c2b"""",
    ) = """{"name": "$name", "group": false, "waiting": true, "mine": false, "age_min": 12, "text": "$text",
        "open": {"url": "https://wa.me/5550002"}, "k": "$k", "replies": $replies$extra}"""

    private val others = listOf(chat("bbbbbbbbbbbb", "Ben", "later?"), chat("cccccccccccc", "Cyn", "ok"), chat("dddddddddddd", "Dan", "and?"))

    private fun feed(rows: List<String>) =
        Json.parse(
            """{"ok": true, "code": 200, "out": {"generated": 1794166000, "machines": {"sg": "ok"}, "errors": {}, "needs": 0,
            "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": ${rows.size}, "unsorted": [],
            "links": {}, "hosts": {}, "game": {"today": 0, "into": 0, "need": 3, "level": 1, "streak": 0}, "moves": [],
            "boards": [{"name": "raven", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": ${rows.size},
              "projects": [{"name": "PORTALS", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "top": [], "chats": [${rows.joinToString(",")}]}]}]}}""",
        )

    /**
     * The tile, its first card picked, in view (`tileShown` true, as on the phone: the review of 85f1baab found that with
     * it null every feed read stamped the wait through `on f`, so tests of `rowShape` passed with it cut down). 300 dp
     * is about Saturn's 5x4 tile (inferred from its grid: 5 columns on 411 dp, 10 rows of about 78 dp), where the card
     * folds; 600 is a tall tile, where it does not.
     */
    private fun tile(
        rows: List<String> = listOf(chat()) + others,
        height: Int = 300,
    ) = TileHost(program, feed(rows), height = height, runWhen = true).also {
        it.set("pick", Str(card))
        it.shown = Bool(true)
    }

    /** What the renderer lays out inside the tile's padding (12 dp a side). */
    private fun hits(
        t: TileHost,
        height: Int = 300,
    ) = LayoutModel(t, program).hits(336, height - 24.0)

    private fun speakTo(
        t: TileHost,
        said: String,
        stopAt: Double = 5.0,
    ) {
        t.clock = stopAt - 2.0
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
        t.hear("voice", listening = true, text = "so far")
        t.clock = stopAt
        assertEquals(listOf("speech stop"), t.tap(program.root, stop))
        t.hear("voice", busy = true)
        t.dictated("voice", said)
    }

    private fun runs(t: TileHost) = t.actions.filter { it.startsWith("run") }

    /** The voice key's rectangle, whatever its look says now (a mic, bars, bars sweeping). */
    private fun List<LayoutModel.Hit>.key() = single { it.label == mic || it.label == stop || it.label == "…" }

    @Test fun thePickedCardHasASpeakRowUnderItsQuickRepliesOnAShortTileAndATallOne() {
        for (height in listOf(300, 600)) {
            val t = tile(height = height)
            assertEquals("height $height: one voice key, Mercurio's node", 1, t.voiceKeys(program.root))
            val h = hits(t, height)
            val key = h.key()
            val one = h.single { it.label == "1 On it." }
            val two = h.single { it.label == "2 Yes." }
            assertTrue("height $height: under the keys, meeting none: $key $one $two", key.y0 >= one.y1 && key.y0 >= two.y1 && !key.meets(one) && !key.meets(two))
            assertEquals("height $height: at the card's left, as the first key", one.x0, key.x0, 0.01)
            assertTrue("height $height: the keys keep the card's whole width: $one $two", two.x1 > key.x1 + 200)
            assertEquals("height $height: 48 dp wide", 48.0, key.x1 - key.x0, 0.01)
        }
    }

    @Test fun noSpeakKeyOnATileCardThatTakesNoTextWasRepliedToOrCameInUnderTheThumb() {
        val noSend = tile(listOf(chat(extra = """, "sig": "3f9a1c2b"""")) + others)
        val replied = tile(listOf(chat(extra = """, "send": true, "replied": 2""")) + others)
        val notPicked = TileHost(program, feed(listOf(chat()) + others), height = 300, runWhen = true)
        for ((why, t) in listOf("no send" to noSend, "replied" to replied, "not picked" to notPicked)) {
            assertEquals("$why: ${t.lines(program.root)}", 0, t.voiceKeys(program.root))
        }
        assertTrue("the card that came in under the thumb offers its pick key: ${notPicked.lines(program.root)}", notPicked.hasKey(program.root, "show 1 · 2"))
    }

    @Test fun theSpeakRowTakesItsKeysHeightAndTheCardsGapAndTheCountOfTheTileKnowsIt() {
        val t = tile(height = 600)
        val with = hits(t, 600)
        val without = hits(tile(listOf(chat(extra = """, "sig": "3f9a1c2b"""")) + others, height = 600), 600)
        val key = with.key()
        val moved = with.single { it.label == "‹" }.y0 - without.single { it.label == "‹" }.y0
        assertEquals("what is under the card moves by the speak key and the card's gap: $key", key.y1 - key.y0 + 6, moved, 1e-6)
        assertEquals("the tile's count of the card's height moves by as much", moved, (t.let("cardHeight") as Num).v - 151, 1e-6)
    }

    // A 6x4 tile (254 dp) has no room for the speak row under the keys: the tile keeps its keys whole and the screen keeps
    // the speak row; nothing on the tile is cut or put in a scrolling column.
    @Test fun aTileTooShortForTheSpeakRowLeavesItToTheScreen() {
        val t = tile(height = 254)
        assertEquals("${t.lines(program.root)}", 0, t.voiceKeys(program.root))
        assertTrue(t.hasKey(program.root, "1 On it.") && t.hasKey(program.root, "2 Yes."))
        val model = LayoutModel(t, program)
        val keys = model.hits(336, 230.0).filter { Regex("^[1-9] ").containsMatchIn(it.label) }.map { it.label }
        assertEquals(listOf("1 On it.", "2 Yes."), keys)
        assertTrue("no key is cut: ${model.cuts}", keys.none { k -> model.cuts.any { it.endsWith(k.substring(2)) } })
        assertTrue("nothing scrolls: ${model.hidden}", model.hidden.isEmpty())
        assertEquals("the screen keeps it", 1, t.voiceKeys(program.screen!!))
    }

    @Test fun nothingAboveTheTakeMovesInAnyOfItsStatesAndTheSpeakKeyKeepsItsPlace() {
        val t = tile()
        fun places(): List<Pair<Double, Double>> {
            val h = hits(t)
            return listOf(h.key(), h.single { it.label == "1 On it." }, h.single { it.label == "2 Yes." }).map { it.x0 to it.y0 }
        }
        val idle = places()
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "mañana a las")
        assertEquals("while it listens", idle, places())
        t.clock = 5.0
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        assertEquals("while sg works on it", idle, places())
        t.dictated("voice", "mañana a las 3")
        assertEquals("with its text and keys", idle, places())
        t.tap(program.root, "cancel")
        t.clock = 6.0
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
        t.hear("voice", error = "sg doesn't answer")
        assertTrue("the failed take's line shows: ${t.lines(program.root)}", t.hasKey(program.root, "dismiss"))
        assertEquals("with a failed take's line", idle, places())
    }

    @Test fun theWholeTakeShowsUnderTheRowWithSendAndCancelUnderItAndNothingGoes() {
        val t = tile()
        speakTo(t, "  mañana\n a las 3 \n")
        assertEquals("joined with one space and trimmed", "mañana a las 3", t.text("spoken"))
        val h = hits(t)
        val key = h.key()
        val text = t.lines(program.root)
        assertTrue("the take, whole, on the tile: $text", "mañana a las 3" in text)
        val send = h.single { it.label == "send" }
        val cancel = h.single { it.label == "cancel" }
        assertTrue("send and cancel right of the speak key, so a second tap on stop lands on the key again: $key $send $cancel", send.x0 >= key.x1 && cancel.x0 >= key.x1 && !send.meets(key) && !cancel.meets(key))
        assertTrue("the text above them: $text", text.indexOf("mañana a las 3") in 0 until text.indexOf("send"))
        assertTrue("nothing went: ${t.actions}", runs(t).isEmpty())
    }

    @Test fun aOneLineTakeShowsItsSendKeyWithNoScrollOnSaturnsTile() {
        val t = tile()
        speakTo(t, "mañana a las 3")
        val model = LayoutModel(t, program)
        model.hits(336, 276.0)
        assertFalse("send is in view: ${model.hidden}", "send" in model.hidden)
        assertFalse("the other chats gave the take their room: ${t.lines(program.root)}", t.lines(program.root).any { it == "Ben" || it == "›" })
    }

    @Test fun aLongTakeIsNeverCutAndItsSendKeyIsReachedByScrollingTheCard() {
        val long = "palabra ".repeat(60).trim()
        val t = tile()
        speakTo(t, long)
        val model = LayoutModel(t, program)
        model.hits(336, 276.0)
        assertFalse("the take is not cut: ${model.cuts}", long in model.cuts)
        assertTrue("its send key is under the tile's room, in the card's scrolling column: ${model.hidden}", "send" in model.hidden)
        assertEquals("one scrolling column, keyed by the card", listOf(card), t.scrollKeys(program.root))
    }

    @Test fun theQuickRepliesBesideTheSpeakKeyDoNothingWhileATakeIsOnAndWorkAgainAfter() {
        val t = tile()
        assertEquals(1.0, t.opacityOf(program.root, "1 On it.")!!, 0.0)
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so")
        assertEquals("dim while it listens", 0.45, t.opacityOf(program.root, "1 On it.")!!, 0.0)
        assertTrue("a tap meant for stop that lands on a quick reply sends nothing", t.tap(program.root, "1 On it.").none { it.startsWith("run") })
        t.clock = 5.0
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        t.dictated("voice", "mañana")
        assertTrue("nor while the text waits for send", t.tap(program.root, "2 Yes.").none { it.startsWith("run") })
        assertEquals(listOf("speech cancel"), t.tap(program.root, "cancel"))
        assertEquals(1.0, t.opacityOf(program.root, "1 On it.")!!, 0.0)
        // The sixth review (16ac83a5): after a long take the card springs back to its top as the take goes, so the second
        // tap of a double tap on cancel can land on a quick reply; it waits 0.7 s after the take ended.
        val second = t.tap(program.root, "1 On it.")
        assertTrue("at once: a buzz, nothing sent: $second", second.none { it.startsWith("run") } && second.any { it.startsWith("haptic") })
        t.clock = 5.8
        assertEquals("live again 0.7 s after", 1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    // The review of 3b2ff1d4: a take that ends with nothing (a stop at once, or silence sg drops) keeps `voiceFor` and
    // shows no key to dismiss it; the quick replies and the other chats must not stay held by it.
    @Test fun aTakeThatEndsWithNoTextGivesBackTheQuickRepliesAndTheOtherChats() {
        val t = tile(height = 600)
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true)
        t.clock = 5.0
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        t.hear("voice")
        assertEquals("the dictation still names the card", card, t.text("voiceFor"))
        assertEquals("but no take is on", Bool(false), t.let("cardTaking"))
        assertEquals("live", 1.0, t.opacityOf(program.root, "1 On it.")!!, 0.0)
        assertTrue("the other chats are back: ${t.lines(program.root)}", "Ben" in t.lines(program.root))
        t.clock = 5.8
        assertEquals(1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    @Test fun theQuickRepliesAreHeldFromTheMicTapOnEvenBeforeTheSourceSaysItListensAndAStartThatNeverAnswersEndsWithTheMinute() {
        val t = tile()
        t.clock = 3.0
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
        assertTrue("held at once", t.tap(program.root, "1 On it.").none { it.startsWith("run") })
        t.clock = 4.0
        t.fire("now", Num(1_794_166_060.0))
        assertEquals("a tick 1 s after the tap leaves the start on", "true", "${t.let("starting")}")
        t.clock = 10.0
        t.fire("now", Num(1_794_166_120.0))
        assertEquals("the tick 7 s after frees it", "false", "${t.let("starting")}")
        t.clock = 10.8
        assertEquals("then the keys, 0.7 s after", 1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    @Test fun theTilesCardScrollsOnlyWhileATakeIsOn() {
        // Idle, what does not fit is cut as before, never put in a column that scrolls (and would take home's vertical
        // swipes); during a take, the column scrolls.
        val short = tile(height = 200)
        val idle = LayoutModel(short, program)
        idle.hits(336, 176.0)
        assertTrue("a tile shorter than the card needs: nothing scrolls: ${idle.hidden}", idle.hidden.isEmpty())
        val t = tile()
        val model = LayoutModel(t, program)
        model.hits(336, 276.0)
        assertTrue("idle: nothing scrolls: ${model.hidden}", model.hidden.isEmpty())
        speakTo(t, "palabra ".repeat(30).trim())
        model.hits(336, 276.0)
        assertTrue("during a take its send key is reached by scrolling: ${model.hidden}", "send" in model.hidden)
    }

    @Test fun theOtherChatsComeBackWhenTheTakeEnds() {
        val t = tile(height = 600)
        assertTrue("${t.lines(program.root)}", "Ben" in t.lines(program.root))
        t.clock = 3.0
        t.tap(program.root, mic)
        assertFalse("gone while it listens: ${t.lines(program.root)}", "Ben" in t.lines(program.root))
        t.hear("voice", listening = true, text = "so")
        t.clock = 5.0
        t.tap(program.root, stop)
        t.dictated("voice", "mañana")
        t.tap(program.root, "cancel")
        assertTrue("back: ${t.lines(program.root)}", "Ben" in t.lines(program.root))
    }

    @Test fun sendSendsTheShownTakeAsATextOfThisChatOnlyAfterItsWaits() {
        val t = tile()
        speakTo(t, "mañana a las 3", stopAt = 5.0)
        t.clock = 5.5
        assertTrue("0.5 s after the stop tap and the text", t.tap(program.root, "send").none { it.startsWith("run") })
        t.clock = 5.75
        val sent = t.tap(program.root, "send").single()
        assertTrue("the JSON is {k, text, sig}: $sent", sent.contains("""'{"k":"aaaaaaaaaaaa","text":"mañana a las 3","sig":"3f9a1c2b"}'"""))
        assertEquals(Num(21.0), t.let("busyN"))
        assertTrue("one at a time: ${t.lines(program.root)}", t.tap(program.root, "…").none { it.startsWith("run") })
        t.fire("sent", Str("""{"n": ${(t.let("sentMark") as Num).v.toLong()}, "r": {"ok": true, "outcome": "sent"}}"""))
        assertEquals("the take that went leaves", "", t.text("spoken"))
        assertEquals("", t.text("voiceFor"))
        assertTrue("the row says sent: ${t.lines(program.root)}", "sent" in t.lines(program.root))
        assertEquals("and the speak key goes with the keys", 0, t.voiceKeys(program.root))
    }

    // The second review (5838a2cd): on a folded card sg's answer stood in their line's place, and a mic tap put their line
    // back, which moved the row with the speak key. The answer now keeps its place, a take on or not.
    @Test fun aMicTapOnAFoldedCardWithAnAnswerInTheirLinesPlaceMovesNothing() {
        val t = tile(listOf(chat(text = "can you look at the two drafts I sent this morning before the call?")) + others)
        val id = "aaaaaaaaaaaa|can you look at the two drafts I sent this morning before the call?"
        t.set("pick", Str(id))
        t.clock = 2.0
        t.tap(program.root, "1 On it.")
        t.fire("sent", Str("""{"n": ${(t.let("sentMark") as Num).v.toLong()}, "r": {"ok": false, "outcome": "too soon"}}"""))
        assertTrue("${t.lines(program.root)}", "you just replied: wait a minute" in t.lines(program.root))
        val before = hits(t).key()
        t.clock = 5.0
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
        t.hear("voice", listening = true, text = "so")
        assertTrue("the answer still stands there: ${t.lines(program.root)}", "you just replied: wait a minute" in t.lines(program.root))
        assertEquals("the speak key did not move", before.y0, hits(t).key().y0, 1e-9)
    }

    @Test fun aSendThatDidNotGoSaysSoAndTheTakesSendKeyWaitsAfterTheAnswer() {
        for (height in listOf(300, 600)) {
            val t = tile(height = height)
            speakTo(t, "mañana", stopAt = 5.0)
            t.clock = 6.0
            t.tap(program.root, "send")
            t.clock = 9.0
            t.fire("sent", Str("""{"n": ${(t.let("sentMark") as Num).v.toLong()}, "r": {"ok": false, "outcome": "too soon"}}"""))
            val lines = t.lines(program.root)
            assertTrue("height $height: the answer shows: $lines", "you just replied: wait a minute" in lines)
            if (height == 600) {
                assertTrue("height $height: their line stays: $lines", "can you look?" in lines)
                assertTrue("height $height: under the take's send key: $lines", lines.indexOf("you just replied: wait a minute") > lines.indexOf("send"))
            }
            assertEquals("height $height: the take is still there to send again", "mañana", t.text("spoken"))
            t.clock = 9.5
            assertTrue("height $height: the send key waits 0.7 s after the answer", t.tap(program.root, "send").none { it.startsWith("run") })
            t.clock = 9.8
            assertEquals("height $height", 1, t.tap(program.root, "send").count { it.startsWith("run") })
        }
    }

    @Test fun aNewWordInTheChatDropsTheTakeOnTheTile() {
        val t = tile()
        speakTo(t, "mañana")
        t.set("f", feed(listOf(chat(text = "hello?")) + others))
        assertEquals("", t.text("voiceFor"))
        assertEquals("", t.text("spoken"))
        assertFalse("${t.lines(program.root)}", "mañana" in t.lines(program.root))
    }

    // The fourth review (9cff2004): a take spoken on the screen and left there shows on the tile when the screen closes,
    // its send key where the other chats were; the stamp was taken on the screen's frame clock and the tap read the
    // tile's, so the wait was void. The waits now count `uptime`, and the tile coming back into view stamps them.
    @Test fun aTakeLeftOnTheScreenWaitsItsSevenTenthsOnTheTileAfterTheScreenCloses() {
        val t = tile()
        t.clock = 10.0
        t.shown = Bool(false)
        t.clock = 13.0
        assertEquals(listOf("speech start"), t.tap(program.screen!!, mic))
        t.hear("voice", listening = true)
        t.clock = 15.0
        assertEquals(listOf("speech stop"), t.tap(program.screen!!, stop))
        t.hear("voice", busy = true)
        t.dictated("voice", "mañana")
        t.clock = 300.0
        t.shown = Bool(true)
        t.clock = 300.1
        assertTrue("0.1 s after the tile shows it: ${t.lines(program.root)}", t.hasKey(program.root, "send") && t.tap(program.root, "send").none { it.startsWith("run") })
        t.clock = 300.9
        assertEquals(1, t.tap(program.root, "send").count { it.startsWith("run") })
    }

    // The fifth review (45bab7c2): the card-change trigger of the comms card can miss a change as the needs one could; a mic
    // tap on a card it did not see is the change (a buzz, nothing started), so the wait after a card change holds.
    @Test fun aMicTapOnACardTheTriggerMissedStartsNothingAndStartsTheWait() {
        val t = TileHost(program, feed(listOf(chat()) + others), height = 300, runWhen = false)
        t.set("pick", Str(card))
        t.set("cardSeen", Str("gone"))
        t.clock = 10.0
        val first = t.tap(program.root, mic)
        assertTrue("a buzz, no speech: $first", first.any { it.startsWith("haptic") } && first.none { it.startsWith("speech") })
        assertEquals("the row it saw is the row on screen", t.text("rowShape"), t.text("cardSeen"))
        t.clock = 10.8
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
    }

    // The same repair on a quick reply (the review of b4ee7549): a reply tap on a row the trigger missed sends nothing.
    @Test fun aQuickReplyTapOnARowTheTriggerMissedSendsNothingAndStartsTheWait() {
        val t = TileHost(program, feed(listOf(chat()) + others), height = 300, runWhen = false)
        t.set("pick", Str(card))
        t.set("cardSeen", Str("$card|On it.|true"))
        t.clock = 10.0
        val first = t.tap(program.root, "1 On it.")
        assertTrue("a buzz, nothing sent: $first", first.any { it.startsWith("haptic") } && first.none { it.startsWith("run") })
        assertEquals(t.text("rowShape"), t.text("cardSeen"))
        t.clock = 10.5
        assertTrue("the wait holds", t.tap(program.root, "1 On it.").none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    // The review of 21584a59 (low, older than the branch): the "show 1 · 2" key pins the card and turns into its quick
    // replies under the same finger; a double tap on it sent quick reply 1, a text he never read. Pinning is a change of
    // the row: the keys wait 0.7 s.
    @Test fun aDoubleTapOnTheShowKeyNeverSendsAQuickReply() {
        for (height in listOf(254, 300)) {
            val t = TileHost(program, feed(listOf(chat()) + others), height = height, runWhen = true)
            // The widget started a while ago (its triggers ran then), then the card came in under the thumb.
            t.clock = 1.0
            t.clock = 10.0
            assertTrue("height $height: ${t.lines(program.root)}", t.hasKey(program.root, "show 1 · 2"))
            t.tap(program.root, "show 1 · 2")
            assertEquals(card, t.text("pick"))
            t.clock = 10.15
            assertTrue("height $height: the second tap sends nothing", t.tap(program.root, "1 On it.").none { it.startsWith("run") })
            t.clock = 10.8
            assertEquals("height $height", 1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
        }
    }

    // The review of 21584a59 (low, older than the branch): sg's answer, or the 30 s free when none came, gives the keys back
    // and, on a folded card, takes their two-line text's place, which moves the keys. They wait 0.7 s from then.
    @Test fun theKeysWaitAfterSgsAnswerAndAfterTheFreeWhenNoneCame() {
        val long = "can you look at the two drafts I sent this morning before the call?"
        val id = "aaaaaaaaaaaa|$long"
        val t = tile(listOf(chat(text = long)) + others)
        t.set("pick", Str(id))
        t.clock = 2.0
        assertEquals(1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
        t.clock = 5.0
        t.fire("sent", Str("""{"n": ${(t.let("sentMark") as Num).v.toLong()}, "r": {"ok": false, "outcome": "refused"}}"""))
        assertTrue("${t.lines(program.root)}", "sg refused it: look again" in t.lines(program.root))
        t.clock = 5.2
        assertTrue("0.2 s after the answer: nothing goes", t.tap(program.root, "2 Yes.").none { it.startsWith("run") })
        t.clock = 5.8
        assertEquals("0.8 s after", 1, t.tap(program.root, "2 Yes.").count { it.startsWith("run") })
        // No answer comes: the minute's clock frees the card after 30 s, and the keys wait from then.
        t.clock = 40.0
        t.fire("now", Num(1_794_166_040.0))
        assertEquals("", t.text("busy"))
        t.clock = 40.2
        assertTrue("0.2 s after the free: nothing goes", t.tap(program.root, "1 On it.").none { it.startsWith("run") })
        t.clock = 40.8
        assertEquals(1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    // The review of 21584a59 (low): the screen's reactions get the repair the quick replies and the mic have.
    @Test fun aReactionTapOnARowTheTriggerMissedSendsNothingAndStartsTheWait() {
        val t = TileHost(program, feed(listOf(chat(extra = """, "send": true, "sig": "3f9a1c2b", "react": ["👍"]""")) + others), height = 300, runWhen = false)
        t.set("pick", Str(card))
        t.set("cardSeen", Str("gone"))
        t.clock = 10.0
        val first = t.tap(program.screen!!, "👍")
        assertTrue("a buzz, nothing sent: $first", first.any { it.startsWith("haptic") } && first.none { it.startsWith("run") })
        assertEquals(t.text("rowShape"), t.text("cardSeen"))
        t.clock = 10.5
        assertTrue("the wait holds", t.tap(program.screen!!, "👍").none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.screen!!, "👍").count { it.startsWith("run") })
    }

    // The review of 55bdeab7 (low, older than the branch, measured with a probe): a feed read that brings the messages
    // before their last one for the same card puts a line above its keys; the keys and the speak key move down, and a tap
    // at the speak key's old top sent quick reply 1 at once.
    @Test fun earlierMessagesThatComeForTheSameCardMakeItsKeysWait() {
        val t = tile()
        val speak = hits(t).key()
        val atTop = LayoutModel.Hit(speak.x0, speak.y0, speak.x1, speak.y0 + 8, "the speak key's top")
        t.clock = 10.0
        t.set("f", feed(listOf(chat(extra = """, "send": true, "sig": "3f9a1c2b", "context": [{"me": false, "text": "hola"}]""")) + others))
        assertEquals("the same card", card, t.text("cardId"))
        assertTrue("the earlier line shows: ${t.lines(program.root)}", "Ana: hola" in t.lines(program.root))
        val came = under(t, atTop, 300)
        assertTrue("a quick reply is where the speak key's top was: $came", came.label.startsWith("1 "))
        t.clock = 10.1
        assertTrue("0.1 s after the read: nothing goes", t.tap(program.root, came.label).none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.root, came.label).count { it.startsWith("run") })
    }

    // The review of 55bdeab7 (low, older than the branch, measured with a probe): sg's answer about another card shows under
    // the headline; when that card's chat writes again, the line leaves, the card moves up, and a tap at the bottom of key 1
    // sent key 2 at once.
    @Test fun anAnswerLineThatLeavesTheHeadlineMakesTheCardsKeysWait() {
        val stacked = """[{"n": 1, "label": "On it, give me an hour."}, {"n": 2, "label": "Yes, go ahead with the plan as written."}]"""
        val ana = chat().replace(replies, stacked)
        val t = tile(listOf(ana) + others, height = 600)
        t.set("said", Str("sg refused it: look again"))
        t.set("saidFor", Str("bbbbbbbbbbbb|later?"))
        assertTrue("the line under the headline: ${t.lines(program.root)}", "sg refused it: look again" in t.lines(program.root))
        val one = hits(t, 600).single { it.label == "1 On it, give me an hour." }
        val atBottom = LayoutModel.Hit(one.x0, one.y1 - 4, one.x1, one.y1, "key 1's bottom")
        t.clock = 10.0
        t.fire("f", feed(listOf(ana, chat("bbbbbbbbbbbb", "Ben", "and now?"), chat("cccccccccccc", "Cyn", "ok"), chat("dddddddddddd", "Dan", "and?"))))
        assertEquals("the line left with Ben's old card", "", t.text("said"))
        val came = under(t, atBottom, 600)
        assertTrue("key 2 is where key 1's bottom was: $came", came.label.startsWith("2 "))
        t.clock = 10.1
        assertTrue("0.1 s after the read: nothing goes", t.tap(program.root, came.label).none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.root, came.label).count { it.startsWith("run") })
    }

    // The review of dbf7077e (low, added by dbf7077e): `when rowShape != cardSeen` fires only as its condition turns true;
    // one feed read changed the row twice (the card, then `on f` clearing sg's answer line), its own write of `cardSeen`
    // came between, and it never fired again: the next card's first tap only buzzed. The engine runs an `on` for each value
    // it sees (WidgetInstance: snapshotFlow, then fire when the value differs), so the row's trigger is an `on`. This host
    // runs every trigger after each write, so it cannot show the stuck `when`; it pins the trigger's kind.
    @Test fun theRowsTriggerIsAnOnSoTwoChangesInOneReadNeverLeaveItStuck() {
        val t = tile()
        val shape = t.let("rowShape")
        val row = program.triggers.filter { it.kind == TriggerKind.ON && budget(t) { it.expr(Env.root(t)) } == shape }
        assertEquals("one `on rowShape first`", listOf(true), row.map { it.first })
        // A regression guard (it passes with the old `when` in this host too): a replied card leaves in one read and its
        // answer line goes with it; the next card's first tap 0.8 s later sends.
        val u = tile(height = 600)
        u.clock = 2.0
        u.tap(program.root, "1 On it.")
        u.fire("sent", Str("""{"n": ${(u.let("sentMark") as Num).v.toLong()}, "r": {"ok": true, "outcome": "sent"}}"""))
        u.clock = 10.0
        u.fire("f", feed(others))
        assertEquals("bbbbbbbbbbbb|later?", u.text("cardId"))
        u.set("pick", Str("bbbbbbbbbbbb|later?"))
        u.clock = 10.8
        assertEquals("the first tap on the next card sends", 1, u.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    private fun <T> budget(
        t: TileHost,
        f: () -> T,
    ): T = t.budget.run { f() }

    // The review of dbf7077e (low, measured with a probe): the screen draws the earlier messages with the chat's name, and
    // `rowShape` held "them"; a read that renamed the same chat rewrapped them and moved key 2 with no wait.
    @Test fun aNameThatChangesTheScreensEarlierLinesMakesItsKeysWait() {
        val ctx = """, "send": true, "sig": "3f9a1c2b", "context": [{"me": false, "text": "${"palabra ".repeat(6).trim()}"}]"""
        // The tile stays in view here, a state the phone never has with the screen open: with the screen open, `on f`
        // stamps the wait on every read anyway. In view, only `rowShape` stamps it, so this pins the name in it.
        val t = tile(listOf(chat(extra = ctx)) + others)
        val before = t.text("rowShape")
        t.clock = 10.0
        t.set("f", feed(listOf(chat(name = "Ana María de los Ángeles Pérez", extra = ctx)) + others))
        assertEquals("the same card", card, t.text("cardId"))
        assertTrue("the row changed with the name", before != t.text("rowShape"))
        t.clock = 10.1
        assertTrue("0.1 s after: nothing goes", t.tap(program.screen!!, "2 Yes.").none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.screen!!, "2 Yes.").count { it.startsWith("run") })
    }

    // The review of dbf7077e (low): on the card's screen, scrolled to its end, a read that shrinks what is under the card
    // pulls its keys down. While the tile is not in view, the keys wait 0.7 s after each read; on the tile in view, a read
    // that changes nothing on the card adds no wait.
    @Test fun onTheScreenTheKeysWaitAfterEachReadAndOnTheTileOnlyAfterAChange() {
        val t = tile()
        t.clock = 5.0
        t.shown = Bool(false)
        t.clock = 10.0
        t.fire("f", feed(listOf(chat()) + others.take(1)))
        t.clock = 10.1
        assertTrue("on the screen, 0.1 s after a read: nothing goes", t.tap(program.screen!!, "1 On it.").none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.screen!!, "1 On it.").count { it.startsWith("run") })
        val u = tile()
        u.clock = 20.0
        u.fire("f", feed(listOf(chat()) + others))
        u.clock = 20.1
        assertEquals("on the tile in view, the same card after a read: it goes", 1, u.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    // The review of 8d861575 (a test gap): the card's screen was open a while; a double tap leaves it, the tile comes back,
    // and the second tap lands on a quick reply. Only the stamp as the tile comes back into view makes it wait.
    @Test fun theTilesKeysWaitAsTheTileComesBackIntoView() {
        val t = tile()
        t.clock = 10.0
        t.shown = Bool(false)
        t.clock = 20.0
        t.shown = Bool(true)
        t.clock = 20.3
        assertTrue("0.3 s after the tile came back: nothing goes", t.tap(program.root, "1 On it.").none { it.startsWith("run") })
        t.clock = 20.8
        assertEquals(1, t.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    // The review of b5a6cb5b (a test gap): a take waits on the tile, and a double tap opens the card's screen: the second tap
    // lands on the screen's send key. The send key reads only `spokeAt`, so only its stamp in `when tileShown == false` holds it.
    @Test fun aTakesSendKeyOnTheScreenWaitsAsTheScreenOpensOverTheTile() {
        val t = tile()
        speakTo(t, "mañana", stopAt = 5.0)
        t.clock = 20.0
        t.shown = Bool(false)
        t.clock = 20.3
        assertTrue("0.3 s after the screen opened: nothing goes: ${t.lines(program.screen!!)}", t.hasKey(program.screen!!, "send") && t.tap(program.screen!!, "send").none { it.startsWith("run") })
        t.clock = 20.8
        assertEquals(1, t.tap(program.screen!!, "send").count { it.startsWith("run") })
    }

    // The review of 8d861575 (a test gap): on the card's screen, a read that changes nothing on the card but shrinks what is
    // under it (another chat left) can pull the take's send key down; only `on f`'s stamp makes it wait.
    @Test fun aTakesSendKeyOnTheScreenWaitsAfterAReadThatLeavesTheCardAsItIs() {
        val t = tile()
        t.clock = 5.0
        t.shown = Bool(false)
        t.clock = 8.0
        assertEquals(listOf("speech start"), t.tap(program.screen!!, mic))
        t.hear("voice", listening = true)
        t.clock = 10.0
        assertEquals(listOf("speech stop"), t.tap(program.screen!!, stop))
        t.hear("voice", busy = true)
        t.dictated("voice", "mañana")
        val shape = t.text("rowShape")
        t.clock = 20.0
        t.fire("f", feed(listOf(chat()) + others.take(1)))
        assertEquals("the card's row is as it was", shape, t.text("rowShape"))
        t.clock = 20.3
        assertTrue("0.3 s after the read: nothing goes", t.tap(program.screen!!, "send").none { it.startsWith("run") })
        t.clock = 20.8
        assertEquals(1, t.tap(program.screen!!, "send").count { it.startsWith("run") })
    }

    /** The key whose rectangle holds the middle of [old], as the renderer lays the tile out now. */
    private fun under(
        t: TileHost,
        old: LayoutModel.Hit,
        height: Int,
    ) = hits(t, height).single { (old.x0 + old.x1) / 2 in it.x0..it.x1 && (old.y0 + old.y1) / 2 in it.y0..it.y1 }

    // The eighth review (b4ee7549): replies that come for the same card (a feed read adds labels to `k|text`) moved its keys,
    // and no wait started: a tap meant for a key that moved sent a quick reply. Every key of the card now waits 0.7 s after
    // its row changes.
    @Test fun repliesThatComeForTheSameCardMakeATapMeantForAnotherKeyWait() {
        // A card with no quick replies yet: its open key, then the speak row. A reply comes in the open key's place.
        val none = chat().replace(replies, "[]")
        val t = tile(listOf(none) + others)
        val open = hits(t).single { it.label == "open in WhatsApp" }
        t.clock = 10.0
        t.set("f", feed(listOf(chat().replace(replies, """[{"n": 1, "label": "${"o".repeat(55)}"}]""")) + others))
        assertEquals("the same card", card, t.text("cardId"))
        val came = under(t, open, 300)
        assertTrue("a quick reply is where the open key was: $came", came.label.startsWith("1 "))
        t.clock = 10.5
        assertTrue("0.5 s after: nothing goes", t.tap(program.root, came.label).none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals("0.8 s after: it goes", 1, t.tap(program.root, came.label).count { it.startsWith("run") })

        // A tall tile: a second reply stacks under the first, where the speak key was.
        val one = """[{"n": 1, "label": "On it."}]"""
        val two = """[{"n": 1, "label": "On it."}, {"n": 2, "label": "Yes, go ahead with the plan."}]"""
        val u = tile(listOf(chat().replace(replies, one)) + others, height = 600)
        val key = hits(u, 600).key()
        u.clock = 20.0
        u.set("f", feed(listOf(chat().replace(replies, two)) + others))
        val second = under(u, key, 600)
        assertTrue("the second reply is where the speak key was: $second", second.label.startsWith("2 "))
        u.clock = 20.3
        assertTrue("a tap meant for the speak key sends nothing", u.tap(program.root, second.label).none { it.startsWith("run") })
        u.clock = 20.8
        assertEquals(1, u.tap(program.root, second.label).count { it.startsWith("run") })

        // During a take the same reply, under the stop key's old place, is held; the take's send key waits after the change.
        val v = tile(listOf(chat().replace(replies, one)) + others, height = 600)
        speakTo(v, "mañana", stopAt = 30.0)
        val stopped = hits(v, 600).key()
        v.clock = 32.0
        v.set("f", feed(listOf(chat().replace(replies, two)) + others))
        assertEquals("the take stays on the same card", "mañana", v.text("spoken"))
        val held = under(v, stopped, 600)
        assertTrue("a quick reply is where the speak key was: $held", held.label.startsWith("2 "))
        v.clock = 32.5
        assertTrue("the take's send key waits after the change", v.tap(program.root, "send").none { it.startsWith("run") })
        v.clock = 32.7
        assertTrue("the reply is held while the take shows", v.tap(program.root, held.label).none { it.startsWith("run") })
        v.clock = 32.8
        assertEquals(1, v.tap(program.root, "send").count { it.startsWith("run") })
    }

    @Test fun aBurstOfTapsOnAQuickReplyRightAfterATakeEndedSendsNothing() {
        val t = tile()
        speakTo(t, "mañana", stopAt = 5.0)
        t.clock = 6.0
        t.tap(program.root, "cancel")
        for (i in 1..10) {
            t.clock = 6.0 + i * 0.3
            assertTrue("tap $i, 0.3 s after the one before", t.tap(program.root, "2 Yes.").none { it.startsWith("run") })
        }
    }

    // The seventh review (3fab9ea6): the speak key narrowed the keys beside it, and a label that showed whole without it was
    // cut with it, while one tap sends all of it. The speak row is now under the keys, which keep their whole width.
    @Test fun theSpeakRowNeverCutsAQuickReplysLabel() {
        val one = """[{"n": 1, "label": "${"o".repeat(55)}"}]"""
        val two = """[{"n": 1, "label": "${"f".repeat(33)}"}, {"n": 2, "label": "ok"}]"""
        for (labels in listOf(one, two)) {
            for (height in listOf(300, 600)) {
                val t = tile(listOf(chat().replace(replies, labels)) + others, height = height)
                val model = LayoutModel(t, program)
                val h = model.hits(336, height - 24.0)
                val keys = h.filter { Regex("^[1-9] ").containsMatchIn(it.label) }.map { it.label.substring(2) }
                assertTrue("height $height: the keys show: ${t.lines(program.root)}", keys.isNotEmpty())
                assertTrue("height $height: no label is cut: ${model.cuts}", keys.none { k -> model.cuts.any { it.endsWith(k) } })
                assertEquals("height $height: the tile has its speak row", 1, t.voiceKeys(program.root))
                assertEquals("height $height: the screen keeps its speak row", 1, t.voiceKeys(program.screen!!))
            }
        }
    }

    // The seventh review (3fab9ea6, older than the branch, one new path: a tap on the tile's take text opens the screen):
    // the screen's quick replies and reactions, and the tile's after a swipe, wait 0.7 s after the card or the view changed.
    @Test fun quickRepliesAndReactionsWaitSevenTenthsAfterTheScreenOpensOrTheCardTurns() {
        val t = tile(listOf(chat(extra = """, "send": true, "sig": "3f9a1c2b", "react": ["👍"]""")) + others)
        t.clock = 10.0
        t.shown = Bool(false)
        t.clock = 10.3
        assertTrue("a quick reply on the screen 0.3 s after it opened", t.tap(program.screen!!, "1 On it.").none { it.startsWith("run") })
        assertTrue("a reaction too", t.tap(program.screen!!, "👍").none { it.startsWith("run") })
        t.clock = 10.8
        assertEquals(1, t.tap(program.screen!!, "👍").count { it.startsWith("run") })
        val u = tile()
        u.clock = 20.0
        u.set("dragX", Num(-100.0))
        u.dragEnd(program.root, 0.0)
        assertEquals("bbbbbbbbbbbb|later?", u.text("pick"))
        u.clock = 20.3
        assertTrue("the next card's quick reply 0.3 s after the swipe", u.tap(program.root, "1 On it.").none { it.startsWith("run") })
        u.clock = 20.8
        assertEquals(1, u.tap(program.root, "1 On it.").count { it.startsWith("run") })
    }

    @Test fun neitherCardReadsTimeSoNeitherRunsAFrameClock() {
        assertFalse("comms", program.animated)
        assertFalse("needs", Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/31-needs.owl").readText()).animated)
    }

    @Test fun noDrawingOfTheTilesSpeakKeyOrTakeReadsTime() {
        val t = tile()
        t.timeReads = 0
        t.drawEverything(program.root)
        assertEquals("idle", 0, t.timeReads)
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so")
        t.timeReads = 0
        t.drawEverything(program.root)
        assertEquals("listening", 0, t.timeReads)
        t.clock = 5.0
        t.tap(program.root, stop)
        t.dictated("voice", "mañana")
        t.timeReads = 0
        t.drawEverything(program.root)
        assertEquals("with its text", 0, t.timeReads)
    }
}
