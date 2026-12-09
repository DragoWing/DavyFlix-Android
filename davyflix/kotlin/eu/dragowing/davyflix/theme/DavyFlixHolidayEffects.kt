package eu.dragowing.davyflix.theme

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * DavyFlix fork: the holiday's light effect over the app's screens and menus:
 * six-armed snowflakes falling and slowly turning at Christmas, twinkling gold stars at New Year, slow
 * rising embers at Halloween (see [DavyFlixHoliday]).
 *
 * Light on purpose, also on an NVIDIA Shield: one Canvas with a few dozen
 * small shapes (one prebuilt snowflake path, reused), redrawn at most 30 times a second. Only the draw phase reads the
 * clock, so nothing recomposes per frame. The Canvas has no pointer, click or
 * focus modifiers, so touches and D-pad focus pass straight through to the
 * screen below. Not drawn while a video player is open ([HideHolidayEffects])
 * or when the system turned animations off.
 */
@Composable
fun DavyFlixHolidayEffects(tv: Boolean, modifier: Modifier = Modifier) {
    val holiday = DavyFlixThemeState.holiday ?: return
    if (DavyFlixHolidayEffectsGate.hidden > 0) return
    val context = LocalContext.current
    val animationsOff = remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    if (animationsOff) return

    val particles = remember(holiday, tv) { buildParticles(holiday, if (tv) 30 else 24) }
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(holiday) {
        val start = withFrameNanos { it }
        var last = start
        while (true) {
            withFrameNanos { now ->
                if (now - last >= FRAME_NANOS) {
                    last = now
                    seconds = (now - start) / 1_000_000_000f
                }
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val t = seconds
        particles.forEach { draw(holiday, it, t) }
    }
}

/**
 * Hides the holiday effect while it is in composition; the video players call
 * it so a playing video is never covered.
 */
@Composable
fun HideHolidayEffects() {
    DisposableEffect(Unit) {
        DavyFlixHolidayEffectsGate.hidden += 1
        onDispose { DavyFlixHolidayEffectsGate.hidden -= 1 }
    }
}

internal object DavyFlixHolidayEffectsGate {
    var hidden by mutableIntStateOf(0)
}

private const val FRAME_NANOS = 33_000_000L

private class Particle(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val period: Float,
    val phase: Float,
    val sway: Float,
    val peak: Float,
    /** Degrees a snowflake turns over one fall, either way. */
    val spin: Float,
)

private fun buildParticles(holiday: DavyFlixHoliday, count: Int): List<Particle> {
    val random = Random(holiday.ordinal * 7919 + 17)
    val total = if (holiday == DavyFlixHoliday.Halloween) count * 2 / 3 else count
    return List(total) {
        Particle(
            x = random.nextFloat(),
            y = random.nextFloat() * 0.7f,
            radiusDp = when (holiday) {
                DavyFlixHoliday.Christmas -> 4f + random.nextFloat() * 4.5f
                DavyFlixHoliday.NewYear -> 0.8f + random.nextFloat() * 1.3f
                DavyFlixHoliday.Halloween -> 1f + random.nextFloat() * 1.5f
            },
            period = when (holiday) {
                DavyFlixHoliday.Christmas -> 14f + random.nextFloat() * 14f
                DavyFlixHoliday.NewYear -> 3f + random.nextFloat() * 5f
                DavyFlixHoliday.Halloween -> 16f + random.nextFloat() * 14f
            },
            phase = random.nextFloat(),
            sway = (random.nextFloat() - 0.5f) * 0.12f,
            peak = 0.35f + random.nextFloat() * 0.5f,
            spin = (if (random.nextBoolean()) 1f else -1f) * (90f + random.nextFloat() * 180f),
        )
    }
}

private fun DrawScope.draw(holiday: DavyFlixHoliday, p: Particle, t: Float) {
    val w = size.width
    val h = size.height
    val radius = p.radiusDp.dp.toPx()
    val progress = ((t / p.period) + p.phase) % 1f
    val wave = sin(2 * PI.toFloat() * progress)
    when (holiday) {
        DavyFlixHoliday.Christmas -> {
            val y = -radius * 2 + progress * (h + radius * 4)
            val x = p.x * w + wave * p.sway * w
            val alpha = p.peak * edgeFade(progress, 0.08f)
            translate(x, y) {
                rotate(progress * p.spin, pivot = Offset.Zero) {
                    scale(radius, radius, pivot = Offset.Zero) {
                        drawPath(
                            SnowflakePath,
                            holiday.effectColor.copy(alpha = alpha),
                            style = Stroke(width = 1.3.dp.toPx() / radius, cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }
        DavyFlixHoliday.NewYear -> {
            val twinkle = 0.5f + 0.5f * wave
            val alpha = 0.05f + (p.peak - 0.05f) * twinkle * twinkle
            val center = Offset(p.x * w, p.y * h)
            drawCircle(holiday.effectColor.copy(alpha = alpha * 0.3f), radius * 3f, center)
            drawCircle(holiday.effectColor.copy(alpha = alpha), radius * (0.5f + 0.5f * twinkle), center)
        }
        DavyFlixHoliday.Halloween -> {
            val y = h + radius * 2 - progress * h * 0.72f
            val x = p.x * w + wave * p.sway * w
            val alpha = p.peak * 0.8f * if (progress < 0.15f) progress / 0.15f else 1f - (progress - 0.15f) / 0.85f
            drawCircle(holiday.effectColor.copy(alpha = alpha * 0.3f), radius * 2.5f, Offset(x, y))
            drawCircle(holiday.effectColor.copy(alpha = alpha), radius, Offset(x, y))
        }
    }
}

/**
 * A six-armed snowflake with arm length 1, built once: each arm has two pairs
 * of side branches. Drawn as a stroke, scaled to the flake's size.
 */
private val SnowflakePath: Path = Path().apply {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
        moveTo(x1, y1)
        lineTo(x2, y2)
    }
    for (arm in 0 until 6) {
        val angle = arm * PI.toFloat() / 3f
        val c = cos(angle)
        val s = sin(angle)
        // Rotate a point of the upward arm (x, y) by this arm's angle.
        fun rx(x: Float, y: Float) = x * c - y * s
        fun ry(x: Float, y: Float) = x * s + y * c
        line(0f, 0f, rx(0f, -1f), ry(0f, -1f))
        for ((at, reach) in listOf(0.62f to 0.29f, 0.32f to 0.19f)) {
            line(rx(0f, -at), ry(0f, -at), rx(-reach, -at - reach), ry(-reach, -at - reach))
            line(rx(0f, -at), ry(0f, -at), rx(reach, -at - reach), ry(reach, -at - reach))
        }
    }
}

/** 0 at both ends of the cycle, 1 in between, with a [ramp] long fade. */
private fun edgeFade(progress: Float, ramp: Float): Float = when {
    progress < ramp -> progress / ramp
    progress > 1f - ramp -> (1f - progress) / ramp
    else -> 1f
}
