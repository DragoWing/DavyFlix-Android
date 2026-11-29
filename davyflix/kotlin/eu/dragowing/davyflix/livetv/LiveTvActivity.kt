package eu.dragowing.davyflix.livetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Hosts [LiveTvScreen] full screen. Android TV opens it from the top menu and
 * the profile menu; the phone shows the same screen as a tab instead.
 */
class LiveTvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = LiveTv.isTv(this)
        setContent {
            LiveTvTheme {
                Surface(color = LiveTvBackground, modifier = Modifier.fillMaxSize()) {
                    LiveTvScreen(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                        isTv = isTv,
                        contentPadding = PaddingValues(top = if (isTv) 24.dp else 0.dp, bottom = if (isTv) 16.dp else 0.dp),
                        onBack = { finish() },
                    )
                }
            }
        }
    }
}
