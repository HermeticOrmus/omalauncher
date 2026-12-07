package dev.omalauncher.widgets.lang

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A privacy level per person in the comms tile (12-comms.owl): sg sends a Local Only person as `locked` (the name
 * "private", counts, no words) and an Encrypted one as `sealed` (ormus-feeds, `people[]`). Ormus, 2026-12-07, slice 3
 * of the Voyager study: "the tile shows a lock".
 */
class OrmusCommsLevelTest {
    private fun program(file: String = "12-comms.owl") = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/$file").readText())

    // What sg sends for a Local Only chat: no name, no words, no link, no keys.
    private val locked = """{"name": "private", "group": false, "waiting": true, "mine": false, "age_min": 12, "text": "",
        "locked": true, "k": "p0123456789a"}"""
    private val ben = """{"name": "Ben", "group": false, "waiting": true, "mine": false, "age_min": 20, "text": "see you",
        "open": {"url": "https://wa.me/5550003"}, "k": "bbbbbbbbbbbb", "sealed": true, "replies": [{"n": 1, "label": "ok"}], "send": true}"""

    private fun feed(people: String) = Json.parse(
        """{"ok": true, "code": 200, "out": {"generated": 1794166000, "machines": {"sg": "ok"}, "errors": {}, "view_errors": {},
            "needs": 0, "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 2, "unsorted": [],
            "links": {}, "hosts": {}, "game": {"today": 0, "into": 0, "need": 3, "level": 1, "streak": 0}, "moves": [],
            "boards": [{"name": "raven", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "waiting": 2,
              "projects": [{"name": "PORTALS", "agents": {"blocked": 0, "working": 0, "done": 0, "idle": 0}, "top": [],
                "chats": [$locked, $ben]}]}], "people": [$people]}}""",
    )

    private val people = """{"name": "private", "locked": true, "k": "p1111111111a", "waiting": true, "unread": 1, "age_min": 12,
            "mail": [], "mail_count": 2, "chats": [$locked]},
        {"name": "Ben", "k": "222222222222", "sealed": true, "waiting": true, "unread": 0, "age_min": 20, "chats": [$ben]}"""

    private fun byPerson(): Pair<TileHost, Program> {
        val program = program()
        val t = TileHost(program, feed(people))
        t.set("byPerson", Bool(true))
        return t to program
    }

    @Test fun aLocalOnlyPersonShowsALockAndCountsOnly() {
        val (t, program) = byPerson()
        val lines = t.lines(program.screen!!)
        val at = lines.indexOf("private")
        val benAt = lines.indexOf("Ben")
        assertTrue("the private person, then Ben: $lines", at >= 0 && benAt > at)
        val mine = lines.subList(at, benAt)
        assertTrue("a lock and the counts: $mine", "locked · 1 chat · 2 mail · 1 unread" in mine)
        assertTrue("the chat says locked where its place was: $mine", "locked" in mine.drop(2))
    }

    @Test fun anEncryptedPersonSaysSealed() {
        val (t, program) = byPerson()
        val lines = t.lines(program.screen!!)
        assertTrue(lines.toString(), "sealed · 1 chat" in lines)
    }

    @Test fun aLockedChatOpensNoChatOnlyWhatsAppItself() {
        val (t, program) = byPerson()
        val opened = t.tap(program.screen!!, "chat private locked 12m")
        assertFalse("no link and no chat id: $opened", opened.any { it.startsWith("url") || "jid" in it || "Conversation" in it })
        assertTrue("WhatsApp itself: $opened", opened.any { "com.whatsapp" in it })
    }

    @Test fun aLockedCardHasNoReplyKeysAndNoWords() {
        val program = program()
        val t = TileHost(program, feed(people))
        val lines = t.lines(program.screen!!)
        assertTrue("the card of the locked chat says it is locked: $lines", "private · locked" in lines)
        assertFalse("no reply key: $lines", "ok" in lines)
        val opened = t.tap(program.screen!!, "open in WhatsApp")
        assertFalse("no link and no chat id: $opened", opened.any { it.startsWith("url") || "jid" in it || "Conversation" in it })
    }
}
