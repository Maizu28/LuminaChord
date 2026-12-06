package com.music.bitchord.desktop.edgedrop

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import com.music.bitchord.desktop.DesktopExternalLinks
import com.music.bitchord.desktop.DesktopPlatform
import com.music.bitchord.desktop.DesktopTrackLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.awt.Color
import java.awt.Desktop
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.roundToInt

/**
 * Pure selection, image collage stitching, horizontal wheel mapping, and OS open helpers
 * for Lumina Drop multi-select and context actions.
 */
internal object EdgeDropMultiSelect {

    /**
     * Toggles [itemId] in [current] while preserving the user's pick order (1, 2, 3...).
     * Removing an element compacts remaining indices automatically.
     */
    fun toggleOrderedSelection(current: List<String>, itemId: String): List<String> =
        if (itemId in current) current.filterNot { it == itemId } else current + itemId

    /**
     * Extends [current] across [visibleIds] from [anchorId] to [targetId] in directional order.
     * Existing selected items retain their earlier pick numbers; new items append in range order.
     */
    fun rangeSelectOrdered(
        current: List<String>,
        visibleIds: List<String>,
        anchorId: String?,
        targetId: String,
    ): List<String> {
        val targetIdx = visibleIds.indexOf(targetId)
        if (targetIdx < 0) return current
        val anchorIdx = anchorId?.let { visibleIds.indexOf(it) }?.takeIf { it >= 0 }
        if (anchorIdx == null) {
            return if (targetId in current) current else current + targetId
        }
        val indices = if (anchorIdx <= targetIdx) {
            (anchorIdx..targetIdx).toList()
        } else {
            (anchorIdx downTo targetIdx).toList()
        }
        val out = current.toMutableList()
        val seen = out.toHashSet()
        for (idx in indices) {
            val id = visibleIds[idx]
            if (seen.add(id)) out.add(id)
        }
        return out
    }

    /** Joins ordered text items into one combined payload, optionally numbered `1. ...`. */
    fun combineTexts(texts: List<String>, numbered: Boolean = false): String {
        val cleaned = texts.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return ""
        return if (numbered) {
            cleaned.mapIndexed { idx, s -> "${idx + 1}. $s" }.joinToString("\n")
        } else {
            cleaned.joinToString("\n")
        }
    }

    /** Resolves mouse wheel delta for horizontal strips so regular vertical wheel scrolls cleanly. */
    fun resolveHorizontalWheelDelta(scrollDeltaX: Float, scrollDeltaY: Float): Float =
        if (scrollDeltaX != 0f) scrollDeltaX else scrollDeltaY

    /**
     * Composites [images] into a single vertical strip image in exact selection order (1 -> 2 -> 3 -> 4),
     * normalizing width cleanly without stretching aspect ratios.
     */
    fun stitchImagesVertically(
        images: List<BufferedImage>,
        gapPx: Int = 12,
        paddingPx: Int = 12,
    ): BufferedImage? {
        if (images.isEmpty()) return null
        if (images.size == 1) return images.first()

        val maxSrcW = images.maxOf { it.width.coerceAtLeast(1) }
        val targetW = maxSrcW.coerceIn(480, 1440)
        val innerW = (targetW - paddingPx * 2).coerceAtLeast(120)

        val scaledDims = images.map { img ->
            val srcW = img.width.coerceAtLeast(1)
            val srcH = img.height.coerceAtLeast(1)
            val drawW = if (srcW <= innerW) srcW else innerW
            val scale = drawW.toDouble() / srcW.toDouble()
            val drawH = (srcH * scale).roundToInt().coerceAtLeast(1)
            drawW to drawH
        }

        val canvasW = (scaledDims.maxOf { it.first } + paddingPx * 2).coerceAtLeast(1)
        val totalContentH = scaledDims.sumOf { it.second } + gapPx * (images.size - 1)
        val canvasH = (totalContentH + paddingPx * 2).coerceAtLeast(1)

        val out = BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color(0x14, 0x14, 0x16)
            g.fillRect(0, 0, canvasW, canvasH)

            var y = paddingPx
            images.forEachIndexed { idx, img ->
                val (drawW, drawH) = scaledDims[idx]
                val x = (canvasW - drawW) / 2
                g.drawImage(img, x, y, drawW, drawH, null)
                y += drawH + gapPx
            }
        } finally {
            g.dispose()
        }
        return out
    }
}

internal object EdgeDropOsActions {

    fun openUrl(url: String) {
        DesktopExternalLinks.open(url)
    }

    fun openPath(path: Path): Boolean {
        val file = path.toAbsolutePath().toFile()
        if (!file.exists()) return false
        return runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file)
                true
            } else if (DesktopPlatform.isWindows) {
                ProcessBuilder("cmd", "/c", "start", "", "\"${file.absolutePath}\"").start()
                true
            } else {
                false
            }
        }.onFailure {
            DesktopTrackLog.log("EdgeDropOsActions openPath failed: ${it.message}")
        }.getOrDefault(false)
    }

    fun openWithPath(path: Path): Boolean {
        val file = path.toAbsolutePath().toFile()
        if (!file.exists()) return false
        if (file.isDirectory) return openPath(path)
        return runCatching {
            if (DesktopPlatform.isWindows) {
                ProcessBuilder("rundll32.exe", "shell32.dll,OpenAs_RunDLL", file.absolutePath).start()
                true
            } else {
                openPath(path)
            }
        }.onFailure {
            DesktopTrackLog.log("EdgeDropOsActions openWithPath failed: ${it.message}")
        }.getOrDefault(false)
    }

    fun openTextFile(tempDir: Path, text: String, openWith: Boolean): Boolean = runCatching {
        Files.createDirectories(tempDir)
        val tmp = tempDir.resolve("luminadrop_text_${System.currentTimeMillis()}.txt")
        Files.writeString(tmp, text, StandardCharsets.UTF_8)
        if (openWith) openWithPath(tmp) else openPath(tmp)
    }.onFailure {
        DesktopTrackLog.log("EdgeDropOsActions openTextFile failed: ${it.message}")
    }.getOrDefault(false)
}

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.edgeHorizontalWheelScroll(
    state: LazyListState,
    scope: CoroutineScope,
    stepPx: Float = 84f,
): Modifier = onPointerEvent(PointerEventType.Scroll) { event ->
    val change = event.changes.firstOrNull() ?: return@onPointerEvent
    val delta = EdgeDropMultiSelect.resolveHorizontalWheelDelta(change.scrollDelta.x, change.scrollDelta.y)
    if (delta != 0f) {
        scope.launch { state.scrollBy(delta * stepPx) }
        change.consume()
    }
}
