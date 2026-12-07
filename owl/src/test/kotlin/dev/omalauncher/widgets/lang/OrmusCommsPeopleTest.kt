package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The comms tile's people view (12-comms.owl): sg groups the chats of the last week by person (ormus-feeds, the
 * sessions feed's `people`), and the screen shows them by person on his switch. Ormus, 2026-12-07, slice 1 of the
 * Voyager study: "the people view".
 */
class OrmusCommsPeopleTest {
    private fun program(file: String = "12-comms.owl") = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/$file").readText())

    private fun row(
        name: String,
        k: String,
        text: String,
        waiting: Boolean,
        url: String,
        group: Boolean = false,
    ) = """{"name": "$name", "group": $group, "waiting": $waiting, "mine": ${!waiting}, "age_min": 12, "text": "$text",
        "open": {"url": "$url"}, "k": "$k"}"""

    private val ana1 = row("Anita", "aaaaaaaaaaaa", "can you look?", true, "https://wa.me/5550002")
    private val ana2 = row("Ana work", "bbbbbbbbbbbb", "see you", false, "https://wa.me/5550003")
    private val ben = row("Ben", "cccccccccccc", "thanks", false, "https://wa.me/5550004")

    // A waiting group of a project and a waiting chat with no project: neither is anyone's in `people`.
    private val team = row("Team", "dddddddddddd", "who goes?", true, "https://chat.example/team", group = true)
    private val zed = row("Zed", "eeeeeeeeeeee", "ping", true, "https://wa.me/5550005")

    private val people = """, "people": [
        {"name": "Ana Ruiz", "k": "111111111111", "waiting": true, "age_min": 12, "chats": [$ana1, $ana2]},
        {"name": "Ben", "k": "222222222222", "waiting": false, "age_min": 12, "chats": [$ben]}]"""

    private fun feed(
        people: String,
        chats: String = "$ana1, $ben",
        unsorted: String = "[]",
        errors: String = "{}",
        viewErrors: String = "{}",
    ) = Json.parse(
        """{"ok": true, "code": 200, "out": {"generated": 1794166000, "machines": {"sg": "ok"}, "errors": $errors,
            "view_errors": $viewErrors, "needs": 0,
            "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1, "unsorted": $unsorted,
            "links": {}, "hosts": {}, "game": {"today": 0, "into": 0, "need": 3, "level": 1, "streak": 0}, "moves": [],
            "boards": [{"name": "raven", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1,
              "projects": [{"name": "PORTALS", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "top": [],
                "chats": [$chats]}]}]$people}}""",
    )

    @Test fun theSwitchShowsTheChatsByPersonAndBackByProject() {
        val program = program()
        val t = TileHost(program, feed(people))
        val screen = program.screen!!
        assertTrue("a key for each view", t.hasKey(screen, "by project") && t.hasKey(screen, "by person"))
        val byProject = t.lines(screen)
        assertTrue("by project first, as before: $byProject", "PORTALS" in byProject && "RAVEN" in byProject)
        assertFalse("no person's name yet: $byProject", "Ana Ruiz" in byProject)

        t.tap(screen, "by person")
        val byPerson = t.lines(screen)
        assertTrue("each person by the name sg gives: $byPerson", "Ana Ruiz" in byPerson && "Ben" in byPerson)
        assertTrue("with their chats under them: $byPerson", "Anita: can you look?" in byPerson && "Ana work: see you" in byPerson)
        assertTrue("and how many: $byPerson", "2 chats" in byPerson && "1 chat" in byPerson)
        assertFalse("the boards step aside: $byPerson", "PORTALS" in byPerson || "RAVEN" in byPerson)

        t.tap(screen, "by project")
        val again = t.lines(screen)
        assertTrue("back by project: $again", "PORTALS" in again && !("Ana Ruiz" in again))
    }

    @Test fun thePeopleShowInTheOrderSgSendsThem() {
        val reversed = """, "people": [
            {"name": "Ben", "k": "222222222222", "waiting": false, "age_min": 12, "chats": [$ben]},
            {"name": "Ana Ruiz", "k": "111111111111", "waiting": true, "age_min": 12, "chats": [$ana1, $ana2]}]"""
        for ((list, first) in listOf(people to "Ana Ruiz", reversed to "Ben")) {
            val program = program()
            val t = TileHost(program, feed(list))
            t.set("byPerson", Bool(true))
            val lines = t.lines(program.screen!!)
            val other = if (first == "Ben") "Ana Ruiz" else "Ben"
            assertTrue("the tile sorts nothing: sg's order holds: $lines", lines.indexOf(first) in 0 until lines.indexOf(other))
        }
    }

    @Test fun aChatOfAPersonOpensInWhatsAppLikeAProjectsChat() {
        val program = program()
        val t = TileHost(program, feed(people))
        val screen = program.screen!!
        t.tap(screen, "by person")
        val opened = t.tap(screen, "you Ana work: see you  12m")
        assertTrue("the row opens its own chat: $opened", opened.any { it.startsWith("androidIntent") && it.contains("com.whatsapp") && it.contains("wa.me/5550003") })
    }

