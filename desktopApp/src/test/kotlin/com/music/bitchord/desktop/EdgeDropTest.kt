package com.music.bitchord.desktop

import androidx.compose.ui.geometry.Offset
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.Song
import com.music.bitchord.desktop.edgedrop.DragSubRequest
import com.music.bitchord.desktop.edgedrop.EdgeDrawerTab
import com.music.bitchord.desktop.edgedrop.EdgeDropCodeDetector
import com.music.bitchord.desktop.edgedrop.EdgeDropColorParser
import com.music.bitchord.desktop.edgedrop.EdgeDropEmojiCatalog
import com.music.bitchord.desktop.edgedrop.EdgeDropItem
import com.music.bitchord.desktop.edgedrop.EdgeDropMultiSelect
import com.music.bitchord.desktop.edgedrop.EdgeDropMusicBridge
import com.music.bitchord.desktop.edgedrop.EdgeDropSettings
import com.music.bitchord.desktop.edgedrop.EdgeDropStickProbe
import com.music.bitchord.desktop.edgedrop.EdgeDropStore
import com.music.bitchord.desktop.edgedrop.EdgeDropUrlParser
import com.music.bitchord.desktop.edgedrop.EdgeFileEntry
import com.music.bitchord.desktop.edgedrop.EdgeFilterType
import com.music.bitchord.desktop.edgedrop.EdgeImageEntry
import com.music.bitchord.desktop.edgedrop.EdgeItemKind
import com.music.bitchord.desktop.edgedrop.EdgeWorkArea
import com.music.bitchord.desktop.edgedrop.MergeOutcome
import com.music.bitchord.desktop.edgedrop.PasteStep
import com.music.bitchord.desktop.edgedrop.SeamTrackerState
import com.music.bitchord.desktop.edgedrop.StickEdge
import com.music.bitchord.desktop.edgedrop.computeEffectiveTopDockHeightDp
import com.music.bitchord.desktop.edgedrop.computeSpecularHighlightGeometry
import com.music.bitchord.desktop.edgedrop.filterEdgeClipboardItems
import com.music.bitchord.playback.PlaybackPosition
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

        val peace = EdgeDropEmojiCatalog.all.first { it.unicode == "✌️" }
        assertTrue(peace.supportsSkinTone)
        assertEquals("\u270C\uD83C\uDFFD", EdgeDropEmojiCatalog.withSkinTone(peace, 3))

        val distinctUnicodeCount = EdgeDropEmojiCatalog.all.map { it.unicode }.toSet().size
        assertEquals(EdgeDropEmojiCatalog.all.size, distinctUnicodeCount)
        assertTrue(EdgeDropEmojiCatalog.all.size >= 300)
        EdgeDropEmojiCatalog.categories.filter { it != "Sering" }.forEach { cat ->
            val count = EdgeDropEmojiCatalog.all.count { it.category == cat }
            assertTrue(count >= 30, "Category $cat expected >= 30 emojis, got $count")
        }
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
        assertEquals(200, EdgeDropSettings(lyricTextScalePercent = 200).normalized().lyricTextScalePercent)
        assertEquals(200, EdgeDropSettings(lyricTextScalePercent = 250).normalized().lyricTextScalePercent)
        assertEquals(135, EdgeDropSettings(lyricTextScalePercent = 135).normalized().lyricTextScalePercent)
    }

    @Test
    fun topDockHeightRemainsConstantAcrossLyricScales() {
        val scales = listOf(60, 100, 150, 200)
        scales.forEach { scale ->
            val musicHeight = computeEffectiveTopDockHeightDp(
                activeTab = EdgeDrawerTab.MUSIC,
                inBladeSettings = false,
                lyricTextScalePercent = scale,
                maxWorkAreaHeightDp = 1080f,
            )
            assertEquals(210f, musicHeight, 0.01f)
        }
        val clipboard = computeEffectiveTopDockHeightDp(
            activeTab = EdgeDrawerTab.CLIPBOARD,
            inBladeSettings = false,
            lyricTextScalePercent = 200,
            maxWorkAreaHeightDp = 1080f,
        )
        val settings = computeEffectiveTopDockHeightDp(
            activeTab = EdgeDrawerTab.MUSIC,
            inBladeSettings = true,
            lyricTextScalePercent = 200,
            maxWorkAreaHeightDp = 1080f,
        )

        assertEquals(210f, clipboard, 0.01f)
        assertEquals(210f, settings, 0.01f)
    }

    @Test
    fun specularHighlightGeometryTracksHoveredCursorAndClampsBounds() {
        val resting = computeSpecularHighlightGeometry(
            width = 300f,
            height = 140f,
            cursor = Offset(260f, 10f),
            hoverAlpha = 0f,
        )
        assertEquals(150f, resting.topFocusX, 0.01f)
        assertEquals(0.22f, resting.topRimAlpha, 0.001f)

        val hoveredRight = computeSpecularHighlightGeometry(
            width = 300f,
            height = 140f,
            cursor = Offset(260f, 10f),
            hoverAlpha = 1f,
        )
        assertEquals(260f, hoveredRight.topFocusX, 0.01f)
        assertTrue(hoveredRight.topRimAlpha > resting.topRimAlpha)

        val hoveredOutOfBounds = computeSpecularHighlightGeometry(
            width = 300f,
            height = 140f,
            cursor = Offset(-50f, 999f),
            hoverAlpha = 1f,
        )
        assertEquals(0f, hoveredOutOfBounds.clampedCursor.x, 0.01f)
        assertEquals(140f, hoveredOutOfBounds.clampedCursor.y, 0.01f)
    }

    @Test
    fun reactiveStateAndBackgroundBridgeUpdateImmediatelyOnTrackAdvance() {
        val songOne = Song(
            videoId = "yt1",
            title = "Young and Beautiful",
            artist = "Lana Del Rey",
            thumbnailUrl = null,
            fromAutoplay = false,
        )
        val songTwo = Song(
            videoId = "yt2",
            title = "Stop the Wedding",
            artist = "Artist Two",
            thumbnailUrl = null,
            fromAutoplay = false,
        )

        val selectedState = ReactiveState<Song?>(songOne)
        assertEquals(songOne, selectedState.flow.value)

        // Simulate background track end advancing song without any Compose recomposition.
        selectedState.value = songTwo
        assertEquals(songTwo, selectedState.flow.value)

        val playerPos = PlaybackPosition()
        val mobilePos = PlaybackPosition()
        val effTwo = resolveEffectivePlayback(
            playback = DesktopPlaybackState(song = songTwo, isPlaying = true, durationMs = 215_000L),
            selectedSong = selectedState.flow.value,
            syncActiveOutput = "desktop",
            syncClients = emptyList(),
            syncMobileSession = null,
            localSongs = emptyList(),
        )
        assertEquals("yt2", effTwo.effectiveSelectedSong?.videoId)
        assertTrue(effTwo.effectiveIsPlaying)
        assertEquals(215_000L, effTwo.playingLengthMs)

        val snap = buildEdgeMusicSnapshot(
            effective = effTwo,
            playerPosition = playerPos,
            mobilePlayerPosition = mobilePos,
            lyrics = DesktopLyrics(
                source = "LRCLIB",
                lines = listOf(LyricLine(timeMs = 1_000L, text = "Stop the wedding")),
            ),
            lyricsLoading = false,
            lyricsOrder = listOf("LRCLIB"),
            lyricsOn = setOf("LRCLIB"),
            lyricsProviderResults = emptyMap(),
            syncedLyrics = true,
            lyricsOnly = null,
            lyricsQuery = null,
        )
        EdgeDropMusicBridge.publish(snap)
        assertEquals("Stop the Wedding", EdgeDropMusicBridge.snapshot.value.song?.title)
        assertEquals(215_000L, EdgeDropMusicBridge.snapshot.value.durationMs)
        assertEquals("Stop the wedding", EdgeDropMusicBridge.snapshot.value.lyrics?.firstOrNull()?.text)
    }

    @Test
    fun hoverDelaySettingsMigrateLegacyZeroPreserveExplicitZeroAndClampBounds() {
        val fresh = EdgeDropSettings()
        assertEquals(500, fresh.hoverOpenDelayMs)
        assertFalse(fresh.hoverDelayConfigured)

        // Legacy unconfigured 0ms migrates cleanly to comfortable 500ms default.
        val legacyZero = EdgeDropSettings(hoverOpenDelayMs = 0, hoverDelayConfigured = false).normalized()
        assertEquals(500, legacyZero.hoverOpenDelayMs)

        // Explicit 0ms chosen by user stays 0ms.
        val explicitZero = EdgeDropSettings(hoverOpenDelayMs = 0, hoverDelayConfigured = true).normalized()
        assertEquals(0, explicitZero.hoverOpenDelayMs)

        // Custom delays up to 3000ms are preserved and clamped above 3000ms.
        assertEquals(1500, EdgeDropSettings(hoverOpenDelayMs = 1500, hoverDelayConfigured = true).normalized().hoverOpenDelayMs)
        assertEquals(3000, EdgeDropSettings(hoverOpenDelayMs = 5000, hoverDelayConfigured = true).normalized().hoverOpenDelayMs)
        assertEquals(0, EdgeDropSettings(hoverOpenDelayMs = -100, hoverDelayConfigured = true).normalized().hoverOpenDelayMs)
    }

    @Test
    fun hoverDwellProbeToleratesEdgeDriftAndCancelsWhenLeavingEdge() {
        val wa = EdgeWorkArea(x = 0, y = 0, width = 1920, height = 1080, isPrimary = true)
        val first = EdgeDropStickProbe.probe(960, 1, wa, StickEdge.TOP, 3, 1000L, SeamTrackerState())
        assertTrue(first.armedInEdge)
        assertTrue(
            EdgeDropStickProbe.shouldMaintainHoverDwell(
                probe = first,
                hotZoneWidthPx = 3,
                inHotZoneAxis = true,
                externalDrag = false,
                alreadyDwelling = false,
            ),
        )

        // Slight rapid horizontal tremor at y=2 while dwelling does not reset timer.
        val jitter = EdgeDropStickProbe.probe(995, 2, wa, StickEdge.TOP, 3, 1016L, first.nextState)
        assertFalse(jitter.armedInEdge)
        assertTrue(
            EdgeDropStickProbe.shouldMaintainHoverDwell(
                probe = jitter,
                hotZoneWidthPx = 3,
                inHotZoneAxis = true,
                externalDrag = false,
                alreadyDwelling = true,
            ),
        )

        // Pulling cursor downward away from top edge cancels dwell immediately.
        val leftEdge = EdgeDropStickProbe.probe(995, 16, wa, StickEdge.TOP, 3, 1032L, jitter.nextState)
        assertFalse(
            EdgeDropStickProbe.shouldMaintainHoverDwell(
                probe = leftEdge,
                hotZoneWidthPx = 3,
                inHotZoneAxis = true,
                externalDrag = false,
                alreadyDwelling = true,
            ),
        )

        assertEquals(1200L, EdgeDropStickProbe.effectiveHoverDelayMs(1200, externalDrag = false))
        assertEquals(40L, EdgeDropStickProbe.effectiveHoverDelayMs(0, externalDrag = false))
        assertEquals(140L, EdgeDropStickProbe.effectiveHoverDelayMs(1500, externalDrag = true))
    }

    @Test
    fun filterSeparatesPinnedItemsIntoPinnedTabAndKeepsRecentPure() {
        val pinnedItem = EdgeDropItem(
            id = "p1",
            kind = EdgeItemKind.TEXT,
            capturedAtMs = 1000L,
            pinned = true,
            text = "Pinned secret token",
        )
        val recentItem = EdgeDropItem(
            id = "r1",
            kind = EdgeItemKind.TEXT,
            capturedAtMs = 2000L,
            pinned = false,
            text = "Recent note",
        )
        val recentUrl = EdgeDropItem(
            id = "r2",
            kind = EdgeItemKind.TEXT,
            capturedAtMs = 3000L,
            pinned = false,
            isUrl = true,
            text = "https://luminachord.app",
        )
        val all = listOf(pinnedItem, recentItem, recentUrl)

        val recentView = filterEdgeClipboardItems(all, EdgeFilterType.ALL, "")
        assertEquals(listOf("r1", "r2"), recentView.map { it.id })

        val pinnedView = filterEdgeClipboardItems(all, EdgeFilterType.PINNED, "")
        assertEquals(listOf("p1"), pinnedView.map { it.id })

        val filteredPinned = filterEdgeClipboardItems(all, EdgeFilterType.PINNED, "token")
        assertEquals(listOf("p1"), filteredPinned.map { it.id })

        val linkView = filterEdgeClipboardItems(all, EdgeFilterType.LINKS, "")
        assertEquals(listOf("r2"), linkView.map { it.id })
    }

    @Test
    fun orderedSelectionPreservesPickOrderAcrossCtrlAndShiftClicks() {
        val visible = listOf("a", "b", "c", "d", "e")

        var sel = emptyList<String>()
        sel = EdgeDropMultiSelect.toggleOrderedSelection(sel, "d")
        sel = EdgeDropMultiSelect.toggleOrderedSelection(sel, "b")
        assertEquals(listOf("d", "b"), sel)

        // Shift+Click range from anchor 'b' to 'e' preserves 'd'=#1, 'b'=#2, adds 'c'=#3, 'e'=#4
        sel = EdgeDropMultiSelect.rangeSelectOrdered(sel, visible, anchorId = "b", targetId = "e")
        assertEquals(listOf("d", "b", "c", "e"), sel)

        // Deselecting #2 ('b') compacts remaining order to d=#1, c=#2, e=#3
        sel = EdgeDropMultiSelect.toggleOrderedSelection(sel, "b")
        assertEquals(listOf("d", "c", "e"), sel)
    }

    @Test
    fun combinedTextAndCollageImageStitchRespectExactOrder() {
        assertEquals("satu\ndua\ntiga", EdgeDropMultiSelect.combineTexts(listOf("satu", "dua", "tiga"), numbered = false))
        assertEquals("1. satu\n2. dua\n3. tiga", EdgeDropMultiSelect.combineTexts(listOf("satu", "dua", "tiga"), numbered = true))

        assertEquals(2.5f, EdgeDropMultiSelect.resolveHorizontalWheelDelta(0f, 2.5f))
        assertEquals(-1.5f, EdgeDropMultiSelect.resolveHorizontalWheelDelta(-1.5f, 4f))

        fun solidImage(w: Int, h: Int, rgb: Int): java.awt.image.BufferedImage =
            java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB).apply {
                val g = createGraphics()
                g.color = java.awt.Color(rgb)
                g.fillRect(0, 0, w, h)
                g.dispose()
            }

        val img1 = solidImage(480, 40, 0xE53935)
        val img2 = solidImage(480, 40, 0x43A047)
        val img3 = solidImage(480, 40, 0x1E88E5)
        val stitched = EdgeDropMultiSelect.stitchImagesVertically(listOf(img1, img2, img3), gapPx = 10, paddingPx = 10)
        assertNotNull(stitched)
        assertEquals(java.awt.image.BufferedImage.TYPE_INT_RGB, stitched.type)
        assertTrue(stitched.height > 120)
        val cx = stitched.width / 2
        val topRgb = stitched.getRGB(cx, 25) and 0xFFFFFF
        val midRgb = stitched.getRGB(cx, 75) and 0xFFFFFF
        val botRgb = stitched.getRGB(cx, 125) and 0xFFFFFF
        assertEquals(0xE53935, topRgb)
        assertEquals(0x43A047, midRgb)
        assertEquals(0x1E88E5, botRgb)
    }

    @Test
    fun orderedPasteStepsExpandImagesCollectionsAndImageFilesInOrder() {
        val dir = createTempDirectory("edgedrop-multi-paste")
        try {
            val img1Path = dir.resolve("one.png").also { Files.write(it, byteArrayOf(1, 2, 3)) }
            val img2Path = dir.resolve("two.png").also { Files.write(it, byteArrayOf(4, 5, 6)) }
            val img3Path = dir.resolve("three.webp").also { Files.write(it, byteArrayOf(7, 8, 9)) }
            val img4Path = dir.resolve("four.jpg").also { Files.write(it, byteArrayOf(10, 11, 12)) }
            val pdfPath = dir.resolve("notes.pdf").also { Files.write(it, byteArrayOf(13, 14, 15)) }

            val item1 = EdgeDropItem(
                id = "i1",
                kind = EdgeItemKind.IMAGE,
                capturedAtMs = 1000L,
                images = listOf(EdgeImageEntry(imageId = "img1", width = 10, height = 10, bytes = 3)),
            )
            val item2 = EdgeDropItem(
                id = "i2",
                kind = EdgeItemKind.IMAGE_COLLECTION,
                capturedAtMs = 2000L,
                images = listOf(
                    EdgeImageEntry(imageId = "img2", width = 10, height = 10, bytes = 3),
                    EdgeImageEntry(imageId = "img3", ext = "webp", width = 10, height = 10, bytes = 3),
                ),
            )
            val item3OnlyImageFile = EdgeDropItem(
                id = "i3",
                kind = EdgeItemKind.FILES,
                capturedAtMs = 3000L,
                files = listOf(EdgeFileEntry(name = "four.jpg", path = img4Path.toString(), ext = "jpg", isImage = true)),
            )
            val item4WithPdf = EdgeDropItem(
                id = "i4",
                kind = EdgeItemKind.FILES,
                capturedAtMs = 4000L,
                files = listOf(EdgeFileEntry(name = "notes.pdf", path = pdfPath.toString(), ext = "pdf", isImage = false)),
            )
            val item5Text = EdgeDropItem(
                id = "i5",
                kind = EdgeItemKind.TEXT,
                capturedAtMs = 5000L,
                text = "halo dunia",
            )

            assertTrue(EdgeDropMultiSelect.isPureImageItem(item1))
            assertTrue(EdgeDropMultiSelect.isPureImageItem(item2))
            assertTrue(EdgeDropMultiSelect.isPureImageItem(item3OnlyImageFile))
            assertFalse(EdgeDropMultiSelect.isPureImageItem(item4WithPdf))
            assertFalse(EdgeDropMultiSelect.isPureImageItem(item5Text))

            val resolvedMap = mapOf(
                "img1" to img1Path,
                "img2" to img2Path,
                "img3" to img3Path,
            )
            val steps = EdgeDropMultiSelect.buildOrderedPasteSteps(
                ordered = listOf(item3OnlyImageFile, item2, item1, item4WithPdf, item5Text),
                resolveStoredImage = { id, _ -> resolvedMap[id] },
                resolveFullText = { id -> if (id == "i5") "halo dunia" else "" },
            )

            assertEquals(6, steps.size)
            assertEquals(PasteStep.ImagePath(img4Path, "i3"), steps[0])
            assertEquals(PasteStep.ImagePath(img2Path, "i2"), steps[1])
            assertEquals(PasteStep.ImagePath(img3Path, "i2"), steps[2])
            assertEquals(PasteStep.ImagePath(img1Path, "i1"), steps[3])
            assertEquals(PasteStep.FileList(listOf(pdfPath), "i4"), steps[4])
            assertEquals(PasteStep.Text("halo dunia", "i5"), steps[5])
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun stagingDifferentImagesWithSameTimestampProducesDistinctFiles() {
        val dir = createTempDirectory("edgedrop-stage-uniq")
        val store = EdgeDropStore(rootDir = dir, encryptAtRest = false)
        store.initialize()
        try {
            val e1 = store.stageImageBytes(byteArrayOf(1, 2, 3, 4), "png", 10, 10, "screenshot")
            val e2 = store.stageImageBytes(byteArrayOf(9, 8, 7, 6), "png", 10, 10, "screenshot")
            val i1 = store.addImage(e1)
            val i2 = store.addImage(e2)
            assertNotNull(i1)
            assertNotNull(i2)

            val staged1 = store.stageFilesForTransfer(DragSubRequest(itemId = i1.id)).single()
            val staged2 = store.stageFilesForTransfer(DragSubRequest(itemId = i2.id)).single()
            assertTrue(staged1 != staged2, "Distinct images must stage to distinct paths")
            assertTrue(Files.mismatch(staged1, staged2) >= 0L)
        } finally {
            store.shutdown()
            dir.toFile().deleteRecursively()
        }
    }
}
