package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The comms tile's screen card (12-comms.owl): the messages before their last one, a reaction on it, and a text he types,
 * each sent through sg's reply tool (ormus-feeds bin/reply) as the feed allows (`send`, `react`). Ormus, 2026-11-15:
 * "give me more context of the chat", "type and send without going into whatsapp", emojis as options.
 */
class OrmusCommsScreenTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/12-comms.owl").readText())
    private val replies = """[{"n": 1, "label": "On it."}, {"n": 2, "label": "Yes."}]"""
    private val context = """[{"me": false, "text": "hola, una pregunta"}, {"me": true, "text": "dime"}]"""
    private val card = "aaaaaaaaaaaa|can you look?"

    private fun chat(extra: String = """, "send": true, "react": ["👍", "❤️", "🙏", "😂"], "context": $context, "sig": "3f9a1c2b"""") =
        """{"name": "Ana", "group": false, "waiting": true, "mine": false, "age_min": 12, "text": "can you look?",
        "open": {"url": "https://wa.me/5550002"}, "k": "aaaaaaaaaaaa", "replies": $replies$extra}"""

    private fun feed(row: String) =
        Json.parse(
            """{"ok": true, "code": 200, "out": {"generated": 1794166000, "machines": {"sg": "ok"}, "errors": {}, "needs": 0,
            "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1, "unsorted": [],
            "links": {}, "hosts": {}, "game": {"today": 0, "into": 0, "need": 3, "level": 1, "streak": 0}, "moves": [],
            "boards": [{"name": "raven", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1,
              "projects": [{"name": "PORTALS", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "top": [], "chats": [$row]}]}]}}""",
        )

    // The change trigger (`when rowShape != cardSeen`), which this host does not run, has seen the pinned card's row.
    private fun pinned(row: String = chat()) = TileHost(program, feed(row)).also { it.set("pick", Str(card)); it.set("cardSeen", Str(it.text("rowShape"))) }

    private val screen get() = program.screen!!

    /** The number the last send carries, as sg's answer gives it back. */
    private fun TileHost.mark() = (let("sentMark") as Num).v.toLong()

    @Test fun theScreenCardShowsTheMessagesBeforeTheirLastOneAndTheTileDoesNot() {
        val t = pinned()
        val lines = t.lines(screen)
        val before = lines.indexOf("Ana: hola, una pregunta")
        assertTrue("theirs by name, oldest first: $lines", before >= 0 && lines[before + 1] == "you: dime")
        assertTrue("their last line comes after them: $lines", lines.indexOf("can you look?") > before + 1)
        val tile = t.lines(program.root)
        assertTrue("the tile shows the one before their last: $tile", "you: dime" in tile)
        assertFalse("and not the older ones: $tile", "Ana: hola, una pregunta" in tile)
        val group = pinned(chat(""", "group": true, "context": [{"me": false, "text": "quién va?"}], "send": true""").replace(""""group": false, """, ""))
        assertTrue("in a group the sender is not known: ${group.lines(screen)}", "them: quién va?" in group.lines(screen))
    }

    @Test fun aReactionGoesToSgsReplyToolWithTheChatsKeyAndWord() {
        val t = pinned()
        for (e in listOf("👍", "❤️", "🙏", "😂")) assertTrue("a key for $e", t.hasKey(screen, e))
        val sent = t.tap(screen, "🙏").single()
        assertTrue(sent, sent.startsWith("run ") && sent.contains("sg projects/ormus-feeds/bin/reply -"))
        assertTrue("the JSON is {k, react, sig}: $sent", sent.contains("""'{"k":"aaaaaaaaaaaa","react":"🙏","sig":"3f9a1c2b"}'"""))
        assertEquals(card, t.text("busy"))
        assertTrue("the key tapped waits: ${t.lines(screen)}", "…" in t.lines(screen))
        assertTrue("and no other send goes meanwhile", t.tap(screen, "👍").isEmpty())
    }

    @Test fun aTypedTextGoesAsHeTypedItAndStaysInTheFieldUntilSgSaysItWent() {
        val t = pinned()
        assertEquals("one field on the screen's card", 1, t.inputs(screen))
        assertEquals("none on the tile", 0, t.inputs(program.root))
        t.change(screen, "write to Ana", "mañana a las 3 👍")
        assertEquals(1, t.submit(screen, "write to Ana", "mañana a las 3 👍"))
        val sent = t.actions.single()
        assertTrue("the JSON is {k, text, sig}: $sent", sent.contains("""'{"k":"aaaaaaaaaaaa","text":"mañana a las 3 👍","sig":"3f9a1c2b"}'"""))
        assertEquals(Num(20.0), t.let("busyN"))
        // A text that did not go stays in the field.
        t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": false, "outcome": "not confirmed"}}"""))
        assertEquals("mañana a las 3 👍", t.text("draft"))
        assertEquals("not confirmed: open the chat", t.text("said"))
        // One that went leaves it empty.
        t.set("said", Str(""))
        t.submit(screen, "write to Ana", "mañana a las 3 👍")
        t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": true, "outcome": "sent"}}"""))
        assertEquals("", t.text("draft"))
        assertEquals("sent", t.text("said"))
    }

    @Test fun anEmptyTextOrASecondSendWhileOneIsOnTheWaySendsNothing() {
        val t = pinned()
        t.submit(screen, "write to Ana", "   ")
        assertTrue(t.actions.isEmpty())
        t.set("busy", Str("bbbbbbbbbbbb|other"))
        t.submit(screen, "write to Ana", "hola")
        assertTrue("busy: ${t.actions}", t.actions.isEmpty())
    }

    @Test fun aChatSgTakesNothingOnOrOneHeAnsweredOrACardNotPickedShowsNoFieldAndNoReactions() {
        for ((why, t) in listOf(
            "no send" to pinned(chat(""", "context": $context""")),
            "replied" to pinned(chat(""", "send": true, "react": ["👍"], "replied": 2""")),
            "not pinned" to TileHost(program, feed(chat())),
        )) {
            assertEquals(why, 0, t.inputs(screen))
            assertFalse(why, t.hasKey(screen, "👍"))
        }
        val noReact = pinned(chat(""", "send": true"""))
        assertEquals("a field without an id to react to", 1, noReact.inputs(screen))
        assertFalse(noReact.hasKey(screen, "👍"))
    }

    private fun two(xenaText: String = "can you look?") =
        feed(
            """{"name": "Yara", "group": false, "waiting": true, "mine": false, "age_min": 3, "text": "are you there?", "open": {"url": "https://wa.me/5550003"},
            "k": "bbbbbbbbbbbb", "send": true, "react": ["👍"], "sig": "yyyy"}""" + "," +
                chat().replace("\"Ana\"", "\"Xena\"").replace("can you look?", xenaText),
        )

    @Test fun aSendDrawnForOneChatNeverGoesToTheChatAFeedReadPutInItsPlace() {
        val t = TileHost(program, two())
        t.set("pick", Str(card))  // Xena, the second card, picked by his hand
        val write = t.drawnNow(screen, "write to Xena", "the words for Xena")
        val react = t.drawnNow(screen, "👍")
        val quick = t.drawnNow(screen, "1 On it.")
        // A feed read: Xena wrote again, so the pick is old and Yara's card is in the place before the next draw.
        t.set("f", two(xenaText = "and now?"))
        // The change trigger, which this host does not run, has seen Yara's row: only the pick keeps the old keys inert.
        t.set("cardSeen", Str(t.text("rowShape")))
        assertEquals("the typed text does not go to Yara", emptyList<String>(), write())
        assertEquals("nor the reaction", emptyList<String>(), react())
        assertEquals("nor a quick reply", emptyList<String>(), quick())
        assertEquals("", t.text("busy"))
    }

    @Test fun aNewCardWithNoQuickRepliesYetGetsAKeyThatPinsItAndThenItsField() {
        val t = TileHost(program, feed(chat(""", "send": true, "react": ["👍"], "sig": "3f9a1c2b"""").replace(""", "replies": $replies""", "")))
        t.set("pick", Str("an older card|gone"))
        assertEquals(0, t.inputs(screen))
        t.tap(screen, "write back")
        assertEquals(card, t.text("pick"))
        assertEquals(1, t.inputs(screen))
        assertTrue(t.hasKey(screen, "👍"))
    }

    @Test fun aHalfTypedTextStaysWithItsChatWhenTheyWriteAgain() {
        val t = pinned()
        t.change(screen, "write to Ana", "half of a th")
        t.set("f", feed(chat().replace("can you look?", "hello?")))
        t.set("pick", Str("aaaaaaaaaaaa|hello?"))
        assertEquals("half of a th", t.text("draft"))
        assertEquals("aaaaaaaaaaaa", t.text("draftFor"))
    }

    @Test fun anAnswerThatComesAfterTheClockFreedTheCardStillLandsOnIt() {
        val t = pinned()
        t.change(screen, "write to Ana", "on my way")
        t.submit(screen, "write to Ana", "on my way")
        t.set("busy", Str(""))  // the clock freed the card (30 s) and said to look
        t.set("said", Str("no answer: open the chat to check"))
        t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": true, "outcome": "sent"}}"""))
        assertEquals("sent", t.text("said"))
        assertEquals("on the card it was for", card, t.text("saidFor"))
        assertEquals("and the text that went leaves the field", "", t.text("draft"))
    }

    @Test fun aKeyTypedAfterAFeedReadPutInAnotherChatLeavesTheDraftAlone() {
        val t = TileHost(program, two())
        t.set("pick", Str(card))
        t.change(screen, "write to Xena", "the number is 555")
        val key = t.drawnChange(screen, "write to Xena", "the number is 5550")
        t.set("f", two(xenaText = "and now?"))  // Xena wrote again: Yara's card is in the place before the next draw
        key()
        assertEquals("his words stay with Xena", "aaaaaaaaaaaa", t.text("draftFor"))
        assertEquals("the number is 555", t.text("draft"))
    }

    @Test fun aLateAnswerOfAnOlderSendIsNotTakenForTheLastOnes() {
        val t = pinned()
        t.submit(screen, "write to Ana", "first")
        val first = t.mark()
        t.set("busy", Str(""))  // the clock freed the card
        t.set("pick", Str(card))
        t.submit(screen, "write to Ana", "second")
        t.fire("sent", Str("""{"n": $first, "r": {"ok": true, "outcome": "sent"}}"""))
        assertEquals("the second send still waits for its own answer", card, t.text("busy"))
        assertEquals("second", t.text("draft"))
        t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": false, "outcome": "not confirmed"}}"""))
        assertEquals("not confirmed: open the chat", t.text("said"))
        assertEquals("and the text is still there to look at", "second", t.text("draft"))
    }

    @Test fun onTheTileTheCardOpensItsScreenPickedAndShowsTheMessageBeforeTheirLastOne() {
        val t = TileHost(program, feed(chat()), height = 254)
        t.set("pick", Str("an older card|gone"))
        val lines = t.lines(program.root)
        assertTrue("the message before their last one, on one line: $lines", "you: dime" in lines && "can you look?" in lines)
        assertFalse("not the older ones: $lines", "Ana: hola, una pregunta" in lines)
        val tapped = t.tap(program.root, cardWords(t))
        assertTrue("the card opens its screen: $tapped", tapped.any { it.startsWith("screen") })
        assertFalse("not WhatsApp: $tapped", tapped.any { it.contains("com.whatsapp") })
        assertFalse("and it sends nothing: $tapped", tapped.any { it.startsWith("run ") })
        assertEquals("and the card is picked", card, t.text("pick"))
        assertEquals("one field on the screen once picked", 1, t.inputs(screen))
        assertTrue("and WhatsApp from a key there", t.hasKey(screen, "open in WhatsApp"))
    }

    @Test fun theTilesEarlierLineShowsOnlyWhenTheCardStillFits() {
        // A 6x4 tile (254 dp): their text wraps once and three keys wrap, so the card alone takes 167 of the 174 dp.
        val long = """[{"n": 1, "label": "On it, give me an hour or so"}, {"n": 2, "label": "Yes, go ahead with that plan"}, {"n": 3, "label": "Later today, after the long call"}]"""
        val text = "can you look at the invoice for the portal before the meeting this afternoon please?"
        val t = TileHost(program, feed(chat().replace(replies, long).replace("can you look?", text)), height = 254)
        t.set("pick", Str("aaaaaaaaaaaa|$text"))
        val below = (t.let("below") as Num).v
        assertTrue("the card fits: ${t.let("cardHeight")} of $below", (t.let("cardHeight") as Num).v <= below)
        assertFalse("so the earlier line waits for the screen", "you: dime" in t.lines(program.root))
        // A 400 dp tile has the room for the speak row under the three stacked keys, and the speak row comes first: the
        // earlier line waits for the screen there too.
        val mid = TileHost(program, feed(chat().replace(replies, long).replace("can you look?", text)), height = 400)
        mid.set("pick", Str("aaaaaaaaaaaa|$text"))
        assertEquals("the speak row: ${mid.lines(program.root)}", 1, mid.voiceKeys(program.root))
        assertFalse(mid.lines(program.root).toString(), "you: dime" in mid.lines(program.root))
        assertTrue((mid.let("cardHeight") as Num).v <= (mid.let("below") as Num).v)
        // A taller tile has the room for both.
        val tall = TileHost(program, feed(chat().replace(replies, long).replace("can you look?", text)), height = 440)
        tall.set("pick", Str("aaaaaaaaaaaa|$text"))
        assertEquals(1, tall.voiceKeys(program.root))
        assertTrue(tall.lines(program.root).toString(), "you: dime" in tall.lines(program.root))
        assertTrue((tall.let("cardHeight") as Num).v <= (tall.let("below") as Num).v)
        // A 6x6 tile (384 dp) with three stacked keys and sg's answer under the card: the answer's line counts too.
        val square = TileHost(program, feed(chat().replace(replies, long).replace("can you look?", text)), height = 384)
        square.set("pick", Str("aaaaaaaaaaaa|$text"))
        square.set("said", Str("sg refused it: look again"))
        square.set("saidFor", Str("aaaaaaaaaaaa|$text"))
        val used = (square.let("cardHeight") as Num).v + (square.let("saidRows") as Num).v
        assertTrue("card and answer fit: $used of ${square.let("below")}", used <= (square.let("below") as Num).v)
    }

    @Test fun aPickedChatWithQuickRepliesButNoTextHasTheWhatsAppKeyOnTheScreen() {
        val t = pinned(chat(""", "context": $context"""))
        assertTrue(t.hasKey(screen, "open in WhatsApp"))
        assertEquals(0, t.inputs(screen))
    }

    /** What the tile's card body reads, as one tap's words: its header, the name, the earlier line and their line. */
    private fun cardWords(t: TileHost): String {
        val lines = t.lines(program.root)
        val name = lines.indexOf("Ana")
        return lines.subList(name - 2, name + 3).joinToString(" ")
    }

    @Test fun anEmojiReplyFromTheModelIsAKeyLikeAnyOther() {
        val t = pinned(chat(""", "send": true""").replace(replies, """[{"n": 1, "label": "Dale 👍"}, {"n": 2, "label": "😂"}]"""))
        assertTrue(t.lines(screen).toString(), t.hasKey(screen, "1 Dale 👍") && t.hasKey(screen, "2 😂"))
    }

    // The speak row of the screen's card (Ormus, 2026-11-30: "add another option for all cards where I can speak into it";
    // "Show, then tap send"): a key that dictates for the chat on the card, the whole take shown as text under it, and a
    // send key and a cancel key under the text. These words go to a person: only his tap sends them, and he reads all of
    // them first. The take never goes into the field: the field shows 3 lines and scrolls, so words sent from it could be
    // out of view (the review of 3fbc3a85).
    private val mic = "🎤 speak"
    private val stop = "⏹ stop"

    private fun speaking(row: String = chat()) = TileHost(program, feed(row), runWhen = true).also { it.set("pick", Str(card)) }

    private fun speakTo(
        t: TileHost,
        said: String,
        stopAt: Double = 5.0,
    ) {
        t.clock = stopAt - 2.0
        t.tap(screen, mic)
        t.hear("voice", listening = true, text = "so far")
        t.clock = stopAt
        t.tap(screen, stop)
        t.hear("voice", busy = true)
        t.dictated("voice", said)
    }

    private fun runs(t: TileHost) = t.actions.filter { it.startsWith("run") }

    @Test fun theSpeakKeyIsOnTheScreensCardWhereTheFieldIsAndOnTheTilesCard() {
        val t = speaking()
        assertTrue("${t.lines(screen)}", t.hasKey(screen, mic))
        assertFalse("no send key before a take: ${t.lines(screen)}", t.hasKey(screen, "send"))
        // Ormus, 2026-12-01: "add voice to text responses for the WhatsApp response widget": the tile's card has one too,
        // at the end of its row of quick replies (OrmusCommsTileSpeakTest).
        assertTrue("and on the tile's card", t.hasKey(program.root, mic))
        for ((why, u) in listOf(
            "no send" to speaking(chat(""", "context": $context""")),
            "replied" to speaking(chat(""", "send": true, "react": ["👍"], "replied": 2""")),
            "not pinned" to TileHost(program, feed(chat()), runWhen = true),
        )) assertFalse(why, u.hasKey(screen, mic))
    }

    @Test fun theSpeakKeyIsMercuriosVoiceKeyNodeNotATextKey() {
        val t = speaking()
        assertEquals(1, t.voiceKeys(screen))
        assertEquals("one on the tile's card too", 1, t.voiceKeys(program.root))
        val key = LayoutModel(t, program).hits(324, nodes = screen).single { it.label == mic }
        assertEquals("48 dp wide, 46 tall: $key", 48.0, key.x1 - key.x0, 0.01)
        assertEquals(46.0, key.y1 - key.y0, 0.01)
    }

    @Test fun aFailedTakeIsOneRedLineWithDismissThatClearsItAndCancels() {
        val t = speaking()
        t.tap(screen, mic)
        t.hear("voice", error = "sg doesn't answer")
        assertTrue("${t.lines(screen)}", "sg doesn't answer" in t.lines(screen) && t.hasKey(screen, "dismiss"))
        assertEquals(listOf("speech cancel"), t.tap(screen, "dismiss"))
        assertEquals("", t.text("voiceFor"))
    }

    @Test fun theWholeTakeShowsWithSendAndCancelAndTheFieldIsLeftAlone() {
        val t = speaking()
        assertEquals(listOf("speech start"), t.tap(screen, mic))
        t.hear("voice", listening = true, text = "mañana a las")
        assertTrue("${t.lines(screen)}", stop in t.lines(screen) && "mañana a las" in t.lines(screen))
        t.clock = 5.0
        assertEquals(listOf("speech stop"), t.tap(screen, stop))
        t.hear("voice", busy = true)
        t.dictated("voice", "  mañana\n a las 3 \n")
        assertEquals("joined with one space and trimmed", "mañana a las 3", t.text("spoken"))
        assertTrue("${t.lines(screen)}", "mañana a las 3" in t.lines(screen) && t.hasKey(screen, "send") && t.hasKey(screen, "cancel"))
        assertEquals("the field holds only what he typed", "", t.text("draft"))
        assertTrue("nothing went: ${t.actions}", runs(t).isEmpty())
    }

    @Test fun aLongTakeIsDrawnWholeAboveItsSendKey() {
        val long = "palabra ".repeat(80).trim()
        for ((width, scale) in listOf(324 to 1.0, 376 to 1.3)) {
            val t = speaking()
            speakTo(t, long)
            val model = LayoutModel(t, program, scale)
            val hits = model.hits(width, nodes = screen)
            assertFalse("width $width: the take is not cut: ${model.cuts}", long in model.cuts)
            assertTrue("width $width: it is on the card whole", long in t.lines(screen))
            val send = hits.single { it.label == "send" }
            val key = hits.single { it.label == mic }
            assertTrue("width $width: the take is between the key and send: $key $send", send.y0 >= key.y1 + 24 + 7 * 15)
        }
    }

    @Test fun theSendKeySendsTheShownTakeAsATextOfThisChatAndLeavesTheTypedDraft() {
        val t = speaking()
        t.change(screen, "write to Ana", "typed, not sent")
        speakTo(t, "mañana a las 3")
        t.clock = 6.0
        val sent = t.tap(screen, "send").single()
        assertTrue("the JSON is {k, text, sig}: $sent", sent.contains("""'{"k":"aaaaaaaaaaaa","text":"mañana a las 3","sig":"3f9a1c2b"}'"""))
        assertEquals(Num(21.0), t.let("busyN"))
        assertEquals(card, t.text("busy"))
        assertTrue("one at a time: ${t.lines(screen)}", t.tap(screen, "…").isEmpty() && t.tap(screen, "👍").isEmpty())
        t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": true, "outcome": "sent"}}"""))
        assertEquals("the take that went leaves", "", t.text("spoken"))
        assertEquals("and the dictation", "", t.text("voiceFor"))
        assertEquals("his typed words were not sent and stay with the chat", "typed, not sent", t.text("draft"))
    }

    @Test fun aTakeThatDidNotGoStaysWithALiveSendKey() {
        val t = speaking()
        speakTo(t, "mañana")
        t.clock = 6.0
        t.tap(screen, "send")
        t.actions.clear()
        t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": false, "outcome": "not confirmed"}}"""))
        assertTrue("${t.lines(screen)}", "mañana" in t.lines(screen) && t.hasKey(screen, "send") && "not confirmed: open the chat" in t.lines(screen))
        assertFalse("${t.actions}", "speech cancel" in t.actions)
    }

    @Test fun aSendKeyTappedWithinSevenTenthsOfASecondOfTheStopTapSendsNothingAndNothingHeardHasNoSendKey() {
        val t = speaking()
        speakTo(t, "mañana", stopAt = 5.0)
        t.clock = 5.4
        assertTrue("0.4 s", t.tap(screen, "send").isEmpty())
        t.clock = 5.8
        assertEquals(1, t.tap(screen, "send").count { it.startsWith("run") })
        val empty = speaking()
        speakTo(empty, " \n ")
        assertFalse("nothing heard: ${empty.lines(screen)}", empty.hasKey(screen, "send"))
    }

    @Test fun cancelDropsTheTakeAndANewTakeReplacesTheLastOne() {
        val t = speaking()
        speakTo(t, "first take")
        speakTo(t, "second take", stopAt = 12.0)
        assertEquals("second take", t.text("spoken"))
        assertFalse("${t.lines(screen)}", "first take" in t.lines(screen))
        assertEquals(listOf("speech cancel"), t.tap(screen, "cancel"))
        assertEquals("", t.text("spoken"))
        assertFalse(t.hasKey(screen, "send"))
    }

    @Test fun aDictationBelongsToItsChatAndAnotherCardOnScreenCancelsItAndDropsTheTake() {
        val yara = "bbbbbbbbbbbb|are you there?"
        val t = TileHost(program, two(), runWhen = true).also { it.set("pick", Str(card)) }
        t.change(screen, "write to Xena", "typed first")
        speakTo(t, "and spoken")
        t.actions.clear()
        t.set("pick", Str(yara))
        assertTrue("the dictation is cancelled: ${t.actions}", "speech cancel" in t.actions)
        assertEquals("", t.text("spoken"))
        assertEquals("", t.text("voiceFor"))
        assertEquals("his typed words stay with their chat", "typed first", t.text("draft"))
        assertFalse("no send for Xena's words on Yara's card: ${t.lines(screen)}", "and spoken" in t.lines(screen) || t.hasKey(screen, "send"))
        // A take cut off by a card change and a final text that comes late: nothing lands anywhere.
        val u = TileHost(program, two(), runWhen = true).also { it.set("pick", Str(card)) }
        u.tap(screen, mic)
        u.hear("voice", listening = true)
        u.set("pick", Str(yara))
        u.dictated("voice", "late words")
        assertEquals("", u.text("spoken"))
        assertEquals("", u.text("draft"))
    }

    @Test fun aSendDrawnForOneChatNeverGoesForAnotherOneAFeedReadPutInItsPlace() {
        val t = TileHost(program, two(), runWhen = true).also { it.set("pick", Str(card)) }
        speakTo(t, "for Xena")
        t.clock = 6.0
        val send = t.drawnNow(screen, "send")
        t.set("pick", Str("bbbbbbbbbbbb|are you there?"))
        assertTrue("${send()}", send().none { it.startsWith("run") })
    }

    /** A quick reply or a reaction that goes takes the card's keys away, the speak key too: the take ends with them. */
    @Test fun aQuickReplyOrReactionThatGoesWhileItListensEndsTheTake() {
        for (key in listOf("1 On it.", "👍")) {
            val t = speaking()
            t.tap(screen, mic)
            t.hear("voice", listening = true, text = "so far")
            t.clock = 3.0
            assertEquals(key, 1, t.tap(screen, key).count { it.startsWith("run") })
            t.actions.clear()
            t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": true, "outcome": "sent"}}"""))
            assertTrue("$key: the mic goes off with the keys: ${t.actions}", "speech cancel" in t.actions)
            assertEquals("", t.text("voiceFor"))
            assertFalse("$key: ${t.lines(screen)}", t.hasKey(screen, mic) || t.hasKey(screen, stop))
        }
    }

    @Test fun theStopKeyAndTheSendKeyNeverMeetAndNothingAboveTheSpeakKeyMovesInAnyState() {
        for ((width, scale) in listOf(324 to 1.0, 376 to 1.3)) {
            fun hits(t: TileHost) = LayoutModel(t, program, scale).hits(width, nodes = screen)
            val idle = speaking()
            val idleHits = hits(idle)
            val listening = speaking().also { it.tap(screen, mic); it.hear("voice", listening = true, text = "a long live text ".repeat(6)) }
            val listeningHits = hits(listening)
            val shown = speaking().also { speakTo(it, "mañana a las 3 y ".repeat(8)) }
            val shownHits = hits(shown)
            shown.clock = 6.0
            shown.tap(screen, "send")
            val sendingHits = hits(shown)
            shown.fire("sent", Str("""{"n": ${shown.mark()}, "r": {"ok": false, "outcome": "not confirmed"}}"""))
            val toldHits = hits(shown)
            // The speak row's own key: the mic (or stop, or its busy dots) is the highest of the row.
            val own = setOf(mic, stop, "…", "no mic")
            fun micOf(h: List<LayoutModel.Hit>) = h.filter { it.label in own }.minByOrNull { it.y0 }!!
            fun rest(h: List<LayoutModel.Hit>) = h.filter { it.y1 <= micOf(h).y0 }
            val stopKey = micOf(listeningHits)
            assertEquals(stop, stopKey.label)
            val send = shownHits.single { it.label == "send" }
            val cancel = shownHits.single { it.label == "cancel" }
            assertFalse("width $width: $stopKey $send", stopKey.meets(send))
            assertFalse("width $width: $stopKey $cancel", stopKey.meets(cancel))
            assertTrue("the live line and the take are between: $stopKey $send", send.y0 >= stopKey.y1 + 24)
            for ((name, h) in mapOf("listening" to listeningHits, "text shown" to shownHits, "sending" to sendingHits, "the answer back" to toldHits)) {
                assertEquals("width $width, $name: a key moved", rest(idleHits), rest(h))
                assertEquals("width $width, $name: the mic key moved", micOf(idleHits).copy(label = ""), micOf(h).copy(label = ""))
            }
            // The send key stays where it was while the text goes and its answer comes back.
            assertEquals("width $width", send.copy(label = ""), sendingHits.filter { it.label == "…" }.maxByOrNull { it.y0 }!!.copy(label = ""))
            assertEquals("width $width", send, toldHits.single { it.label == "send" })
        }
    }

    /**
     * The speak row is last on the card, so the text that comes moves no key of the card: the open key stays where it was
     * while sg worked, and the send key comes under it (the review of b2c6abb1: the send key took the open key's place).
     */
    @Test fun theTakeComesUnderTheCardsKeysSoNoneOfThemMoves() {
        for ((width, scale) in listOf(324 to 1.0, 376 to 1.3)) {
            for (take in listOf("ok", "mañana a las 3 y media, gracias por esperar")) {
                val t = speaking()
                t.clock = 3.0
                t.tap(screen, mic)
                t.hear("voice", listening = true)
                t.clock = 5.0
                t.tap(screen, stop)
                t.hear("voice", busy = true)
                val before = LayoutModel(t, program, scale).hits(width, nodes = screen)
                t.dictated("voice", take)
                val after = LayoutModel(t, program, scale).hits(width, nodes = screen)
                val open = before.single { it.label == "open in WhatsApp" }
                assertEquals("width $width, $take: the open key moved", open, after.single { it.label == "open in WhatsApp" })
                val send = after.single { it.label == "send" }
                assertTrue("width $width, $take: $open $send", send.y0 >= open.y1)
            }
        }
    }

    /** Whatever moved as the text came, the send key does nothing for 0.7 s after it shows, however long sg took. */
    @Test fun aSendTapWithinSevenTenthsOfASecondOfTheTextShowingDoesNothing() {
        val t = speaking()
        t.clock = 3.0
        t.tap(screen, mic)
        t.hear("voice", listening = true, text = "so far")
        t.clock = 5.0
        t.tap(screen, stop)
        t.hear("voice", busy = true)
        t.clock = 9.0
        t.dictated("voice", "mañana")
        t.clock = 9.3
        assertTrue("0.3 s after the text showed: ${t.actions}", t.tap(screen, "send").none { it.startsWith("run") })
        t.clock = 9.8
        assertEquals(1, t.tap(screen, "send").count { it.startsWith("run") })
    }

    @Test fun aMicTappedWithinSevenTenthsOfASecondOfAnotherCardShowingStartsNothing() {
        val t = TileHost(program, two(), runWhen = true).also { it.set("pick", Str(card)) }
        t.clock = 10.0
        t.set("pick", Str("bbbbbbbbbbbb|are you there?"))
        t.clock = 10.3
        assertTrue("${t.actions}", t.tap(screen, mic).none { it.startsWith("speech") })
        t.clock = 10.8
        assertEquals(listOf("speech start"), t.tap(screen, mic))
    }

    /**
     * While a take is shown, the line about another send (a quick reply refused, sg silent for 30 s) comes under the speak
     * row, so the take's send key does not move; and the send key waits 0.7 s after such a line or a change of the field,
     * as after the text (the review of c2bc54dc: the line came above the row and dropped the send key onto the arrows).
     */
    @Test fun aLineAboutAnotherSendMovesNotTheTakesSendKeyWhichWaitsAfterIt() {
        for (outcome in listOf("refused", "too soon", "silent")) {
            val t = speaking()
            speakTo(t, "mañana a las 3")
            t.clock = 6.0
            val before = LayoutModel(t, program).hits(324, nodes = screen).single { it.label == "send" }
            assertEquals(1, t.tap(screen, "1 On it.").count { it.startsWith("run") })
            t.clock = 20.0
            if (outcome == "silent") {
                t.fire("now", Num((t.let("busyAt") as Num).v + 31))
            } else {
                t.fire("sent", Str("""{"n": ${t.mark()}, "r": {"ok": false, "outcome": "$outcome"}}"""))
            }
            val lines = t.lines(screen)
            assertTrue("$outcome: the line shows: $lines", lines.any { it.startsWith("sg refused") || it.startsWith("you just replied") || it.startsWith("no answer") })
            val after = LayoutModel(t, program).hits(324, nodes = screen).single { it.label == "send" }
            assertEquals("$outcome: the take's send key moved", before, after)
            t.clock = 20.3
            assertTrue("$outcome: 0.3 s after the line: ${t.actions}", t.tap(screen, "send").none { it.startsWith("run") })
            t.clock = 20.8
            assertEquals("$outcome", 1, t.tap(screen, "send").count { it.startsWith("run") })
        }
    }

    /** A field that grows as he types moves the speak row: the take's send key waits 0.7 s after each change of the field. */
    @Test fun aSendTapWithinSevenTenthsOfASecondOfTheFieldChangingDoesNothing() {
        val t = speaking()
        speakTo(t, "mañana")
        t.clock = 20.0
        t.change(screen, "write to Ana", "a long typed text that wraps ".repeat(4))
        t.clock = 20.3
        assertTrue("${t.actions}", t.tap(screen, "send").none { it.startsWith("run") })
        t.clock = 20.8
        assertEquals(1, t.tap(screen, "send").count { it.startsWith("run") })
    }

    /**
     * A feed read can make the card taller or shorter above the speak row under the same card id (predicted replies and the
     * earlier messages come one build later, and go when they are stale): the take's send key waits 0.7 s after it (the
     * review of 3108ea7f measured a tap 0.2 s after such a read sending the take).
     */
    @Test fun aFeedReadThatMovesTheCardMakesTheTakesSendKeyWait() {
        val bare = chat(""", "send": true, "react": ["👍", "❤️", "🙏", "😂"], "sig": "3f9a1c2b"""").replace(replies, "[]")
        for ((name, pair) in mapOf("grows" to (bare to chat()), "shrinks" to (chat() to bare))) {
            val (from, to) = pair
            val t = speaking(from)
            speakTo(t, "mañana a las 3")
            t.clock = 20.0
            t.fire("f", feed(to))
            assertEquals("$name: the same card", card, t.text("pick"))
            t.clock = 20.3
            assertTrue("$name: 0.3 s after the read: ${t.actions}", t.tap(screen, "send").none { it.startsWith("run") })
            t.clock = 20.8
            assertEquals(name, 1, t.tap(screen, "send").count { it.startsWith("run") })
        }
    }

    @Test fun aClockTickThatChangesNothingLeavesTheSendKeyLive() {
        val t = speaking()
        speakTo(t, "mañana")
        t.clock = 20.0
        t.fire("now", Num(1_794_166_060.0))
        t.clock = 20.3
        assertEquals(1, t.tap(screen, "send").count { it.startsWith("run") })
    }

    /**
     * The screen gets a new frame clock each time it opens, so `time` starts near 0 again while the stamps keep their
     * values: the first tap 0.7 s or more after the screen opened works; one sooner (a double tap that opened it) does not
     * (the review of ad85b577: the first tap did nothing).
     */
    // The waits count `uptime`, one base for the tile and its screen; the screen opening over the tile (the tile out of
    // view) stamps them, as a card change does.
    @Test fun afterTheScreenOpensTheFirstMicAndSendTapsWorkOnceSevenTenthsOfASecondHavePassed() {
        for ((at, goes) in listOf(0.3 to false, 3.0 to true)) {
            val t = speaking()
            t.shown = Bool(true)
            speakTo(t, "mañana", stopAt = 30.0)
            t.clock = 100.0
            t.shown = Bool(false)
            t.clock = 100.0 + at
            assertEquals("send $at s after it opened: ${t.actions}", goes, t.tap(screen, "send").any { it.startsWith("run") })
            val u = TileHost(program, two(), runWhen = true).also { it.set("pick", Str(card)) }
            u.shown = Bool(true)
            u.clock = 500.0
            u.shown = Bool(false)
            u.clock = 500.0 + at
            assertEquals("mic $at s after it opened: ${u.actions}", goes, u.tap(screen, mic).any { it.startsWith("speech start") })
        }
    }

    @Test fun noDrawingOfTheSpeakRowReadsTime() {
        for (name in listOf("idle", "listening", "text", "sending")) {
            val t = speaking()
            when (name) {
                "listening" -> { t.tap(screen, mic); t.hear("voice", listening = true, text = "so") }
                "text" -> speakTo(t, "mañana")
                "sending" -> { speakTo(t, "mañana"); t.clock = 6.0; t.tap(screen, "send") }
            }
            t.timeReads = 0
            t.drawEverything(screen)
            t.lines(screen)
            assertEquals("$name: drawing read time", 0, t.timeReads)
        }
    }

    @Test fun aMicWithNothingToListenWithOrASendInFlightStartsNothing() {
        val off = speaking()
        off.hear("voice", available = false)
        assertTrue("no mic" in off.lines(screen) && off.tap(screen, "no mic").none { it.startsWith("speech") })
        val t = speaking()
        t.clock = 3.0
        t.tap(screen, "👍")
        assertTrue("a send is on its way: the mic waits: ${t.actions}", t.tap(screen, mic).none { it.startsWith("speech") })
        val u = speaking()
        speakTo(u, "mañana")
        u.hear("voice")
        u.clock = 5.3
        assertTrue("a double tap on stop must not start a new take", u.tap(screen, mic).none { it.startsWith("speech") })
    }
}
