package org.siloserver.silo.common.player.video

import org.siloserver.silo.model.catalog.AudioTrack
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Downloaded files described by their offline manifest: the catalog lists the
 * file's own audio tracks in file order, so selection goes by position.
 */
class AudioReconcilePositionalTest {

    /** Two English stereo AAC tracks that only a title could tell apart. */
    private val catalog = listOf(
        AudioTrack(index = 0, codec = "aac", channels = 2, language = "eng", title = "Main"),
        AudioTrack(index = 1, codec = "aac", channels = 2, language = "jpn"),
        AudioTrack(index = 2, codec = "aac", channels = 2, language = "eng", title = "Commentary"),
    )

    /** Media3 reports no labels for the MP4's tracks. */
    private val mounted = listOf(
        MountedAudioTrack(0, "eng", "audio/mp4a-latm", 2),
        MountedAudioTrack(1, "jpn", "audio/mp4a-latm", 2),
        MountedAudioTrack(2, "eng", "audio/mp4a-latm", 2),
    )

    private fun desire(ordinal: Int) = DesiredAudio(
        generation = 1L,
        catalogOrdinal = ordinal,
        explicit = true,
        fileId = 7,
    )

    private fun reconcile(
        ordinal: Int,
        selectedOrdinal: Int?,
        mountedTracks: List<MountedAudioTrack> = mounted,
    ) = reconcileDesiredAudioAction(
        desired = desire(ordinal),
        activeFileId = 7,
        catalog = catalog,
        mounted = mountedTracks,
        selectedOrdinal = selectedOrdinal,
        planAudioOrdinal = null,
        positionalCatalog = true,
    )

    @Test
    fun selectsTheMountedGroupAtTheSamePosition() {
        assertEquals(AudioReconcileAction.Apply(2), reconcile(ordinal = 2, selectedOrdinal = 0))
        assertEquals(AudioReconcileAction.Confirm, reconcile(ordinal = 2, selectedOrdinal = 2))
    }

    @Test
    fun aSnapshotOfADifferentSizeFallsBackToIdentityMatching() {
        val legacySingleTrack = listOf(MountedAudioTrack(0, "jpn", "audio/mp4a-latm", 2))

        // Identity matching finds the Japanese track even though the file does
        // not have the three tracks the catalog lists.
        assertEquals(
            AudioReconcileAction.Confirm,
            reconcile(ordinal = 1, selectedOrdinal = 0, mountedTracks = legacySingleTrack),
        )
    }

    // DavyFlix: an unmatched row only costs direct play when the wrong language plays.
    @Test
    fun anUnmatchedRowKeepsPlayingUnlessTheLanguageIsWrong() {
        fun keeps(
            playing: String?,
            explicit: Boolean = false,
            action: AudioReconcileAction = AudioReconcileAction.None,
            selected: Int? = 0,
        ) = davyflixKeepsUnmatchedAudio(
            desired = desire(0).copy(explicit = explicit),
            action = action,
            catalog = catalog,
            mounted = listOf(MountedAudioTrack(0, playing, "audio/eac3", 6)),
            selectedOrdinal = selected,
        )

        assertEquals(true, keeps("en"))
        assertEquals(true, keeps(null))
        assertEquals(false, keeps("it"))
        assertEquals(false, keeps("en", explicit = true))
        assertEquals(false, keeps("en", action = AudioReconcileAction.Apply(0)))
        assertEquals(false, keeps("en", selected = null))
    }
}
