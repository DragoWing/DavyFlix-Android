package eu.dragowing.davyflix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Server setup for a build locked to [DavyFlixServer]: no address field and no
 * host, only progress while the app connects, then sign-in. On a failure it
 * shows the reason and one retry button (focused, so a TV remote reaches it).
 * Plain HTTP needs no separate consent: the build itself names the server.
 */
@Composable
fun DavyFlixServerConnecting(
    isLoading: Boolean,
    error: String?,
    needsCleartextConsent: Boolean,
    onConfirmCleartext: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(needsCleartextConsent) {
        if (needsCleartextConsent) onConfirmCleartext()
    }
    val retryFocus = remember { FocusRequester() }
    val failed = !isLoading && error != null
    LaunchedEffect(failed) {
        if (failed) runCatching { retryFocus.requestFocus() }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (failed) {
                Text(
                    "Kan geen verbinding maken met DavyFlix",
                    color = Color.White,
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center,
                )
                Text(
                    error.orEmpty(),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onRetry,
                    modifier = Modifier.focusRequester(retryFocus),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                ) {
                    Text("Opnieuw proberen")
                }
            } else {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(40.dp))
                Text("Verbinden met DavyFlix…", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
            }
        }
    }
}
