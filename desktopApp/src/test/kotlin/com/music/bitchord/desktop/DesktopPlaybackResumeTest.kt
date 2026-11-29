package com.music.bitchord.desktop

import com.music.bitchord.data.model.Song
import com.music.bitchord.desktop.edgedrop.EdgeDropMusicBridge
import com.music.bitchord.desktop.edgedrop.EdgeMusicSnapshot
import com.music.bitchord.playback.PlaybackPosition
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopPlaybackResumeTest {

    private lateinit var prefNode: Preferences
    private lateinit var tempDir: Path

    private fun song(id: String, title: String = "Track $id", durationText: String = "3:56") = Song(
        videoId = id,
        title = title,
        artist = "Artist $id",
        thumbnailUrl = "https://example.com/$id.jpg",
        durationText = durationText,
        albumName = "Album $id",
        localPath = if (id.startsWith("local:")) "C:\\Music\\$id.flac" else null,
    )

    @BeforeTest
    fun setUp() {
        prefNode = Preferences.userRoot().node("com.music.bitchord.desktop.test.resume.${System.nanoTime()}")
        tempDir = Files.createTempDirectory("luminachord-resume-test-")
    }

    @AfterTest
    fun tearDown() {
        runCatching { prefNode.removeNode() }
        runCatching {
            tempDir.toFile().deleteRecursively()
        }
        EdgeDropMusicBridge.publish(EdgeMusicSnapshot())
        DesktopPlaybackResume.consumeAutoResume()
    }

    @Test
    fun `atomic resume store survives endtask temp artifacts and corrupt primary fallbacks`() {
        val persistence = DesktopPersistence(prefNode)
        val resumeFile = tempDir.resolve("playback_resume_v1.dat")
        val store = DesktopPlaybackResumeStore(persistence, resumeFile)
        val track = song("vid-123", "Young And Beautiful")

        store.save(
            DesktopPlaybackResumeSnapshot(
                song = track,
                positionMs = 98_420L,
                durationMs = 236_000L,
                updatedAtMs = 1_700_000_000_000L,
            ),
            flushToDisk = true,
        )

        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals("vid-123", loaded.song.videoId)
        assertEquals("Young And Beautiful", loaded.song.title)
        assertEquals(98_420L, loaded.positionMs)
        assertEquals(236_000L, loaded.durationMs)
        assertFalse(resumeFile.resolveSibling("playback_resume_v1.dat.tmp").exists(), "Temp file must be atomically replaced")

        // Simulate abrupt EndTask during a subsequent partial temp write: primary file remains valid
        Files.writeString(resumeFile.resolveSibling("playback_resume_v1.dat.tmp"), "partial-corrupt-data")
        val afterPartialTmp = store.load()
        assertNotNull(afterPartialTmp)
        assertEquals("vid-123", afterPartialTmp.song.videoId)
        assertEquals(98_420L, afterPartialTmp.positionMs)

        // Simulate primary file loss -> preferences backup restores identically
        Files.deleteIfExists(resumeFile)
        val fromPrefsFallback = store.load()
        assertNotNull(fromPrefsFallback)
        assertEquals("vid-123", fromPrefsFallback.song.videoId)
        assertEquals(98_420L, fromPrefsFallback.positionMs)

        store.clear()
        assertNull(store.load())
    }

    @Test
    fun `near end of track normalizes to zero so resuming replays from beginning`() {
        assertEquals(95_000L, DesktopPlaybackResume.normalizePosition(95_000L, 236_000L))
        assertEquals(0L, DesktopPlaybackResume.normalizePosition(235_500L, 236_000L))
        assertEquals(0L, DesktopPlaybackResume.normalizePosition(300_000L, 236_000L))
        assertEquals(0L, DesktopPlaybackResume.normalizePosition(-50L, 236_000L))
    }

    @Test
    fun `large playlist queue windows around active track above 200 items`() {
        val bigPlaylist = (0 until 320).map { song("id-$it") }
        val (sliced, adjustedIndex) = DesktopPlaybackResume.windowQueueForPersistence(
            songs = bigPlaylist,
            index = 260,
            maxQueue = 200,
            maxBefore = DesktopQueue.MAX_HISTORY,
        )
        assertEquals(200, sliced.size)
        assertEquals("id-260", sliced[adjustedIndex].videoId)
    }

    @Test
    fun `startup reconciliation restores exact active track and position for main window and lumina drop`() {
        val persistence = DesktopPersistence(prefNode)
        val resumeFile = tempDir.resolve("playback_resume_v1.dat")
        val store = DesktopPlaybackResumeStore(persistence, resumeFile)

        val qSongs = listOf(song("a"), song("b"), song("c"))
        persistence.saveQueue(qSongs)
        persistence.saveString("queue_index", "0") // Queue lagged on endtask before advancing to 'b'
        store.save(
            DesktopPlaybackResumeSnapshot(
                song = song("b", title = "Stop the Wedding", durationText = "3:35"),
                positionMs = 64_000L,
                durationMs = 215_000L,
                updatedAtMs = 1_700_000_005_000L,
            ),
        )

        val restored = DesktopPlaybackResume.restoreStartup(persistence, store)
        assertEquals("b", restored.song?.videoId)
        assertEquals("Stop the Wedding", restored.song?.title)
        assertEquals(64_000L, restored.positionMs)
        assertEquals(215_000L, restored.durationMs)
        assertEquals(1, restored.queue.index)
        assertEquals(listOf("a", "b", "c"), restored.queue.songs.map { it.videoId })

        val engine = DesktopPlaybackEngine(onEnded = {})
        try {
            engine.restorePaused(restored.song!!, restored.positionMs, restored.durationMs)
            val state = engine.state.value
            assertEquals("b", state.song?.videoId)
            assertFalse(state.isPlaying)
            assertFalse(state.isLoading)
            assertEquals(64_000L, state.positionMs)
            assertEquals(215_000L, state.durationMs)

            // Seeking before hitting Resume moves the dormant playhead for both Player & Lumina Drop
            engine.seekTo(125_000L)
            assertEquals(125_000L, engine.state.value.positionMs)

            // Seed Lumina Drop snapshot mirrors restored state
            EdgeDropMusicBridge.publish(
                EdgeMusicSnapshot(
                    song = state.song,
                    isPlaying = state.isPlaying,
                    durationMs = state.durationMs,
                    position = PlaybackPosition().apply {
                        report(engine.state.value.positionMs, 0L)
                        advancing = false
                    },
                ),
            )
            assertEquals("Stop the Wedding", EdgeDropMusicBridge.snapshot.value.song?.title)
            assertEquals(125_000L, EdgeDropMusicBridge.snapshot.value.position.positionMs)
            assertFalse(EdgeDropMusicBridge.snapshot.value.isPlaying)
        } finally {
            engine.shutdown()
        }
    }
}
