package dev.omalauncher.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    /** Mercurio's recorder reads frames of a fifth of the sample rate: one level, one bar, each 200 ms. */
    @Test fun oneLevelComesForEach200MsOfAudioAsInMercurio() {
        assertEquals(200, VoiceKeyBars.LEVEL_MS)
        val window = VoiceLevelWindow(OrmusVoiceConfig.SAMPLE_RATE * VoiceKeyBars.LEVEL_MS / 1000)
        val loud = IntArray(1600) { if (it % 2 == 0) 8000 else -8000 }
        val soft = IntArray(1600) { if (it % 2 == 0) 1000 else -1000 }
        assertNull("100 ms is half a bar", window.add(pcm(*loud), 3200))
        val level = window.add(pcm(*soft), 3200)
        assertEquals("the level of the whole 200 ms, not of its last chunk", VoiceLevel.of(pcm(*loud) + pcm(*soft), 6400), level!!, 0.0001f)
        assertNull("the next bar starts empty", window.add(pcm(*soft), 3200))
        assertEquals(VoiceLevel.of(pcm(*soft), 3200), window.add(pcm(*soft), 3200)!!, 0.0001f)
        assertNull("nothing read adds nothing", window.add(ByteArray(0), 0))
    }

    /** The take of a widget ends when the last voice key of that widget leaves the screen, not before. */
    @Test fun aTakeEndsOnlyWhenTheLastKeyOfItsWidgetLeaves() {
        val keys = VoiceKeyHolders()
        val a = Any()
        val b = Any()
        keys.shown(a)
        keys.shown(a)
        keys.shown(b)
        assertFalse("another key of the widget is still on screen", keys.gone(a))
        assertTrue(keys.gone(a))
        keys.shown(b)
        assertFalse("each widget has its own count", keys.gone(b))
        assertTrue(keys.gone(b))
        keys.shown(b)
        assertTrue("shown again after its last key left: counted from one", keys.gone(b))
        assertTrue("a key never counted ends the take: a miss cancels, never keeps a mic on", keys.gone(Any()))
    }

    /**
     * A key that goes out of sight (its home page swiped away, its screen hidden) after it was in sight ends its widget's
     * take; one that was never in sight does nothing (a page laid out ahead of the swipe reads as out of sight first).
     */
    @Test fun aKeyThatLeavesSightAfterItWasSeenEndsTheTakeOnce() {
        val sight = VoiceKeySight()
        assertFalse("never seen yet", sight.hidden(true))
        assertFalse(sight.hidden(false))
        assertTrue("seen, then out of sight", sight.hidden(true))
        assertFalse("once", sight.hidden(true))
        assertFalse(sight.hidden(false))
        assertTrue("and again after it came back", sight.hidden(true))
    }
}
