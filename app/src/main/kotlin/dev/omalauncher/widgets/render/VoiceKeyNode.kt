package dev.omalauncher.widgets.render

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.ui.home.LocalOffscreen
import dev.omalauncher.ui.LauncherStyle
import dev.omalauncher.ui.Palette
import dev.omalauncher.voice.VoiceKeyBars
import dev.omalauncher.voice.VoiceKeySight
import dev.omalauncher.voice.VoiceKeyState
import dev.omalauncher.widgets.runtime.WidgetInstance

/**
 * `VoiceKey { }` (owl 23): Mercurio's voice key, ported from Mercurio (Ormus-Solutions/mercurio, PR #267, written by Ormus:
 * `VoiceKeyButton` and `VoiceBars` in org/connectbot/ui/components/VoiceKey.kt). 48 dp wide and 46 tall (Mercurio's
 * KEY_HEIGHT), a hairline border that turns gold while it listens, a mic when idle, nine thin gold bars that follow the
 * voice while it listens, the same bars dim with a bright patch sweeping across them (every 1100 ms) while sg works on the
 * take, and then it takes no tap. A tap runs the node's own `onTap`, where the widget starts or stops the dictation.
 *
 * The state is read here, and the level of the voice inside the draw of the bars, so a new reading redraws the bars and
 * nothing else of the widget; the sweep is this node's own animation. Nothing here reads `time`.
 *
 * When the last voice key of the widget leaves the screen (Back closes it, an answer takes the card away), the widget's
 * take ends: a microphone with no key to stop it must not stay on. When a key still composed goes out of sight (its home
 * page swiped away, its screen hidden, or scrolled out of its column's view), a take still recording stops as his stop
 * tap would, and its text waits on the card. A screen reader reads what the key does now, as
 * Mercurio's key says it.
 */
@Composable
internal fun VoiceKeyNode(
    inst: WidgetInstance,
    mod: Modifier,
) {
    val state = inst.voiceKeyState()
    // A preview draws the live instance on a display nobody sees: its key is no key on his screen, so it neither counts
    // as shown (it would keep a take on after his own key left) nor follows sight.
    val offscreen = LocalOffscreen.current
    DisposableEffect(inst, offscreen) {
        if (!offscreen) inst.voiceKeyShown()
        onDispose { if (!offscreen) inst.voiceKeyGone() }
    }
    val hidden = LocalScreenNodesHidden.current ?: LocalHomeCovered.current
    val sight = remember(inst) { VoiceKeySight() }
    // Whether any of the key shows: its bounds clipped by the columns around it (a card that grew under a feed read can
    // push it out of a scrolling column's view).
    var inView by remember { mutableStateOf(true) }
    LaunchedEffect(inst, hidden, offscreen) {
        if (offscreen) return@LaunchedEffect
        snapshotFlow { hidden() || !inView }.collect { if (sight.hidden(it)) inst.voiceKeyHidden() }
    }
    val description =
        stringResource(
            when (state) {
                VoiceKeyState.IDLE -> R.string.ormus_voice_key_idle
                VoiceKeyState.LISTENING -> R.string.ormus_voice_key_listening
                VoiceKeyState.THINKING -> R.string.ormus_voice_key_thinking
            },
        )
    val shape = RoundedCornerShape((8f * LauncherStyle.cornerScale).dp)
    val gold = Palette.accent
    Box(
        mod
            .size(width = 48.dp, height = 46.dp)
            .background(if (state == VoiceKeyState.IDLE) Palette.foreground.copy(alpha = 0.09f) else Palette.background, shape)
            .border(1.dp, if (state == VoiceKeyState.LISTENING) gold else Palette.border, shape)
            .onGloballyPositioned { inView = !it.boundsInWindow().isEmpty }
            .semantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            VoiceKeyState.IDLE -> MicIcon(Palette.muted)
            VoiceKeyState.LISTENING -> VoiceBars(gold, sweep = null) { inst.voiceLevels() }
            VoiceKeyState.THINKING -> {
                val phase by rememberInfiniteTransition(label = "voice-think").animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(VoiceKeyBars.SWEEP_MS, easing = LinearEasing), RepeatMode.Restart),
                    label = "voice-think-phase",
                )
                VoiceBars(gold, sweep = { phase }) { VoiceKeyBars.THINKING_LEVELS }
            }
        }
        // While sg works on the take the key takes no tap: this swallows it before the node's own handler sees it.
        if (!state.tappable) {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        waitForUpOrCancellation()?.consume()
                    }
                },
            )
        }
    }
}

/** Material's "mic" glyph, 24 units square, drawn 22 dp. */
private val MIC_PATH by lazy {
    PathParser()
        .parsePathString(
            "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
                "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z",
        ).toPath()
}

@Composable
private fun MicIcon(tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) { drawPath(MIC_PATH, tint) }
    }
}

/** [VoiceKeyBars.BAR_COUNT] thin bars, the newest level on the right; with [sweep] a bright patch travels across them. */
@Composable
private fun VoiceBars(
    color: Color,
    sweep: (() -> Float)?,
    levels: () -> List<Float>,
) {
    Canvas(Modifier.size(width = 30.dp, height = 28.dp)) {
        val slot = size.width / VoiceKeyBars.BAR_COUNT
        val barWidth = slot * VoiceKeyBars.BAR_FRACTION
        val at = sweep?.invoke()
        VoiceKeyBars.shown(levels()).forEachIndexed { i, level ->
            val h = VoiceKeyBars.height(size.height, level)
            drawRoundRect(
                color = color.copy(alpha = VoiceKeyBars.alpha(i, at)),
                topLeft = Offset(i * slot + (slot - barWidth) / 2, (size.height - h) / 2),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2),
            )
        }
    }
}
