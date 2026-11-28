package com.music.bitchord.desktop.edgedrop

import androidx.compose.runtime.Immutable
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricsSource
import com.music.bitchord.data.model.Song
import com.music.bitchord.playback.PlaybackPosition
import com.music.bitchord.ui.LyricsProviderState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class EdgeMusicSnapshot(
    val song: Song? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val position: PlaybackPosition = PlaybackPosition(),
    val isMobileOutput: Boolean = false,
    val mobileDeviceName: String? = null,
    val isMobilePaired: Boolean = false,
    val lyrics: List<LyricLine>? = null,
    val lyricsSource: LyricsSource? = null,
    val lyricsProviderStates: Map<LyricsSource, LyricsProviderState> = emptyMap(),
    val lyricsUnavailable: Boolean = false,
    val syncedLyricsEnabled: Boolean = true,
)

class EdgeMusicCallbacks(
    val onTogglePlayPause: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onSeek: (Long) -> Unit = {},
    val onSelectLyricsProvider: (LyricsSource) -> Unit = {},
    val onSwitchToDesktop: () -> Unit = {},
    val onSwitchToMobile: () -> Unit = {},
    val onOpenMainPlayer: () -> Unit = {},
    val onOpenExternalMusicLink: (String) -> Unit = {},
)

/**
 * Decouples the Edge-Drop window from [com.music.bitchord.desktop.BitChordDesktopApp] state internals.
 * Music playback updates push a snapshot here; actions delegate back through [callbacks].
 */
object EdgeDropMusicBridge {
    private val _snapshot = MutableStateFlow(EdgeMusicSnapshot())
    val snapshot: StateFlow<EdgeMusicSnapshot> = _snapshot.asStateFlow()

    @Volatile
    var callbacks: EdgeMusicCallbacks = EdgeMusicCallbacks()

    fun publish(snapshot: EdgeMusicSnapshot) {
        _snapshot.value = snapshot
    }
}

object DesktopEdgeDropNavRequest {
    private val _openSettingsRequest = MutableStateFlow(0L)
    val openSettingsRequest: StateFlow<Long> = _openSettingsRequest.asStateFlow()

    fun requestSettingsPage() {
        _openSettingsRequest.value++
    }
}
