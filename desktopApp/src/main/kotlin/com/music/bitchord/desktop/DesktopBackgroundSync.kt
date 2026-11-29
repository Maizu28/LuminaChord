package com.music.bitchord.desktop

import androidx.compose.runtime.mutableStateOf
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.desktop.edgedrop.EdgeMusicSnapshot
import com.music.bitchord.desktop.sync.ConnectedMobileClient
import com.music.bitchord.desktop.sync.DesktopLyricsSnapshot
import com.music.bitchord.desktop.sync.MobileSessionSnapshot
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.ui.LyricsProviderState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.reflect.KProperty

/**
 * State container backed simultaneously by a Compose [mutableStateOf] (for UI recomposition when
 * the window is visible) and a thread-safe [MutableStateFlow] (so background coroutines, tray,
 * Windows Media controls, and Lumina Drop keep reacting in real time when the main window is
 * closed to the tray and its Compose FrameClock stops ticking).
 */
internal class ReactiveState<T>(initial: T) {
    private val _flow = MutableStateFlow(initial)
    val flow: StateFlow<T> = _flow.asStateFlow()
    val composeState = mutableStateOf(initial)

    var value: T
        get() = composeState.value
        set(next) {
            _flow.value = next
            composeState.value = next
        }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = composeState.value

    operator fun setValue(thisRef: Any?, property: KProperty<*>, next: T) {
        value = next
    }
}

internal data class DesktopEffectivePlayback(
    val playback: DesktopPlaybackState = DesktopPlaybackState(),
    val selectedSong: Song? = null,
    val isMobileOutput: Boolean = false,
    val mobileRemoteSong: Song? = null,
    val mobileDeviceName: String? = null,
    val isMobilePaired: Boolean = false,
    val mobileSession: MobileSessionSnapshot? = null,
    val effectiveSelectedSong: Song? = null,
    val effectiveIsPlaying: Boolean = false,
    val effectiveDurationMs: Long = 0L,
    val playingLengthMs: Long = 0L,
    val remoteLyricsSnap: DesktopLyricsSnapshot? = null,
    val mobHasRemoteLyrics: Boolean = false,
    val mobilePosKey: String? = null,
)

internal fun resolveEffectivePlayback(
    playback: DesktopPlaybackState,
    selectedSong: Song?,
    syncActiveOutput: String,
    syncClients: List<ConnectedMobileClient>,
    syncMobileSession: MobileSessionSnapshot?,
    localSongs: List<Song>,
): DesktopEffectivePlayback {
    val mobileRemoteActive = syncActiveOutput == "mobile" && syncClients.isNotEmpty()
    val mobileRemoteSong = if (!mobileRemoteActive) {
        null
    } else {
        syncMobileSession?.let { mob ->
            val mappedQueue = mob.songs.map { it.toResolvedMobileSong(localSongs) }
            val queuedCurrent = mappedQueue.getOrNull(mob.queueIndex)
            when {
                mob.title.isNotBlank() -> Song(
                    videoId = mob.videoId.ifBlank { queuedCurrent?.videoId ?: "remote:${mob.title}|${mob.artist}" },
                    title = mob.title,
                    artist = mob.artist,
                    thumbnailUrl = mob.thumbnailUrl ?: queuedCurrent?.thumbnailUrl,
                    durationText = queuedCurrent?.durationText,
                    albumName = mob.album ?: queuedCurrent?.albumName,
                    localPath = queuedCurrent?.localPath,
                    isVideo = queuedCurrent?.isVideo ?: false,
                )
                else -> queuedCurrent
            }
        }
    }
    val isMobileOutput = mobileRemoteActive && mobileRemoteSong != null
    val effectiveSelectedSong = if (isMobileOutput) mobileRemoteSong else selectedSong
    val effectiveIsPlaying = if (isMobileOutput) (syncMobileSession?.isPlaying == true) else playback.isPlaying
    val effectiveDurationMs = if (isMobileOutput) {
        syncMobileSession?.durationMs?.takeIf { it > 0L } ?: mobileRemoteSong.durationMillis()
    } else {
        playback.durationMs
    }
    val playingLengthMs = if (isMobileOutput) {
        effectiveDurationMs
    } else {
        playback.durationMs.takeIf { playback.song?.videoId == selectedSong?.videoId } ?: 0L
    }
    val candidateRemoteLyrics = syncMobileSession?.lyrics?.takeIf {
        isMobileOutput && (it.videoId.isBlank() || it.videoId == effectiveSelectedSong?.videoId)
    }
    val mobHasRemoteLyrics = candidateRemoteLyrics?.lines?.isNotEmpty() == true
    val mobilePosKey = syncMobileSession?.let { "${it.videoId}|${it.positionMs}|${it.isPlaying}|${it.receivedAtMs}" }
    return DesktopEffectivePlayback(
        playback = playback,
        selectedSong = selectedSong,
        isMobileOutput = isMobileOutput,
        mobileRemoteSong = mobileRemoteSong,
        mobileDeviceName = syncClients.firstOrNull()?.deviceName,
        isMobilePaired = syncClients.isNotEmpty(),
        mobileSession = syncMobileSession,
        effectiveSelectedSong = effectiveSelectedSong,
        effectiveIsPlaying = effectiveIsPlaying,
        effectiveDurationMs = effectiveDurationMs,
        playingLengthMs = playingLengthMs,
        remoteLyricsSnap = candidateRemoteLyrics,
        mobHasRemoteLyrics = mobHasRemoteLyrics,
        mobilePosKey = mobilePosKey,
    )
}

