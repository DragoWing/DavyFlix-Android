package eu.dragowing.davyflix.avatar

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.dragowing.davyflix.theme.DavyFlixThemeState
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import org.siloserver.silo.common.i18n.text
import org.siloserver.silo.common.ui.components.FarmAvatar
import org.siloserver.silo.common.ui.components.ProfileAvatarRef
import org.siloserver.silo.common.ui.components.ThumbhashImage
import org.siloserver.silo.common.ui.components.avatarRef
import org.siloserver.silo.common.ui.components.profileAvatarDisplayText
import org.siloserver.silo.common.ui.components.rememberFarmAvatars
import org.siloserver.silo.common.ui.components.rememberProfileAvatarImage
import org.siloserver.silo.model.profile.ActiveProfileStore
import org.siloserver.silo.model.profile.Profile
import org.siloserver.silo.model.profile.ProfilesResponse
import org.siloserver.silo.model.profile.UpdateProfileRequest
import org.siloserver.silo.network.ApiResult
import org.siloserver.silo.network.api.ProfileApi
import org.siloserver.silo.network.getOrNull
import org.siloserver.silo.repository.ProfileRepository

/**
 * DavyFlix fork: "Avatar kiezen", one activity for the phone and the TV. Every
 * profile changes its own avatar here; upstream only lets the household's
 * primary profile do that, in the profile editor. The phone also uploads an own
 * photo.
 */
class DavyFlixAvatarActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        setContent {
            val palette = DavyFlixThemeState.palette
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = palette.accent,
                    onPrimary = palette.onAccent,
                    background = palette.background,
                    onBackground = TextPrimary,
                    surface = palette.surfaceElevated,
                    onSurface = TextPrimary,
                    onSurfaceVariant = TextSecondary,
                ),
            ) {
                Surface(color = palette.background, modifier = Modifier.fillMaxSize()) {
                    AvatarScreen(isTv = isTv, onBack = { finish() })
                }
            }
        }
    }

    companion object {
        const val LABEL = "Avatar kiezen"

        /** Goes up with every saved avatar, so an open screen reads the profile again. */
        var revision by mutableIntStateOf(0)
            internal set

        fun open(context: Context) {
            context.startActivity(
                Intent(context, DavyFlixAvatarActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0),
            )
        }
    }
}

private val TextPrimary = Color(0xFFEDEDED)
private val TextSecondary = TextPrimary.copy(alpha = 0.66f)

@Composable
private fun AvatarScreen(isTv: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val api = remember { GlobalContext.get().get<ProfileApi>() }
    val repository = remember { GlobalContext.get().get<ProfileRepository>() }
    var household by remember { mutableStateOf<ProfilesResponse?>(null) }
    var profile by remember { mutableStateOf<Profile?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val activeId = repository.getActiveProfileId()
        household = api.listProfiles().getOrNull()
        profile = household?.profiles?.firstOrNull { it.id == activeId }
        failed = profile == null
    }

    fun save(change: suspend (Profile) -> ApiResult<Profile>?) {
        val current = profile ?: return
        if (saving) return
        saving = true
        scope.launch {
            try {
                val saved = change(current)?.getOrNull()
                if (saved == null) {
                    Toast.makeText(context, "Avatar kon niet worden opgeslagen.", Toast.LENGTH_SHORT).show()
                } else {
                    profile = saved
                    DavyFlixAvatarActivity.revision++
                    GlobalContext.get().get<ActiveProfileStore>().refresh(force = true)
                }
            } finally {
                saving = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = if (isTv) 56.dp else 20.dp, vertical = if (isTv) 28.dp else 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!isTv) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Terug", tint = TextPrimary)
                }
                Spacer(Modifier.width(4.dp))
            }
            Column {
                Text("Jouw avatar", color = TextPrimary, fontSize = if (isTv) 30.sp else 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (isTv) {
                        "Kies een avatar voor dit profiel. Een eigen foto uploaden kan in de telefoon-app en op de website."
                    } else {
                        "Kies een avatar voor dit profiel of upload een eigen foto. Je ziet hem ook op de website en op tv."
                    },
                    color = TextSecondary,
                    fontSize = if (isTv) 15.sp else 14.sp,
                )
            }
        }
        val current = profile
        val response = household
        when {
            failed -> Text(
                "Je profiel kon niet worden geladen. Ga terug en probeer het opnieuw.",
                color = TextPrimary,
                modifier = Modifier.padding(top = 24.dp),
            )
            current == null || response == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> AvatarChoices(
                profile = current,
                canChoose = response.farmAvatarsSupported,
                canUpload = CAN_PICK_PHOTO && response.avatarUploadEnabled,
                isTv = isTv,
                saving = saving,
                // The request acts as the active profile, which may change its own avatar.
                onChoose = { preset -> save { repository.updateActiveProfile(UpdateProfileRequest(avatar = preset.ref)) } },
                onUpload = { uri -> save { active -> readAvatarPhoto(context, uri)?.let { api.uploadAvatar(active.id, it) } } },
            )
        }
    }
}

