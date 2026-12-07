package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Omi page (35-omi-manage.owl) run on made-up reads of sg's omi-manage feed: what it shows, that each key sends its
 * own card's number and sig and nothing else, when a key does nothing, and that a part sg could not read is never shown
 * as empty. Every card, talk and to-do here is invented.
 */
class OrmusOmiManageTileTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/35-omi-manage.owl").readText())
    private val now = 1_794_166_000.0

    private val cardKeys = listOf("Do it" to "yes", "To-do" to "todo", "Not now" to "no", "Slop" to "slop", "Vague" to "vague")
    private val draftKeys = listOf("Draft it" to "yes", "To-do" to "todo", "Skip" to "no", "Slop" to "slop", "Vague" to "vague")

    private fun ask(
        id: String,
        text: String,
        keys: List<Pair<String, String>> = cardKeys,
        waiting: Boolean = false,
        src: String = "OMI",
        sig: String = "sig-$id",
    ): String {
        val choices = keys.mapIndexed { i, (label, word) -> """{"n": ${i + 1}, "label": "$label", "reply": "omi-proposal $id $word"}""" }
        return """{"src": "$src", "id": "$id", "text": "$text", "sig": "$sig", "waiting": $waiting, "choices": [${choices.joinToString(",")}]}"""
    }

    private val quote = ask("r1:0", "Action: Send the quote to the printer.")
    private val answerMail = ask("r1:1", "Follow-up: Answer the printer.", draftKeys)
    private val printed = ask("send-3", "Email to Ana Example <ana@example.test> from me@example.test\\n\\nSubject: Quote\\n\\nThe quote is attached.", listOf("Send" to "send", "Skip" to "skip"))
    private val water = ask("rem-2", "Reminder: Water the plant.", listOf("Done" to "done", "In 1 hour" to "snooze"))
    private val bank = ask("todo-1", "Call the bank", listOf("Done" to "done", "Later" to "later"), src = "TODO")

    private fun talk(
        vararg cards: String,
        id: String = "r1",
        title: String? = "Printing the menu",
    ) = """{"id": "$id", "started": ${now.toLong() - 5000}, "minutes": 26, "client": "Raven", "title": ${title?.let { "\"$it\"" }}, "cards": [${cards.joinToString(",")}]}"""

    private fun list(items: List<String>?) = items?.let { "[${it.joinToString(",")}]" } ?: "null"

    private fun feed(
        talks: List<String>? = listOf(talk(quote)),
        sends: List<String>? = emptyList(),
        reminders: List<String>? = emptyList(),
        todos: List<String>? = emptyList(),
        alert: String? = null,
        unread: List<String> = emptyList(),
        cards: Int? = 1,
        todoCount: Int? = todos?.size,
        generatedAgo: Int = 10,
    ) = Json.parse(
        """{"ok": true, "code": 200, "out": {"generated": ${now.toLong() - generatedAgo}, "errors": 0,
        "unread": [${unread.joinToString(",") { "\"$it\"" }}],
        "health": {"receiver": "active", "alert": ${alert?.let { "\"$it\"" }}, "last_chunk_at": ${now.toLong() - 180},
          "last_chunk_age_s": 180, "in_gate": 2, "parked": 0, "cards": $cards, "todos": $todoCount},
        "conversations": ${list(talks)}, "sends": ${list(sends)}, "reminders": ${list(reminders)}, "todos": ${list(todos)}}}""",
    )

    /** A page drawn and past its 0.7 s wait. */
    private fun page(f: Value = feed()): TileHost {
        val t = TileHost(program, f, now = now, runWhen = true, width = 390, height = 800)
        t.lines(program.root)
        t.clock = 10.0
        return t
    }

    private fun TileHost.screen() = lines(program.root)

    private fun TileHost.has(line: String) = line in screen()

    private fun TileHost.press(word: String) = tap(program.root, word)

    private fun List<String>.runs() = filter { it.startsWith("run ") }

    private fun body(
        src: String,
        id: String,
        n: Int,
        sig: String = "sig-$id",
    ) = """'{"src":"$src","id":"$id","n":$n,"sig":"$sig"}'"""

    private fun answer(
        t: TileHost,
        r: String,
        mark: Long = (t.let("mark") as Num).v.toLong(),
    ) = t.fire("reply", Str("""{"n": $mark, "r": $r, "x": 0}"""))

    @Test fun thePageFromTopToBottom() {
        val t = page(feed(sends = listOf(printed), reminders = listOf(water), todos = listOf(bank)))
        val lines = t.screen()
        val health = lines.indexOf("upload 3m ago · gate 2 · parked 0 · cards 1 · to-do 1")
        assertTrue("$lines", health >= 0)
        val order = listOf("reminders", "Reminder: Water the plant.", "Printing the menu", "Action: Send the quote to the printer.", "to send", "to-do", "Call the bank")
        val at = order.map { lines.indexOf(it) }
        assertTrue("$order at $at in $lines", at.all { it > health } && at == at.sorted())
        assertTrue("the talk names its length and client: $lines", lines.any { it.endsWith(" · 26 min · Raven") })
        assertFalse("$lines", "nothing waits on you" in lines)
    }

    @Test fun everyKeyOfACardSendsItsOwnNumberWithItsSourceAndSig() {
        for ((i, key) in cardKeys.withIndex()) {
            val sent = page().press(key.first).runs().single()
            assertTrue(sent, sent.contains("sg projects/ormus-feeds/bin/decide -"))
            assertTrue("${key.first}: $sent", sent.contains(body("OMI", "r1:0", i + 1)))
        }
    }

    @Test fun theKeysOfOneCardNeverSendForAnother() {
        val t = page(feed(talks = listOf(talk(quote, answerMail))))
        assertTrue(t.press("Draft it").runs().single().contains(body("OMI", "r1:1", 1)))
        val other = page(feed(talks = listOf(talk(quote, answerMail))))
        assertTrue(other.press("Do it").runs().single().contains(body("OMI", "r1:0", 1)))
    }

    @Test fun clearTalkIsOneKeyForTheTalkAndSendsFromItsFirstCard() {
        val clear = "Clear talk" to "clear"
        val first = ask("r1:0", "Action: Send the quote.", cardKeys + clear)
        val second = ask("r1:1", "Follow-up: Answer the printer.", draftKeys + clear)
        val t = page(feed(talks = listOf(talk(first, second))))
        assertEquals(1, t.screen().count { it == "Clear talk" })
        val sent = t.press("Clear talk").runs().single()
        assertTrue(sent, sent.contains(body("OMI", "r1:0", 6)))
        answer(t, """{"ok": true, "r": "sent"}""")
        assertFalse("no second clear while the first waits: ${t.screen()}", t.has("Clear talk"))
    }

    @Test fun clearTalkIsGoneWhileACardOfTheTalkWaits() {
        val clear = "Clear talk" to "clear"
        val first = ask("r1:0", "Action: Send the quote.", cardKeys + clear, waiting = true)
        val second = ask("r1:1", "Follow-up: Answer the printer.", draftKeys + clear)
        val t = page(feed(talks = listOf(talk(first, second))))
        assertFalse("${t.screen()}", t.has("Clear talk"))
        assertTrue("the other card keeps its keys", t.has("Draft it"))
        assertFalse("the card that waits has none", t.has("Do it"))
        assertTrue(t.has("sent: waiting for omi-orch"))
    }

    @Test fun aSendCardShowsEveryWordUncutWithSendAndSkip() {
        val long = "Message to Ana Example, +000: " + "every word of it matters. ".repeat(60) + "The last word."
        val card = ask("send-3", long, listOf("Send" to "send", "Skip" to "skip"))
        val t = page(feed(talks = emptyList(), sends = listOf(card)))
        assertTrue("${t.screen()}", t.has(long))
        assertFalse("a line limit would cut what his tap approves", t.textHasProp(program.root, long, "maxLines"))
        assertTrue(t.press("Send").runs().single().contains(body("OMI", "send-3", 1)))
        val skip = page(feed(talks = emptyList(), sends = listOf(card)))
        assertTrue(skip.press("Skip").runs().single().contains(body("OMI", "send-3", 2)))
    }

    @Test fun aCardsTextIsNeverCut() {
        val t = page()
        assertFalse(t.textHasProp(program.root, "Action: Send the quote to the printer.", "maxLines"))
    }

    private fun yesCard(
        id: String,
        yes: String,
    ) = ask(id, "A card with the key $yes.", listOf(yes to "yes", "To-do" to "todo", "Not now" to "no", "Slop" to "slop", "Vague" to "vague"))

    @Test fun noKeyHasALineLimitSoNoLabelIsCut() {
        val yes = listOf("Do it", "Remind me", "Draft it", "Add to calendar")
        val cards = yes.mapIndexed { i, label -> ask("r1:$i", "Card $i.", listOf(label to "yes", "To-do" to "todo", (if (i % 2 == 0) "Not now" else "Skip") to "no", "Slop" to "slop", "Vague" to "vague", "Clear talk" to "clear")) }
        val t = page(feed(talks = listOf(talk(*cards.toTypedArray())), sends = listOf(printed), reminders = listOf(water), todos = listOf(bank)))
        t.press("Call the bank")
        val every = yes + listOf("To-do", "Not now", "Skip", "Slop", "Vague", "Clear talk", "Send", "Done", "In 1 hour", "Later")
        for (label in every) {
            assertTrue("$label in ${t.screen()}", t.has(label))
            assertFalse("a line limit would cut \"$label\"", t.textHasProp(program.root, label, "maxLines"))
        }
    }

    @Test fun aLabelWithALongWordHasARowOfItsOwn() {
        val t = page(feed(talks = listOf(talk(yesCard("r1:2", "Add to calendar")))))
        assertEquals(listOf("Add to calendar"), t.rowOf(program.root, "Add to calendar"))
        assertEquals(listOf("To-do", "Not now"), t.rowOf(program.root, "To-do"))
        assertEquals(listOf("Slop", "Vague"), t.rowOf(program.root, "Slop"))
        val above = t.screen().let { it.indexOf("Add to calendar") < it.indexOf("To-do") }
        assertTrue("the yes key stays first: ${t.screen()}", above)
        assertTrue(t.press("Add to calendar").runs().single().contains(body("OMI", "r1:2", 1)))
    }

    @Test fun labelsOfShortWordsStayThreeInARow() {
        for (yes in listOf("Do it", "Remind me", "Draft it")) {
            val t = page(feed(talks = listOf(talk(yesCard("r1:0", yes)))))
            assertEquals(listOf(yes, "To-do", "Not now"), t.rowOf(program.root, yes))
        }
    }

    @Test fun theHealthLineWrapsSoItsCountsAreNeverCut() {
        val line = "upload 3m ago · gate 2 · parked 0 · cards 1 · to-do 1"
        val t = page(feed(todos = listOf(bank)))
        assertTrue("${t.screen()}", t.has(line))
        assertFalse("a line limit would hide the open cards and to-dos", t.textHasProp(program.root, line, "maxLines"))
    }

    @Test fun aReminderIsDoneOrInOneHour() {
        for ((word, n) in listOf("Done" to 1, "In 1 hour" to 2)) {
            val sent = page(feed(talks = emptyList(), reminders = listOf(water))).press(word).runs().single()
            assertTrue(sent, sent.contains(body("OMI", "rem-2", n)))
        }
    }

    @Test fun aToDoShowsItsKeysOnlyAfterATapAndThenSendsAsAToDo() {
        for ((word, n) in listOf("Done" to 1, "Later" to 2)) {
            val t = page(feed(talks = emptyList(), todos = listOf(bank)))
            assertFalse("${t.screen()}", t.has("Done") || t.has("Later"))
            assertTrue(t.press("Call the bank").runs().isEmpty())
            assertTrue("the keys that just came wait too", t.press(word).runs().isEmpty())
            t.clock = 11.0
            val sent = t.press(word).runs().single()
            assertTrue(sent, sent.contains(body("TODO", "todo-1", n)))
        }
    }

    @Test fun theKeysOfAToDoDoNotStayForTheOneThatTakesItsPlace() {
        val t = page(feed(talks = emptyList(), todos = listOf(bank)))
        t.press("Call the bank")
        assertTrue(t.has("Done"))
        t.set("f", feed(talks = emptyList(), todos = listOf(ask("todo-2", "Pay the rent", listOf("Done" to "done", "Later" to "later"), src = "TODO"))))
        assertFalse("${t.screen()}", t.has("Done"))
    }

    @Test fun aKeyFromAnOldFrameSendsNothingOnceItsCardWaits() {
        val answered = page()
        val old = answered.drawnNow(program.root, "Do it")
        answered.press("Do it")
        answer(answered, """{"ok": true, "r": "sent"}""")
        answered.clock = 20.0
        assertTrue("the card he answered", old().runs().isEmpty())
        val elsewhere = page()
        val stale = elsewhere.drawnNow(program.root, "Do it")
        elsewhere.set("f", feed(talks = listOf(talk(ask("r1:0", "Action: Send the quote to the printer.", waiting = true)))))
        elsewhere.clock = 20.0
        assertTrue("the feed says it waits", stale().runs().isEmpty())
    }

    @Test fun aKeyFromAnOldFrameSendsNothingForACardThatLeftOrChanged() {
        val text = "Action: Send the quote to the printer."
        for (next in listOf(listOf(talk(answerMail)), listOf(talk(ask("r1:0", text, sig = "newer"))), emptyList())) {
            val t = page()
            val stale = t.drawnNow(program.root, "Do it")
            t.set("f", feed(talks = next))
            t.clock = 20.0
            assertTrue("$next", stale().runs().isEmpty())
        }
        val same = page()
        val kept = same.drawnNow(program.root, "Do it")
        same.set("f", feed(generatedAgo = 1))
        same.clock = 20.0
        assertEquals("a card that is still the same answers", 1, kept().runs().size)
    }

    @Test fun theKeysOfAToDoThatLeftDoNotComeBackWithIt() {
        val t = page(feed(talks = emptyList(), todos = listOf(bank)))
        t.press("Call the bank")
        t.set("f", feed(talks = emptyList(), todos = null, unread = listOf("todos")))
        t.set("f", feed(talks = emptyList(), todos = listOf(bank)))
        assertFalse("a key that nobody asked for would be under the thumb: ${t.screen()}", t.has("Done"))
    }

    @Test fun aKeyWaitsWhenThePageIsNewAndATapTooSoonStartsTheWaitAgain() {
        val t = TileHost(program, feed(), now = now, runWhen = true)
        t.lines(program.root)
        t.clock = 0.5
        val early = t.press("Do it")
        assertTrue("$early", early.runs().isEmpty() && early.any { it.startsWith("haptic") })
        t.clock = 1.0
        assertTrue("the early tap started the wait again", t.press("Do it").runs().isEmpty())
        t.clock = 1.8
        assertEquals(1, t.press("Do it").runs().size)
    }

    @Test fun theKeysWaitAgainWhenTheCardsChange() {
        val t = page()
        t.set("f", feed(talks = listOf(talk(answerMail, quote))))
        assertTrue(t.press("Do it").runs().isEmpty())
        t.clock = 11.0
        assertEquals(1, t.press("Do it").runs().size)
    }

    @Test fun aReadWithTheSameCardsDoesNotMakeTheKeysWait() {
        val t = page()
        t.set("f", feed(generatedAgo = 1, cards = 1))
        assertEquals(1, t.press("Do it").runs().size)
    }

    @Test fun theKeysWaitAgainWhenALineAboveThemComes() {
        for (changed in listOf(feed(alert = "receiver down"), feed(unread = listOf("todos")))) {
            val t = page()
            t.set("f", changed)
            assertTrue(t.press("Do it").runs().isEmpty())
        }
    }

    @Test fun theKeysWaitAgainWhenThePageComesIntoView() {
        val t = page()
        t.shown = Bool(true)
        assertTrue(t.press("Do it").runs().isEmpty())
        t.clock = 11.0
        t.shown = Bool(false)
        assertTrue("and when it leaves", t.press("Do it").runs().isEmpty())
    }

    @Test fun aTapOnCardsTheTriggerNeverSawOnlyStartsTheWait() {
        val t = TileHost(program, feed(), now = now)
        t.clock = 10.0
        assertTrue(t.press("Do it").runs().isEmpty())
        t.clock = 11.0
        assertEquals(1, t.press("Do it").runs().size)
    }

    @Test fun onlyAReplyThePageKnowsHasAKey() {
        val odd = """{"src": "OMI", "id": "r1:0", "text": "Action: Odd.", "sig": "s", "waiting": false, "choices": [
            {"n": 1, "label": "Do it", "reply": "omi-proposal r1:0 yes please"},
            {"n": 2, "label": "To-do", "reply": "omi-proposal r9:9 todo"},
            {"n": 3, "label": "Do it", "reply": "omi-proposal r1:0 no"}]}"""
        val lines = page(feed(talks = listOf(talk(odd)))).screen()
        assertFalse("$lines", "Do it" in lines || "To-do" in lines)
        assertFalse("no key at all for them, not one named by its word: $lines", "yes" in lines || "todo" in lines)
        assertFalse("$lines", "slop" in lines || "vague" in lines)
        assertTrue("a label sg does not give for the word is not shown, the word is: $lines", "no" in lines)
    }

    @Test fun twoChoicesWithOneNumberSendNothing() {
        val twice = """{"src": "OMI", "id": "r1:0", "text": "Action: Twice.", "sig": "s", "waiting": false, "choices": [
            {"n": 1, "label": "Do it", "reply": "omi-proposal r1:0 yes"},
            {"n": 1, "label": "Not now", "reply": "omi-proposal r1:0 no"}]}"""
        val t = page(feed(talks = listOf(talk(twice))))
        assertTrue(t.press("Do it").runs().isEmpty())
        assertTrue(t.press("Not now").runs().isEmpty())
    }

    @Test fun anEntryThatIsNotItsListsOwnIsLeftOut() {
        val foreign = ask("r1:0", "Action: Not Omi's.", src = "TMS")
        val noSig = ask("r1:1", "Action: No signature.", sig = "")
        val t = page(feed(talks = listOf(talk(foreign, noSig)), todos = listOf(ask("todo-9", "Not a to-do")), todoCount = 0))
        val lines = t.screen()
        assertFalse("$lines", lines.any { it.startsWith("Action:") } || "Printing the menu" in lines || "Not a to-do" in lines)
    }

    @Test fun whileOneAnswerIsOnItsWayNoOtherKeySends() {
        val t = page(feed(talks = listOf(talk(quote, answerMail))))
        assertEquals(1, t.press("Do it").runs().size)
        t.clock = 20.0
        assertTrue(t.has("sending…"))
        assertTrue(t.press("Draft it").runs().isEmpty())
        assertTrue(t.press("Do it").runs().isEmpty())
    }

    @Test fun aSentCardStaysWithoutKeysAndTheOthersWaitAgain() {
        val t = page(feed(talks = listOf(talk(quote, answerMail))))
        t.press("Do it")
        t.clock = 20.0
        answer(t, """{"ok": true, "r": "sent"}""")
        assertTrue("${t.screen()}", t.has("sent") && t.has("sent: waiting for omi-orch") && t.has("Action: Send the quote to the printer."))
        assertFalse(t.has("Do it"))
        assertTrue("the page reads sg again", t.actions.any { it.startsWith("refresh") })
        assertTrue("what moved up under the thumb waits", t.press("Draft it").runs().isEmpty())
        t.clock = 21.0
        assertEquals(1, t.press("Draft it").runs().size)
    }

    @Test fun anAnswerThatIsNotOkSaysWhyAndKeepsTheKeys() {
        val said =
            mapOf(
                """{"ok": false, "r": "changed"}""" to "it changed: look again",
                """{"ok": false, "r": "gone"}""" to "already answered or closed",
                """{"ok": false, "r": "refused", "why": "no such ask"}""" to "not sent: no such ask",
                "null" to "no answer: sg may have it, look again",
            )
        for ((r, line) in said) {
            val t = page()
            t.press("Do it")
            answer(t, r)
            assertTrue("$r ${t.screen()}", t.has(line) && t.has("Do it"))
        }
    }

    @Test fun aHeldAnswerHidesTheKeysAndSaysWhereToLook() {
        val t = page()
        t.press("Do it")
        answer(t, """{"ok": false, "r": "held"}""")
        assertTrue("${t.screen()}", t.has("held: look in omi-orch"))
        assertFalse(t.has("Do it"))
    }

    @Test fun anotherSendsLateAnswerChangesNothing() {
        val t = page()
        t.press("Do it")
        answer(t, """{"ok": true, "r": "sent"}""", mark = (t.let("mark") as Num).v.toLong() + 1)
        assertTrue("${t.screen()}", t.has("sending…") && t.has("Do it"))
    }

    @Test fun aSendWithNoAnswerFreesTheKeys() {
        val t = page()
        t.press("Do it")
        val minute = (now.toLong() / 60 + 3) * 60
        t.fire("now", Num(minute.toDouble()))
        assertTrue("${t.screen()}", t.has("no answer: sg may have it, look again"))
        t.clock = 20.0
        assertEquals(1, t.press("Do it").runs().size)
    }

    @Test fun nothingWaitingIsSaidOnlyWhenEveryPartWasRead() {
        assertTrue(page(feed(talks = emptyList(), cards = 0)).has("nothing waits on you"))
        val noCards = page(feed(talks = null, sends = null, reminders = null, cards = null, unread = listOf("cards")))
        val lines = noCards.screen()
        assertFalse("$lines", "nothing waits on you" in lines)
        assertTrue("$lines", "cards not readable" in lines && "sg could not read: cards" in lines)
        assertTrue("an unknown count is not zero: $lines", lines.any { it.contains("cards ?") })
        val noTodos = page(feed(talks = emptyList(), todos = null, unread = listOf("todos")))
        assertFalse(noTodos.has("nothing waits on you"))
        assertTrue(noTodos.has("to-dos not readable"))
    }

    @Test fun aTalkWhoseCardsAreNotAListIsLeftOutAndTheRestIsDrawn() {
        val broken = """{"id": "r9", "started": null, "minutes": null, "client": null, "title": "Broken talk", "cards": 3}"""
        val t = page(feed(talks = listOf(broken, talk(quote))))
        t.drawEverything(program.root)
        assertTrue("${t.screen()}", t.has("Printing the menu"))
        assertFalse(t.has("Broken talk"))
    }

    private val brokenTalk = """{"id": "r9", "started": null, "minutes": null, "client": null, "title": "Broken talk", "cards": 3}"""

    @Test fun anyListOfCardsThatCannotBeReadIsSaid() {
        val shapes =
            mapOf(
                "no conversations list" to feed(talks = null),
                "no send cards list" to feed(sends = null),
                "no reminders list" to feed(reminders = null),
                "no send cards list and nothing else" to feed(talks = emptyList(), sends = null),
                "a talk whose cards are not a list" to feed(talks = listOf(brokenTalk, talk(quote))),
                "that talk alone" to feed(talks = listOf(brokenTalk)),
                "a talk with no cards at all" to feed(talks = listOf("""{"id": "r8", "title": "No cards key"}""")),
            )
        for ((what, read) in shapes) {
            val t = page(read)
            assertTrue("$what: ${t.screen()}", t.has("cards not readable"))
            assertFalse("$what: ${t.screen()}", t.has("nothing waits on you"))
        }
        assertTrue("the rest is drawn", page(shapes.getValue("a talk whose cards are not a list")).has("Printing the menu"))
        assertFalse("every list read", page().has("cards not readable"))
        assertFalse("nothing to read", page(feed(talks = emptyList(), cards = 0)).has("cards not readable"))
    }

    @Test fun theKeysWaitAgainWhenTheNotReadableLinePushesThemDown() {
        val t = page()
        t.set("f", feed(sends = null)) // the same card, now below a new line
        assertTrue(t.has("cards not readable"))
        assertTrue(t.press("Do it").runs().isEmpty())
        t.clock = 11.0
        assertEquals(1, t.press("Do it").runs().size)
    }

    @Test fun thePageRunsNoFrameClock() {
        assertFalse(program.animated)
    }

    @Test fun theChainsAlertIsShown() {
        assertTrue(page(feed(alert = "receiver down")).has("receiver down"))
    }

    @Test fun aFeedThatDoesNotAnswerOrCannotBeReadIsNeverAnEmptyPage() {
        val said =
            mapOf(
                """{"ok": false, "code": 404, "out": null}""" to "sg has no omi-manage feed",
                """{"ok": false, "code": 502, "out": null}""" to "sg doesn't answer",
                """{"ok": true, "code": 200, "out": {"generated": 1}}""" to "feed not readable",
            )
        for ((read, line) in said) {
            val t = page(Json.parse(read))
            assertTrue("$read ${t.screen()}", t.has(line))
            assertFalse("$read", t.has("nothing waits on you"))
        }
    }

    @Test fun aStaleFeedSaysItsAge() {
        assertTrue(page(feed(generatedAgo = 600)).has("as of 10m ago"))
    }

    @Test fun toDosPastTheFeedsListAreCounted() {
        assertTrue(page(feed(todos = listOf(bank), todoCount = 4)).has("3 more after these"))
    }

    @Test fun aTalkWithNoTitleKeepsTheCardsOwnFirstLine() {
        val whole = ask("r1:0", "Talk of Mon 14:00\\nAction: Send the quote.")
        val t = page(feed(talks = listOf(talk(whole, title = null))))
        assertTrue("${t.screen()}", t.has("a conversation") && t.has("Talk of Mon 14:00\nAction: Send the quote."))
    }

    @Test fun everythingDraws() {
        val t = page(feed(talks = listOf(talk(quote, answerMail)), sends = listOf(printed), reminders = listOf(water), todos = listOf(bank), alert = "receiver down"))
        t.drawEverything(program.root)
        t.press("Call the bank")
        t.drawEverything(program.root)
    }
}
