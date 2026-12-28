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
        "Een paar sneeuwvlokjes, sterretjes, hartjes, paaseitjes of vleermuisjes die even stilstaan tijdens het scrollen, en geen gloed rond de gekozen poster. Voor lichtere tv's en kastjes; gaat vanzelf aan als het beeld hapert.",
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
    private const val KEY_AUTO_LIGHT = "auto_light"
    private const val KEY_CHOICE_VERSION = "choice_version"

    /**
     * Bumped when the device default changes: a choice saved under an older version is
     * dropped once, so a device that picked "Volledig" when that was still the (wrong)
     * recommendation follows the new default. Picking again afterwards sticks.
     */
    private const val CHOICE_VERSION = 2

    /** The saved choice; null means the device default ([recommended]). */
    private var chosen by mutableStateOf<DavyFlixHolidayMotion?>(null)

    /** Set once the full effect measurably stuttered on this device ([reportStutter]). */
    private var autoLight by mutableStateOf(false)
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
    fun recommended(context: Context): DavyFlixHolidayMotion {
        load(context)
        return if (autoLight || isLightDevice(context)) DavyFlixHolidayMotion.Light else DavyFlixHolidayMotion.Full
    }

    /**
     * The full effect stuttered on this device (see [HolidayJankMeter]): from now on the device
     * default is Light. A mode the user picked stays; an NVIDIA Shield is never downgraded.
     */
    fun reportStutter(context: Context) {
        load(context)
        if (chosen != null || autoLight || isShield()) return
        autoLight = true
        prefs(context).edit().putBoolean(KEY_AUTO_LIGHT, true).apply()
        mode(context)
    }

    /** Whether the jank meter should watch this device at all. */
    fun shouldMeasure(context: Context): Boolean {
        load(context)
        return chosen == null && !autoLight && !isShield()
    }

    /** This device's RAM in GB with one decimal, shown next to the recommendation; null if unknown. */
    fun totalRamGb(context: Context): String? = runCatching {
        val am = context.getSystemService(ActivityManager::class.java) ?: return@runCatching null
        val memory = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        if (memory.totalMem <= 0) null else String.format(java.util.Locale.GERMANY, "%.1f", memory.totalMem / 1_000_000_000.0)
    }.getOrNull()

    private fun isShield() = Build.MANUFACTURER.equals("NVIDIA", ignoreCase = true)

    private fun isLightDevice(context: Context): Boolean = lightDevice ?: detectLightDevice(context).also { lightDevice = it }

    private fun detectLightDevice(context: Context): Boolean = runCatching {
        // An NVIDIA Shield (also the 2 GB tube) handles the full effect easily.
        if (isShield()) return@runCatching false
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
        val prefs = prefs(context)
        if (prefs.getInt(KEY_CHOICE_VERSION, 1) < CHOICE_VERSION) {
            prefs.edit().remove(KEY_MODE).putInt(KEY_CHOICE_VERSION, CHOICE_VERSION).apply()
        }
        chosen = DavyFlixHolidayMotion.fromId(prefs.getString(KEY_MODE, null))
        autoLight = prefs.getBoolean(KEY_AUTO_LIGHT, false)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Phones with less than ~2.5 GB RAM get the light mode. */
    private const val LIGHT_RAM_BYTES = 2_600_000_000L

    /** TV boxes with less than ~3.5 GB RAM (most boxes except a Shield Pro or newer 4 GB boxes) get the light mode. */
    private const val LIGHT_TV_RAM_BYTES = 3_600_000_000L
}

/**
 * DavyFlix fork: watches the frame times while the full holiday effect runs. If more than a
 * fifth of the frames in [WINDOW_NANOS] of running take longer than 2.5 display frames (the
 * screen visibly stutters while scrolling), it reports it once, so weak TVs and boxes switch to
 * the light mode by themselves, whatever their RAM.
 */
internal class HolidayJankMeter(refreshRate: Float) {
    private val slowFrame = (2.5f * 1_000_000_000f / refreshRate.coerceIn(24f, 144f)).toLong()
    private var last = 0L
    private var measured = 0L
    private var frames = 0
    private var slow = 0
    private var startedAt = 0L

    /** Call with every frame time; returns true once when the device stutters. */
    fun onFrame(now: Long): Boolean {
        if (startedAt == 0L) startedAt = now
        val gap = if (last == 0L) 0L else now - last
        last = now
        // Skip the first seconds (app start, first images) and long gaps (paused, in the background).
        if (now - startedAt < WARMUP_NANOS || gap <= 0L || gap > MAX_GAP_NANOS) return false
        frames++
        measured += gap
        if (gap > slowFrame) slow++
        if (measured < WINDOW_NANOS) return false
        val stutters = frames >= MIN_FRAMES && slow * 5 > frames
        measured = 0L
        frames = 0
        slow = 0
        return stutters
    }

    private companion object {
        const val WARMUP_NANOS = 5_000_000_000L
        const val WINDOW_NANOS = 15_000_000_000L
        const val MAX_GAP_NANOS = 500_000_000L
        const val MIN_FRAMES = 120
    }
}