@Composable
private fun AvatarChoices(
    profile: Profile,
    canChoose: Boolean,
    canUpload: Boolean,
    isTv: Boolean,
    saving: Boolean,
    onChoose: (FarmAvatar) -> Unit,
    onUpload: (android.net.Uri) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val avatars = if (canChoose) rememberFarmAvatars(profile.avatar) else null
    val loaded = avatars?.loaded == true

    LazyVerticalGrid(
        columns = if (isTv) GridCells.Fixed(8) else GridCells.Adaptive(minSize = 76.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 16.dp),
    ) {
        if (!isTv) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AvatarPicture(profile.avatarRef(), profile.name, Modifier.size(96.dp))
                    Spacer(Modifier.width(16.dp))
                    if (canUpload) UploadButton(saving, onUpload)
                }
            }
        }
        if (avatars != null && loaded) {
            avatars.categories.forEachIndexed { index, category ->
                item(key = category.id, span = { GridItemSpan(maxLineSpan) }) {
                    Text(category.label.text(), color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                items(category.presets, key = { it.id }) { preset ->
                    val first = index == 0 && preset == category.presets.first()
                    AvatarChoice(
                        avatar = avatars.picture(preset),
                        label = preset.label.text(),
                        selected = preset.ref == profile.avatar,
                        modifier = if (first) Modifier.focusRequester(firstFocus) else Modifier,
                        onClick = { onChoose(preset) },
                    )
                }
            }
        }
    }
    if (isTv && loaded) {
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    }
}

@Composable
private fun UploadButton(saving: Boolean, onUpload: (android.net.Uri) -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUpload(uri)
    }
    Button(
        enabled = !saving,
        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    ) {
        Text(if (saving) "Bezig met opslaan…" else "Eigen foto uploaden")
    }
}

@Composable
private fun AvatarChoice(
    avatar: ProfileAvatarRef,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, label = "avatarScale")
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        color = Color.Transparent,
        border = when {
            focused -> BorderStroke(3.dp, Color.White)
            selected -> BorderStroke(3.dp, DavyFlixThemeState.palette.accent)
            else -> null
        },
        modifier = modifier.aspectRatio(1f).scale(scale),
    ) {
        AvatarPicture(avatar, label, Modifier.fillMaxSize().padding(5.dp))
    }
}

@Composable
private fun AvatarPicture(avatar: ProfileAvatarRef, name: String, modifier: Modifier) {
    val image = rememberProfileAvatarImage(avatar)
    Box(modifier.clip(CircleShape), contentAlignment = Alignment.Center) {
        if (image != null) {
            ThumbhashImage(
                url = image.url,
                thumbhash = null,
                contentDescription = name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                transparent = true,
                cacheKey = image.cacheKey,
                onError = image.onLoadFailed,
            )
        } else {
            Text(profileAvatarDisplayText(avatar, name), color = TextPrimary, fontSize = 22.sp)
        }
    }
}
