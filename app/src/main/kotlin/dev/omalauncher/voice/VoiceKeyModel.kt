package dev.omalauncher.voice

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Mercurio's voice key, the parts that need no screen: the level scale, the key's state and the nine bars. Ported
 * from Mercurio (Ormus-Solutions/mercurio, PR #267, written by Ormus): `VoiceLevel` in VoiceSettings.kt and
 * `VoiceBars` in VoiceKey.kt. The drawing is in widgets/render/VoiceKeyNode.kt.
 */
object VoiceLevel {
    /** 0 for silence to 1 for full scale; the square root of the RMS, so speech moves the bars visibly. */
    fun of(
        samples: ShortArray,
        count: Int,
    ): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) sum += samples[i].toDouble() * samples[i]
        return scale(sum, count)
    }

    /** The same for [bytes] bytes of 16-bit little-endian PCM, as the take is recorded here; an odd last byte is ignored. */
    fun of(
        pcm: ByteArray,
        bytes: Int,
    ): Float {
        val count = bytes / 2
        if (count <= 0) return 0f
        return scale(squares(pcm, bytes), count)
    }

    /** The sum of the squares of the samples in [bytes] bytes of 16-bit little-endian PCM. */
    internal fun squares(
        pcm: ByteArray,
        bytes: Int,
    ): Double {
        var sum = 0.0
        for (i in 0 until bytes / 2) {
            val s = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toShort()
            sum += s.toDouble() * s
        }
        return sum
    }

    internal fun scale(
        sumOfSquares: Double,
        count: Int,
    ): Float {
        val rms = sqrt(sumOfSquares / count) / Short.MAX_VALUE
        return sqrt(rms).toFloat().coerceIn(0f, 1f)
    }
}

/** What the key shows: a mic, bars that follow the voice, or bars sweeping while sg works on the take (not tappable then). */
enum class VoiceKeyState(
    val tappable: Boolean,
) {
    IDLE(true),
    LISTENING(true),
    THINKING(false),
    ;

    companion object {
        fun of(
            listening: Boolean,
            busy: Boolean,
        ) = if (listening) LISTENING else if (busy) THINKING else IDLE
    }
}

/**
 * One level for each [samples] samples of the take, from every chunk the recorder reads: Mercurio's recorder reads
 * frames of 200 ms and gives one level each, where this one reads chunks of 100 ms. Recording thread only.
 */
class VoiceLevelWindow(
    private val samples: Int,
) {
    private var sum = 0.0
    private var count = 0

    /** Adds a chunk of 16-bit PCM; gives the level of the window once it holds [samples] samples, else null. */
    fun add(
        pcm: ByteArray,
        bytes: Int,
    ): Float? {
        if (bytes / 2 <= 0) return null
        sum += VoiceLevel.squares(pcm, bytes)
        count += bytes / 2
        if (count < samples) return null
        val level = VoiceLevel.scale(sum, count)
        sum = 0.0
        count = 0
        return level
    }
}

/**
 * The voice keys of each widget on screen. A widget's take ends when its last key leaves (Back closes the screen, an
 * answer takes the card away): a microphone with no key to stop it must not stay on. A key that was never counted
 * ends the take too: a miss turns the mic off, never keeps it on. Main thread only.
 */
class VoiceKeyHolders {
    private val counts = java.util.IdentityHashMap<Any, Int>()

    fun shown(owner: Any) {
        counts[owner] = (counts[owner] ?: 0) + 1
    }

    /** One key of [owner] left the screen; true when none is left. */
    fun gone(owner: Any): Boolean {
        val left = (counts[owner] ?: 0) - 1
        if (left > 0) {
            counts[owner] = left
            return false
        }
        counts.remove(owner)
        return true
    }
}

/**
 * Whether a voice key that is still composed has gone out of his sight: its home page swiped away (the pager keeps two
 * pages either side composed), or its screen kept but hidden. Then its widget's take stops: a microphone with no key in
 * sight must not stay on. A key out of sight before it was ever in sight does nothing: a page laid out ahead of the swipe
 * reads as out of sight first. One per key, main thread only.
 */
class VoiceKeySight {
    private var seen = false

    /** The key is now [hidden] or not; true once, as it leaves sight after it was in sight. */
    fun hidden(hidden: Boolean): Boolean {
        if (!hidden) {
            seen = true
            return false
        }
        val left = seen
        seen = false
        return left
    }
}

object VoiceKeyBars {
    const val BAR_COUNT = 9

    /** One bar for each 200 ms of the take, as Mercurio's recorder reads its frames (a fifth of the sample rate). */
    const val LEVEL_MS = 200
    const val SWEEP_MS = 1_100
    const val BAR_FRACTION = 0.42f
    const val MIN_BAR_PX = 3f
    val THINKING_LEVELS = List(BAR_COUNT) { 0.35f }

    /** The last [BAR_COUNT] levels, the newest on the right, padded with silence on the left. */
    fun shown(levels: List<Float>): List<Float> = List(BAR_COUNT) { i -> levels.getOrNull(levels.size - BAR_COUNT + i) ?: 0f }

    /** What the recorder keeps: no more than the bars show. */
    fun keep(levels: List<Float>): List<Float> = levels.takeLast(BAR_COUNT)

    /** A bar's opacity: 1 when the bars follow the voice, else 0.3 to 1 by how near the sweep's patch is (at [sweep], 0 to 1 across). */
    fun alpha(
        index: Int,
        sweep: Float?,
    ): Float = if (sweep == null) 1f else 0.3f + 0.7f * (1f - abs(index / (BAR_COUNT - 1f) - sweep).coerceAtMost(0.4f) / 0.4f)

    fun height(
        total: Float,
        level: Float,
    ): Float = maxOf(total * level, MIN_BAR_PX)
}
