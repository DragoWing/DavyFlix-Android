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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * DavyFlix fork: the holiday's light effect over the app's screens and menus:
 * six-armed snowflakes falling and slowly turning at Christmas, four-pointed
 * gold stars twinkling over small stars drifting down at New Year, beating hearts
 * among hearts floating up on Valentine's Day, painted eggs swaying over hopping bunnies at Easter, bats flapping
 * across over small bats rising at Halloween (see [DavyFlixHoliday]).
 *
 * How much is drawn follows [DavyFlixHolidayMotionSettings] (per device):
 * - Full: the shapes above, at most 30 fps, also while navigating. A [HolidayJankMeter]
 *   watches the frame times; if the screen stutters, the device switches to Light by itself.
 * - Light (default on low-RAM boxes such as a KPN TV+ Box): 12 snowflakes, stars, hearts, eggs or bats from
 *   prebuilt bitmaps at 20 fps without glow, frozen while the remote or touch is in use, while a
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
    val sprites = remember(light, holiday, density) {
        if (light) lightSprites(holiday, density) else null
    }
    Canvas(modifier.fillMaxSize().graphicsLayer()) {
        val t = clock.seconds
        if (sprites != null) {
            particles.forEach { drawLight(holiday, it, t, sprites[it.variant % sprites.size]) }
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

private enum class Kind { Snow, Star, FallingStar, Heart, RisingHeart, Egg, Bunny, Bat, RisingBat }

private class Particle(
    val kind: Kind,
    val x: Float,
    val y: Float,
    /** Arm length (snow), radius (star, heart), half the height (egg) or half the width (bat, bunny), in dp. */
    val sizeDp: Float,
    val period: Float,
    val phase: Float,
    val sway: Float,
    val peak: Float,
    /** Degrees a snowflake turns over one fall, either way. */
    val spin: Float,
    /** Seconds per wing beat (bat); heartbeats and hops are a multiple of it. */
    val flap: Float,
    /** 1 flies to the right, -1 to the left (bat, bunny). */
    val dir: Float,
    /** Which of the egg colours. */
    val variant: Int,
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
 * four-pointed gold stars that twinkle and turn, over small stars drifting
 * down. Valentine's Day: hearts beating in place among hearts floating up in
 * a slow sway. Easter: painted eggs swaying in place over a few bunnies
 * hopping along the bottom. Halloween: a few bats flapping across over small bats rising slowly.
 * Only the holiday's own figure, no dots.
 */
private fun specs(holiday: DavyFlixHoliday): List<Spec> = when (holiday) {
    DavyFlixHoliday.Christmas -> listOf(Spec(Kind.Snow, 1f, 4f..8.5f, 14f..28f))
    DavyFlixHoliday.NewYear -> listOf(
        Spec(Kind.Star, 0.55f, 5f..10f, 3f..7f),
        Spec(Kind.FallingStar, 0.45f, 5f..7.5f, 16f..28f),
    )
    DavyFlixHoliday.Valentine -> listOf(
        Spec(Kind.Heart, 0.3f, 9f..15f, 7f..12f),
        Spec(Kind.RisingHeart, 0.55f, 6f..10f, 15f..26f),
    )
    DavyFlixHoliday.Easter -> listOf(
        Spec(Kind.Egg, 0.6f, 8f..13f, 7f..12f),
        Spec(Kind.Bunny, 0.12f, 18f..25f, 18f..28f),
    )
    DavyFlixHoliday.Halloween -> listOf(
        Spec(Kind.Bat, 0.2f, 13f..21f, 16f..26f),
        Spec(Kind.RisingBat, 0.5f, 7f..11f, 16f..30f),
    )
}

/**
 * The light mode: only the moving layer, from prebuilt bitmaps ([lightSprites]) without
 * glow. Snowflakes and New Year stars drift down, hearts float up, eggs bob in place, Halloween bats rise.
 */
private fun lightSpecs(holiday: DavyFlixHoliday): List<Spec> = when (holiday) {
    DavyFlixHoliday.Christmas -> listOf(Spec(Kind.Snow, 1f, 4f..8f, 16f..28f))
    DavyFlixHoliday.NewYear -> listOf(Spec(Kind.FallingStar, 1f, 5.5f..9f, 16f..28f))
    DavyFlixHoliday.Valentine -> listOf(Spec(Kind.RisingHeart, 1f, 6.5f..11f, 16f..28f))
    DavyFlixHoliday.Easter -> listOf(Spec(Kind.Egg, 1f, 8f..13f, 8f..13f))
    DavyFlixHoliday.Halloween -> listOf(Spec(Kind.RisingBat, 1f, 7f..12f, 16f..30f))
}

private fun buildParticles(holiday: DavyFlixHoliday, count: Int, light: Boolean): List<Particle> {
    val random = Random(holiday.id.hashCode())
    fun ClosedFloatingPointRange<Float>.pick() = start + random.nextFloat() * (endInclusive - start)
    return (if (light) lightSpecs(holiday) else specs(holiday)).flatMap { spec ->
        List(maxOf(1, (count * spec.share).toInt())) { index ->
            Particle(
                kind = spec.kind,
                x = random.nextFloat(),
                y = random.nextFloat() * when (spec.kind) {
                    Kind.Bat -> 0.45f
                    Kind.Egg -> 0.88f
                    else -> 0.7f
                },
                sizeDp = spec.size.pick(),
                period = spec.period.pick(),
                phase = random.nextFloat(),
                sway = (random.nextFloat() - 0.5f) * 0.12f,
                peak = 0.35f + random.nextFloat() * 0.5f,
                spin = (if (random.nextBoolean()) 1f else -1f) * (90f + random.nextFloat() * 180f),
                flap = 0.28f + random.nextFloat() * 0.18f,
                dir = if (random.nextBoolean()) 1f else -1f,
                variant = index,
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
        Kind.FallingStar -> {
            val y = -unit * 2 + progress * (h + unit * 4)
            val x = p.x * w + wave * p.sway * w
            translate(x, y) {
                rotate(progress * p.spin, pivot = Offset.Zero) {
                    scale(unit / 10f, unit / 10f, pivot = Offset.Zero) {
                        drawPath(StarPath, color.copy(alpha = p.peak * edgeFade(progress, 0.08f)))
                    }
                }
            }
        }
        Kind.Heart -> {
            val beat = heartbeat((t / (p.flap * 4f) + p.phase) % 1f)
            translate(p.x * w, p.y * h) {
                scale(unit * beat / 10f, unit * beat / 10f, pivot = Offset.Zero) {
                    drawPath(HeartPath, color.copy(alpha = p.peak * edgeFade(progress, 0.2f)))
                }
            }
        }
        Kind.RisingHeart -> {
            val y = h + unit * 2 - progress * (h + unit * 4)
            translate(p.x * w + wave * p.sway * w, y) {
                rotate(p.dir * 12f * wave, pivot = Offset.Zero) {
                    scale(unit / 10f, unit / 10f, pivot = Offset.Zero) {
                        drawPath(HeartPath, color.copy(alpha = p.peak * edgeFade(progress, 0.1f)))
                    }
                }
            }
        }
        Kind.Egg -> {
            val sway = sin(4 * PI.toFloat() * progress)
            translate(p.x * w, eggY(p, h, unit, progress)) {
                rotate(p.dir * 12f * sway, pivot = Offset.Zero) {
                    scale(unit / 10f, unit / 10f, pivot = Offset.Zero) {
                        drawEgg(p.variant, p.peak * edgeFade(progress, 0.2f))
                    }
                }
            }
        }
        Kind.Bunny -> {
            // Hops along the bottom edge and off the other side.
            val hop = abs(sin(PI.toFloat() * (t / (p.flap * 3.2f) + p.phase)))
            val x = w / 2f + p.dir * (progress - 0.5f) * (w + unit * 4f)
            val y = h - unit * 0.85f - hop * unit * 0.7f
            translate(x, y) {
                scale(p.dir * unit / 32f, unit / 32f, pivot = Offset.Zero) {
                    rotate(4f - 12f * hop, pivot = Offset.Zero) {
                        translate(-32f, -24f) {
                            drawPath(BunnyPath, BunnyColor.copy(alpha = p.peak * edgeFade(progress, 0.1f)))
                        }
                    }
                }
            }
        }
        Kind.Bat -> {
            // Across the screen and off the other side, with a gentle rise and dip.
            val x = w / 2f + p.dir * (progress - 0.5f) * (w + unit * 4f)
            val y = p.y * h + sin(2 * PI.toFloat() * progress * 2f) * h * 0.03f
            val alpha = p.peak * edgeFade(progress, 0.1f)
            translate(x, y) {
                scale(p.dir * unit / 32f, wingBeat(p, t) * unit / 32f, pivot = Offset.Zero) {
                    translate(-32f, -15f) { drawPath(BatPath, BatColor.copy(alpha = alpha)) }
                }
            }
        }
        Kind.RisingBat -> {
            val y = h + unit * 2 - progress * h * 0.72f
            val x = p.x * w + wave * p.sway * w
            translate(x, y) {
                scale(unit / 32f, wingBeat(p, t) * unit / 32f, pivot = Offset.Zero) {
                    translate(-32f, -15f) { drawPath(BatPath, BatColor.copy(alpha = risingAlpha(p, progress))) }
                }
            }
        }
    }
}

/** The size of a beating heart over one cycle: two beats, then a rest. */
private fun heartbeat(cycle: Float): Float {
    fun bump(at: Float, height: Float) = height * (1f - abs(cycle - at) / 0.12f).coerceAtLeast(0f)
    return 0.82f + bump(0.14f, 0.28f) + bump(0.38f, 0.2f)
}

/** An egg bobs a little around its own place. */
private fun eggY(p: Particle, h: Float, unit: Float, progress: Float): Float =
    unit + p.y * h - unit * 0.35f * sin(4 * PI.toFloat() * progress)

/** A painted egg of half-height 10 around the origin: a pastel shell with a zigzag and a band. */
private fun DrawScope.drawEgg(variant: Int, alpha: Float) {
    drawPath(EggPath, EggColors[variant % EggColors.size].copy(alpha = alpha))
    drawPath(EggPaintPath, EggPaintColor.copy(alpha = alpha), style = EggPaintStroke)
}

/** How far a bat's wings are spread vertically at [t]: 1 is fully open. */
private fun wingBeat(p: Particle, t: Float): Float =
    0.675f + 0.325f * sin(2 * PI.toFloat() * t / p.flap + p.phase * 6f)

/** Quickly in, then slowly out while rising. */
private fun risingAlpha(p: Particle, progress: Float): Float =
    p.peak * 0.8f * if (progress < 0.15f) progress / 0.15f else 1f - (progress - 0.15f) / 0.85f

/**
 * The light mode: no paths, no glow. Every figure is a prebuilt bitmap ([lightSprites]) copied
 * at its place without turning, the cheapest thing a GPU can draw. Bats beat their wings by
 * squashing the bitmap's height.
 */
private fun DrawScope.drawLight(holiday: DavyFlixHoliday, p: Particle, t: Float, sprite: ImageBitmap) {
    val h = size.height
    val unit = p.sizeDp.dp.toPx()
    val progress = ((t / p.period) + p.phase) % 1f
    val bat = p.kind == Kind.RisingBat
    val egg = p.kind == Kind.Egg
    val sway = if (egg) 0f else sin(2 * PI.toFloat() * progress) * p.sway * size.width
    val x = p.x * size.width + sway
    val y = when (p.kind) {
        Kind.RisingBat -> h + unit * 2 - progress * h * 0.72f
        Kind.RisingHeart -> h + unit * 2 - progress * (h + unit * 4)
        Kind.Egg -> eggY(p, h, unit, progress)
        else -> -unit * 2 + progress * (h + unit * 4)
    }
    val width = (unit * 2).toInt().coerceAtLeast(2)
    val height = if (bat) (unit * 2 * 30f / 64f * wingBeat(p, t)).toInt().coerceAtLeast(1) else width
    drawImage(
        sprite,
        dstOffset = IntOffset((x - width / 2f).toInt(), (y - height / 2f).toInt()),
        dstSize = IntSize(width, height),
        alpha = if (bat) risingAlpha(p, progress) else p.peak * edgeFade(progress, if (egg) 0.2f else 0.08f),
        colorFilter = if (bat || egg) null else ColorFilter.tint(holiday.effectColor),
    )
}

/** The light mode's bitmaps for [holiday]: one, or one per colour for the Easter eggs. */
private fun lightSprites(holiday: DavyFlixHoliday, density: Density): List<ImageBitmap> =
    List(if (holiday == DavyFlixHoliday.Easter) EggColors.size else 1) { lightSprite(holiday, density, it) }

/**
 * The light mode's figure for [holiday], rendered once into a bitmap: a white six-armed
 * snowflake, four-pointed star or heart (tinted), a painted egg or a purple bat.
 */
private fun lightSprite(holiday: DavyFlixHoliday, density: Density, variant: Int): ImageBitmap {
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
            DavyFlixHoliday.Valentine -> translate(px / 2f, px / 2f) {
                scale(px / 20f, px / 20f, pivot = Offset.Zero) { drawPath(HeartPath, Color.White) }
            }
            DavyFlixHoliday.Easter -> translate(px / 2f, px / 2f) {
                scale(px / 20f, px / 20f, pivot = Offset.Zero) { drawEgg(variant, 1f) }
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

/** A heart in a box of 20 around the origin. */
private val HeartPath: Path = PathParser()
    .parsePathString(
        "M0,9C-6,4.5 -10,0.8 -10,-3.4C-10,-6.8 -7.4,-9 -4.8,-9C-2.6,-9 -0.9,-7.8 0,-5.8" +
            "C0.9,-7.8 2.6,-9 4.8,-9C7.4,-9 10,-6.8 10,-3.4C10,0.8 6,4.5 0,9Z",
    )
    .toPath()

/** An egg of half-height 10 around the origin, and the zigzag and band painted on it. */
private val EggPath: Path = PathParser()
    .parsePathString("M0,-10C4,-10 7.5,-3 7.5,2.5C7.5,7 4.2,10 0,10C-4.2,10 -7.5,7 -7.5,2.5C-7.5,-3 -4,-10 0,-10Z")
    .toPath()
private val EggPaintPath: Path = PathParser()
    .parsePathString("M-6.9,0.2L-4.6,-2L-2.3,0.2L0,-2L2.3,0.2L4.6,-2L6.9,0.2M-6.9,4.6L6.9,4.6")
    .toPath()
private val EggPaintStroke = Stroke(width = 1.5f)
private val EggPaintColor = Color(0xFFFFFAF0)
private val EggColors = listOf(Color(0xFFF4A3BF), Color(0xFF8FCDEA), Color(0xFFF3CF63))

/** A bunny facing right in a 64 × 48 box; drawn centred on (32, 24). */
private val BunnyPath: Path = PathParser()
    .parsePathString(
        "M7,33a19,13 0 1,1 38,0a19,13 0 1,1 -38,0ZM38,22a9.5,9 0 1,1 19,0a9.5,9 0 1,1 -19,0ZM2,29a5,5 0 1,1 10,0a5,5 0 1,1 -10,0Z" +
            "M11,44a9,3.5 0 1,1 18,0a9,3.5 0 1,1 -18,0ZM35,44a6,3 0 1,1 12,0a6,3 0 1,1 -12,0Z" +
            "M43,16C37,11 33,4 35,1.5C38,0 45,7 48,14ZM47,14C44,8 44,1 47,0.5C50.5,1 53,8 52,15Z",
    )
    .toPath()
private val BunnyColor = Color(0xFFEFE3D3)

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
