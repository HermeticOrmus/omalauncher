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
    ) = """{"name": "$name", "group": false, "waiting": $waiting, "mine": ${!waiting}, "age_min": 12, "text": "$text",
        "open": {"url": "$url"}, "k": "$k"}"""

    private val ana1 = row("Anita", "aaaaaaaaaaaa", "can you look?", true, "https://wa.me/5550002")
    private val ana2 = row("Ana work", "bbbbbbbbbbbb", "see you", false, "https://wa.me/5550003")
    private val ben = row("Ben", "cccccccccccc", "thanks", false, "https://wa.me/5550004")

    private fun feed(people: String) =
        Json.parse(
            """{"ok": true, "code": 200, "out": {"generated": 1794166000, "machines": {"sg": "ok"}, "errors": {}, "needs": 0,
            "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1, "unsorted": [],
            "links": {}, "hosts": {}, "game": {"today": 0, "into": 0, "need": 3, "level": 1, "streak": 0}, "moves": [],
            "boards": [{"name": "raven", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1,
              "projects": [{"name": "PORTALS", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "top": [],
                "chats": [$ana1, $ben]}]}]$people}}""",
        )

    private val people = """, "people": [
        {"name": "Ana Ruiz", "k": "111111111111", "waiting": true, "age_min": 12, "chats": [$ana1, $ana2]},
        {"name": "Ben", "k": "222222222222", "waiting": false, "age_min": 12, "chats": [$ben]}]"""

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
        assertTrue("Ana, who waits, comes first", byPerson.indexOf("Ana Ruiz") < byPerson.indexOf("Ben"))

        t.tap(screen, "by project")
        val again = t.lines(screen)
        assertTrue("back by project: $again", "PORTALS" in again && !("Ana Ruiz" in again))
    }

    @Test fun aChatOfAPersonOpensInWhatsAppLikeAProjectsChat() {
        val program = program()
        val t = TileHost(program, feed(people))
        val screen = program.screen!!
        t.tap(screen, "by person")
        val opened = t.tap(screen, "you Ana work: see you  12m")
        assertTrue("the row opens its own chat: $opened", opened.any { it.startsWith("androidIntent") && it.contains("com.whatsapp") && it.contains("wa.me/5550003") })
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

    @Test fun theTileItselfIsUnchanged() {
        val program = program()
        val with = TileHost(program, feed(people)).lines(program.root)
        val without = TileHost(program, feed("")).lines(program.root)
        assertEquals("the people view is on the screen only", without, with)
    }
}
