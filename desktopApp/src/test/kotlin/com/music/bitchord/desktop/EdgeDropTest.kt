package com.music.bitchord.desktop

import com.music.bitchord.desktop.edgedrop.DragSubRequest
import com.music.bitchord.desktop.edgedrop.EdgeDropCodeDetector
import com.music.bitchord.desktop.edgedrop.EdgeDropColorParser
import com.music.bitchord.desktop.edgedrop.EdgeDropEmojiCatalog
import com.music.bitchord.desktop.edgedrop.EdgeDropSettings
import com.music.bitchord.desktop.edgedrop.EdgeDropStickProbe
import com.music.bitchord.desktop.edgedrop.EdgeDropStore
import com.music.bitchord.desktop.edgedrop.EdgeDropUrlParser
import com.music.bitchord.desktop.edgedrop.EdgeImageEntry
import com.music.bitchord.desktop.edgedrop.EdgeItemKind
import com.music.bitchord.desktop.edgedrop.EdgeWorkArea
import com.music.bitchord.desktop.edgedrop.MergeOutcome
import com.music.bitchord.desktop.edgedrop.SeamTrackerState
import com.music.bitchord.desktop.edgedrop.StickEdge
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EdgeDropTest {

    @Test
    fun seamAwareEdgeProbeBlocksFastCrossMonitorFlickAndForgivesRest() {
        val wa = EdgeWorkArea(x = 1920, y = 0, width = 1920, height = 1080, isPrimary = false)
        // Starts on primary monitor (x=1910 -> clientX = -10)
        val t0 = EdgeDropStickProbe.probe(1910, 500, wa, StickEdge.LEFT, 3, 1000L, SeamTrackerState())
        assertFalse(t0.armedInEdge)

        // Fast swipe crosses boundary into x=1921 (clientX = +1): crossedNow locks arming!
        val t1 = EdgeDropStickProbe.probe(1921, 500, wa, StickEdge.LEFT, 3, 1016L, t0.nextState)
        assertFalse(t1.armedInEdge)
        assertTrue(t1.nextState.crossPending)

        // Resting inside hotZone for 3 consecutive slow frames unlocks arming
        val t2 = EdgeDropStickProbe.probe(1921, 500, wa, StickEdge.LEFT, 3, 1032L, t1.nextState)
        val t3 = EdgeDropStickProbe.probe(1921, 500, wa, StickEdge.LEFT, 3, 1048L, t2.nextState)
        val t4 = EdgeDropStickProbe.probe(1921, 500, wa, StickEdge.LEFT, 3, 1064L, t3.nextState)
        assertFalse(t4.nextState.crossPending)
        assertTrue(t4.armedInEdge)
    }

    @Test
    fun edgeProbeRejectsFastFlickAtOuterLeftEdge() {
        val wa = EdgeWorkArea(x = 0, y = 0, width = 1920, height = 1080, isPrimary = true)
        val prev = SeamTrackerState(lastX = 200, lastY = 500, lastDist = 200, lastTimeMs = 1000L)
        // Moved 200px in 10ms = 20 px/ms >> MAX_INTENT_SPEED_PX_PER_MS (1.5)
        val v = EdgeDropStickProbe.probe(1, 500, wa, StickEdge.LEFT, 3, 1010L, prev)
        assertFalse(v.armedInEdge)
    }

    @Test
    fun colorParserExtractsHexRgbHslAndContrast() {
        val dark = EdgeDropColorParser.parse("#1a2b3c")
        assertNotNull(dark)
        assertEquals("#1A2B3C", dark.hex)
        assertEquals("rgb(26, 43, 60)", dark.rgb)
        assertFalse(dark.isLight)

        val light = EdgeDropColorParser.parse("rgb(255, 255, 255)")
        assertNotNull(light)
        assertEquals("#FFFFFF", light.hex)
        assertTrue(light.isLight)

        assertNull(EdgeDropColorParser.parse("hello world"))
    }

    @Test
    fun codeDetectorAndUrlParserClassifyCleanly() {
        assertEquals("Kotlin", EdgeDropCodeDetector.detect("package foo.bar\nfun hello() = Unit").displayName)
        assertEquals("JSON", EdgeDropCodeDetector.detect("{\"title\": \"Ocean Eyes\", \"artist\": \"Billie Eilish\"}").displayName)

        val yt = EdgeDropUrlParser.parse("https://music.youtube.com/watch?v=viimfQi_pUw&si=TRACK123")
        assertNotNull(yt)
        assertEquals("YouTube Music", yt.serviceName)
        assertTrue(yt.isPlayableMusicUrl)
        assertFalse(yt.cleanUrl.contains("si="))

        val gh = EdgeDropUrlParser.parse("https://github.com/Maizu28/LuminaChord/issues/42")
        assertNotNull(gh)
        assertEquals("GitHub", gh.serviceName)
        assertEquals("Issue", gh.subtitle)
        assertEquals("Maizu28/LuminaChord", gh.title)
    }

    @Test
    fun emojiCatalogAppliesSkinTonesOnlyWhereSupported() {
        val wave = EdgeDropEmojiCatalog.all.first { it.unicode == "👋" }
        assertTrue(wave.supportsSkinTone)
        assertEquals("👋🏽", EdgeDropEmojiCatalog.withSkinTone(wave, 3))

        val fire = EdgeDropEmojiCatalog.all.first { it.unicode == "🔥" }
        assertFalse(fire.supportsSkinTone)
        assertEquals("🔥", EdgeDropEmojiCatalog.withSkinTone(fire, 3))
    }

    @Test
    fun storeHandlesDedupNotesStacksSplitAndPersistence() {
        val dir = createTempDirectory("edgedrop-store-test")
        try {
            val fileA = dir.resolve("songA.mp3").also { Files.writeString(it, "a") }
            val fileB = dir.resolve("songB.mp3").also { Files.writeString(it, "b") }
            val store = EdgeDropStore(rootDir = dir.resolve("db"), encryptAtRest = false)
            store.initialize()

            val first = store.addText("hello clip")!!
            val again = store.addText("hello clip")!!
            assertEquals(first.id, again.id)
            assertEquals(2, again.hitCount)

            store.setNote(first.id, "Penting untuk lyrics")
            store.setPinned(first.id, true)

            store.addFiles(listOf(fileA.toString()))
            store.addFiles(listOf(fileB.toString()))
            val fileItems = store.items.value.filter { it.kind == EdgeItemKind.FILES }
            assertEquals(2, fileItems.size)

            val mergeRes = store.merge(fileItems[0].id, fileItems[1].id)
            assertEquals(MergeOutcome.Success, mergeRes)
            val merged = store.items.value.first { it.kind == EdgeItemKind.FILES }
            assertEquals(2, merged.files.size)

            assertTrue(store.splitSubItem(DragSubRequest(merged.id, subPath = fileA.toAbsolutePath().normalize().toString())))
            assertEquals(2, store.items.value.count { it.kind == EdgeItemKind.FILES })

            // Long payload offloaded to disk + survives reload
            val longBody = "X".repeat(600)
            val longItem = store.addText(longBody)!!
            assertTrue(longItem.hasFullPayload)
            assertEquals(longBody, store.getFullText(longItem.id))

            store.clearUnpinned()
            assertEquals(1, store.items.value.size)
            assertEquals(first.id, store.items.value.first().id)
            store.shutdown()

            // Reload in fresh instance
            val reloaded = EdgeDropStore(rootDir = dir.resolve("db"), encryptAtRest = false)
            reloaded.initialize()
            assertEquals(1, reloaded.items.value.size)
            assertEquals("Penting untuk lyrics", reloaded.items.value.first().note)
            reloaded.shutdown()
        } finally {
            runCatching { dir.toFile().deleteRecursively() }
        }
    }

    @Test
    fun settingsNormalizeLyricTextScalePercentWithinBounds() {
        val defaultSettings = EdgeDropSettings()
        assertEquals(100, defaultSettings.lyricTextScalePercent)

        assertEquals(60, EdgeDropSettings(lyricTextScalePercent = 20).normalized().lyricTextScalePercent)
        assertEquals(180, EdgeDropSettings(lyricTextScalePercent = 250).normalized().lyricTextScalePercent)
        assertEquals(135, EdgeDropSettings(lyricTextScalePercent = 135).normalized().lyricTextScalePercent)
    }
}
