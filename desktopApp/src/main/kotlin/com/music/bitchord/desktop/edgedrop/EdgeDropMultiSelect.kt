package com.music.bitchord.desktop.edgedrop

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import com.music.bitchord.desktop.DesktopExternalLinks
import com.music.bitchord.desktop.DesktopPlatform
import com.music.bitchord.desktop.DesktopTrackLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image as SkiaImage
import java.awt.Color
import java.awt.Desktop
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.roundToInt

internal sealed interface PasteStep {
    val sourceItemId: String

    data class Text(val text: String, override val sourceItemId: String) : PasteStep
    data class ImagePath(val path: Path, override val sourceItemId: String) : PasteStep
    data class FileList(val paths: List<Path>, override val sourceItemId: String) : PasteStep
}

/**
 * Pure selection, image collage stitching, horizontal wheel mapping, and OS open helpers
 * for Lumina Drop multi-select and context actions.
 */
internal object EdgeDropMultiSelect {

    private val CLIPBOARD_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "wbmp")

    fun isImageExtension(ext: String): Boolean =
        ext.trimStart('.').lowercase(Locale.ROOT) in CLIPBOARD_IMAGE_EXTENSIONS

    fun isImageFilePath(path: Path): Boolean {
        val name = path.fileName?.toString().orEmpty()
        val dot = name.lastIndexOf('.')
        return dot >= 0 && dot + 1 < name.length && isImageExtension(name.substring(dot + 1))
    }

    /** True when the item represents pure clipboard image(s) or exclusively image files. */
    fun isPureImageItem(item: EdgeDropItem): Boolean = when (item.kind) {
        EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> item.images.isNotEmpty()
        EdgeItemKind.FILES -> item.files.isNotEmpty() && item.files.all { f ->
            !f.isDirectory && (f.isImage || isImageExtension(f.ext) || isImageFilePath(Path.of(f.path)))
        }
        EdgeItemKind.TEXT -> false
    }

    /** Collects concrete file paths for an image/file item in display order (`1 -> 2 -> 3`). */
    fun resolveItemImagePaths(
        item: EdgeDropItem,
        resolveStoredImage: (imageId: String, ext: String) -> Path?,
    ): List<Path> = when (item.kind) {
        EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION ->
            item.images.mapNotNull { img -> resolveStoredImage(img.imageId, img.ext) }
        EdgeItemKind.FILES ->
            item.files.mapNotNull { f ->
                val p = Path.of(f.path)
                if (!f.isDirectory && (f.isImage || isImageFilePath(p))) p else null
            }
        EdgeItemKind.TEXT -> emptyList()
    }

    /** Expands ordered items (including stacks/collections) into discrete paste steps preserving `1, 2, 3, 4` order. */
    fun buildOrderedPasteSteps(
        ordered: List<EdgeDropItem>,
        resolveStoredImage: (imageId: String, ext: String) -> Path?,
        resolveFullText: (itemId: String) -> String,
        fileExists: (Path) -> Boolean = { Files.exists(it) },
    ): List<PasteStep> {
        val steps = ArrayList<PasteStep>(ordered.size)
        for (item in ordered) {
            when (item.kind) {
                EdgeItemKind.TEXT -> {
                    val txt = resolveFullText(item.id)
                    if (txt.isNotEmpty()) {
                        steps.add(PasteStep.Text(txt, item.id))
                    }
                }
                EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> {
                    for (img in item.images) {
                        val path = resolveStoredImage(img.imageId, img.ext) ?: continue
                        if (fileExists(path)) {
                            steps.add(PasteStep.ImagePath(path, item.id))
                        }
                    }
                }
                EdgeItemKind.FILES -> {
                    val nonImageGroup = ArrayList<Path>()
                    fun flushNonImages() {
                        if (nonImageGroup.isNotEmpty()) {
                            steps.add(PasteStep.FileList(nonImageGroup.toList(), item.id))
                            nonImageGroup.clear()
                        }
                    }
                    for (f in item.files) {
                        val p = Path.of(f.path)
                        if (!fileExists(p)) continue
                        if (!f.isDirectory && (f.isImage || isImageFilePath(p))) {
                            flushNonImages()
                            steps.add(PasteStep.ImagePath(p, item.id))
                        } else {
                            nonImageGroup.add(p)
                        }
                    }
                    flushNonImages()
                }
            }
        }
        return steps
    }

    /** Decodes PNG/JPG/BMP/GIF as well as WebP/other Skiko-supported image files to AWT [BufferedImage]. */
    fun decodeBufferedImage(path: Path): BufferedImage? {
        if (!Files.isRegularFile(path)) return null
        val fromImageIo = runCatching { ImageIO.read(path.toFile()) }.getOrNull()
        if (fromImageIo != null) return fromImageIo
        return runCatching {
            val bytes = Files.readAllBytes(path)
            val skia = SkiaImage.makeFromEncoded(bytes)
            try {
                skia.toComposeImageBitmap().toAwtImage()
            } finally {
                skia.close()
            }
        }.getOrNull()
    }

    /** Normalizes opaque images to [BufferedImage.TYPE_INT_RGB] for broad Windows CF_DIB clipboard compatibility. */
    fun toClipboardCompatibleImage(image: BufferedImage): BufferedImage {
        if (image.type == BufferedImage.TYPE_INT_RGB) return image
        if (!image.colorModel.hasAlpha()) {
            val rgb = BufferedImage(image.width.coerceAtLeast(1), image.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
            val g = rgb.createGraphics()
            try {
                g.drawImage(image, 0, 0, null)
            } finally {
                g.dispose()
            }
            return rgb
        }
        return image
    }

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

        val out = BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_RGB)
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
