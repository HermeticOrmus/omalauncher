package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Needs you tile (31-needs.owl) run on made-up answers of sg's store (ormus-platform apps/needs-you,
 * `GET /needs/api/asks` and `POST /needs/api/asks/<id>/answer`): which card it shows, which keys it offers, what a key
 * sends, and what each reply of the store says on the tile.
 */
class OrmusNeedsTileTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/31-needs.owl").readText())

    /** The store source [f] (http with `status`: {ok, code, out}), the clock, the tile's size in dp, the phone's apps. */
    private inner class Tile(
        f: Value,
        private val height: Int? = 400,
        private val width: Int? = 360,
    ) : Host {
        private val slots = Array<Value>(program.globals.size) { Null }

        /** What the tile asked the launcher to do, as "name args"; a post as "post <url> <body as JSON>". */
        val actions = ArrayList<String>()

        init {
            program.globals.forEachIndexed { i, g -> if (g is Global.State) slots[i] = g.init(Env.root(this)) }
            slots[slot("f")] = f
            slots[slot("now")] = Num(NOW)
            slots[slot("apps")] = Json.parse("""[{"package": "solutions.ormus.logos.debug", "label": "Mercurio"}]""")
        }

        /** Picks a card as the card trigger does (the first list, a card that left, a swipe). */
        fun pin(id: String) {
            slots[slot("pick")] = Str(id)
            // This host runs no `when` triggers: the card trigger would have seen the card too (else a tap is the change).
            slots[slot("cardSeen")] = Str(id)
        }

        /** An answer for card [id] sent at [at] (clock seconds), and the store's [reply] as `post` writes it into `sent` (null: on its way). */
        fun replied(
            id: String,
            reply: String?,
            at: Double = NOW,
        ) {
            slots[slot("sentFor")] = Str(id)
            slots[slot("sentTime")] = Num(at)
            slots[slot("sent")] = if (reply == null) Null else Json.parse(reply)
        }

        fun slot(name: String) = program.globals.indexOfFirst { it.name == name }.also { assertTrue("no global $name", it >= 0) }

        fun let(name: String): Value = read(slot(name))

        override val budget = Budget()

        override fun read(slot: Int): Value = (program.globals[slot] as? Global.Let)?.value?.invoke(Env.root(this)) ?: slots[slot]

        override fun write(
            slot: Int,
            value: Value,
        ) {
            slots[slot] = value
        }

        override fun theme(name: String) = null

        override fun time() = 0.0

        override fun tile(name: String): Value =
            when {
                name == "tileHeight" && height != null -> Num(height.toDouble())
                name == "tileWidth" && width != null -> Num(width.toDouble())
                else -> Null
            }

        override fun act(
            name: String,
            args: List<Value>,
        ) {
            actions += "$name ${args.joinToString()}"
        }

        override fun runInto(
            command: String,
            slot: Int,
        ) {
            actions += "run $command"
        }

        override fun post(
            url: String,
            body: Value,
            headers: Map<String, String>,
            slot: Int?,
            method: String,
            pin: String?,
        ) {
            actions += "post $url ${Json.write(body, 10_000)}"
        }

        /** Runs every element's onTap in the env it renders in, in order; the actions it asked for. */
        fun taps(): List<String> {
            actions.clear()
            visit(program.root, Env.root(this)) { n, env -> n.handlers["onTap"]?.run?.invoke(env, emptyList()) }
            return actions.toList()
        }

        private fun visit(
            nodes: List<WNode>,
            env: Env,
            each: (WNode.Element, Env) -> Unit,
        ) {
            for (n in nodes) {
                when (n) {
                    is WNode.Element -> {
                        each(n, env)
                        visit(n.children, env, each)
                    }
                    is WNode.If -> visit(if (n.cond(env).truthy) n.then else n.orElse, env, each)
                    is WNode.For -> Builtins.iterable(n.list(env)).forEachIndexed { i, v -> visit(n.body, env.child(v, Num(i.toDouble())), each) }
                    is WNode.Lets -> visit(n.children, env.lets(n.values), each)
                    is WNode.Use -> visit(n.body, Env(this, Env.root(this), Array(n.args.size) { i -> { n.args[i](env) } }), each)
                    is WNode.Draw -> {}
                }
            }
        }

        /** Every Text, in order, as the renderer walks it. */
        fun lines(): List<String> = ArrayList<String>().also { walk(program.root, Env.root(this), it) }

        private fun walk(
            nodes: List<WNode>,
            env: Env,
            out: MutableList<String>,
        ) {
            for (n in nodes) {
                when (n) {
                    is WNode.Element -> {
                        if (n.kind == "Text") out += n.props["text"]?.invoke(env)?.let { (it as? Str)?.v ?: "$it" } ?: ""
                        walk(n.children, env, out)
                    }
                    is WNode.If -> walk(if (n.cond(env).truthy) n.then else n.orElse, env, out)
                    is WNode.For -> Builtins.iterable(n.list(env)).forEachIndexed { i, v -> walk(n.body, env.child(v, Num(i.toDouble())), out) }
                    is WNode.Lets -> walk(n.children, env.lets(n.values), out)
                    is WNode.Use -> walk(n.body, Env(this, Env.root(this), Array(n.args.size) { i -> { n.args[i](env) } }), out)
                    is WNode.Draw -> {}
                }
            }
        }
    }

    private companion object {
        /** 2026-11-12 15:00:00 UTC. */
        const val NOW = 1_794_495_600.0
    }

    // Cards as the store's row_out writes them. The store lists the open ones oldest first.
    private fun ask(
        id: String,
        question: String,
        created: String,
        options: List<String> = listOf("tile", "Mercurio"),
        multi: Boolean = false,
        context: String = "",
    ) = """{"id": "$id", "created": "$created", "expires": "2026-11-19T15:00:00+00:00", "host": "sg", "session": "run321",
        "project": "Tools ledger", "question": "$question", "context": "$context",
        "options": [${options.joinToString(",") { """{"label": "$it", "detail": ""}""" }}], "multi": $multi, "state": "open",
        "answer": null, "closed_at": null, "via": null, "pictures": []}"""

    private fun store(vararg asks: String): Value = Json.parse("""{"ok": true, "code": 200, "out": {"asks": [${asks.joinToString(",")}]}}""")

    private val older = ask("a1old", "Ship the old thing?", "2026-11-10T15:00:00+00:00", listOf("yes", "no"))
    private val middle = ask("b2mid", "Which host?", "2026-11-12T12:00:00+00:00", listOf("sg", "Sun", "Mars"))
    private val newest = ask("c3new", "N-53 · a launcher tile, or a widget inside Mercurio?", "2026-11-12T14:50:00+00:00", context = "Measured: a tile can answer.")

    @Test fun anEmptyStoreSaysNobodyWaits() {
        val lines = Tile(store()).lines()
        assertTrue("$lines", "needs you" in lines)
        assertTrue("$lines", "nobody waits on you" in lines)
    }

    @Test fun theNewestCardShowsFirstWithWhereAndHowOld() {
        val t = Tile(store(older, middle, newest))
        val lines = t.lines()
        assertTrue("the count in the headline: $lines", "3 need you" in lines)
        assertTrue("the newest question: $lines", "N-53 · a launcher tile, or a widget inside Mercurio?" in lines)
        assertTrue("its context: $lines", "Measured: a tile can answer." in lines)
        assertTrue("project and host: $lines", "tools ledger · sg" in lines)
        assertTrue("ten minutes old: $lines", "10m" in lines)
        assertTrue("the first of three: $lines", "1 of 3" in lines)
        assertFalse("the oldest is not shown: $lines", "Ship the old thing?" in lines)
    }

    // One tap answers (Ormus, 2026-12-01: "one click multiple choice for needs you cards"). Before, a card the list put in
    // the place of one that left (221 of 236 cards so far were withdrawn by their sessions) showed a "show 1 · 2" key
    // first. Now the card on screen is always the picked one, and what keeps a tap meant for the card that left off the
    // one that came is time: every key waits 0.7 s after another card comes on screen.
    private fun oneTap(vararg asks: String) = TileHost(program, store(*asks), now = NOW, runWhen = true)

    private fun TileHost.posted(word: String) = tap(program.root, word).filter { it.startsWith("post") }

    @Test fun theCardThatTakesThePlaceOfOneThatLeftIsPickedWithItsKeysAndNoShowKey() {
        val t = oneTap(older, newest)
        t.clock = 3.0
        assertEquals("the first list picks the newest", "c3new", t.text("pick"))
        t.set("f", store(older))
        val lines = t.lines(program.root)
        assertEquals("its session withdrew it: the card now shown is picked", "a1old", t.text("pick"))
        assertTrue("its keys show at once: $lines", t.hasKey(program.root, "1 yes") && t.hasKey(program.root, "2 no"))
        assertFalse("no show key: $lines", lines.any { it.startsWith("show ") })
    }

    @Test fun theFirstCardAnswersWithOneTap() {
        val t = oneTap(older, newest)
        t.clock = 0.2
        assertEquals(listOf("""post https://sg.tailb43a3a.ts.net/needs/api/asks/c3new/answer {"choice":["tile"],"via":"launcher"}"""), t.posted("1 tile"))
    }

    @Test fun aKeyOfACardThatCameUnderTheThumbAnswersOnlySevenTenthsOfASecondAfterItCame() {
        val t = oneTap(older, newest)
        t.clock = 10.0
        t.set("f", store(older))
        t.clock = 10.6
        val early = t.tap(program.root, "1 yes")
        assertTrue("0.6 s after it came: the tap was meant for the card that left: $early", early.none { it.startsWith("post") })
        assertTrue("the phone buzzes, so he looks: $early", early.any { it.startsWith("haptic") })
        t.clock = 11.0
        assertTrue("the refused tap started the wait again", t.posted("1 yes").isEmpty())
        t.clock = 11.75
        assertEquals(listOf("""post https://sg.tailb43a3a.ts.net/needs/api/asks/a1old/answer {"choice":["yes"],"via":"launcher"}"""), t.posted("1 yes"))
    }

    // The review of 3b2ff1d4: as two `when` triggers, the stamp could stop for good after a card left. One trigger now picks
    // and stamps; whatever comes, the card it last saw is the card on screen, and every later change still waits.
    @Test fun afterACardLeftEveryLaterCardChangeStillStartsTheWait() {
        val third = ask("e9third", "Third?", "2026-11-12T13:00:00+00:00", listOf("ja", "nee"))
        val t = oneTap(older, third, newest)
        fun seen() = assertEquals("the card it saw is the card on screen", t.text("cardKey"), t.text("cardSeen"))
        t.clock = 10.0
        seen()
        t.set("f", store(older, third))
        seen()
        assertEquals("e9third", t.text("pick"))
        t.clock = 20.0
        t.set("dragX", Num(-100.0))
        t.dragEnd(program.root, 0.0)
        seen()
        assertEquals("a1old", t.text("pick"))
        assertEquals("the swipe stamped the wait", 20.0, (t.let("cardAt") as Num).v, 0.0)
        t.clock = 20.5
        assertTrue(t.posted("1 yes").isEmpty())
    }

    // The second review (5838a2cd): the list reads on while the tile's page is out of sight, so a card that came then had
    // its wait over before he looked again. The wait now starts again each time the tile comes back into view.
    @Test fun aCardThatCameWhileTheTileWasOutOfViewWaitsAfterItComesBack() {
        val t = oneTap(older, newest)
        t.shown = Bool(true)
        t.clock = 10.0
        t.shown = Bool(false)
        t.set("f", store(older))
        t.clock = 100.0
        t.shown = Bool(true)
        t.clock = 100.3
        assertTrue("0.3 s after he came back: meant for the card he saw before", t.posted("1 yes").isEmpty())
        t.clock = 101.1
        assertEquals(1, t.posted("1 yes").size)
    }

    @Test fun aTapRepairsATriggerThatMissedACardChange() {
        // As if the trigger's flow had missed the change: `when` triggers do not run here, and the card it saw is not the
        // one on screen.
        val t = TileHost(program, store(older, newest), now = NOW, runWhen = false)
        t.set("pick", Str("c3new"))
        t.set("cardSeen", Str("gone"))
        t.clock = 10.0
        val first = t.tap(program.root, "1 tile")
        assertTrue("the tap is the change: nothing sent, a buzz: $first", first.none { it.startsWith("post") } && first.any { it.startsWith("haptic") })
        assertEquals("c3new", t.text("cardSeen"))
        t.clock = 10.8
        assertEquals(1, t.posted("1 tile").size)
    }

    @Test fun aCardThatComesIntoAnEmptyFirstListWaitsToo() {
        val t = oneTap()
        t.clock = 5.0
        assertEquals("nobody waits", "", t.text("cardKey"))
        t.clock = 490.0
        t.set("f", store(newest))
        t.clock = 490.3
        assertTrue("0.3 s after it came", t.posted("1 tile").isEmpty())
        t.clock = 491.1
        assertEquals(1, t.posted("1 tile").size)
    }

    @Test fun aBurstOfTapsAfterACardCameNeverAnswersIt() {
        val t = oneTap(older, newest)
        t.clock = 10.0
        t.set("f", store(older))
        for (i in 1..12) {
            t.clock = 10.0 + i * 0.3
            assertTrue("tap $i, 0.3 s after the one before", t.posted("1 yes").isEmpty())
        }
    }

    @Test fun aKeyWaitsSevenTenthsOfASecondAfterASwipeToAnotherCard() {
        val t = oneTap(older, newest)
        t.clock = 5.0
        t.set("dragX", Num(-100.0))
        t.dragEnd(program.root, 0.0)
        assertEquals("a1old", t.text("pick"))
        t.clock = 5.5
        assertTrue("a tap at the end of a flick sends nothing", t.posted("1 yes").isEmpty())
        t.clock = 6.25
        assertEquals(1, t.posted("1 yes").size)
    }

    @Test fun aClockRestartedAfterTheCardCameCountsTheWaitFromTheRestart() {
        val t = oneTap(older, newest)
        t.clock = 30.0
        t.set("f", store(older))
        // The tile is drawn anew: its clock starts again at 0, under the stamp of 30. The card came before the restart,
        // so the wait counts from the restart: never a key dead for good, never one live at once.
        t.clock = 0.1
        assertTrue("0.1 s after the restart", t.posted("1 yes").isEmpty())
        t.clock = 0.9
        assertEquals(1, t.posted("1 yes").size)
    }

    // An answer that went (2xx) is read again by post() itself (WidgetInstance.kt: `if (ok) refresh()`); the card reads
    // the list again for a card closed or gone elsewhere, which post() leaves alone.
    @Test fun aCardClosedOrGoneElsewhereReadsTheListAgainAtOnce() {
        for ((reply, again) in listOf(
            ok to false,
            """{"code": 409, "ok": false, "out": {"error": "this ask is answered"}, "err": ""}""" to true,
            """{"code": 404, "ok": false, "out": {"error": "no such ask"}, "err": ""}""" to true,
            """{"code": 403, "ok": false, "out": {"error": "this device may not answer"}, "err": ""}""" to false,
            """{"code": -1, "ok": false, "out": null, "err": "timeout"}""" to false,
        )) {
            val t = oneTap(older, newest)
            t.clock = 2.0
            assertEquals(1, t.posted("1 tile").size)
            t.actions.clear()
            t.set("sent", Json.parse(reply))
            assertEquals("$reply: ${t.actions}", again, t.actions.any { it.trim() == "refresh" })
        }
    }

    @Test fun theNextCardAfterAnAnswerTakesOneTapOnceItsWaitIsOver() {
        val t = oneTap(older, newest)
        t.clock = 2.0
        assertEquals(1, t.posted("1 tile").size)
        t.set("sent", Json.parse(ok))
        t.clock = 2.4
        t.set("f", store(older))
        assertTrue("answered, in the headline: ${t.lines(program.root)}", "answered" in t.lines(program.root))
        t.clock = 2.8
        assertTrue("0.4 s after the next card came", t.posted("1 yes").isEmpty())
        t.clock = 3.6
        assertEquals(listOf("""post https://sg.tailb43a3a.ts.net/needs/api/asks/a1old/answer {"choice":["yes"],"via":"launcher"}"""), t.posted("1 yes"))
    }

    @Test fun aPickedCardHasOneNumberedKeyPerOptionAndAKeySendsItsLabelViaLauncher() {
        val t = Tile(store(older, newest))
        t.pin("c3new")
        val lines = t.lines()
        assertTrue("$lines", "1 tile" in lines && "2 Mercurio" in lines)
        val posts = t.taps().filter { it.startsWith("post") }
        // taps() presses every key in order: the first one sends, and the second waits while the first is on its way.
        assertEquals(
            listOf("""post https://sg.tailb43a3a.ts.net/needs/api/asks/c3new/answer {"choice":["tile"],"via":"launcher"}"""),
            posts,
        )
        assertTrue("the key shows it is on its way: ${t.lines()}", "…" in t.lines())
    }

    @Test fun threeOptionsWithLongLabelsStack() {
        val long = ask("d4long", "Pick one", "2026-11-12T14:00:00+00:00", listOf("the first rather long option", "the second one", "a third"))
        val t = Tile(store(long))
        t.pin("d4long")
        assertFalse("the keys stack", t.let("side").truthy)
        assertTrue("${t.lines()}", "1 the first rather long option" in t.lines())
    }

    @Test fun severalPicksOrMoreThanFourOptionsOpenTheCardsPage() {
        val multi = ask("e5multi", "Which ones?", "2026-11-12T14:00:00+00:00", listOf("a", "b"), multi = true)
        val many = ask("f6many", "Which of five?", "2026-11-12T14:10:00+00:00", listOf("a", "b", "c", "d", "e"))
        for ((card, id) in listOf(multi to "e5multi", many to "f6many")) {
            val t = Tile(store(card))
            t.pin(id)
            val lines = t.lines()
            assertTrue("$id: $lines", "answer on the cards page" in lines)
            assertFalse("$id: no answer keys: $lines", lines.any { Regex("^[1-9] (?!need you)").containsMatchIn(it) })
            val taps = t.taps()
            assertTrue("$id: $taps", "url https://sg.tailb43a3a.ts.net/needs/" in taps)
            assertTrue("$id: $taps", taps.none { it.startsWith("post") })
        }
    }

    @Test fun aTapOnTheCardOpensMercurio() {
        val t = Tile(store(newest))
        assertTrue("${t.taps()}", "androidApp solutions.ormus.logos.debug" in t.taps())
    }

    @Test fun eachReplyOfTheStoreSaysWhatHappened() {
        val cases =
            mapOf(
                """{"code": 409, "ok": false, "out": {"error": "this ask is answered"}, "err": ""}""" to "already closed",
                """{"code": 403, "ok": false, "out": {"error": "this device may not answer"}, "err": ""}""" to "this phone may not answer",
                """{"code": -1, "ok": false, "out": null, "err": "timeout"}""" to "sg did not answer",
                """{"code": 400, "ok": false, "out": {"error": "via is not allowed here"}, "err": ""}""" to "refused: via is not allowed here",
            )
        for ((reply, line) in cases) {
            val t = Tile(store(newest))
            t.pin("c3new")
            t.replied("c3new", reply)
            val lines = t.lines()
            assertTrue("$reply: $lines", line in lines)
            assertTrue("the keys are live again after a reply: $lines", "1 tile" in lines)
        }
    }

    @Test fun anAnsweredCardThatLeftTheListSaysAnsweredInTheHeadline() {
        val t = Tile(store(older))
        t.replied("c3new", """{"code": 200, "ok": true, "out": {"id": "c3new", "state": "answered", "via": "launcher"}, "err": ""}""")
        val lines = t.lines()
        assertTrue("$lines", "answered" in lines)
        assertTrue("the next card shows with its keys: $lines", "Ship the old thing?" in lines && "1 yes" in lines)
        assertFalse("and no show key: $lines", lines.any { it.startsWith("show ") })
    }

    @Test fun aStoreThatRefusesOrDoesNotAnswerSaysSoAndShowsNoCard() {
        val refused = Tile(Json.parse("""{"ok": false, "code": 403, "out": {"error": "this device may not answer"}}""")).lines()
        assertTrue("$refused", "this phone may not read the cards" in refused)
        assertFalse("$refused", "nobody waits on you" in refused)
        val down = Tile(Json.parse("""{"ok": false, "code": -1, "out": null}""")).lines()
        assertTrue("$down", "sg doesn't answer" in down)
        assertFalse("$down", "nobody waits on you" in down)
    }

    private val ok = """{"code": 200, "ok": true, "out": {"id": "c3new", "state": "answered", "via": "launcher"}, "err": ""}"""

    @Test fun anAnsweredCardStillListedOffersNoKeys() {
        val t = Tile(store(older, newest))
        t.pin("c3new")
        t.replied("c3new", ok)
        val lines = t.lines()
        assertTrue("$lines", "answered" in lines)
        assertFalse("no key after the store said answered: $lines", "1 tile" in lines || "2 Mercurio" in lines)
        assertTrue("${t.taps()}", t.taps().none { it.startsWith("post") })
    }

    @Test fun theHeadlineForgetsAReplyAfterTwoMinutes() {
        val t = Tile(store(older))
        t.replied("c3new", ok, at = NOW - 300)
        assertFalse("${t.lines()}", "answered" in t.lines())
    }

    @Test fun aStoreThatDoesNotAnswerWinsOverARecentReply() {
        val t = Tile(Json.parse("""{"ok": false, "code": -1, "out": null}"""))
        t.replied("c3new", ok)
        val lines = t.lines()
        assertTrue("$lines", "sg doesn't answer" in lines)
        assertFalse("$lines", "answered" in lines)
    }

    @Test fun aReplyForACardSwipedAwayShowsInTheHeadline() {
        val t = Tile(store(older, newest))
        t.pin("a1old")
        t.replied("c3new", """{"code": 409, "ok": false, "out": {"error": "this ask is answered"}, "err": ""}""")
        val lines = t.lines()
        assertTrue("$lines", "Ship the old thing?" in lines)
        assertTrue("$lines", "already closed" in lines)
    }

    @Test fun anAnswerWithNoReplyForTwoMinutesFreesTheKeys() {
        val t = Tile(store(newest))
        t.pin("c3new")
        t.replied("c3new", null)
        assertTrue("on its way: ${t.lines()}", "…" in t.lines())
        t.replied("c3new", null, at = NOW - 300)
        assertTrue("the keys come back: ${t.lines()}", "1 tile" in t.lines())
    }

    // The speak row (Ormus, 2026-11-30: "add another option for all cards where I can speak into it"): the one exception to
    // "Mercurio answers agents" (2026-11-26) is this: a Needs you card takes his spoken text, shown whole, sent only by his
    // tap on send, as {text, via: "launcher"} to the answer URL the option keys use (the store takes a text answer).
    private val mic = "🎤 speak"
    private val stop = "⏹ stop"
    private val answerUrl = "https://sg.tailb43a3a.ts.net/needs/api/asks/c3new/answer"

    private fun speakTile(vararg asks: String) = TileHost(program, store(*asks), now = NOW, runWhen = true).also { it.set("pick", Str("c3new")) }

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

    private fun posts(t: TileHost) = t.actions.filter { it.startsWith("post") }

    @Test fun theCardOnScreenOffersTheSpeakKeyAndOneThatCameUnderTheThumbWaitsItsSevenTenths() {
        assertTrue("${speakTile(newest).lines(program.root)}", speakTile(newest).hasKey(program.root, mic))
        val came = TileHost(program, store(older, newest), now = NOW, runWhen = true)
        came.clock = 4.0
        came.set("f", store(older))
        assertTrue("the card the list put in the place of one that left is picked, with its speak key: ${came.lines(program.root)}", came.hasKey(program.root, mic) && came.text("pick") == "a1old")
        came.clock = 4.5
        assertTrue("its mic waits 0.7 s after it came", came.tap(program.root, mic).isEmpty())
        came.clock = 4.8
        assertEquals(listOf("speech start"), came.tap(program.root, mic))
        val multi = ask("e5multi", "Which ones?", "2026-11-12T14:00:00+00:00", listOf("a", "b"), multi = true)
        val m = TileHost(program, store(multi), now = NOW, runWhen = true).also { it.set("pick", Str("e5multi")) }
        assertTrue("a card with no keys takes a spoken answer too: ${m.lines(program.root)}", m.hasKey(program.root, mic))
    }

    @Test fun theSpeakKeyIsMercuriosVoiceKeyNodeNotATextKey() {
        val t = speakTile(newest)
        assertEquals(1, t.voiceKeys(program.root))
        val key = LayoutModel(t, program).hits(324).single { it.label == mic }
        assertEquals("48 dp wide, 46 tall: $key", 48.0, key.x1 - key.x0, 0.01)
        assertEquals(46.0, key.y1 - key.y0, 0.01)
        assertEquals("one on a card that came in under the thumb, as on any card on screen", 1, TileHost(program, store(older, newest), now = NOW, runWhen = true).also { it.set("pick", Str("gone")) }.voiceKeys(program.root))
    }

    @Test fun aFailedTakeIsOneRedLineWithDismissThatClearsItAndCancels() {
        val t = speakTile(newest)
        t.tap(program.root, mic)
        t.hear("voice", error = "sg doesn't answer")
        assertTrue("${t.lines(program.root)}", "sg doesn't answer" in t.lines(program.root) && t.hasKey(program.root, "dismiss"))
        assertEquals(listOf("speech cancel"), t.tap(program.root, "dismiss"))
        assertEquals("", t.text("voiceFor"))
    }

    @Test fun theMicKeyStartsAndStopsTheDictationAndTheLiveTextShowsMuted() {
        val t = speakTile(newest)
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
        t.hear("voice", listening = true, text = "ship the til")
        val lines = t.lines(program.root)
        assertTrue("$lines", stop in lines && mic !in lines && "ship the til" in lines)
        assertEquals(t.colorOfText(program.root, "10m"), t.colorOfText(program.root, "ship the til"))
        t.clock = 5.0
        assertEquals(listOf("speech stop"), t.tap(program.root, stop))
    }

    @Test fun theWholeFinalTextShowsJoinedAndTrimmedAndNothingIsPostedUntilSend() {
        val t = speakTile(newest)
        speakTo(t, "\n  use the tile \n\n for now  ")
        val lines = t.lines(program.root)
        assertTrue("$lines", "use the tile for now" in lines && t.hasKey(program.root, "send") && t.hasKey(program.root, "cancel"))
        assertTrue("${t.actions}", posts(t).isEmpty())
    }

    @Test fun sendPostsTheTextWithViaLauncherToTheAnswerUrlOnceAndShowsBusy() {
        val t = speakTile(newest)
        speakTo(t, "use the tile\nfor now")
        t.clock = 6.0
        val sent = t.tap(program.root, "send")
        assertEquals(listOf("""post $answerUrl {"text":"use the tile for now","via":"launcher"}"""), posts(t))
        assertEquals("c3new", t.text("sentFor"))
        assertTrue("busy: ${t.lines(program.root)}", "…" in t.lines(program.root))
        assertTrue("one at a time: ${t.tap(program.root, "…")}", t.tap(program.root, "…").none { it.startsWith("post") })
        assertTrue("and no option key goes meanwhile: $sent", t.tap(program.root, "…").none { it.startsWith("post") })
    }

    @Test fun aSendKeyTappedWithinSevenTenthsOfASecondOfTheStopTapDoesNothing() {
        val t = speakTile(newest)
        speakTo(t, "use the tile", stopAt = 5.0)
        t.clock = 5.4
        assertTrue("0.4 s", posts(t).isEmpty() && t.tap(program.root, "send").none { it.startsWith("post") })
        t.clock = 5.8
        assertEquals(1, t.tap(program.root, "send").count { it.startsWith("post") })
    }

    @Test fun theSendKeyNeverMeetsTheStopKeyAndNothingAboveTheSpeakRowMoves() {
        val idle = speakTile(newest)
        val idleHits = LayoutModel(idle, program).hits(324)
        val listening = speakTile(newest)
        listening.tap(program.root, mic)
        listening.hear("voice", listening = true, text = "a long live text ".repeat(6))
        val listeningHits = LayoutModel(listening, program).hits(324)
        val shown = speakTile(newest)
        speakTo(shown, "use the tile for now, and say why ".repeat(6))
        val shownHits = LayoutModel(shown, program).hits(324)
        shown.clock = 6.0
        shown.tap(program.root, "send")
        val sendingHits = LayoutModel(shown, program).hits(324)
        shown.set("sent", Json.parse("""{"code": 400, "ok": false, "out": {"error": "no"}, "err": ""}"""))
        val toldHits = LayoutModel(shown, program).hits(324)
        // The speak row's mic key is the one that reads speak or stop; every key above it is the card's own.
        fun micOf(h: List<LayoutModel.Hit>) = h.single { it.label == mic || it.label == stop }
        fun above(h: List<LayoutModel.Hit>) = h.filter { it.y1 <= micOf(h).y0 }.map { it.copy(label = "") }
        assertEquals(2, above(idleHits).size)
        for ((name, hits) in mapOf("listening" to listeningHits, "text shown" to shownHits, "sending" to sendingHits, "the answer back" to toldHits)) {
            assertEquals("$name: keys above moved", above(idleHits), above(hits))
            assertEquals("$name: the mic key moved", micOf(idleHits).copy(label = ""), micOf(hits).copy(label = ""))
        }
        val stopKey = micOf(listeningHits)
        val send = shownHits.single { it.label == "send" }
        assertFalse("$stopKey $send", stopKey.meets(send) || stopKey.meets(shownHits.single { it.label == "cancel" }))
        assertTrue("the text is between", send.y0 >= stopKey.y1 + 8)
        assertEquals("the send key stays while he reads how it went", send, toldHits.single { it.label == "send" })
    }

    @Test fun aDictationBelongsToItsCardAndAnotherCardOnScreenDropsTheTextAndCancelsIt() {
        for (leave in listOf("pick", "swipe", "feed")) {
            val t = speakTile(older, newest)
            speakTo(t, "use the tile")
            assertEquals("c3new", t.text("voiceFor"))
            t.actions.clear()
            when (leave) {
                "pick" -> t.set("pick", Str("a1old"))
                "swipe" -> { t.drag(program.root, -100.0); t.dragEnd(program.root, vx = 0.0) }
                else -> t.set("f", store(older))
            }
            val lines = t.lines(program.root)
            assertFalse("$leave: $lines", "use the tile" in lines || t.hasKey(program.root, "send"))
            assertTrue("$leave: ${t.actions}", "speech cancel" in t.actions)
            assertEquals("", t.text("voiceFor"))
        }
        val t = speakTile(older, newest)
        t.tap(program.root, mic)
        t.hear("voice", listening = true)
        t.set("pick", Str("a1old"))
        t.dictated("voice", "late words")
        assertFalse("a final text for a card that left shows nowhere: ${t.lines(program.root)}", "late words" in t.lines(program.root))
        t.set("pick", Str("c3new"))
        assertFalse("not even when the card comes back", t.hasKey(program.root, "send"))
        assertTrue(posts(t).isEmpty())
    }

    @Test fun aSendDrawnForOneCardNeverGoesForAnotherOneAFeedReadPutInItsPlace() {
        val t = speakTile(older, newest)
        speakTo(t, "use the tile")
        t.clock = 6.0
        val send = t.drawnNow(program.root, "send")
        t.set("f", store(older))
        send()
        assertTrue("${t.actions}", posts(t).isEmpty())
    }

    @Test fun aTextOverFourThousandCharactersIsShownWithTheReasonAndHasNoSendKey() {
        val t = speakTile(newest)
        speakTo(t, "a".repeat(4001))
        assertTrue("${t.lines(program.root).map { it.take(40) }}", "this text cannot be sent: say it again" in t.lines(program.root))
        assertFalse(t.hasKey(program.root, "send"))
        assertTrue(t.hasKey(program.root, "cancel"))
        val edge = speakTile(newest)
        speakTo(edge, "a".repeat(4000))
        assertTrue(edge.hasKey(program.root, "send"))
        val empty = speakTile(newest)
        speakTo(empty, "  \n ")
        assertFalse(empty.hasKey(program.root, "send"))
    }

    @Test fun theStoresAnswerSaysHowItWentOnTheCardAndAnAnsweredCardDropsTheWords() {
        val t = speakTile(older, newest)
        speakTo(t, "use the tile")
        t.clock = 6.0
        t.tap(program.root, "send")
        t.set("sent", Json.parse("""{"code": 409, "ok": false, "out": {"error": "this ask is answered"}, "err": ""}"""))
        val lines = t.lines(program.root)
        assertTrue("one line, on the card: $lines", "already closed" in lines)
        assertTrue("his words stay and the send key is live again: $lines", "use the tile" in lines && t.hasKey(program.root, "send"))
        // He sends again (each tap writes null first, as on the phone), and this time the store takes it.
        t.clock = 7.0
        assertEquals(1, t.tap(program.root, "send").count { it.startsWith("post") })
        t.set("sent", Json.parse(ok))
        assertTrue("answered: ${t.lines(program.root)}", "answered" in t.lines(program.root))
        assertFalse("the words and the row are gone: ${t.lines(program.root)}", "use the tile" in t.lines(program.root) || t.hasKey(program.root, "send") || t.hasKey(program.root, mic))
        assertEquals("", t.text("spoken"))
    }

    /** A card answered by an option key while the mic is on loses its speak key: the take ends with it. */
    @Test fun anOptionAnsweredWhileItListensEndsTheTakeAsTheCardIsAnswered() {
        val t = speakTile(newest)
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        assertEquals(1, t.tap(program.root, "1 tile").count { it.startsWith("post") })
        t.actions.clear()
        t.set("sent", Json.parse(ok))
        assertTrue("the mic goes off with the card's keys: ${t.actions}", "speech cancel" in t.actions)
        assertEquals("", t.text("voiceFor"))
        val u = speakTile(newest)
        u.tap(program.root, mic)
        u.hear("voice", listening = true, text = "so far")
        u.tap(program.root, "1 tile")
        u.actions.clear()
        u.set("sent", Json.parse("""{"code": 409, "ok": false, "out": {"error": "this ask is answered"}, "err": ""}"""))
        assertFalse("an answer that did not go keeps the take: ${u.actions}", "speech cancel" in u.actions)
        assertEquals("c3new", u.text("voiceFor"))
    }

    /** The layout model gives a key the height it measured: bounded or not, the option keys are as tall (a rounding slip once made them 0 lines). */
    @Test fun aBoundedTileGivesTheKeysTheirFullHeight() {
        val t = speakTile(newest)
        val free = LayoutModel(t, program).hits(324).single { it.label == "1 tile" }
        val bounded = LayoutModel(t, program).hits(324, 600.0).single { it.label == "1 tile" }
        assertEquals(free, bounded)
    }

    /**
     * On its default 6x4 (254 dp) and its smallest 4x3 (about 190 dp) the card scrolls, as the decisions card does: a take is
     * never cut, and its send key is whole under it, never a strip under a clipped text (the review of b2c6abb1).
     */
    @Test fun onASmallTileTheCardScrollsSoTheTakeIsWholeAndItsSendKeyWhole() {
        val long = "use the tile, and keep Mercurio for the rest ".repeat(3).trim()
        for ((width, height) in listOf(324 to 254.0, 216 to 190.0)) {
            for (q in listOf(newest, older)) {
                val id = if (q == newest) "c3new" else "a1old"
                val t = TileHost(program, store(q), now = NOW, runWhen = true).also { it.set("pick", Str(id)) }
                speakTo(t, long)
                val model = LayoutModel(t, program)
                val hits = model.hits(width, height)
                assertFalse("$width x $height, $id: the take is cut: ${model.cuts}", long in model.cuts)
                val send = hits.single { it.label == "send" }
                assertTrue("$width x $height, $id: the send key is whole: $send", send.y1 - send.y0 >= 40)
            }
        }
    }

    @Test fun aSendTapWithinSevenTenthsOfASecondOfTheTextShowingDoesNothing() {
        val t = speakTile(newest)
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        t.clock = 5.0
        t.tap(program.root, stop)
        t.hear("voice", busy = true)
        t.clock = 9.0
        t.dictated("voice", "use the tile")
        t.clock = 9.3
        t.tap(program.root, "send")
        assertTrue("0.3 s after the text showed: ${t.actions}", posts(t).isEmpty())
        t.clock = 9.8
        t.tap(program.root, "send")
        assertEquals(1, posts(t).size)
    }

    @Test fun aMicTappedWithinSevenTenthsOfASecondOfAnotherCardShowingStartsNothing() {
        val t = speakTile(older, newest)
        t.clock = 10.0
        t.set("pick", Str("a1old"))
        t.clock = 10.3
        assertTrue("${t.actions}", t.tap(program.root, mic).none { it.startsWith("speech") })
        t.clock = 10.8
        assertEquals(listOf("speech start"), t.tap(program.root, mic))
    }

    @Test fun aLateGoodAnswerForAnotherCardLeavesATakeOnThisOneAlone() {
        val t = speakTile(older, newest)
        t.set("sentFor", Str("a1old"))
        t.clock = 3.0
        t.tap(program.root, mic)
        t.hear("voice", listening = true, text = "so far")
        t.actions.clear()
        t.set("sent", Json.parse("""{"code": 200, "ok": true, "out": {"id": "a1old", "state": "answered", "via": "launcher"}, "err": ""}"""))
        assertFalse("${t.actions}", "speech cancel" in t.actions)
        assertEquals("c3new", t.text("voiceFor"))
    }

    /** Whatever changes the card while a take is shown (a list read, an option's answer) makes the send key wait 0.7 s. */
    @Test fun aListReadOrAnOptionsAnswerMakesTheTakesSendKeyWait() {
        for (what in listOf("read", "refused")) {
            val t = speakTile(newest)
            speakTo(t, "use the tile")
            t.clock = 20.0
            if (what == "read") {
                t.fire("f", store(newest.replace("Measured: a tile can answer.", "Measured: a tile can answer, and a longer context now.")))
            } else {
                t.tap(program.root, "1 tile")
                t.set("sent", Json.parse("""{"code": 409, "ok": false, "out": {"error": "this ask is answered"}, "err": ""}"""))
            }
            t.actions.clear()
            t.clock = 20.3
            t.tap(program.root, "send")
            assertTrue("$what: 0.3 s after: ${t.actions}", posts(t).isEmpty())
            t.clock = 20.8
            t.tap(program.root, "send")
            assertEquals(what, 1, posts(t).size)
        }
    }

    /**
     * The engine runs `on sent` only when `sent` goes from one answer to a different one: never for the first answer after
     * the launcher starts (`sent` starts null), nor for an answer equal to the last one. Each answer must still make the
     * take's send key wait (the review of 0c44bfac). `set` writes the answer as the engine does, with no `on` handler run.
     */
    @Test fun theFirstAnswerAndAnEqualOneMakeTheTakesSendKeyWaitAsTheEngineRunsThem() {
        val failed = Json.parse("""{"code": -1, "ok": false, "out": null, "err": "timeout"}""")
        val t = speakTile(newest)
        speakTo(t, "use the tile")
        for ((n, at) in listOf(1 to 20.0, 2 to 40.0)) {
            t.clock = at - 1
            t.tap(program.root, "1 tile")
            t.clock = at
            t.set("sent", failed)
            assertTrue("answer $n: ${t.lines(program.root)}", "sg did not answer" in t.lines(program.root))
            t.actions.clear()
            t.clock = at + 0.3
            t.tap(program.root, "send")
            assertTrue("answer $n, 0.3 s after: ${t.actions}", posts(t).isEmpty())
        }
        t.clock = 40.8
        t.tap(program.root, "send")
        assertEquals(1, posts(t).size)
    }

    /** A clock tick that changes nothing on the card leaves the send key live: no silent dead time each minute. */
    @Test fun aClockTickThatChangesNothingLeavesTheSendKeyLive() {
        val t = speakTile(newest)
        speakTo(t, "use the tile")
        t.clock = 20.0
        t.fire("now", Num(NOW + 60))
        t.clock = 20.3
        t.tap(program.root, "send")
        assertEquals(1, posts(t).size)
    }

    @Test fun afterAClockRestartTheFirstSendTapWorksOnceSevenTenthsOfASecondHavePassed() {
        for ((at, goes) in listOf(0.3 to 0, 3.0 to 1)) {
            val t = speakTile(newest)
            speakTo(t, "use the tile", stopAt = 500.0)
            t.clock = at
            t.tap(program.root, "send")
            assertEquals("$at s after a restart: ${t.actions}", goes, posts(t).size)
        }
    }

    @Test fun afterAClockRestartTheMicWorksOnTheFirstTapOnceSevenTenthsOfASecondHavePassed() {
        for ((at, starts) in listOf(0.3 to false, 3.0 to true)) {
            val t = speakTile(older, newest)
            t.clock = 500.0
            t.set("pick", Str("a1old"))
            t.clock = at
            assertEquals("$at s after a restart: ${t.actions}", starts, t.tap(program.root, mic).any { it.startsWith("speech start") })
        }
    }

    @Test fun aMicWithNothingToListenWithOrAnAnswerInFlightStartsNothing() {
        val off = speakTile(newest)
        off.hear("voice", available = false)
        assertTrue("no mic" in off.lines(program.root) && off.tap(program.root, "no mic").none { it.startsWith("speech") })
        val t = speakTile(newest)
        t.tap(program.root, "1 tile")
        assertTrue("an option is on its way: the mic waits: ${t.actions}", t.tap(program.root, mic).none { it.startsWith("speech") })
        val u = speakTile(newest)
        speakTo(u, "use the tile")
        u.hear("voice")
        u.clock = 5.3
        assertTrue("a double tap on stop must not start a new take", u.tap(program.root, mic).none { it.startsWith("speech") })
    }

    @Test fun noDrawingOfTheSpeakRowReadsTime() {
        for (name in listOf("idle", "listening", "text", "sending")) {
            val t = speakTile(newest)
            when (name) {
                "listening" -> { t.tap(program.root, mic); t.hear("voice", listening = true, text = "so") }
                "text" -> speakTo(t, "use the tile")
                "sending" -> { speakTo(t, "use the tile"); t.clock = 6.0; t.tap(program.root, "send") }
            }
            t.timeReads = 0
            t.drawEverything(program.root)
            t.lines(program.root)
            assertEquals("$name: drawing read time", 0, t.timeReads)
        }
    }
}
