package eu.dragowing.davyflix.theme

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * DavyFlix fork: how much holiday animation this device draws (Thema →
 * "Feestdag-animaties"). Stored per device, not per profile, because it is
 * about what the hardware can handle. The holiday colours stay in every mode.
 */
enum class DavyFlixHolidayMotion(val id: String, val label: String, val description: String) {
    Full(
        "full",
        "Volledig",
        "Alle vlokjes, sterretjes en vleermuisjes, ook tijdens het navigeren.",
    ),
    Light(
        "light",
        "Licht",
        "Een paar simpele stipjes die even stilstaan tijdens het scrollen, en geen gloed rond de gekozen poster. Voor lichtere tv-kastjes.",
    ),
    Off(
        "off",
        "Uit",
        "Geen animaties. De feestdagkleuren blijven.",
    ),
    ;

    companion object {
        fun fromId(id: String?): DavyFlixHolidayMotion? = entries.firstOrNull { it.id == id }
    }
}

object DavyFlixHolidayMotionSettings {
    private const val PREFS = "davyflix_holiday_motion"
    private const val KEY_MODE = "mode"

    /** The saved choice; null means the device default ([recommended]). */
    private var chosen by mutableStateOf<DavyFlixHolidayMotion?>(null)
    private var loaded = false
    private var lightDevice: Boolean? = null

    /**
     * True in the light mode: the TV cards then drop their focus glow (a large
     * coloured shadow) so scrolling stays smooth on weak boxes.
     */
    var lightUi by mutableStateOf(false)
        private set

    /** Loads the saved mode at app start, so [lightUi] is right from the first frame. */
    fun install(context: Context) {
        mode(context)
    }

    /** The mode in effect on this device. Reading it from Compose follows changes. */
    fun mode(context: Context): DavyFlixHolidayMotion {
        load(context)
        val mode = chosen ?: recommended(context)
        val light = mode == DavyFlixHolidayMotion.Light
        if (lightUi != light) lightUi = light
        return mode
    }

    /** True when the user picked the mode; false while the device default applies. */
    fun isChosen(context: Context): Boolean {
        load(context)
        return chosen != null
    }

    fun select(context: Context, mode: DavyFlixHolidayMotion) {
        load(context)
        chosen = mode
        lightUi = mode == DavyFlixHolidayMotion.Light
        prefs(context).edit().putString(KEY_MODE, mode.id).apply()
    }

    /** Light on low-RAM hardware (TV boxes under ~3.5 GB, phones under ~2.5 GB), few cores or a low refresh rate; else full. */
    fun recommended(context: Context): DavyFlixHolidayMotion =
        if (isLightDevice(context)) DavyFlixHolidayMotion.Light else DavyFlixHolidayMotion.Full

    private fun isLightDevice(context: Context): Boolean = lightDevice ?: detectLightDevice(context).also { lightDevice = it }

    private fun detectLightDevice(context: Context): Boolean = runCatching {
        // An NVIDIA Shield (also the 2 GB tube) handles the full effect easily.
        if (Build.MANUFACTURER.equals("NVIDIA", ignoreCase = true)) return@runCatching false
        val am = context.getSystemService(ActivityManager::class.java)
        if (am?.isLowRamDevice == true) return@runCatching true
        val memory = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        // TV boxes (KPN TV+ Box and the like) pair their RAM with a weak GPU, so they get a higher bar.
        val tv = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        if (memory.totalMem in 1 until if (tv) LIGHT_TV_RAM_BYTES else LIGHT_RAM_BYTES) return@runCatching true
        if (Runtime.getRuntime().availableProcessors() <= 2) return@runCatching true
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        display != null && display.refreshRate in 1f..48f
    }.getOrDefault(false)

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        chosen = DavyFlixHolidayMotion.fromId(prefs(context).getString(KEY_MODE, null))
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Phones with less than ~2.5 GB RAM get the light mode. */
    private const val LIGHT_RAM_BYTES = 2_600_000_000L

    /** TV boxes with less than ~3.5 GB RAM (most boxes except a Shield Pro or newer 4 GB boxes) get the light mode. */
    private const val LIGHT_TV_RAM_BYTES = 3_600_000_000L
}
