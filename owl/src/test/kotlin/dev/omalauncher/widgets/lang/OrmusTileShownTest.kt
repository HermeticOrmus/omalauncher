package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `tileShown` (Omalauncher Ormus, at owl 23 as VoiceKey): whether the tile is in view, read through the host as the
 * tile's size is. The Needs you card starts its 0.7 s wait each time the tile comes back into view (the second review of
 * the one-tap card: the list reads on while its page is out of sight).
 */
class OrmusTileShownTest {
    private val src = """
        widget "probe" {
          meta { owl: 23 }
          source f = clock every 1m
          state back = 0
          when tileShown {
            back = back + 1
          }
          Text { text: tileShown == null ? "unknown" : tileShown ? "in view" : "out of view" }
        }
    """.trimIndent()

    @Test fun aWidgetReadsWhetherItsTileIsInViewAndAWhenRunsEachTimeItComesBack() {
        val program = Compiler.compile(src)
        val t = TileHost(program, Null, runWhen = true)
        assertEquals("before a tile draws it", listOf("unknown"), t.lines(program.root))
        t.shown = Bool(true)
        assertEquals(listOf("in view"), t.lines(program.root))
        t.shown = Bool(false)
        assertEquals(listOf("out of view"), t.lines(program.root))
        t.shown = Bool(true)
        assertEquals("once as it came into view, once as it came back", Num(2.0), t.let("back"))
    }

    @Test fun aFileThatDeclaresAnOlderLevelIsToldWhichOneItNeeds() {
        val e = runCatching { Compiler.compile(src.replace("owl: 23", "owl: 22")) }.exceptionOrNull()
        assertTrue("$e", e is CompileError && e.message!!.contains("tileShown needs owl 23"))
    }
}
