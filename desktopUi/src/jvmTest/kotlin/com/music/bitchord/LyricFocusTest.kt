package com.music.bitchord

import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.ui.player.activeLyricRows
import com.music.bitchord.ui.player.computeLyricViewportMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricFocusTest {
    private val overlap = listOf(
        LyricLine(1_000, "upper", sungUntilMs = 4_000),
        LyricLine(2_000, "middle", sungUntilMs = 5_000),
        LyricLine(3_000, "lower", sungUntilMs = 6_000),
    )

    @Test fun upperLineKeepsAnchorAcrossThreeOverlappingVocals() {
        assertEquals(listOf(0, 1, 2), activeLyricRows(overlap, 3_500))
    }

    @Test fun anchorAdvancesExactlyWhenUpperVocalEnds() {
        assertEquals(listOf(1, 2), activeLyricRows(overlap, 4_000))
        assertEquals(listOf(2), activeLyricRows(overlap, 5_000))
    }

    @Test fun finishedMiddleRowDoesNotCutOffLongUpperVocal() {
        val lines = overlap.toMutableList()
        lines[1] = lines[1].copy(sungUntilMs = 2_900)
        assertEquals(listOf(0, 2), activeLyricRows(lines, 3_500))
    }

    @Test fun backgroundVocalKeepsItsParentRowAnchored() {
        val lines = listOf(
            LyricLine(1_000, "lead", sungUntilMs = 1_900,
                background = LyricLine(1_500, "echo", sungUntilMs = 3_000)),
            LyricLine(2_000, "next", sungUntilMs = 4_000),
        )
        assertEquals(listOf(0, 1), activeLyricRows(lines, 2_500))
        assertEquals(listOf(1), activeLyricRows(lines, 3_000))
    }

    @Test fun plainLrcAdvancesWithoutInventingAnOverlap() {
        val lines = overlap.map { it.copy(sungUntilMs = null) }
        assertEquals(listOf(1), activeLyricRows(lines, 2_500))
    }

    @Test fun backwardSeekRecomputesTheAnchor() {
        assertEquals(listOf(2), activeLyricRows(overlap, 5_500))
        assertEquals(listOf(0), activeLyricRows(overlap, 1_500))
        assertEquals(emptyList<Int>(), activeLyricRows(overlap, 500))
    }

    @Test fun containedMetricsScaleWithUserPreferenceWithoutExceedingBounds() {
        val compactSmall = computeLyricViewportMetrics(
            maxWidthDp = 440f,
            maxHeightDp = 128f,
            userScale = 0.7f,
            containToBounds = true,
            isSynced = true,
        )
        val compactDefault = computeLyricViewportMetrics(
            maxWidthDp = 440f,
            maxHeightDp = 128f,
            userScale = 1.0f,
            containToBounds = true,
            isSynced = true,
        )
        val compactLarge = computeLyricViewportMetrics(
            maxWidthDp = 440f,
            maxHeightDp = 128f,
            userScale = 1.8f,
            containToBounds = true,
            isSynced = true,
        )
        val compactMax = computeLyricViewportMetrics(
            maxWidthDp = 440f,
            maxHeightDp = 128f,
            userScale = 2.0f,
            containToBounds = true,
            isSynced = true,
        )

        assertTrue(compactSmall.syncedFontSp < compactDefault.syncedFontSp)
        assertTrue(compactLarge.syncedFontSp > compactDefault.syncedFontSp)
        assertTrue(compactMax.syncedFontSp >= compactLarge.syncedFontSp)
        // Even at 200% user scale on a compact 128dp tall dock, font size stays safely bounded so wrapped lines fit cleanly
        assertTrue(compactMax.syncedFontSp <= 33f)
        // At 200% with larger text in compact dock, top anchor tightens to leave vertical room for wrapped lines
        assertTrue(compactMax.anchor <= compactDefault.anchor)

        val sideMax = computeLyricViewportMetrics(
            maxWidthDp = 226f,
            maxHeightDp = 320f,
            userScale = 2.0f,
            containToBounds = true,
            isSynced = true,
        )
        assertTrue(sideMax.syncedFontSp <= 33f)
        assertTrue(sideMax.duetLane.value <= 22.6f)
        // Left/right vertical edge docks anchor lyrics near the top instead of 40% down the card
        assertTrue(sideMax.anchor.value <= 14f)
        assertTrue(sideMax.topFadeHeight < sideMax.anchor)
        assertTrue(sideMax.fadeHeight >= sideMax.topFadeHeight)

        val sideTall = computeLyricViewportMetrics(
            maxWidthDp = 280f,
            maxHeightDp = 460f,
            userScale = 1.5f,
            containToBounds = true,
            isSynced = true,
        )
        assertTrue(sideTall.anchor.value <= 14f)
        assertTrue(sideTall.topFadeHeight <= sideTall.anchor - sideTall.glowRoom)

        val sideTallUnsynced = computeLyricViewportMetrics(
            maxWidthDp = 280f,
            maxHeightDp = 460f,
            userScale = 1.5f,
            containToBounds = true,
            isSynced = false,
        )
        assertTrue(sideTallUnsynced.anchor.value <= 14f)
        assertEquals(compactDefault.fadeHeight, compactDefault.topFadeHeight)
    }

    @Test fun uncontainedMetricsPreserveBaselineWhenUserScaleIsDefault() {
        val full = computeLyricViewportMetrics(
            maxWidthDp = 640f,
            maxHeightDp = 720f,
            userScale = 1.0f,
            containToBounds = false,
            isSynced = true,
        )
        assertEquals(34f, full.syncedFontSp, 0.01f)
        assertEquals(1.0f, full.lyricScale, 0.001f)
        assertTrue(full.anchor.value > 250f)
        assertEquals(full.fadeHeight, full.topFadeHeight)
    }
}
