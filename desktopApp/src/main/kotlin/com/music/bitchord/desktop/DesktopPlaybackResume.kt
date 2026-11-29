package com.music.bitchord.desktop

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.durationMillis
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Snapshot of the last active track and playhead position on Desktop so playback can resume cleanly
 * after power-off, crash, or Task Manager End Task.
 */
internal data class DesktopPlaybackResumeSnapshot(
    val song: Song,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

internal data class DesktopRestoredPlayback(
    val queue: DesktopQueue,
    val song: Song?,
    val positionMs: Long,
    val durationMs: Long,
)

internal object DesktopPlaybackResume {
    private const val END_OF_TRACK_RESET_MS = 1_500L
    private const val MIN_TRACK_FOR_EOF_RESET_MS = 5_000L
    private val pendingAutoResume = java.util.concurrent.atomic.AtomicBoolean(false)

    fun requestAutoResume() {
        pendingAutoResume.set(true)
    }

    fun consumeAutoResume(): Boolean = pendingAutoResume.getAndSet(false)

    /** Loads durable snapshot + persisted queue and reconciles them into one startup state. */
    fun restoreStartup(
        persistence: DesktopPersistence = DesktopPersistence(),
        resumeStore: DesktopPlaybackResumeStore = DesktopPlaybackResumeStore(persistence),
    ): DesktopRestoredPlayback {
        val savedQueue = DesktopQueue.restored(
            persistence.queue(),
            persistence.string("queue_index", "0").toIntOrNull() ?: 0,
        )
        return reconcileStartup(
            resume = resumeStore.load(),
            savedQueue = savedQueue,
        )
    }

    /** Clamps a playhead for persistence/resume, rewinding near-EOF tracks back to 0:00. */
    fun normalizePosition(positionMs: Long, durationMs: Long): Long {
        val pos = positionMs.coerceAtLeast(0L)
        if (durationMs <= 0L) return pos
        val bounded = pos.coerceAtMost(durationMs)
        if (durationMs > MIN_TRACK_FOR_EOF_RESET_MS && bounded >= durationMs - END_OF_TRACK_RESET_MS) {
            return 0L
        }
        return bounded
    }

    /**
     * Windows [songs] around [index] within [maxQueue] items so active tracks past index 200 are
     * never truncated off when saved to preferences.
     */
    fun windowQueueForPersistence(
        songs: List<Song>,
        index: Int,
        maxQueue: Int = DesktopPersistence.MAX_QUEUE_ITEMS,
        maxBefore: Int = DesktopQueue.MAX_HISTORY,
    ): Pair<List<Song>, Int> {
        if (songs.isEmpty() || maxQueue <= 0) return emptyList<Song>() to 0
        val clampedIndex = index.coerceIn(songs.indices)
        if (songs.size <= maxQueue) return songs to clampedIndex
        var start = (clampedIndex - maxBefore).coerceAtLeast(0)
        val end = (start + maxQueue).coerceAtMost(songs.size)
        if (end - start < maxQueue) {
            start = (end - maxQueue).coerceAtLeast(0)
        }
        return songs.subList(start, end) to (clampedIndex - start)
    }

    /**
     * Reconciles the durable resume snapshot with the restored queue on launch, guaranteeing the
     * last active song and playhead match even if queue persistence lagged behind an abrupt exit.
     */
    fun reconcileStartup(
        resume: DesktopPlaybackResumeSnapshot?,
        savedQueue: DesktopQueue,
    ): DesktopRestoredPlayback {
        if (resume == null) {
            val fallbackSong = savedQueue.current ?: return DesktopRestoredPlayback(DesktopQueue(), null, 0L, 0L)
            return DesktopRestoredPlayback(
                queue = savedQueue,
                song = fallbackSong,
                positionMs = 0L,
                durationMs = fallbackSong.durationMillis(),
            )
        }
        val currentInQueue = savedQueue.current
        val reconciledQueue = when {
            currentInQueue != null && currentInQueue.videoId == resume.song.videoId -> {
                val merged = mergeSongMetadata(currentInQueue, resume.song)
                if (merged == currentInQueue) savedQueue
                else savedQueue.copy(
                    songs = savedQueue.songs.toMutableList().apply { set(savedQueue.index, merged) },
                )
            }
            else -> {
                val matchIdx = savedQueue.songs.indexOfFirst { it.videoId == resume.song.videoId }
                if (matchIdx >= 0) {
                    val merged = mergeSongMetadata(savedQueue.songs[matchIdx], resume.song)
                    DesktopQueue(
                        songs = savedQueue.songs.toMutableList().apply { set(matchIdx, merged) },
                        index = matchIdx,
                    ).trimmed()
                } else if (savedQueue.songs.isEmpty()) {
                    DesktopQueue.of(resume.song)
                } else {
                    DesktopQueue(
                        songs = listOf(resume.song) + savedQueue.songs.filterNot { it.videoId == resume.song.videoId },
                        index = 0,
                    )
                }
            }
        }
        val activeSong = reconciledQueue.current ?: resume.song
        val resolvedDuration = resume.durationMs.takeIf { it > 0L } ?: activeSong.durationMillis()
        val resolvedPosition = normalizePosition(resume.positionMs, resolvedDuration)
        return DesktopRestoredPlayback(
            queue = reconciledQueue,
            song = activeSong,
            positionMs = resolvedPosition,
            durationMs = resolvedDuration,
        )
    }

    private fun mergeSongMetadata(existing: Song, newer: Song): Song = existing.copy(
        title = newer.title.ifBlank { existing.title },
        artist = newer.artist.ifBlank { existing.artist },
        thumbnailUrl = newer.thumbnailUrl ?: existing.thumbnailUrl,
        durationText = newer.durationText ?: existing.durationText,
        artistId = newer.artistId ?: existing.artistId,
        albumId = newer.albumId ?: existing.albumId,
        albumName = newer.albumName ?: existing.albumName,
        localUri = newer.localUri ?: existing.localUri,
        localPath = newer.localPath ?: existing.localPath,
        sourceQuality = newer.sourceQuality ?: existing.sourceQuality,
        isExplicit = newer.isExplicit ?: existing.isExplicit,
    )
}

/**
 * Dual durable store (atomic synced file + OS preferences) for [DesktopPlaybackResumeSnapshot].
 * Writes temp-then-atomic-move with optional `FileChannel.force(true)` so Task Manager End Task
 * and sudden power loss never corrupt or drop the last played track.
 */
internal class DesktopPlaybackResumeStore(
    private val persistence: DesktopPersistence = DesktopPersistence(),
    private val resumeFile: Path = defaultResumeFile(),
) {
    private val lock = Any()

    fun save(snapshot: DesktopPlaybackResumeSnapshot, flushToDisk: Boolean = true) {
        val normalizedPos = DesktopPlaybackResume.normalizePosition(snapshot.positionMs, snapshot.durationMs)
        val payload = serialize(snapshot.copy(positionMs = normalizedPos))
        synchronized(lock) {
            writeAtomicFile(payload, flushToDisk)
            runCatching {
                DesktopPreferenceChunks.write(persistence.preferences, PREF_KEY_RESUME, payload)
            }
        }
    }

    fun load(): DesktopPlaybackResumeSnapshot? = synchronized(lock) {
        val fromFile = readAtomicFile()?.let(::deserialize)
        val fromPrefs = runCatching {
            DesktopPreferenceChunks.read(persistence.preferences, PREF_KEY_RESUME)
        }.getOrNull()?.let(::deserialize)
        when {
            fromFile != null && fromPrefs != null ->
                if (fromFile.updatedAtMs >= fromPrefs.updatedAtMs) fromFile else fromPrefs
            else -> fromFile ?: fromPrefs
        }
    }

    fun clear() {
        synchronized(lock) {
            runCatching { Files.deleteIfExists(resumeFile) }
            runCatching { Files.deleteIfExists(tempFile()) }
            runCatching { DesktopPreferenceChunks.remove(persistence.preferences, PREF_KEY_RESUME) }
        }
    }

    internal fun serialize(snapshot: DesktopPlaybackResumeSnapshot): String = buildString {
        appendLine("v=1")
        appendLine("pos=${snapshot.positionMs.coerceAtLeast(0L)}")
        appendLine("dur=${snapshot.durationMs.coerceAtLeast(0L)}")
        appendLine("ts=${snapshot.updatedAtMs}")
        appendLine("song=${persistence.encodeSongLine(snapshot.song)}")
    }

    internal fun deserialize(raw: String): DesktopPlaybackResumeSnapshot? {
        if (raw.isBlank()) return null
        val map = HashMap<String, String>(8)
        for (line in raw.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            map[line.substring(0, eq)] = line.substring(eq + 1)
        }
        val encodedSong = map["song"]?.takeIf { it.isNotBlank() } ?: return null
        val song = persistence.decodeSongLine(encodedSong) ?: return null
        val dur = (map["dur"]?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        val pos = (map["pos"]?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        val ts = (map["ts"]?.toLongOrNull() ?: 0L).coerceAtLeast(0L)
        return DesktopPlaybackResumeSnapshot(
            song = song,
            positionMs = pos,
            durationMs = dur,
            updatedAtMs = ts,
        )
    }

    private fun tempFile(): Path = resumeFile.resolveSibling("${resumeFile.fileName}.tmp")

    private fun writeAtomicFile(payload: String, flushToDisk: Boolean) {
        runCatching {
            resumeFile.parent?.let { Files.createDirectories(it) }
            val tmp = tempFile()
            val bytes = payload.toByteArray(StandardCharsets.UTF_8)
            FileChannel.open(
                tmp,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING,
            ).use { ch ->
                val buf = ByteBuffer.wrap(bytes)
                while (buf.hasRemaining()) ch.write(buf)
                if (flushToDisk) ch.force(true)
            }
            try {
                Files.move(tmp, resumeFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, resumeFile, StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    private fun readAtomicFile(): String? = runCatching {
        if (!Files.isRegularFile(resumeFile)) return null
        Files.readString(resumeFile, StandardCharsets.UTF_8)
    }.getOrNull()

    companion object {
        internal const val PREF_KEY_RESUME = "playback_resume_v1"

        fun defaultResumeFile(): Path {
            val dir = if (DesktopPlatform.isWindows) {
                val localAppData = System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)
                    ?: "${System.getProperty("user.home")}/AppData/Local"
                Path.of(localAppData, "LuminaChord")
            } else {
                val configHome = System.getenv("XDG_CONFIG_HOME")?.takeIf(String::isNotBlank)
                    ?: "${System.getProperty("user.home")}/.config"
                Path.of(configHome, "luminachord")
            }
            return dir.resolve("playback_resume_v1.dat")
        }
    }
}
