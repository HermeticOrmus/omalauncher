package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Omi tile (33-omi.owl): what the pendant is doing, from the omi feed. The age is counted on the phone from the
 * chunk's own time, a quiet pendant is a neutral line and never red, and a parked recording is its own gold count.
 */
class OrmusOmiTileTest {
    private val program = Compiler.compile(java.io.File("../app/src/main/assets/ormus/widgets/33-omi.owl").readText())
    private val now = 1_794_166_000.0

    private fun feed(
        receiver: String = "active",
        generatedAgo: Int = 10,
        errors: Int = 0,
        chunkAgo: Int = 15,
        parked: Int = 0,
        alert: String = "null",
    ) = Json.parse(
        """{"ok": true, "code": 200, "out": {"generated": ${now.toLong() - generatedAgo}, "errors": $errors, "receiver": "$receiver",
        "recording": true, "last_chunk_age_s": 5, "last_chunk_at": ${now.toLong() - chunkAgo}, "last_chunk_label": "21:40",
        "audio_min_today": 96, "voice_min_today": 71, "chunks_today": 190,
        "conversations": {"scribe": 3, "kept": 1, "working": 1, "parked": $parked}, "proposals": 2, "alert": $alert}}""",
    )

    private fun tile(f: Value) = TileHost(program, f, now = now)

    @Test fun aFreshChunkIsRecordingWithItsAgeCountedOnThePhone() {
        val lines = tile(feed(generatedAgo = 10, chunkAgo = 15)).lines(program.root)
        assertTrue("$lines", "omi · recording" in lines)
        assertTrue("$lines", "last chunk 15s ago" in lines)
    }

    @Test fun aStaleFeedCannotSayRecordingOrAFiveSecondAge() {
        // The feed says "recording, 5 s" but is 400 s old (past the 300 s cutoff, so the stale header shows) and its chunk too.
        val t = tile(feed(generatedAgo = 400, chunkAgo = 400))
        val lines = t.lines(program.root)
        assertFalse("$lines", "omi · recording" in lines)
        assertTrue("$lines", "omi · not recording" in lines)
        assertFalse("$lines", lines.any { it.contains("5s ago") })
        assertTrue("the stale header is shown, in red: $lines", "as of 6m ago" in lines)
        assertEquals("red", t.colorOfText(program.root, "as of 6m ago"))
    }

    @Test fun sourceErrorsShowInGoldNeverRedAndNotWhenZero() {
        val t = tile(feed(errors = 2))
        assertTrue("${t.lines(program.root)}", "2 source errors" in t.lines(program.root))
        assertEquals("accent", t.colorOfText(program.root, "2 source errors"))
        assertTrue("1 source error" in tile(feed(errors = 1)).lines(program.root))
        assertFalse(tile(feed(errors = 0)).lines(program.root).any { it.contains("source error") })
    }

    @Test fun aQuietPendantIsANeutralLineNeverRed() {
        val t = tile(feed(chunkAgo = 3 * 3600))
        val lines = t.lines(program.root)
        assertTrue("$lines", "not recording since 21:40" in lines)
        assertTrue(t.colorOfText(program.root, "not recording since 21:40") != "red")
    }

    @Test fun aDownReceiverIsTheRedLineAndNotRecording() {
        val t = tile(feed(receiver = "failed", alert = "\"receiver down\""))
        assertEquals("red", t.colorOfText(program.root, "receiver down"))
        assertFalse("omi · recording" in t.lines(program.root))
    }

    @Test fun parkedIsItsOwnGoldCountNotInsideInProgress() {
        val t = tile(feed(parked = 2))
        val lines = t.lines(program.root)
        assertTrue("$lines", "3 in Scribe · 1 kept private · 1 in progress" in lines)
        assertTrue("$lines", "· 2 parked" in lines)
        assertEquals("accent", t.colorOfText(program.root, "· 2 parked"))
        assertFalse("none parked, none shown", tile(feed(parked = 0)).lines(program.root).any { it.contains("parked") })
    }

    // The phone drew only "last chunk 22s ago" from this tile (preview of 2a7fa6bc, owl 8). Below owl 10 a Text in a Row
    // is as wide as the whole row unless it has width, weight or fill (widgets/render/Render.kt), so the header's bare
    // right-hand Text squeezed the left one to nothing, and the audio and conversations rows did the same. Since owl 10
    // such a Text is as wide as its text. The tile has bare Texts in Rows, so its level must be 10 or more; it takes the
    // level of the tiles that draw on the phone (31-needs, 32-decisions).
    @Test fun theTileIsAtTheLevelWhereABareTextInARowIsAsWideAsItsText() {
        assertTrue("owl ${program.level}: a bare Text in a Row fills the row below owl 10", program.level >= 10)
        assertEquals(23, program.level)
    }
}
