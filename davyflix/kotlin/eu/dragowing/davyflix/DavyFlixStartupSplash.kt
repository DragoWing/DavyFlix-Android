package eu.dragowing.davyflix

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.siloserver.silo.common.ui.components.StartupSplashResizeMode

/** Silver from the DavyFlix logo, used for the glow and the ring pulse. */
private val DavyFlixSilver = Color(0xFFD9DCE4)

/** Soft overshoot-free "settle" curve for the logo entrance. */
private val SettleEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** Entrance (fade + scale) and the single pulse that follows it. */
private const val ENTRANCE_MILLIS = 700
private const val PULSE_MILLIS = 900

/** The splash reports completion after the entrance and one pulse. */
private const val INTRO_MILLIS = 1_800L

/**
 * DavyFlix startup splash: replaces the upstream Silo video
 * (`StartupSplashVideo`, which plays `R.raw.startup_splash*.mp4`) with the
 * DavyFlix logo and a short fade, scale and pulse animation.
 *
 * Same parameters as `StartupSplashVideo`, so the call sites in
 * `MainActivity` and `MainTvActivity` only swap the function name and pass the
 * logo. [resizeMode] is accepted for that reason; the logo is always fitted
 * into the box.
 *
 * Timeline: the logo fades in while it scales up from 82%, then pulses once
 * with a silver glow and an expanding ring, and [onPlaybackComplete] fires
 * after [INTRO_MILLIS] (or at [maxVisibleMillis] when that is shorter, and
 * never before [minVisibleMillis]). If the app is still loading after that,
 * the logo keeps breathing gently instead of freezing.
 */
@Composable
fun DavyFlixStartupSplash(
    @DrawableRes logoRes: Int,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") resizeMode: StartupSplashResizeMode = StartupSplashResizeMode.Fit,
    backgroundColor: Color = Color.Black,
    minVisibleMillis: Long = 0L,
    maxVisibleMillis: Long = 0L,
    onPlaybackComplete: () -> Unit = {},
) {
    val currentOnComplete = rememberUpdatedState(onPlaybackComplete)

    val logoAlpha = remember { Animatable(0f) }
    val scale = remember { Animatable(0.82f) }
    val glow = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }

    // Completion runs on its own clock, so it never waits on an animation
    // (for example when animations are turned off in developer options).
    LaunchedEffect(Unit) {
        var visibleFor = maxOf(INTRO_MILLIS, minVisibleMillis)
        if (maxVisibleMillis > 0L) visibleFor = minOf(visibleFor, maxVisibleMillis)
        delay(visibleFor)
        currentOnComplete.value()
    }

    LaunchedEffect(Unit) {
        coroutineScope {
            launch { logoAlpha.animateTo(1f, tween(ENTRANCE_MILLIS, easing = LinearEasing)) }
            scale.animateTo(1f, tween(ENTRANCE_MILLIS, easing = SettleEasing))
        }
        // One pulse: the logo swells slightly, a glow blooms behind it and a
        // thin silver ring travels outward and fades.
        coroutineScope {
            launch {
                scale.animateTo(1.06f, tween(PULSE_MILLIS / 2, easing = FastOutSlowInEasing))
                scale.animateTo(1f, tween(PULSE_MILLIS / 2, easing = FastOutSlowInEasing))
            }
            launch {
                glow.animateTo(1f, tween(PULSE_MILLIS / 2, easing = FastOutSlowInEasing))
                glow.animateTo(0.25f, tween(PULSE_MILLIS / 2, easing = FastOutSlowInEasing))
            }
            ring.animateTo(1f, tween(PULSE_MILLIS, easing = FastOutSlowInEasing))
        }
        // Still on screen (the app is loading): keep breathing softly.
        coroutineScope {
            launch {
                scale.animateTo(
                    1.03f,
                    infiniteRepeatable(tween(1_200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                )
            }
            glow.animateTo(
                0.6f,
                infiniteRepeatable(tween(1_200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier.background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        // The callers size this box 16:9; the logo is a circle, so it takes
        // most of the height and leaves room for the pulse.
        val logoSize = minOf(maxWidth, maxHeight) * 0.72f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val logoRadius = logoSize.toPx() / 2f
                    val glowAlpha = glow.value * logoAlpha.value
                    if (glowAlpha > 0f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    DavyFlixSilver.copy(alpha = 0.28f * glowAlpha),
                                    Color.Transparent,
                                ),
                                center = center,
                                radius = logoRadius * 1.6f,
                            ),
                            radius = logoRadius * 1.6f,
                            center = center,
                        )
                    }
                    val progress = ring.value
                    if (progress > 0f && progress < 1f) {
                        drawCircle(
                            color = DavyFlixSilver.copy(alpha = 0.55f * (1f - progress)),
                            radius = logoRadius * (0.92f + 0.5f * progress),
                            center = center,
                            style = Stroke(width = logoRadius * 0.035f),
                        )
                    }
                },
        )
        Image(
            painter = painterResource(logoRes),
            contentDescription = "DavyFlix",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(logoSize)
                .graphicsLayer {
                    alpha = logoAlpha.value
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}
