package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Imagine face (45-imagine.owl) on a made-up answer of sg's imagine feed (ormus-feeds feeds/imagine.py). */
class OrmusImagineTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/45-imagine.owl").readText())

    private fun term(
        name: String,
        field: String = "game feel",
    ) = """{"term": "$name", "meaning": "what $name means", "ask": "where would $name help my game", "field": "$field"}"""

    private fun feed(terms: List<String> = listOf(term("coyote time"), term("hit stop"), term("rubber banding", "networking"))) =
        Json.parse("""{"ok": true, "code": 200, "out": {"generated": 1794166000, "errors": 0, "terms": [${terms.joinToString(",")}]}}""")

    private fun face(f: Value = feed()) = TileHost(program, f)

    /** Every element of the program, its screen included. */
    private fun elements(nodes: List<WNode>): List<WNode.Element> =
        nodes.flatMap { n ->
            when (n) {
                is WNode.Element -> listOf(n) + elements(n.children)
                is WNode.If -> elements(n.then) + elements(n.orElse)
                is WNode.For -> elements(n.body)
                is WNode.Lets -> elements(n.children)
                is WNode.Use -> elements(n.body)
                is WNode.Draw -> emptyList()
            }
        }

    /** In knowledge, the second of the nine spaces: its first page is 101, so its faces count down from 100. */
    @Test fun itIsAFaceLeftOfKnowledgesFirstPage() {
        assertTrue("a face", program.isFace)
        assertEquals(100, program.page)
        assertEquals("imagine", program.name)
        assertTrue("it has a screen for the whole list", program.screen != null)
    }

    @Test fun noNodeTakesASidewaysDragSoASwipeTurnsThePage() {
        val all = elements(program.root) + elements(program.screen!!)
        assertTrue("the face has nodes to check", all.size > 5)
        for (n in all) {
            assertFalse("${n.kind} takes onDrag", n.handlers.containsKey("onDrag"))
            assertFalse("${n.kind} takes onDragEnd", n.handlers.containsKey("onDragEnd"))
            assertFalse("${n.kind} sets drag", n.props.containsKey("drag"))
        }
    }

    @Test fun oneTermShowsAndItsMeaningAndAskWaitForATap() {
        val t = face()
        val lines = t.lines(program.root)
        assertTrue("the first term: $lines", "coyote time" in lines)
        assertFalse("not the second: $lines", "hit stop" in lines)
        assertFalse("the meaning waits for a tap: $lines", "what coyote time means" in lines)
        t.tap(program.root, "coyote time game feel")
        val open = t.lines(program.root)
        assertTrue("meaning and ask show: $open", "what coyote time means" in open && "ask: where would coyote time help my game" in open)
    }

    @Test fun nextGivesTheNextTermClosedAndWrapsAtTheEnd() {
        val t = face()
        t.tap(program.root, "coyote time game feel")
        t.tap(program.root, "next")
        val second = t.lines(program.root)
        assertTrue("$second", "hit stop" in second && "coyote time" !in second)
        assertFalse("a new term starts closed: $second", "what hit stop means" in second)
        t.tap(program.root, "next")
        assertTrue("rubber banding" in t.lines(program.root))
        t.tap(program.root, "next")
        assertTrue("the list wraps to the first", "coyote time" in t.lines(program.root))
    }

    @Test fun aTapOnTheHeaderOpensTheWholeList() {
        val t = face()
        assertEquals(listOf("screen "), t.tap(program.root, "imagine 1 of 3"))
        val screen = t.lines(program.screen!!)
        assertTrue("every term, with meaning and ask: $screen", listOf("coyote time", "hit stop", "rubber banding", "what hit stop means", "ask: where would rubber banding help my game").all { it in screen })
    }

    @Test fun withTheFeedDownItSaysSoInOneLine() {
        val down =
            listOf(
                """{"ok": false, "code": 404, "out": null}""",
                """{"ok": false, "code": 0, "out": null}""",
                """{"ok": true, "code": 200, "out": {"generated": 1794166000, "errors": 2, "terms": []}}""",
                """{"ok": true, "code": 200, "out": {"error": "boom"}}""",
                """{"ok": true, "code": 200, "out": {"generated": 1794166000, "errors": 0, "terms": "abc"}}""",
                """{"ok": true, "code": 200, "out": {"generated": 1794166000, "errors": 0, "terms": {"a": 1}}}""",
                """{"ok": true, "code": 200, "out": {"generated": 1794166000, "errors": 0, "terms": [{"meaning": "no term"}]}}""",
            )
        for (reply in down) {
            val lines = face(Json.parse(reply)).lines(program.root)
            assertEquals("one line of words besides the header: $lines ($reply)", 1, lines.count { it.contains("feed is down") })
            assertTrue("no term, no next: $lines", "next" !in lines)
        }
        val loading = TileHost(program, Null).lines(program.root)
        assertEquals("loading is quiet, not down, and says so once: $loading", 1, loading.count { it == "…" })
        assertTrue("the screen says it too", "the imagine feed is down" in face(Json.parse(down[0])).lines(program.screen!!))
    }
}
