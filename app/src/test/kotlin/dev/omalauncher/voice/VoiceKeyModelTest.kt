package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What can be checked of Mercurio's voice key without a device: the level scale, the state, the nine bars and the sweep. */
class VoiceKeyModelTest {
    private fun pcm(vararg samples: Int): ByteArray = ByteArray(samples.size * 2).also { b -> samples.forEachIndexed { i, s -> b[2 * i] = (s and 0xff).toByte(); b[2 * i + 1] = (s shr 8).toByte() } }

    @Test fun silenceIsZeroAndFullScaleIsOne() {
        assertEquals(0f, VoiceLevel.of(pcm(0, 0, 0, 0), 8), 0f)
        assertEquals(1f, VoiceLevel.of(pcm(32767, 32767, -32767, 32767), 8), 0.001f)
        assertEquals("nothing read, nothing heard", 0f, VoiceLevel.of(ByteArray(0), 0), 0f)
    }

    @Test fun theLevelIsTheSquareRootOfTheRmsSoSpeechMovesTheBars() {
        // A signal at a quarter of full scale: RMS 0.25, level sqrt(0.25) = 0.5, as Mercurio's recorder scales it.
        val quarter = 32767 / 4
        assertEquals(0.5f, VoiceLevel.of(pcm(quarter, -quarter, quarter, -quarter), 8), 0.01f)
        assertEquals("the ShortArray form gives the same", VoiceLevel.of(pcm(quarter, -quarter), 4), VoiceLevel.of(shortArrayOf(quarter.toShort(), (-quarter).toShort()), 2), 0.0001f)
    }

    @Test fun anOddByteAtTheEndOfAChunkIsIgnoredAndNothingLeavesTheRange() {
        val level = VoiceLevel.of(pcm(1000, 2000) + byteArrayOf(7), 5)
        assertTrue("$level", level in 0f..1f)
        assertEquals(VoiceLevel.of(pcm(1000, 2000), 4), level, 0f)
        assertEquals(1f, VoiceLevel.of(pcm(-32768, -32768), 4), 0.0001f)
    }

    @Test fun theKeyIsIdleListeningOrThinkingAndOnlyThinkingIsNotTappable() {
        assertEquals(VoiceKeyState.IDLE, VoiceKeyState.of(listening = false, busy = false))
        assertEquals(VoiceKeyState.LISTENING, VoiceKeyState.of(listening = true, busy = false))
        assertEquals(VoiceKeyState.THINKING, VoiceKeyState.of(listening = false, busy = true))
        assertEquals("a take being recorded wins", VoiceKeyState.LISTENING, VoiceKeyState.of(listening = true, busy = true))
        assertEquals(listOf(true, true, false), VoiceKeyState.entries.map { it.tappable })
    }

    @Test fun nineBarsTheNewestLevelOnTheRightPaddedWithSilenceOnTheLeft() {
        assertEquals(9, VoiceKeyBars.BAR_COUNT)
        assertEquals(List(9) { 0f }, VoiceKeyBars.shown(emptyList()))
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f, 0f, 0.1f, 0.2f, 0.3f), VoiceKeyBars.shown(listOf(0.1f, 0.2f, 0.3f)))
        val twelve = List(12) { it / 20f }
        assertEquals(twelve.takeLast(9), VoiceKeyBars.shown(twelve))
        assertEquals("what the recorder keeps", 9, VoiceKeyBars.keep(twelve + 0.9f).size)
        assertEquals(0.9f, VoiceKeyBars.keep(twelve + 0.9f).last(), 0f)
    }

    @Test fun whileItThinksTheBarsAreDimAndABrightPatchSweepsAcrossThem() {
        assertEquals(List(9) { 0.35f }, VoiceKeyBars.THINKING_LEVELS)
        assertEquals("no sweep, full colour", 1f, VoiceKeyBars.alpha(3, null), 0f)
        val atMiddle = VoiceKeyBars.alpha(4, 0.5f)
        assertEquals(1f, atMiddle, 0.001f)
        assertEquals("far from the patch the bar is dim", 0.3f, VoiceKeyBars.alpha(0, 0.5f), 0.001f)
        assertTrue(VoiceKeyBars.alpha(3, 0.5f) in 0.3f..1f)
        assertEquals(1_100, VoiceKeyBars.SWEEP_MS)
    }

    @Test fun aBarIsAtLeastThreePixelsAndFortyTwoPercentOfItsSlot() {
        assertEquals(3f, VoiceKeyBars.height(28f, 0f), 0f)
        assertEquals(14f, VoiceKeyBars.height(28f, 0.5f), 0f)
        assertEquals(0.42f, VoiceKeyBars.BAR_FRACTION, 0f)
    }
}
