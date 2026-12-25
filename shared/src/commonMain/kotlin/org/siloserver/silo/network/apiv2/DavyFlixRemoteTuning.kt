package org.siloserver.silo.network.apiv2

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DavyFlix Control: what a remote can change on one player beside Play, Pause and Seek. The server
 * passes it on (`docs/playback-api.md` in DragoWing/DavyFlix, "DavyFlix Control: tuning one player").
 */
const val REMOTE_TUNE = "tune"

private const val MAX_OPTIONS = 100
private const val MAX_LABEL = 200
private const val MAX_ID = 256

/** One choice a player offers. Only the player knows what [id] means. */
@Serializable
data class RemoteTuneOption(val id: String, val label: String, val selected: Boolean? = null)

/** What a player offers a remote, and its state. */
@Serializable
data class RemoteTuneControls(
    val duration: Double? = null,
    /** 0 to 100. Null when this device cannot change it. */
    val volume: Int? = null,
    val muted: Boolean? = null,
    val speed: Double? = null,
    val speeds: List<Double>? = null,
    val qualities: List<RemoteTuneOption>? = null,
    val audio: List<RemoteTuneOption>? = null,
    val subtitles: List<RemoteTuneOption>? = null,
) {
    /** The server refuses a whole report for one label that is too long or has a line break. */
    fun clean(): RemoteTuneControls = copy(
        duration = duration?.takeIf { it.isFinite() && it > 0 },
        volume = volume?.coerceIn(0, 100),
        muted = muted?.takeIf { it },
        qualities = qualities.clean(), audio = audio.clean(), subtitles = subtitles.clean(),
    )

    private fun List<RemoteTuneOption>?.clean() = this?.filter { it.id.isNotEmpty() && it.id.length <= MAX_ID }
        ?.take(MAX_OPTIONS)
        ?.map { option ->
            option.copy(
                label = option.label.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(MAX_LABEL),
                selected = option.selected?.takeIf { it },
            )
        }?.takeIf { it.isNotEmpty() }
}

/** The changes a remote asks for. Only what is set changes. */
@Serializable
data class RemoteTuning(
    val volume: Int? = null,
    val muted: Boolean? = null,
    val speed: Double? = null,
    @SerialName("quality_id") val qualityId: String? = null,
    @SerialName("audio_id") val audioId: String? = null,
    @SerialName("subtitle_id") val subtitleId: String? = null,
    @SerialName("subtitles_off") val subtitlesOff: Boolean? = null,
)
