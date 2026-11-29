package com.music.bitchord.desktop.edgedrop

import kotlinx.serialization.Serializable
import java.awt.event.KeyEvent

enum class StickEdge(val id: String, val label: String) {
    LEFT("left", "Tepi Kiri"),
    RIGHT("right", "Tepi Kanan"),
    TOP("top", "Tepi Atas"),
    ;

    companion object {
        fun fromId(id: String?): StickEdge = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: LEFT
    }
}

enum class EdgeFilterType(val label: String) {
    ALL("Terbaru"),
    PINNED("Di-pin"),
    TEXT("Teks"),
    LINKS("Link"),
    IMAGES("Gambar"),
    FILES("File"),
    COLORS("Warna"),
}

enum class EdgeDrawerTab(val label: String) {
    CLIPBOARD("Clipboard & Drop"),
    MUSIC("Musik & Lirik"),
    EMOJI("Emoji"),
}

@Serializable
data class EdgeDropHotkey(
    val keyCode: Int = KeyEvent.VK_C,
    val ctrl: Boolean = false,
    val alt: Boolean = true,
    val shift: Boolean = false,
) {
    fun formatLabel(): String = buildList {
        if (ctrl) add("Ctrl")
        if (alt) add("Alt")
        if (shift) add("Shift")
        add(KeyEvent.getKeyText(keyCode))
    }.joinToString("+")
}

@Serializable
data class EdgeDropSettings(
    val enabled: Boolean = false,
    val stickPosition: String = StickEdge.LEFT.id,
    val hotZoneHeight: Float = 0.35f,
    val hotZoneWidthPx: Int = 3,
    val panelHeight: Float = 0.68f,
    val historyLimit: Int = 250,
    val autoDeleteHours: Int = 0,
    val clearUnpinnedOnRestart: Boolean = false,
    val suppressInFullscreen: Boolean = true,
    val hoverActivation: Boolean = true,
    val hoverOpenDelayMs: Int = EDGE_DROP_DEFAULT_HOVER_DELAY_MS,
    val hoverDelayConfigured: Boolean = false,
    val autoPasteOnClick: Boolean = true,
    val movePastedToTop: Boolean = true,
    val incognito: Boolean = false,
    val showEdgeBarIndicator: Boolean = true,
    val compactMode: Boolean = false,
    val hotkey: EdgeDropHotkey = EdgeDropHotkey(),
    val skinToneIndex: Int = 0,
    val lyricTextScalePercent: Int = 100,
    val savedWorkAreaX: Int? = null,
    val savedWorkAreaY: Int? = null,
    val savedWorkAreaW: Int? = null,
    val savedWorkAreaH: Int? = null,
) {
    fun normalized(): EdgeDropSettings {
        val resolvedDelay = if (!hoverDelayConfigured && hoverOpenDelayMs == 0) {
            EDGE_DROP_DEFAULT_HOVER_DELAY_MS
        } else {
            hoverOpenDelayMs.coerceIn(0, EDGE_DROP_MAX_HOVER_DELAY_MS)
        }
        return copy(
            stickPosition = StickEdge.fromId(stickPosition).id,
            hotZoneHeight = hotZoneHeight.coerceIn(0.20f, 0.70f),
            hotZoneWidthPx = hotZoneWidthPx.coerceIn(1, 12),
            panelHeight = panelHeight.coerceIn(0.40f, 0.92f),
            historyLimit = historyLimit.coerceIn(50, 2000),
            autoDeleteHours = autoDeleteHours.coerceAtLeast(0),
            hoverOpenDelayMs = resolvedDelay,
            skinToneIndex = skinToneIndex.coerceIn(0, 5),
            lyricTextScalePercent = lyricTextScalePercent.coerceIn(60, 200),
        )
    }

    val edge: StickEdge get() = StickEdge.fromId(stickPosition)
}

@Serializable
enum class EdgeItemKind {
    TEXT,
    IMAGE,
    IMAGE_COLLECTION,
    FILES,
}

@Serializable
data class EdgeImageEntry(
    val imageId: String,
    val width: Int = 0,
    val height: Int = 0,
    val bytes: Long = 0L,
    val ext: String = "png",
    val source: String = "image",
    val fileName: String? = null,
)

@Serializable
data class EdgeFileEntry(
    val path: String,
    val name: String,
    val ext: String = "",
    val sizeBytes: Long = 0L,
    val isImage: Boolean = false,
    val isDirectory: Boolean = false,
)

@Serializable
data class EdgeDropItem(
    val id: String,
    val kind: EdgeItemKind,
    val capturedAtMs: Long,
    val hitCount: Int = 1,
    val pinned: Boolean = false,
    val note: String? = null,
    val text: String = "",
    val isUrl: Boolean = false,
    val isColor: Boolean = false,
    val hasFullPayload: Boolean = false,
    val htmlPreview: String? = null,
    val linkTitle: String? = null,
    val linkService: String? = null,
    val linkSubtitle: String? = null,
    val images: List<EdgeImageEntry> = emptyList(),
    val files: List<EdgeFileEntry> = emptyList(),
) {
    /** Pinned items or items with user notes are kept across auto-evict & clear unpinned. */
    val isKept: Boolean get() = pinned || !note.isNullOrBlank()
}

data class DragSubRequest(
    val itemId: String,
    val subPath: String? = null,
    val imageId: String? = null,
)

sealed interface MergeOutcome {
    data object Success : MergeOutcome
    data class Failed(val message: String) : MergeOutcome
}

data class HoverDwellState(
    val startedAtMs: Long,
    val durationMs: Long,
)

const val EDGE_DROP_MAX_STACK = 10
const val EDGE_DROP_DEFAULT_HOVER_DELAY_MS = 500
const val EDGE_DROP_MAX_HOVER_DELAY_MS = 3000
