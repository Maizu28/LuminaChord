package com.music.bitchord.desktop.edgedrop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.desktop.DesktopArtwork
import com.music.bitchord.desktop.DesktopThinSlider
import com.music.bitchord.ui.player.LyricsSidePanel
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.nio.file.Path

/**
 * Integrated Music Mini-Player + Live Synced Lyrics tab inside Edge-Drop,
 * styled identically to C:\coding\Edge-Drop's pure-black card & white active-pill language.
 * Supports both Vertical side docks (stacked) and Horizontal TOP dock (side-by-side).
 */
@Composable
internal fun EdgeMusicPlayerTab(
    isHorizontal: Boolean = false,
    onDragLocalTrackOut: (Path) -> Unit,
    modifier: Modifier = Modifier,
) {
    val music by EdgeDropMusicBridge.snapshot.collectAsState()
    val settings by EdgeDropManager.store.settings.collectAsState()
    val cb = EdgeDropMusicBridge.callbacks
    val song = music.song
    val lyricScalePercent = settings.lyricTextScalePercent
    val adjustLyricScale: (Int) -> Unit = { newPct ->
        EdgeDropManager.updateSettings { it.copy(lyricTextScalePercent = newPct.coerceIn(60, 200)) }
    }

    fun computeLivePosMs(): Long {
        val base = music.position.positionMs
        val sampled = music.position.sampledAtNanos
        if (!music.isPlaying || !music.position.advancing || sampled <= 0L) return base
        val delta = ((System.nanoTime() - sampled) / 1_000_000L).coerceIn(0L, 2_000L)
        return (base + delta).coerceAtLeast(0L)
    }

    var livePosMs by remember(song?.videoId, music.isMobileOutput) { mutableStateOf(computeLivePosMs()) }
    var draggingFraction by remember(song?.videoId, music.isMobileOutput) { mutableStateOf<Float?>(null) }

    LaunchedEffect(song?.videoId, music.isPlaying, music.isMobileOutput, music.position.seeks, music.durationMs) {
        if (draggingFraction == null) {
            livePosMs = computeLivePosMs()
        }
        while (true) {
            if (draggingFraction == null) {
                livePosMs = computeLivePosMs()
            }
            delay(if (music.isPlaying) 250L else 600L)
        }
    }

    if (song == null) {
        Column(
            modifier = modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutputTargetPillsRow(
                music = music,
                cb = cb,
                lyricScalePercent = lyricScalePercent,
                onAdjustLyricScale = adjustLyricScale,
                insideCard = false,
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.MusicNote, null, tint = EdgeTheme.TextTertiary, modifier = Modifier.size(30.dp))
                    Text("Belum ada lagu yang diputar", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Putar di Windows atau HP Android yang tersinkron",
                        color = EdgeTheme.TextTertiary,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        return
    }

    val totalMs = music.durationMs.takeIf { it > 0L } ?: song.durationMillis()
    val shownPos = if (draggingFraction != null && totalMs > 0L) (draggingFraction!! * totalMs).toLong() else livePosMs
    val progress = if (totalMs > 0L) (shownPos.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f

    if (isHorizontal) {
        Row(
            modifier = modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(0.36f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(16.dp)
                    .padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                OutputTargetPillsRow(
                    music = music,
                    cb = cb,
                    lyricScalePercent = lyricScalePercent,
                    onAdjustLyricScale = adjustLyricScale,
                    insideCard = true,
                )
                PlayerTrackInfoRow(song = song, onDragLocalTrackOut = onDragLocalTrackOut)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(formatDurationMs(shownPos), color = EdgeTheme.TextTertiary, fontSize = 10.sp)
                    Box(Modifier.weight(1f)) {
                        DesktopThinSlider(
                            value = progress,
                            onValueChange = { frac -> if (totalMs > 0L) draggingFraction = frac },
                            onValueChangeFinished = {
                                val frac = draggingFraction
                                draggingFraction = null
                                if (frac != null && totalMs > 0L) {
                                    val target = (frac * totalMs).toLong().coerceIn(0L, totalMs)
                                    livePosMs = target
                                    cb.onSeek(target)
                                }
                            },
                            idleHeight = 4.dp,
                            activeHeight = 8.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(formatDurationMs(totalMs), color = EdgeTheme.TextTertiary, fontSize = 10.sp)
                    PlayerTransportControls(isPlaying = music.isPlaying, cb = cb, compact = true)
                }
            }

            Box(
                Modifier
                    .weight(0.64f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(16.dp)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                LyricsSidePanel(
                    song = song,
                    isPlaying = music.isPlaying,
                    position = music.position,
                    lyrics = music.lyrics,
                    lyricsSource = music.lyricsSource,
                    lyricsProviderStates = music.lyricsProviderStates,
                    onSelectLyricsProvider = cb.onSelectLyricsProvider,
                    lyricsUnavailable = music.lyricsUnavailable || !music.syncedLyricsEnabled,
                    onSeek = cb.onSeek,
                    userTextScale = lyricScalePercent / 100f,
                    containToBounds = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    } else {
        Column(
            modifier = modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutputTargetPillsRow(
                music = music,
                cb = cb,
                lyricScalePercent = lyricScalePercent,
                onAdjustLyricScale = adjustLyricScale,
                insideCard = false,
            )

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(18.dp)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlayerTrackInfoRow(song = song, onDragLocalTrackOut = onDragLocalTrackOut)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DesktopThinSlider(
                        value = progress,
                        onValueChange = { frac -> if (totalMs > 0L) draggingFraction = frac },
                        onValueChangeFinished = {
                            val frac = draggingFraction
                            draggingFraction = null
                            if (frac != null && totalMs > 0L) {
                                val target = (frac * totalMs).toLong().coerceIn(0L, totalMs)
                                livePosMs = target
                                cb.onSeek(target)
                            }
                        },
                        idleHeight = 4.dp,
                        activeHeight = 8.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatDurationMs(shownPos), color = EdgeTheme.TextTertiary, fontSize = 10.sp)
                        Text(formatDurationMs(totalMs), color = EdgeTheme.TextTertiary, fontSize = 10.sp)
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PlayerTransportControls(isPlaying = music.isPlaying, cb = cb, compact = false)
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(18.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                LyricsSidePanel(
                    song = song,
                    isPlaying = music.isPlaying,
                    position = music.position,
                    lyrics = music.lyrics,
                    lyricsSource = music.lyricsSource,
                    lyricsProviderStates = music.lyricsProviderStates,
                    onSelectLyricsProvider = cb.onSelectLyricsProvider,
                    lyricsUnavailable = music.lyricsUnavailable || !music.syncedLyricsEnabled,
                    onSeek = cb.onSeek,
                    userTextScale = lyricScalePercent / 100f,
                    containToBounds = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun OutputTargetPillsRow(
    music: EdgeMusicSnapshot,
    cb: EdgeMusicCallbacks,
    lyricScalePercent: Int,
    onAdjustLyricScale: (Int) -> Unit,
    insideCard: Boolean,
) {
    val pillBg = if (insideCard) EdgeTheme.ActionSurface else EdgeTheme.CardBg
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val pcSelected = !music.isMobileOutput
        Row(
            Modifier
                .clip(CircleShape)
                .background(if (pcSelected) EdgeTheme.ActOn else pillBg)
                .clickable { cb.onSwitchToDesktop() }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Rounded.Computer, null, tint = if (pcSelected) EdgeTheme.ActOnInk else Color.White.copy(alpha = 0.72f), modifier = Modifier.size(12.dp))
            Text("PC", color = if (pcSelected) EdgeTheme.ActOnInk else Color.White.copy(alpha = 0.78f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        if (music.isMobilePaired) {
            val mobSelected = music.isMobileOutput
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .clip(CircleShape)
                    .background(if (mobSelected) EdgeTheme.PairedGreen else pillBg)
                    .clickable { cb.onSwitchToMobile() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.PhoneAndroid, null, tint = if (mobSelected) EdgeTheme.ActOnInk else EdgeTheme.PairedGreen, modifier = Modifier.size(12.dp))
                Text(
                    music.mobileDeviceName ?: "Android",
                    color = if (mobSelected) EdgeTheme.ActOnInk else Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .height(26.dp)
                .clip(CircleShape)
                .background(pillBg)
                .padding(horizontal = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(enabled = lyricScalePercent > 60) {
                        onAdjustLyricScale((lyricScalePercent - 10).coerceAtLeast(60))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "−",
                    color = if (lyricScalePercent > 60) Color.White else EdgeTheme.TextTertiary.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = "$lyricScalePercent%",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .width(34.dp)
                    .clip(CircleShape)
                    .clickable { onAdjustLyricScale(100) }
                    .padding(vertical = 2.dp),
            )
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(enabled = lyricScalePercent < 200) {
                        onAdjustLyricScale((lyricScalePercent + 10).coerceAtMost(200))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+",
                    color = if (lyricScalePercent < 200) Color.White else EdgeTheme.TextTertiary.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(pillBg)
                .clickable { cb.onOpenMainPlayer() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Buka LuminaChord", tint = EdgeTheme.TextSecondary, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun PlayerTrackInfoRow(
    song: com.music.bitchord.data.model.Song,
    onDragLocalTrackOut: (Path) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        DesktopArtwork(
            url = song.thumbnailUrl,
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)),
            px = 140,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = EdgeTheme.TextTertiary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val localAudio = song.localPath?.let { Path.of(it) }?.takeIf { Files.isRegularFile(it) }
        if (localAudio != null) {
            Text(
                "Drop",
                color = EdgeTheme.ActOnInk,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(EdgeTheme.ActOn)
                    .clickable { onDragLocalTrackOut(localAudio) }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            )
        } else if (song.videoId.isNotBlank() && !song.videoId.startsWith("local:") && !song.videoId.startsWith("remote:")) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(EdgeTheme.ActionSurface)
                    .clickable {
                        EdgeDropManager.copyRawText("https://music.youtube.com/watch?v=${song.videoId}", "Link lagu disalin")
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Link, "Salin Link", tint = Color.White, modifier = Modifier.size(13.dp))
            }
        }
    }
}

@Composable
private fun PlayerTransportControls(
    isPlaying: Boolean,
    cb: EdgeMusicCallbacks,
    compact: Boolean,
) {
    val btnSize = if (compact) 30.dp else 36.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable { cb.onPrevious() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.FastRewind, "Sebelumnya", tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Box(
            Modifier
                .size(btnSize)
                .clip(CircleShape)
                .background(EdgeTheme.ActOn)
                .clickable { cb.onTogglePlayPause() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (isPlaying) "Jeda" else "Putar",
                tint = EdgeTheme.ActOnInk,
                modifier = Modifier.size(if (compact) 16.dp else 20.dp),
            )
        }
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable { cb.onNext() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.FastForward, "Berikutnya", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
