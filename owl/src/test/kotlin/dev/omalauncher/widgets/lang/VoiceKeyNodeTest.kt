package dev.omalauncher.widgets.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `VoiceKey { }` (owl 23, Omalauncher Ormus): Mercurio's own voice key as a node. It shows the widget's dictation,
 * a mic when idle, bars that follow the voice while it listens, bars sweeping while sg works on the take, and its tap
 * runs the node's `onTap`, where the widget decides what to do (speech("start") only from a tap, as everywhere).
 */
class VoiceKeyNodeTest {
    private fun compile(
        owl: Int = 23,
        source: String = "source said = android.speech",
        body: String = "VoiceKey { onTap: speech(\"toggle\") }",
    ) = Compiler.compile("widget {\n meta { owl: $owl }\n $source\n $body\n}")

    private fun error(block: () -> Unit) = runCatching(block).exceptionOrNull()?.message ?: ""

    @Test fun aVoiceKeyWithADictationSourceCompilesAndAsksForTheMicrophoneLikeSpeechDoes() {
        val p = compile()
        assertTrue("${p.commands}", p.commands.any { it.contains("microphone") })
        assertEquals(23, p.level)
    }

    /**
     * Upstream's launcher gives levels 24 to 29 to its own additions (strip files, Row's scroll, mask, and on): the
     * fork's node sits at 23, the fork's own level, so a level this fork declares never means another thing upstream.
     */
    @Test fun theLanguageLevelStays23AndTheNodeNeedsIt() {
        assertEquals(23, Compiler.LEVEL)
        val e = error { compile(owl = 22) }
        assertTrue(e, e.contains("needs owl 23"))
    }

    @Test fun aVoiceKeyWithNothingToHearWithIsRefusedSayingWhatToDeclare() {
        val e = error { compile(source = "") }
        assertTrue(e, e.contains("android.speech"))
    }

    @Test fun theNodeTakesNoPropertiesOfItsOwnAndNoChildren() {
        assertTrue(error { compile(body = "VoiceKey { text: \"x\" }") }.isNotEmpty())
        assertTrue(error { compile(body = "VoiceKey { Text { text: \"x\" } }") }.isNotEmpty())
        // The common ones (width, opacity, ...) are the host's: a dimmed key while a send is on its way.
        compile(body = "VoiceKey { opacity: 0.5; onTap: speech(\"toggle\") }")
    }

    @Test fun startingStillNeedsATouch() {
        val e = error { compile(body = "VoiceKey { }\n on said.final { speech(\"start\") }") }
        assertTrue(e, e.contains("onTap"))
    }
}
