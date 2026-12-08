package eu.dragowing.davyflix.aisubs

import org.siloserver.silo.playback.SubtitleSyncNotice

/**
 * DavyFlix keeps the subtitle sync out of sight: the sync runs on its own
 * (also for AIOStreams streams), so its progress and "synced" cards in the top
 * corner only distract. Only a warning (the sync failed) still shows; the
 * player menu's Timing row keeps the full state.
 */
object QuietSubtitleSync {
    fun visible(notice: SubtitleSyncNotice?): SubtitleSyncNotice? =
        notice?.takeIf { it.tone == SubtitleSyncNotice.Tone.Warning }
}
