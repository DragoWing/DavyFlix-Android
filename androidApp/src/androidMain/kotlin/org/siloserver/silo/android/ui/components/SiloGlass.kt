package org.siloserver.silo.android.ui.components

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState

// DavyFlix: upstream's glass (#1556) needs a newer Haze and restyles the whole
// app. DavyFlix Control only needs its shapes, so this keeps upstream's names
// and always draws the dense surface that it falls back to. Take upstream's
// file once a sync brings it.

/** The app's content for glass to show, and the [window] it is drawn in. */
internal class GlassBackdrop(val content: HazeState, val window: View)

internal val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

/** A capsule, or a rounded panel when [cornerRadius] is set. */
@Composable
internal fun SiloGlassCapsule(
    @Suppress("UNUSED_PARAMETER") state: HazeState?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = cornerRadius?.let { RoundedCornerShape(it) } ?: CircleShape
    Box(
        modifier
            .background(colors.surfaceContainer.copy(alpha = 0.96f), shape)
            .border(0.75.dp, colors.onSurface.copy(alpha = 0.14f), shape),
    )
}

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
