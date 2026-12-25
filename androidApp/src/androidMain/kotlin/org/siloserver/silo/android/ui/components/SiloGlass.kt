package org.siloserver.silo.android.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

// DavyFlix: upstream's glass (#1556) for our Haze 1.6. Upstream's Haze 2 also bends the backdrop at the edges and needs
// a newer Kotlin and Compose. The blur, the colours and the lit rim are upstream's. Take upstream's file once a sync
// brings its Haze.

/** Whether this Android can blur and tone what is behind the glass (runtime shaders). */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal val supportsLiquidGlass: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** The app's content for glass to show, and the [window] it is drawn in. */
internal class GlassBackdrop(val content: HazeState, val window: View)

/**
 * What sheets, dialogs and menus show through, registered by the navigation root and the remotes.
 * Null where the app can't be sampled, such as over video: they then use the dense dark surface.
 */
internal val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/**
 * A capsule of dark glass over the content registered on [state], or a rounded panel when [cornerRadius] is set.
 * [corner] gives the radius in pixels for a height in pixels, for a shape that changes while it is drawn.
 * Below Android 13, or without a [state], this is the dense dark surface, so labels stay legible.
 */
@Composable
internal fun SiloGlassCapsule(
    state: HazeState?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    corner: ((height: Float) -> Float)? = null,
) {
    if (state == null || !supportsLiquidGlass) {
        val colors = MaterialTheme.colorScheme
        val shape = cornerRadius?.let { RoundedCornerShape(it) } ?: CircleShape
        Box(
            modifier
                .background(colors.surfaceContainer.copy(alpha = 0.96f), shape)
                .border(0.75.dp, colors.onSurface.copy(alpha = 0.14f), shape),
        )
        return
    }
    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .outset(EdgeOutset)
                .glassMaterial(cornerRadius, corner)
                .padding(EdgeOutset)
                .hazeEffect(state) {
                    blurRadius = GlassBlurRadius
                    noiseFactor = 0f
                    tints = emptyList()
                },
        )
    }
}

/** Lays the content out [by] larger on every side without changing the reported size. */
private fun Modifier.outset(by: Dp): Modifier = layout { measurable, constraints ->
    val px = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(px * 2, px * 2))
    layout(placeable.width - px * 2, placeable.height - px * 2) { placeable.place(-px, -px) }
}

// Room for the hairline outline, which sits just outside the capsule.
private val EdgeOutset = 2.dp
private val GlassBlurRadius = 28.dp

/** Glass samples the page without a window's dim, so bright posters would wash out the text on it. */
internal val GlassPanelScrim = Color.Black.copy(alpha = 0.34f)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Modifier.glassMaterial(cornerRadius: Dp?, corner: ((Float) -> Float)?): Modifier {
    val shader = remember { RuntimeShader(GlassMaterialShader) }
    return graphicsLayer {
        val inset = EdgeOutset.toPx()
        shader.setFloatUniform("capsule", inset, inset, size.width - inset, size.height - inset)
        val capsuleRadius = (size.minDimension - inset * 2) / 2f
        val radius = corner?.invoke(size.height - inset * 2) ?: cornerRadius?.toPx() ?: capsuleRadius
        shader.setFloatUniform("cornerRadius", radius.coerceIn(1f, capsuleRadius.coerceAtLeast(1f)))
        shader.setFloatUniform("unit", density)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}

/**
 * The colours of iOS's dark regular glass, as upstream measured them for panels that hold text.
 * Luminance follows a curve that lifts black and holds white down to a mid grey. The rim is lit
 * from above and below, and not at the sides.
 */
private const val GlassMaterialShader = """
uniform shader content;
uniform float4 capsule;
uniform float cornerRadius;
uniform float unit;
float roundedDistance(float2 fromCenter, float2 halfSize, float radius) {
    float2 q = abs(fromCenter) - (halfSize - radius);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}
float2 roundedNormal(float2 fromCenter, float2 halfSize, float radius) {
    float2 q = max(abs(fromCenter) - (halfSize - radius), 0.0);
    return sign(fromCenter) * q / max(length(q), 0.001);
}
half4 main(float2 p) {
    half4 source = content.eval(p);
    float2 halfSize = (capsule.zw - capsule.xy) * 0.5;
    float2 fromCenter = p - (capsule.xy + capsule.zw) * 0.5;
    float distance = roundedDistance(fromCenter, halfSize, cornerRadius);
    // A dark hairline just outside the sides, none along the top and bottom.
    float upright = abs(roundedNormal(fromCenter, halfSize, cornerRadius).y);
    float outline = clamp(0.7 * unit + 0.5 - distance, 0.0, 1.0) * 0.55 * (1.0 - pow(upright, 1.3));
    half coverage = half(clamp(0.5 - distance, 0.0, 1.0));
    if (coverage <= 0.0) return half4(0.0, 0.0, 0.0, half(outline));

    // Where nothing is behind the glass it is the glass over black.
    float3 color = source.a > 0.0 ? float3(source.rgb / source.a) : float3(0.0);
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float toned = 0.14 + 0.80 * luma - 0.44 * luma * luma;
    float3 glass = toned + 0.9 * (color - luma);

    float depth = max(-distance, 0.0) / unit;
    float rim = 0.2 * max(0.0, 1.0 - depth / 1.23) + 0.063 * exp(-depth / 2.6);
    glass += rim * pow(upright, 2.5) * (1.0 - 0.6 * toned);
    return half4(half3(clamp(glass, 0.0, 1.0)) * coverage, max(coverage, half(outline)));
}
"""

/** One button in its own capsule, over artwork or a page without the shared header. */
@Composable
internal fun TopBarGlassButton(
    glass: HazeState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        SiloGlassCapsule(glass, Modifier.matchParentSize())
        TopBarIconButton(onClick, isActive = isActive, content = content)
    }
}