    @Test fun byPersonAWaitingChatThatIsNoOnesStillShowsAndTheNoProjectListStepsAside() {
        val program = program()
        val t = TileHost(program, feed(people, chats = "$ana1, $ben, $team", unsorted = "[$zed]"))
        val screen = program.screen!!
        val byProject = t.lines(screen)
        assertTrue("by project the no-project list shows: $byProject", "WAITS ON YOU, NO PROJECT" in byProject)
        assertFalse("and no no-person list: $byProject", "WAITS ON YOU, NO PERSON" in byProject)
        t.tap(screen, "by person")
        val byPerson = t.lines(screen)
        assertFalse("by person the no-project list steps aside: $byPerson", "WAITS ON YOU, NO PROJECT" in byPerson)
        val label = byPerson.indexOf("WAITS ON YOU, NO PERSON")
        assertTrue("a waiting chat that is no one's still shows: $byPerson", label >= 0 && "Zed: ping" in byPerson.drop(label))
        val teamAt = byPerson.indexOf("Team: who goes?")
        assertTrue("a waiting group of a project too, with its project beside it: $byPerson", teamAt > label && byPerson[teamAt + 1] == "portals")
        assertFalse("a person's own waiting chat is not shown twice: $byPerson", "Anita: can you look?" in byPerson.drop(label))
    }

    @Test fun aQuietChatThatIsNoOnesIsNotListedByPerson() {
        val quiet = row("Old group", "ffffffffffff", "done", false, "https://chat.example/old", group = true)
        val program = program()
        val t = TileHost(program, feed(people, chats = "$ana1, $ben, $quiet"))
        t.set("byPerson", Bool(true))
        val lines = t.lines(program.screen!!)
        assertFalse("only chats that wait on him are listed with no person: $lines", lines.any { it.startsWith("Old group") })
        assertFalse("and with none waiting there is no such list: $lines", "WAITS ON YOU, NO PERSON" in lines)
    }

    @Test fun withNoPeopleInTheFeedThereIsNoSwitchAndTheBoardsShow() {
        for (none in listOf("", """, "people": []""")) {
            val program = program()
            val t = TileHost(program, feed(none))
            val screen = program.screen!!
            assertFalse("no switch: $none", t.hasKey(screen, "by person"))
            t.set("byPerson", Bool(true))
            assertTrue("a switch left on by person shows the boards when sg sends no people", "PORTALS" in t.lines(screen))
        }
    }

    @Test fun aBoardsCommsTileHasNoPeopleView() {
        val program = program("13-comms-raven.owl")
        val t = TileHost(program, feed(people))
        val screen = program.screen!!
        assertFalse("one person's chats can sit under many boards: the board's tile keeps to its board", t.hasKey(screen, "by person"))
        t.set("byPerson", Bool(true))
        val lines = t.lines(screen)
        assertTrue("its projects show: $lines", "PORTALS" in lines)
        assertFalse(lines.toString(), "Ana Ruiz" in lines)
    }

    @Test fun aBrokenPeopleFileIsSaidOnlyByTheTileOfEveryBoard() {
        val viewErrors = """{"people": "people file not readable"}"""
        val main = program()
        val t = TileHost(main, feed(people, viewErrors = viewErrors))
        assertTrue("the tile of every board says it: ${t.lines(main.root)}", "people unreadable" in t.lines(main.root))
        assertTrue("and its screen gives the reason: ${t.lines(main.screen!!)}", "people: people file not readable" in t.lines(main.screen!!))
        for (file in listOf("13-comms-raven.owl", "10-sessions.owl", "11-board-raven.owl")) {
            val other = program(file)
            val host = TileHost(other, feed(people, viewErrors = viewErrors))
            val lines = host.lines(other.root) + host.lines(other.screen!!)
            assertFalse("$file has no people view to break: $lines", lines.any { "people" in it && ("unreadable" in it || "not readable" in it) })
        }
        for (file in listOf("12-comms.owl", "13-comms-raven.owl")) {
            val p = program(file)
            val host = TileHost(p, feed(people, errors = """{"whatsapp": "no answer"}""", viewErrors = viewErrors))
            assertTrue("$file: its own errors still show: ${host.lines(p.root)}", host.lines(p.root).any { it.startsWith("whatsapp") })
            assertTrue("$file: with their reason on the screen: ${host.lines(p.screen!!)}", "whatsapp: no answer" in host.lines(p.screen!!))
        }
    }

    @Test fun aKeyInBothListsIsSaidOnceWithSgsOwnReason() {
        val main = program()
        val t = TileHost(main, feed(people, errors = """{"people": "no answer"}""", viewErrors = """{"people": "people file not readable"}"""))
        val screen = t.lines(main.screen!!)
        assertEquals("one line for the key: $screen", 1, screen.count { it.startsWith("people: ") })
        assertTrue(screen.toString(), "people: no answer" in screen)
    }

    @Test fun theTileItselfIsUnchanged() {
        val program = program()
        val with = TileHost(program, feed(people)).lines(program.root)
        val without = TileHost(program, feed("")).lines(program.root)
        assertEquals("the people view is on the screen only", without, with)
    }
}
