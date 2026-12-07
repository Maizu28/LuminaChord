package com.music.bitchord.desktop.edgedrop

import com.music.bitchord.desktop.DesktopPlatform
import com.music.bitchord.desktop.DesktopTrackLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Background clipboard watcher modelled after Edge-Drop's ClipboardWatcher + formats.ts:
 *  - Detects change via Win32 GetClipboardSequenceNumber() (zero OpenClipboard lock when idle)
 *  - Settles delayed formats (Explorer WM_RENDERALLFORMATS / copy storms)
 *  - Filters sensitive password manager / privacy clipboard formats
 *  - Skips bitmap decoding on massive spreadsheet copies
 *  - Supports self-paste pause / resync / invalidate so auto-paste never duplicates items
 */
class EdgeDropClipboardWatcher(
    private val store: EdgeDropStore,
) {
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "LuminaChord-EdgeDrop-Clipboard").apply { isDaemon = true }
    }

    private var pollTask: ScheduledFuture<*>? = null
    private var settleTask: ScheduledFuture<*>? = null

    private val pauseLock = Any()
    @Volatile
    private var paused = false
    @Volatile
    private var batchLockCount = 0
    @Volatile
    private var pauseGeneration = 0L
    @Volatile
    private var reading = false
    @Volatile
    private var lastSeq = 0
    @Volatile
    private var lastFallbackKey = ""
    @Volatile
    private var lastCapturedKey = ""
    @Volatile
    private var lastCapturedAtMs = 0L
    private var incompleteRetries = 0

    private val _captureHintTick = MutableStateFlow(0L)
    val captureHintTick: StateFlow<Long> = _captureHintTick.asStateFlow()

    fun start() {
        if (pollTask != null) return
        seedSignature()
        pollTask = scheduler.scheduleWithFixedDelay(
            { runCatching { pollTick() } },
            250L,
            250L,
            TimeUnit.MILLISECONDS,
        )
    }

    fun stop() {
        settleTask?.cancel(false)
        settleTask = null
        pollTask?.cancel(false)
        pollTask = null
    }

    fun shutdown() {
        stop()
        scheduler.shutdownNow()
    }

    fun setPaused(value: Boolean) {
        synchronized(pauseLock) {
            paused = value
            if (value) {
                settleTask?.cancel(false)
                settleTask = null
            } else {
                seedSignature()
            }
        }
    }

    /** Holds clipboard monitoring paused across an entire multi-item paste batch without mid-batch unpause races. */
    fun beginSelfWriteBatch() {
        synchronized(pauseLock) {
            batchLockCount++
            pauseGeneration++
            setPaused(true)
        }
    }

    fun endSelfWriteBatch(settleDelayMs: Long = 450L) {
        val genToCheck: Long = synchronized(pauseLock) {
            batchLockCount = (batchLockCount - 1).coerceAtLeast(0)
            if (batchLockCount > 0) return
            pauseGeneration
        }
        scheduler.schedule({
            synchronized(pauseLock) {
                if (batchLockCount == 0 && pauseGeneration == genToCheck) {
                    invalidateSignature()
                    setPaused(false)
                }
            }
        }, settleDelayMs, TimeUnit.MILLISECONDS)
    }

    private inline fun withSelfWrite(managePause: Boolean, action: () -> Boolean): Boolean {
        val genToCheck: Long? = if (managePause) {
            synchronized(pauseLock) {
                pauseGeneration++
                setPaused(true)
                pauseGeneration
            }
        } else {
            null
        }
        return try {
            action()
        } catch (t: Throwable) {
            DesktopTrackLog.log("EdgeDrop clipboard write failed: ${t.message}")
            false
        } finally {
            if (genToCheck != null) {
                scheduler.schedule({
                    synchronized(pauseLock) {
                        if (batchLockCount == 0 && pauseGeneration == genToCheck) {
                            invalidateSignature()
                            setPaused(false)
                        }
                    }
                }, 380L, TimeUnit.MILLISECONDS)
            }
        }
    }

    fun resyncSignature() {
        settleTask?.cancel(false)
        settleTask = null
        incompleteRetries = 0
        seedSignature()
    }

    fun invalidateSignature() {
        settleTask?.cancel(false)
        settleTask = null
        incompleteRetries = 0
        lastSeq = -1
        lastFallbackKey = "__post_paste__"
        lastCapturedKey = ""
        lastCapturedAtMs = 0L
    }

    private fun seedSignature() {
        if (DesktopPlatform.isWindows) {
            val seq = EdgeDropWin32.getClipboardSequenceNumber()
            if (seq > 0) {
                lastSeq = seq
                return
            }
        }
        lastFallbackKey = peekCheapSignature()
    }

    private fun pollTick() {
        if (paused || reading) return
        if (store.settings.value.incognito) return

        if (DesktopPlatform.isWindows) {
            val seq = EdgeDropWin32.getClipboardSequenceNumber()
            if (seq > 0) {
                if (seq == lastSeq) return
                lastSeq = seq
                onClipboardChanged()
                return
            }
        }
        val sig = peekCheapSignature()
        if (sig.isNotBlank() && sig != lastFallbackKey) {
            lastFallbackKey = sig
            onClipboardChanged()
        }
    }

    private fun onClipboardChanged() {
        val now = System.currentTimeMillis()
        if (absorbLateExplorerFormats(now)) {
            lastCapturedAtMs = now
            settleTask?.cancel(false)
            settleTask = null
            return
        }
        if (settleTask == null && now - lastCapturedAtMs >= COALESCE_MS) {
            _captureHintTick.value++
        }
        settleTask?.cancel(false)
        settleTask = scheduler.schedule({ commitCapture() }, SETTLE_MS, TimeUnit.MILLISECONDS)
    }

    private fun absorbLateExplorerFormats(now: Long): Boolean {
        if (lastCapturedKey.isBlank()) return false
        if (lastCapturedKey.startsWith("files|")) {
            val paths = EdgeDropWin32.readClipboardFilePaths()
            if (paths.isNotEmpty()) {
                val key = "files|${paths.map { it.lowercase() }.sorted().joinToString("\n")}"
                if (key == lastCapturedKey) return true
            }
        }
        if (now - lastCapturedAtMs >= COALESCE_MS) return false
        if (lastCapturedKey.startsWith("text|")) {
            val text = readSystemTextSafe()?.trim().orEmpty()
            if (text.isNotEmpty() && lastCapturedKey == "text|${sha256(text)}") return true
        }
        return false
    }

    private fun commitCapture() {
        settleTask = null
        if (paused || store.settings.value.incognito) return
        reading = true
        try {
            if (DesktopPlatform.isWindows && EdgeDropWin32.isClipboardPrivacyExcluded()) {
                return
            }

            // 1. Files (Win32 CF_HDROP or AWT javaFileListFlavor)
            val filePaths = readSystemFilePaths()
            if (filePaths.isNotEmpty()) {
                val key = "files|${filePaths.map { it.lowercase() }.sorted().joinToString("\n")}"
                if (key == lastCapturedKey) {
                    lastCapturedAtMs = System.currentTimeMillis()
                    return
                }
                lastCapturedKey = key
                lastCapturedAtMs = System.currentTimeMillis()
                incompleteRetries = 0
                store.addFiles(filePaths)
                return
            }

            // 2. Text / HTML / URL / Color (skip image decode on heavy spreadsheet copies)
            val text = readSystemTextSafe().orEmpty()
            val trimmed = text.trim()
            val skipImageBecauseTable = text.contains('\t') || text.count { it == '\n' } >= 2

            if (trimmed.isNotEmpty() && skipImageBecauseTable) {
                val key = "text|${sha256(trimmed)}"
                val now = System.currentTimeMillis()
                if (key == lastCapturedKey && now - lastCapturedAtMs < COALESCE_MS) {
                    lastCapturedAtMs = now
                    return
                }
                lastCapturedKey = key
                lastCapturedAtMs = now
                incompleteRetries = 0
                store.addText(text)
                return
            }

            // 3. Screenshot / bitmap image (when clipboard has image & not multi-line doc)
            val image = if (!skipImageBecauseTable) readSystemImageSafe() else null
            if (image != null && isImageIntent(trimmed)) {
                val png = EdgeDropStore.encodePng(image)
                val key = "img|${image.width}x${image.height}|${sha256Bytes(png)}"
                val now = System.currentTimeMillis()
                if (key == lastCapturedKey && now - lastCapturedAtMs < COALESCE_MS) {
                    lastCapturedAtMs = now
                    return
                }
                lastCapturedKey = key
                lastCapturedAtMs = now
                incompleteRetries = 0
                val source = if (trimmed.isBlank()) "screenshot" else "image"
                val entry = store.stageImageBytes(
                    pngBytes = png,
                    width = image.width,
                    height = image.height,
                    source = source,
                )
                store.addImage(entry)
                return
            }

            // 4. Plain text / URL / Color / Code
            if (trimmed.isNotEmpty()) {
                val key = "text|${sha256(trimmed)}"
                val now = System.currentTimeMillis()
                if (key == lastCapturedKey && now - lastCapturedAtMs < COALESCE_MS) {
                    lastCapturedAtMs = now
                    return
                }
                lastCapturedKey = key
                lastCapturedAtMs = now
                incompleteRetries = 0
                store.addText(text)
                return
            }

            if (incompleteRetries < MAX_INCOMPLETE_RETRIES &&
                DesktopPlatform.isWindows &&
                EdgeDropWin32.hasFileNameFormat()
            ) {
                incompleteRetries++
                settleTask = scheduler.schedule({ commitCapture() }, SETTLE_MS, TimeUnit.MILLISECONDS)
            } else {
                incompleteRetries = 0
            }
        } catch (t: Throwable) {
            DesktopTrackLog.log("EdgeDropClipboardWatcher error: ${t.message}")
        } finally {
            reading = false
            seedSignature()
        }
    }

    private fun isImageIntent(trimmedText: String): Boolean {
        if (trimmedText.isEmpty()) return true
        if (EdgeDropUrlParser.isUrl(trimmedText) && trimmedText.length < 500) return true
        if (trimmedText.contains('\t')) return false
        if (trimmedText.lines().count { it.isNotBlank() } > 1) return false
        return trimmedText.length <= 200
    }

    fun writeTextToClipboard(
        text: String,
        bypassRecord: Boolean = true,
        managePause: Boolean = true,
    ): Boolean = withSelfWrite(bypassRecord && managePause) {
        setClipboardContentsWithRetry(StringSelection(text))
    }

    fun writeItemToClipboard(
        item: EdgeDropItem,
        subRequest: DragSubRequest? = null,
        managePause: Boolean = true,
    ): Boolean = withSelfWrite(managePause) {
        when {
            subRequest?.subPath != null -> writeFilesToClipboardInternal(listOf(Path.of(subRequest.subPath)))
            subRequest?.imageId != null -> writeImageFileToClipboardInternal(store.resolveImagePath(subRequest.imageId))
            item.kind == EdgeItemKind.TEXT -> {
                val full = store.getFullText(item.id)
                setClipboardContentsWithRetry(StringSelection(full))
            }
            item.kind == EdgeItemKind.FILES -> {
                val paths = item.files.map { Path.of(it.path) }.filter { java.nio.file.Files.exists(it) }
                if (paths.isEmpty()) false else writeFilesToClipboardInternal(paths)
            }
            item.kind == EdgeItemKind.IMAGE && item.images.size == 1 -> {
                writeImageFileToClipboardInternal(store.resolveImagePath(item.images.first().imageId, item.images.first().ext))
            }
            item.kind == EdgeItemKind.IMAGE_COLLECTION || item.images.size > 1 -> {
                val staged = store.stageFilesForTransfer(DragSubRequest(itemId = item.id))
                if (staged.isEmpty()) false else writeFilesToClipboardInternal(staged)
            }
            else -> false
        }
    }

    fun writeImageFileToClipboard(path: Path, managePause: Boolean = true): Boolean =
        withSelfWrite(managePause) { writeImageFileToClipboardInternal(path) }

    fun writeImageToClipboard(image: BufferedImage, managePause: Boolean = true): Boolean =
        withSelfWrite(managePause) { writeBufferedImageToClipboardInternal(image) }

    fun writeFileListToClipboard(paths: List<Path>, managePause: Boolean = true): Boolean =
        withSelfWrite(managePause) { writeFilesToClipboardInternal(paths) }

    private fun setClipboardContentsWithRetry(transferable: Transferable): Boolean {
        var lastError: Throwable? = null
        repeat(12) { attempt ->
            try {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(transferable, null)
                return true
            } catch (t: Throwable) {
                lastError = t
                if (attempt < 11) {
                    runCatching { Thread.sleep(35L) }
                }
            }
        }
        DesktopTrackLog.log("EdgeDrop setClipboardContentsWithRetry failed after retries: ${lastError?.message}")
        return false
    }

    private fun writeFilesToClipboardInternal(paths: List<Path>): Boolean {
        val existing = paths.map { it.toAbsolutePath().toFile() }.filter { it.exists() }
        if (existing.isEmpty()) return false
        val transferable = object : Transferable {
            override fun getTransferDataFlavors(): Array<DataFlavor> =
                arrayOf(DataFlavor.javaFileListFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
                flavor == DataFlavor.javaFileListFlavor
            override fun getTransferData(flavor: DataFlavor): Any {
                if (flavor == DataFlavor.javaFileListFlavor) return existing
                throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
            }
        }
        return setClipboardContentsWithRetry(transferable)
    }

    private fun writeImageFileToClipboardInternal(path: Path?): Boolean {
        if (path == null || !java.nio.file.Files.isRegularFile(path)) return false
        val img = EdgeDropMultiSelect.decodeBufferedImage(path) ?: return false
        return writeBufferedImageToClipboardInternal(img)
    }

    private fun writeBufferedImageToClipboardInternal(img: BufferedImage): Boolean {
        val prepared = EdgeDropMultiSelect.toClipboardCompatibleImage(img)
        val transferable = object : Transferable {
            override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor
            override fun getTransferData(flavor: DataFlavor): Any {
                if (flavor == DataFlavor.imageFlavor) return prepared
                throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
            }
        }
        return setClipboardContentsWithRetry(transferable)
    }

    private fun peekCheapSignature(): String {
        val text = readSystemTextSafe()
        if (!text.isNullOrBlank()) return "t:${text.hashCode()}"
        val files = readSystemFilePaths()
        if (files.isNotEmpty()) return "f:${files.joinToString("|").hashCode()}"
        return ""
    }

    private fun readSystemFilePaths(): List<String> {
        if (DesktopPlatform.isWindows) {
            val winPaths = EdgeDropWin32.readClipboardFilePaths()
            if (winPaths.isNotEmpty()) return winPaths
        }
        return runCatching {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            if (!cb.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) return emptyList()
            @Suppress("UNCHECKED_CAST")
            val files = cb.getData(DataFlavor.javaFileListFlavor) as? List<File> ?: return emptyList()
            files.map { it.absolutePath }.filter { File(it).exists() }
        }.getOrDefault(emptyList())
    }

    private fun readSystemTextSafe(): String? = runCatching {
        val cb = Toolkit.getDefaultToolkit().systemClipboard
        if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
            cb.getData(DataFlavor.stringFlavor) as? String
        } else {
            null
        }
    }.getOrNull()

    private fun readSystemImageSafe(): BufferedImage? = runCatching {
        val cb = Toolkit.getDefaultToolkit().systemClipboard
        if (!cb.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null
        val awtImage = cb.getData(DataFlavor.imageFlavor) as? java.awt.Image ?: return null
        val w = awtImage.getWidth(null)
        val h = awtImage.getHeight(null)
        if (w <= 0 || h <= 0) return null
        if (awtImage is BufferedImage) return awtImage
        val copy = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = copy.createGraphics()
        g.drawImage(awtImage, 0, 0, null)
        g.dispose()
        copy
    }.getOrNull()

    companion object {
        private const val SETTLE_MS = 220L
        private const val COALESCE_MS = 500L
        private const val MAX_INCOMPLETE_RETRIES = 4

        private fun sha256(s: String): String = sha256Bytes(s.toByteArray(Charsets.UTF_8))

        private fun sha256Bytes(b: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}
