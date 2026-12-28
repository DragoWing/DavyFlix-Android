package eu.dragowing.davyflix.theme

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * DavyFlix fork: the holiday's light effect over the app's screens and menus:
 * six-armed snowflakes falling and slowly turning at Christmas, four-pointed
 * gold stars twinkling over drifting glitter at New Year, bats flapping
 * across over rising embers at Halloween (see [DavyFlixHoliday]).
 *
 * How much is drawn follows [DavyFlixHolidayMotionSettings] (per device):
 * - Full: the shapes above, at most 30 fps, also while navigating. A [HolidayJankMeter]
 *   watches the frame times; if the screen stutters, the device switches to Light by itself.
 * - Light (default on low-RAM boxes such as a KPN TV+ Box): 12 snowflakes, 12 stars or 6 bats from
 *   one prebuilt bitmap per holiday at 20 fps without glow, frozen while the remote or touch is in use, while a
 *   dialog, sheet or menu window has focus, so scrolling gets the GPU.
 * - Off: nothing; the holiday colours stay.
 *
 * One Canvas in its own graphics layer: only the draw phase reads the clock,
 * so nothing recomposes per frame and the screens below are not re-recorded.
 * No pointer, click or focus modifiers, so touches and D-pad focus pass
 * straight through. Not drawn while a video player is open
 * ([HideHolidayEffects]) or when the system turned animations off.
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
    val motion = DavyFlixHolidayMotionSettings.mode(context)
    if (motion == DavyFlixHolidayMotion.Off) return
    val light = motion == DavyFlixHolidayMotion.Light

    val particles = remember(holiday, tv, light) {
        buildParticles(holiday, count = if (light) LIGHT_COUNT else if (tv) 32 else 26, light = light)
    }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputPaused = light && DavyFlixHolidayEffectsGate.inputPaused
    val running = !light || (windowFocused && !inputPaused)
    val clock = remember { HolidayClock() }
    val view = LocalView.current
    val refreshRate = remember(view) { view.display?.refreshRate ?: 60f }

    if (light && inputPaused) {
        // Resume once the remote or finger has been still for a moment.
        LaunchedEffect(Unit) {
            while (true) {
                val wait = DavyFlixHolidayEffectsGate.lastInputAt + RESUME_AFTER_INPUT_MS - SystemClock.uptimeMillis()
                if (wait <= 0) break
                delay(wait)
            }
            DavyFlixHolidayEffectsGate.inputPaused = false
        }
    }
    LaunchedEffect(holiday, running, light) {
        if (!running) return@LaunchedEffect
        val frame = if (light) LIGHT_FRAME_NANOS else FRAME_NANOS
        val meter = if (!light && DavyFlixHolidayMotionSettings.shouldMeasure(context)) HolidayJankMeter(refreshRate) else null
        val base = clock.seconds
        val start = withFrameNanos { it }
        var last = start
        while (true) {
            withFrameNanos { now ->
                if (meter?.onFrame(now) == true) DavyFlixHolidayMotionSettings.reportStutter(context)
                if (now - last >= frame) {
                    last = now
                    clock.seconds = base + (now - start) / 1_000_000_000f
                }
            }
        }
    }
    val density = LocalDensity.current
    val flake = remember(light, holiday, density) {
        if (light) lightSprite(holiday, density) else null
    }
    Canvas(modifier.fillMaxSize().graphicsLayer()) {
        val t = clock.seconds
        if (light) {
            particles.forEach { drawLight(holiday, it, t, flake) }
        } else {
            particles.forEach { draw(holiday, it, t) }
        }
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

/**
 * Called by the activities for every key and touch event. In the light mode
 * the effect freezes until input has been still for a moment. Cheap: one
 * timestamp, and a state write only when the effect was running.
 */
fun onHolidayEffectsUserInput() {
    DavyFlixHolidayEffectsGate.lastInputAt = SystemClock.uptimeMillis()
    if (!DavyFlixHolidayEffectsGate.inputPaused && DavyFlixThemeState.holiday != null) {
        DavyFlixHolidayEffectsGate.inputPaused = true
    }
}

internal object DavyFlixHolidayEffectsGate {
    var hidden by mutableIntStateOf(0)
    var inputPaused by mutableStateOf(false)
    var lastInputAt = 0L
}

/** The effect's clock; survives pauses so the flakes continue where they froze. */
private class HolidayClock {
    var seconds by mutableFloatStateOf(0f)
}

private const val FRAME_NANOS = 33_000_000L
private const val LIGHT_FRAME_NANOS = 50_000_000L
private const val LIGHT_COUNT = 12
private const val RESUME_AFTER_INPUT_MS = 900L

private enum class Kind { Snow, Star, Glitter, Bat, Ember }

private class Particle(
    val kind: Kind,
    val x: Float,
    val y: Float,
    /** Arm length (snow), radius (star, glitter, ember) or half the wingspan (bat), in dp. */
    val sizeDp: Float,
    val period: Float,
    val phase: Float,
    val sway: Float,
    val peak: Float,
    /** Degrees a snowflake turns over one fall, either way. */
    val spin: Float,
    /** Seconds per wing beat (bat). */
    val flap: Float,
    /** 1 flies to the right, -1 to the left (bat). */
    val dir: Float,
) {
    /** The snowflake's stroke, made once for the screen density instead of every frame. */
    var stroke: Stroke? = null
}

private class Spec(
    val kind: Kind,
    /** Share of the holiday's particle count. */
    val share: Float,
    val size: ClosedFloatingPointRange<Float>,
    val period: ClosedFloatingPointRange<Float>,
)

/**
 * What each holiday draws. Christmas: six-armed snowflakes. New Year:
 * four-pointed gold stars that twinkle and turn, over fine glitter drifting
 * down. Halloween: a few bats flapping across over slow rising embers.
 */
private fun specs(holiday: DavyFlixHoliday): List<Spec> = when (holiday) {
    DavyFlixHoliday.Christmas -> listOf(Spec(Kind.Snow, 1f, 4f..8.5f, 14f..28f))
    DavyFlixHoliday.NewYear -> listOf(
        Spec(Kind.Star, 0.55f, 5f..10f, 3f..7f),
        Spec(Kind.Glitter, 0.45f, 0.9f..1.6f, 16f..28f),
    )
    DavyFlixHoliday.Halloween -> listOf(
        Spec(Kind.Bat, 0.2f, 13f..21f, 16f..26f),
        Spec(Kind.Ember, 0.5f, 1f..2.5f, 16f..30f),
    )
}

/**
 * The light mode: each holiday's own figure, from one prebuilt bitmap ([lightSprite]), no
 * glitter, embers or glow. Snowflakes fall, New Year stars twinkle in place, Halloween bats
 * fly across (half the count, they are larger).
 */
private fun lightSpecs(holiday: DavyFlixHoliday): List<Spec> = when (holiday) {
    DavyFlixHoliday.Christmas -> listOf(Spec(Kind.Snow, 1f, 4f..8f, 16f..28f))
    DavyFlixHoliday.NewYear -> listOf(Spec(Kind.Star, 1f, 6f..10f, 3f..7f))
    DavyFlixHoliday.Halloween -> listOf(Spec(Kind.Bat, 0.5f, 13f..19f, 16f..26f))
}

private fun buildParticles(holiday: DavyFlixHoliday, count: Int, light: Boolean): List<Particle> {
    val random = Random(holiday.ordinal * 7919 + 17)
    fun ClosedFloatingPointRange<Float>.pick() = start + random.nextFloat() * (endInclusive - start)
    return (if (light) lightSpecs(holiday) else specs(holiday)).flatMap { spec ->
        List(maxOf(1, (count * spec.share).toInt())) {
            Particle(
                kind = spec.kind,
                x = random.nextFloat(),
                y = random.nextFloat() * if (spec.kind == Kind.Bat) 0.45f else 0.7f,
                sizeDp = spec.size.pick(),
                period = spec.period.pick(),
                phase = random.nextFloat(),
                sway = (random.nextFloat() - 0.5f) * 0.12f,
                peak = 0.35f + random.nextFloat() * 0.5f,
                spin = (if (random.nextBoolean()) 1f else -1f) * (90f + random.nextFloat() * 180f),
                flap = 0.28f + random.nextFloat() * 0.18f,
                dir = if (random.nextBoolean()) 1f else -1f,
            )
        }
    }
}

private fun DrawScope.draw(holiday: DavyFlixHoliday, p: Particle, t: Float) {
    val w = size.width
    val h = size.height
    val unit = p.sizeDp.dp.toPx()
    val progress = ((t / p.period) + p.phase) % 1f
    val wave = sin(2 * PI.toFloat() * progress)
    val color = holiday.effectColor
    when (p.kind) {
        Kind.Snow -> {
            val y = -unit * 2 + progress * (h + unit * 4)
            val x = p.x * w + wave * p.sway * w
            val alpha = p.peak * edgeFade(progress, 0.08f)
            translate(x, y) {
                rotate(progress * p.spin, pivot = Offset.Zero) {
                    scale(unit, unit, pivot = Offset.Zero) {
                        drawPath(
                            SnowflakePath,
                            color.copy(alpha = alpha),
                            style = p.stroke ?: Stroke(width = 1.3.dp.toPx() / unit, cap = StrokeCap.Round)
                                .also { p.stroke = it },
                        )
                    }
                }
            }
        }
        Kind.Star -> {
            val twinkle = 0.5f + 0.5f * wave
            val alpha = 0.05f + (p.peak - 0.05f) * twinkle * twinkle
            val grow = 0.25f + 0.75f * twinkle
            translate(p.x * w, p.y * h) {
                drawCircle(color.copy(alpha = alpha * 0.25f), unit * 1.1f * grow, Offset.Zero)
                rotate(45f * twinkle, pivot = Offset.Zero) {
                    scale(unit * grow / 10f, unit * grow / 10f, pivot = Offset.Zero) {
                        drawPath(StarPath, color.copy(alpha = alpha))
                    }
                }
            }
        }
        Kind.Glitter -> {
            val y = -unit * 2 + progress * (h + unit * 4)
            val x = p.x * w + wave * p.sway * w
            val alpha = p.peak * edgeFade(progress, 0.08f)
            drawCircle(color.copy(alpha = alpha * 0.3f), unit * 2.2f, Offset(x, y))
            drawCircle(color.copy(alpha = alpha), unit, Offset(x, y))
        }
        Kind.Bat -> {
            // Across the screen and off the other side, with a gentle rise and dip.
            val x = w / 2f + p.dir * (progress - 0.5f) * (w + unit * 4f)
            val y = p.y * h + sin(2 * PI.toFloat() * progress * 2f) * h * 0.03f
            val alpha = p.peak * edgeFade(progress, 0.1f)
            val beat = 0.5f + 0.5f * sin(2 * PI.toFloat() * t / p.flap + p.phase * 6f)
            translate(x, y) {
                scale(p.dir * unit / 32f, (0.35f + 0.65f * beat) * unit / 32f, pivot = Offset.Zero) {
                    translate(-32f, -15f) { drawPath(BatPath, BatColor.copy(alpha = alpha)) }
                }
            }
        }
        Kind.Ember -> {
            val y = h + unit * 2 - progress * h * 0.72f
            val x = p.x * w + wave * p.sway * w
            val alpha = p.peak * 0.8f * if (progress < 0.15f) progress / 0.15f else 1f - (progress - 0.15f) / 0.85f
            drawCircle(color.copy(alpha = alpha * 0.3f), unit * 2.5f, Offset(x, y))
            drawCircle(color.copy(alpha = alpha), unit, Offset(x, y))
        }
    }
}

/**
 * The light mode: no paths, no glow. Every figure is one prebuilt bitmap ([lightSprite]) copied
 * at its place without turning, the cheapest thing a GPU can draw. Stars twinkle by size and
 * alpha; bats beat their wings by squashing the bitmap's height.
 */
private fun DrawScope.drawLight(holiday: DavyFlixHoliday, p: Particle, t: Float, sprite: ImageBitmap?) {
    val w = size.width
    val h = size.height
    val unit = p.sizeDp.dp.toPx()
    val progress = ((t / p.period) + p.phase) % 1f
    val wave = sin(2 * PI.toFloat() * progress)
    fun stamp(x: Float, y: Float, width: Float, height: Float, alpha: Float, tint: Boolean) {
        val dw = width.toInt().coerceAtLeast(2)
        val dh = height.toInt().coerceAtLeast(1)
        drawImage(
            sprite!!,
            dstOffset = IntOffset((x - dw / 2f).toInt(), (y - dh / 2f).toInt()),
            dstSize = IntSize(dw, dh),
            alpha = alpha.coerceIn(0f, 1f),
            colorFilter = if (tint) ColorFilter.tint(holiday.effectColor) else null,
        )
    }
    when {
        sprite == null -> drawCircle(holiday.effectColor.copy(alpha = p.peak), unit, Offset(p.x * w, p.y * h))
        p.kind == Kind.Star -> {
            val twinkle = 0.5f + 0.5f * wave
            val alpha = 0.05f + (p.peak - 0.05f) * twinkle * twinkle
            val side = unit * 2f * (0.4f + 0.6f * twinkle)
            stamp(p.x * w, p.y * h, side, side, alpha, tint = true)
        }
        p.kind == Kind.Bat -> {
            val x = w / 2f + p.dir * (progress - 0.5f) * (w + unit * 4f)
            val y = p.y * h + sin(2 * PI.toFloat() * progress * 2f) * h * 0.03f
            val beat = 0.5f + 0.5f * sin(2 * PI.toFloat() * t / p.flap + p.phase * 6f)
            val width = unit * 2f
            stamp(x, y, width, width * 30f / 64f * (0.35f + 0.65f * beat), p.peak * edgeFade(progress, 0.1f), tint = false)
        }
        else -> {
            val x = p.x * w + wave * p.sway * w
            val y = -unit * 2 + progress * (h + unit * 4)
            val side = unit * 2
            stamp(x, y, side, side, p.peak * edgeFade(progress, 0.08f), tint = true)
        }
    }
}

/**
 * The light mode's figure for [holiday], rendered once into a bitmap: a white six-armed
 * snowflake (tinted), a white four-pointed star (tinted) or a purple bat.
 */
private fun lightSprite(holiday: DavyFlixHoliday, density: Density): ImageBitmap {
    val px = with(density) { (if (holiday == DavyFlixHoliday.Halloween) 48.dp else 24.dp).roundToPx() }.coerceAtLeast(16)
    val heightPx = if (holiday == DavyFlixHoliday.Halloween) (px * 30 / 64).coerceAtLeast(8) else px
    val bitmap = ImageBitmap(px, heightPx)
    val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, canvas, Size(px.toFloat(), heightPx.toFloat())) {
        when (holiday) {
            DavyFlixHoliday.Christmas -> {
                val arm = px / 2f - with(density) { 1.5.dp.toPx() }
                translate(px / 2f, px / 2f) {
                    scale(arm, arm, pivot = Offset.Zero) {
                        drawPath(
                            SnowflakePath,
                            Color.White,
                            style = Stroke(width = with(density) { 1.6.dp.toPx() } / arm, cap = StrokeCap.Round),
                        )
                    }
                }
            }
            DavyFlixHoliday.NewYear -> translate(px / 2f, px / 2f) {
                scale(px / 20f, px / 20f, pivot = Offset.Zero) { drawPath(StarPath, Color.White) }
            }
            DavyFlixHoliday.Halloween -> scale(px / 64f, px / 64f, pivot = Offset.Zero) {
                drawPath(BatPath, BatColor)
            }
        }
    }
    return bitmap
}

