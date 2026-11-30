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
        var sum = 0.0
        for (i in 0 until count) {
            val s = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xff)).toShort()
            sum += s.toDouble() * s
        }
        return scale(sum, count)
    }

    private fun scale(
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

object VoiceKeyBars {
    const val BAR_COUNT = 9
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
