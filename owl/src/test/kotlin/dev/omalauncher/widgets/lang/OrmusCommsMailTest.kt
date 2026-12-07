package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mail in the comms tile's people view (12-comms.owl): sg's mail feed lets the subject and sender of his personal
 * inboxes through its lane filter, and the sessions feed puts each mail under its person (ormus-feeds, `people[].mail`).
 * Ormus, 2026-12-07, slice 2 of the Voyager study.
 */
class OrmusCommsMailTest {
    private fun program(file: String = "12-comms.owl") = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/$file").readText())

    private val ana = """{"name": "Anita", "group": false, "waiting": true, "mine": false, "age_min": 12, "text": "can you look?",
        "open": {"url": "https://wa.me/5550002"}, "k": "aaaaaaaaaaaa"}"""

    private fun mail(k: String, from: String, subject: String, unread: Boolean, url: String) =
        """{"from": "$from", "subject": "$subject", "inbox": "ormus", "age_min": 30, "unread": $unread, "k": "$k",
            "open": {"url": "$url"}}"""

    private val dinner = mail("m11111111111", "Ana R", "Dinner on Friday?", true, "https://mail.google.com/mail/u/me@example.org/#all/a1b2")
    private val notes = mail("m22222222222", "Ana R", "Notes", false, "https://mail.google.com/mail/u/me@example.org/#all/c3d4")
    private val carl = mail("m33333333333", "Carl", "The plan", true, "https://mail.google.com/mail/u/me@example.org/#all/e5f6")

    private fun feed(people: String) = Json.parse(
        """{"ok": true, "code": 200, "out": {"generated": 1794166000, "machines": {"sg": "ok"}, "errors": {}, "view_errors": {},
            "needs": 0, "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1, "unsorted": [],
            "links": {}, "hosts": {}, "game": {"today": 0, "into": 0, "need": 3, "level": 1, "streak": 0}, "moves": [],
            "boards": [{"name": "raven", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 1,
              "projects": [{"name": "PORTALS", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "top": [],
                "chats": [$ana]}]}], "people": [$people]}}""",
    )

    private val people = """{"name": "Ana Ruiz", "k": "111111111111", "waiting": true, "unread": 1, "age_min": 12,
            "chats": [$ana], "mail": [$dinner, $notes]},
        {"name": "Carl", "k": "333333333333", "waiting": false, "unread": 1, "age_min": 30, "chats": [], "mail": [$carl]}"""

    private fun byPerson(people: String = this.people): Pair<TileHost, Program> {
        val program = program()
        val t = TileHost(program, feed(people))
        t.set("byPerson", Bool(true))
        return t to program
    }

    @Test fun aPersonsMailShowsUnderTheirChatsWithWhoAndTheSubject() {
        val (t, program) = byPerson()
        val lines = t.lines(program.screen!!)
        val anaAt = lines.indexOf("Ana Ruiz")
        val carlAt = lines.indexOf("Carl")
        assertTrue("both people: $lines", anaAt >= 0 && carlAt > anaAt)
        val ana = lines.subList(anaAt, carlAt)
        assertTrue("the mail under its person: $ana", "Ana R: Dinner on Friday?" in ana && "Ana R: Notes" in ana)
        assertTrue("the chat first, then the mail: $ana", ana.indexOf("Anita: can you look?") < ana.indexOf("Ana R: Dinner on Friday?"))
        assertTrue("unread or not, and the inbox: $ana", "unread" in ana && "mail" in ana && "ormus" in ana)
        assertTrue("the count says chats and unread mail: $ana", "1 chat · 1 unread" in ana)
        val carl = lines.drop(carlAt)
        assertTrue("a person with mail only, and no chat count: $carl", "Carl: The plan" in carl && "1 unread" in carl && carl.none { it.endsWith("chats") || it.endsWith(" chat") })
    }

    @Test fun aTapOnAMailOpensItsThreadInGmailOnTheWeb() {
        val (t, program) = byPerson()
        val opened = t.tap(program.screen!!, "unread Ana R: Dinner on Friday? ormus 30m")
        assertEquals("one link, the mail's own: $opened", listOf("url https://mail.google.com/mail/u/me@example.org/#all/a1b2"), opened.filter { it.startsWith("url") })
        assertFalse("not WhatsApp: $opened", opened.any { "whatsapp" in it })
    }

    @Test fun aLinkThatIsNotGmailOpensNothing() {
        for (link in listOf("https://example.com/phish", "https://mail.google.com.evil.example/x", "http://mail.google.com/x", "intent://mail.google.com/")) {
            val odd = mail("m44444444444", "Ana R", "Look", true, link)
            val (t, program) = byPerson("""{"name": "Ana Ruiz", "k": "111111111111", "waiting": false, "unread": 1, "age_min": 30, "chats": [], "mail": [$odd]}""")
            val opened = t.tap(program.screen!!, "unread Ana R: Look ormus 30m")
            assertTrue("$link: nothing opens: $opened", opened.none { it.startsWith("url") || it.startsWith("androidIntent") })
        }
    }

    @Test fun peopleWithNoMailFieldShowAsBefore() {
        val (t, program) = byPerson("""{"name": "Ana Ruiz", "k": "111111111111", "waiting": true, "age_min": 12, "chats": [$ana]}""")
        val lines = t.lines(program.screen!!)
        assertTrue("the count of chats alone: $lines", "1 chat" in lines)
        assertFalse(lines.toString(), lines.any { it == "mail" || it == "unread" })
    }

    @Test fun theBoardCopiesStayTheSameAsTheMainTileButForTheirBoard() {
        for (board in listOf("raven", "ormus", "alqvimia", "clients")) {
            val copy = program("13-comms-$board.owl")
            val t = TileHost(copy, feed(people))
            t.set("byPerson", Bool(true))
            assertFalse("a board's tile has no people view, so no mail: $board", t.lines(copy.screen!!).any { "Dinner on Friday?" in it })
        }
    }
}