/** A four-pointed sparkle of radius 10 around the origin, with a light core. */
private val StarPath: Path = PathParser()
    .parsePathString("M0,-10C0.9,-3.2 3.2,-0.9 10,0C3.2,0.9 0.9,3.2 0,10C-0.9,3.2 -3.2,0.9 -10,0C-3.2,-0.9 -0.9,-3.2 0,-10Z")
    .toPath()

/** A bat silhouette in a 64 × 30 box, wings spread; drawn centred on (32, 15). */
private val BatPath: Path = PathParser()
    .parsePathString(
        "M32,9C33.2,6 34.4,4 34.4,4L35.6,7.6C37.4,7 39.2,7 40.6,8C46,3 54,1 63,3C58,5.4 55.6,9 55.6,13.4" +
            "C52.6,11.4 48.6,11.8 46.2,14.8C44.2,12.8 41.2,12.8 39.2,15.2C37.4,18.8 35.2,22.2 32,25" +
            "C28.8,22.2 26.6,18.8 24.8,15.2C22.8,12.8 19.8,12.8 17.8,14.8C15.4,11.8 11.4,11.4 8.4,13.4" +
            "C8.4,9 6,5.4 1,3C10,1 18,3 23.4,8C24.8,7 26.6,7 28.4,7.6L29.6,4C29.6,4 30.8,6 32,9Z",
    )
    .toPath()

private val BatColor = Color(0xFF8B5CB0)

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