internal fun buildEdgeMusicSnapshot(
    effective: DesktopEffectivePlayback,
    playerPosition: PlaybackPosition,
    mobilePlayerPosition: PlaybackPosition,
    lyrics: DesktopLyrics?,
    lyricsLoading: Boolean,
    lyricsOrder: List<String>,
    lyricsOn: Set<String>,
    lyricsProviderResults: Map<LyricsSource, LyricsProviderState>,
    syncedLyrics: Boolean,
    lyricsOnly: String?,
    lyricsQuery: Pair<String, String>?,
): EdgeMusicSnapshot {
    val remoteLyricsSnap = effective.remoteLyricsSnap?.takeIf { lyricsOnly == null && lyricsQuery == null }
    val sharedLyrics = remoteLyricsSnap?.lines?.takeIf { it.isNotEmpty() } ?: lyrics?.lines
    val effectiveLyricsLabel = remoteLyricsSnap?.takeIf { it.lines.isNotEmpty() }?.source ?: lyrics?.source
    val sharedLyricsSource = effectiveLyricsLabel?.let(::lyricsSourceNamed)
    val sharedLyricsUnavailable =
        !lyricsLoading && !(remoteLyricsSnap?.loading == true) && sharedLyrics.isNullOrEmpty()
    val providerStates = DesktopLyricsClient.enabledSources(lyricsOrder, lyricsOn)
        .mapNotNull(::lyricsSourceNamed)
        .associateWith { source ->
            when {
                source == sharedLyricsSource -> LyricsProviderState.FOUND
                lyricsProviderResults[source] != null -> lyricsProviderResults.getValue(source)
                lyricsLoading -> LyricsProviderState.FETCHING
                else -> LyricsProviderState.NOT_FETCHED
            }
        }
    return EdgeMusicSnapshot(
        song = effective.effectiveSelectedSong,
        isPlaying = effective.effectiveIsPlaying,
        durationMs = effective.effectiveDurationMs,
        position = if (effective.isMobileOutput) mobilePlayerPosition else playerPosition,
        isMobileOutput = effective.isMobileOutput,
        mobileDeviceName = effective.mobileDeviceName,
        isMobilePaired = effective.isMobilePaired,
        lyrics = sharedLyrics,
        lyricsSource = sharedLyricsSource,
        lyricsProviderStates = providerStates,
        lyricsUnavailable = sharedLyricsUnavailable,
        syncedLyricsEnabled = syncedLyrics,
    )
}
