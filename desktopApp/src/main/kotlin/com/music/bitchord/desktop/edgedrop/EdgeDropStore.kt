package com.music.bitchord.desktop.edgedrop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.music.bitchord.desktop.DesktopTrackLog
import com.music.bitchord.desktop.DesktopWindowsCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.awt.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension

@Serializable
private data class EdgeItemsIndexEnvelope(
    val v: Int = 2,
    val encrypted: Boolean = false,
    val payload: String? = null,
    val items: List<EdgeDropItem>? = null,
)

@Serializable
private data class EdgeItemsPlain(
    val items: List<EdgeDropItem> = emptyList(),
)

@Serializable
private data class StagedTempRegistryFile(
    val v: Int = 1,
    val entries: List<StagedTempEntry> = emptyList(),
)

@Serializable
private data class StagedTempEntry(
    val sig: String,
    val files: List<String>,
)

/**
 * Atomic, DPAPI-encrypted persistence + stack/bundle manager + LRU thumbnail cache
 * + staged temp artifact lifecycle manager for Edge-Drop inside LuminaChord.
 */
class EdgeDropStore(
    private val rootDir: Path = defaultRootDirectory(),
    private val encryptAtRest: Boolean = true,
) {
    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val imagesDir = rootDir.resolve("images")
    private val textDir = rootDir.resolve("text")
    private val tempDir = rootDir.resolve("temp")
    private val indexFile = rootDir.resolve("items.json")
    private val settingsFile = rootDir.resolve("settings.json")
    private val emojiRecentsFile = rootDir.resolve("emoji_recents.json")
    private val tempRegistryFile = rootDir.resolve("temp_registry.json")

    private val lock = Any()
    private val itemsList = mutableListOf<EdgeDropItem>()
    private val sigToId = HashMap<String, String>()
    private val thumbCache = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > THUMBNAIL_LRU_MAX
    }

    private val ioScheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "LuminaChord-EdgeDrop-IO").apply { isDaemon = true }
    }
    private var pendingPersist: ScheduledFuture<*>? = null
    @Volatile
    private var indexUnreadable = false
    @Volatile
    private var indexEncrypted = false

    private val _items = MutableStateFlow<List<EdgeDropItem>>(emptyList())
    val items: StateFlow<List<EdgeDropItem>> = _items.asStateFlow()

    private val _settings = MutableStateFlow(EdgeDropSettings())
    val settings: StateFlow<EdgeDropSettings> = _settings.asStateFlow()

    private val _emojiRecents = MutableStateFlow<List<String>>(emptyList())
    val emojiRecents: StateFlow<List<String>> = _emojiRecents.asStateFlow()

    fun directoryLabel(): String = rootDir.toAbsolutePath().toString()
    fun tempDirectory(): Path = tempDir

    fun initialize() {
        ensureDirectories()
        loadSettings()
        loadEmojiRecents()
        loadIndex()
        reconcileTempRegistryOnStartup()

        val currentSettings = _settings.value
        if (currentSettings.clearUnpinnedOnRestart) {
            clearUnpinned()
        } else if (currentSettings.autoDeleteHours > 0) {
            pruneExpired(currentSettings.autoDeleteHours)
        }
        publishItems()
    }

    fun shutdown() {
        runCatching { pendingPersist?.cancel(false) }
        persistSync()
        ioScheduler.shutdownNow()
    }

    fun updateSettings(transform: (EdgeDropSettings) -> EdgeDropSettings): EdgeDropSettings {
        val next = synchronized(lock) {
            val updated = transform(_settings.value).normalized()
            _settings.value = updated
            writeAtomicText(settingsFile, prettyJson.encodeToString(updated))
            updated
        }
        if (next.autoDeleteHours > 0) {
            pruneExpired(next.autoDeleteHours)
        }
        return next
    }

    fun recordEmojiUse(emojiUnicode: String) {
        if (emojiUnicode.isBlank()) return
        synchronized(lock) {
            val next = (listOf(emojiUnicode) + _emojiRecents.value.filterNot { it == emojiUnicode }).take(32)
            _emojiRecents.value = next
            runCatching { writeAtomicText(emojiRecentsFile, json.encodeToString(next)) }
        }
    }

    fun get(id: String): EdgeDropItem? = synchronized(lock) {
        itemsList.firstOrNull { it.id == id }
    }

    fun getFullText(id: String): String {
        val it = get(id) ?: return ""
        if (!it.hasFullPayload) return it.text
        val p = textDir.resolve("$id.txt")
        return runCatching { Files.readString(p, StandardCharsets.UTF_8) }.getOrDefault(it.text)
    }

    fun resolveImagePath(imageId: String, ext: String = "png"): Path? {
        val cleanExt = ext.trimStart('.').lowercase(Locale.ROOT).ifBlank { "png" }
        val candidates = listOf(
            imagesDir.resolve("$imageId.$cleanExt"),
            imagesDir.resolve("$imageId.png"),
            imagesDir.resolve("$imageId.jpg"),
            imagesDir.resolve("$imageId.webp"),
        )
        return candidates.firstOrNull { Files.isRegularFile(it) }
    }

    fun thumbnailBitmap(pathOrImageId: String, isStoredImage: Boolean, ext: String = "png"): ImageBitmap? {
        val path = if (isStoredImage) resolveImagePath(pathOrImageId, ext) else runCatching { Path.of(pathOrImageId) }.getOrNull()
        if (path == null || !Files.isRegularFile(path)) return null
        val mtime = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)
        val size = runCatching { Files.size(path) }.getOrDefault(0L)
        val key = "${path.toAbsolutePath()}|$mtime:$size"
        synchronized(thumbCache) {
            thumbCache[key]?.let { return it }
        }
        val decoded = decodeScaledBufferedImage(path, MAX_THUMBNAIL_EDGE_PX)?.toComposeImageBitmap() ?: return null
        synchronized(thumbCache) {
            thumbCache[key] = decoded
        }
        return decoded
    }

    fun fullImageBitmap(imageId: String, ext: String = "png"): ImageBitmap? {
        val path = resolveImagePath(imageId, ext) ?: return null
        return decodeScaledBufferedImage(path, 1600)?.toComposeImageBitmap()
    }

    fun stageImageBytes(pngBytes: ByteArray, ext: String = "png", width: Int, height: Int, source: String, fileName: String? = null): EdgeImageEntry {
        ensureDirectories()
        val imageId = newId()
        val cleanExt = ext.trimStart('.').lowercase(Locale.ROOT).ifBlank { "png" }
        val dest = imagesDir.resolve("$imageId.$cleanExt")
        writeAtomicBytes(dest, pngBytes)
        return EdgeImageEntry(
            imageId = imageId,
            width = width,
            height = height,
            bytes = pngBytes.size.toLong(),
            ext = cleanExt,
            source = source,
            fileName = fileName,
        )
    }

    fun addText(
        rawText: String,
        htmlPreview: String? = null,
        forcedUrl: Boolean = false,
    ): EdgeDropItem? {
        val cleanText = rawText.take(500_000)
        if (cleanText.isBlank()) return null
        val trimmed = cleanText.trim()
        val isUrl = forcedUrl || EdgeDropUrlParser.isUrl(trimmed)
        val isColor = !isUrl && EdgeDropColorParser.parse(trimmed) != null
        val urlInfo = if (isUrl) EdgeDropUrlParser.parse(trimmed) else null

        val hasFull = cleanText.length > TEXT_PREVIEW_CHARS
        val preview = if (hasFull) cleanText.take(TEXT_PREVIEW_CHARS) else cleanText
        val id = newId()
        if (hasFull) {
            ensureDirectories()
            writeAtomicText(textDir.resolve("$id.txt"), cleanText)
        }

        val item = EdgeDropItem(
            id = id,
            kind = EdgeItemKind.TEXT,
            capturedAtMs = System.currentTimeMillis(),
            text = preview,
            isUrl = isUrl,
            isColor = isColor,
            hasFullPayload = hasFull,
            htmlPreview = htmlPreview?.take(32_768),
            linkTitle = urlInfo?.title,
            linkService = urlInfo?.serviceName,
            linkSubtitle = urlInfo?.subtitle,
        )
        val sig = computeSignature(item, cleanText)
        return upsertItem(item, sig, cleanText)
    }

    fun addImage(entry: EdgeImageEntry): EdgeDropItem {
        val item = EdgeDropItem(
            id = newId(),
            kind = EdgeItemKind.IMAGE,
            capturedAtMs = System.currentTimeMillis(),
            images = listOf(entry),
        )
        val sig = computeSignature(item, null)
        return upsertItem(item, sig, null)
    }

    fun addFiles(rawPaths: List<String>): Int {
        val valid = rawPaths.mapNotNull { raw ->
            val p = runCatching { Path.of(raw).toAbsolutePath().normalize() }.getOrNull() ?: return@mapNotNull null
            if (!Files.exists(p)) return@mapNotNull null
            buildFileEntry(p)
        }.distinctBy { it.path.lowercase(Locale.ROOT) }
        if (valid.isEmpty()) return 0

        val chunks = valid.chunked(EDGE_DROP_MAX_STACK)
        for (chunk in chunks.asReversed()) {
            val item = EdgeDropItem(
                id = newId(),
                kind = EdgeItemKind.FILES,
                capturedAtMs = System.currentTimeMillis(),
                files = chunk,
            )
            upsertItem(item, computeSignature(item, null), null)
        }
        return chunks.size
    }

    fun addFilesFromImage(paths: List<String>, existingNote: String? = null): EdgeDropItem? {
        val entries = paths.mapNotNull { runCatching { buildFileEntry(Path.of(it)) }.getOrNull() }
        if (entries.isEmpty()) return null
        val item = EdgeDropItem(
            id = newId(),
            kind = EdgeItemKind.FILES,
            capturedAtMs = System.currentTimeMillis(),
            note = existingNote,
            files = entries.take(EDGE_DROP_MAX_STACK),
        )
        return upsertItem(item, computeSignature(item, null), null)
    }

    private fun upsertItem(newItem: EdgeDropItem, sig: String, fullText: String?): EdgeDropItem {
        val result = synchronized(lock) {
            val now = System.currentTimeMillis()
            val existingId = sigToId[sig]
            val existingIdx = existingId?.let { eid -> itemsList.indexOfFirst { it.id == eid } } ?: -1
            if (existingIdx >= 0) {
                if (newItem.hasFullPayload) deleteTextFile(newItem.id)
                if (newItem.kind == EdgeItemKind.IMAGE) {
                    newItem.images.forEach { deleteImageFile(it.imageId, it.ext) }
                }
                val ex = itemsList.removeAt(existingIdx)
                val updated = ex.copy(
                    capturedAtMs = now,
                    hitCount = ex.hitCount + 1,
                    linkTitle = ex.linkTitle ?: newItem.linkTitle,
                    linkService = ex.linkService ?: newItem.linkService,
                    linkSubtitle = ex.linkSubtitle ?: newItem.linkSubtitle,
                )
                insertSortedFront(updated)
                updated
            } else {
                sigToId[sig] = newItem.id
                insertSortedFront(newItem)
                trimToLimitLocked(_settings.value.historyLimit)
                newItem
            }
        }
        schedulePersist()
        publishItems()
        return result
    }

    fun touch(id: String) {
        synchronized(lock) {
            val idx = itemsList.indexOfFirst { it.id == id }
            if (idx < 0) return
            val it = itemsList.removeAt(idx)
            insertSortedFront(it.copy(capturedAtMs = System.currentTimeMillis(), hitCount = it.hitCount + 1))
        }
        schedulePersist()
        publishItems()
    }

    fun setPinned(id: String, pinned: Boolean) {
        synchronized(lock) {
            val idx = itemsList.indexOfFirst { it.id == id }
            if (idx < 0) return
            val updated = itemsList.removeAt(idx).copy(pinned = pinned)
            insertSortedFront(updated)
        }
        schedulePersist()
        publishItems()
    }

    fun setNote(id: String, note: String?) {
        val cleaned = note?.trim()?.take(240)?.takeIf { it.isNotEmpty() }
        synchronized(lock) {
            val idx = itemsList.indexOfFirst { it.id == id }
            if (idx < 0) return
            itemsList[idx] = itemsList[idx].copy(note = cleaned)
        }
        schedulePersist()
        publishItems()
    }

    fun delete(id: String) {
        val removed = synchronized(lock) {
            val idx = itemsList.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized emptyList<EdgeDropItem>()
            val removedItem = itemsList.removeAt(idx)
            cleanupArtifacts(removedItem)
            rebuildSigIndexLocked()
            listOf(removedItem)
        }
        if (removed.isNotEmpty()) {
            forgetStagedTemp(removed)
            schedulePersist()
            publishItems()
        }
    }

    fun clearUnpinned() {
        val removed = synchronized(lock) {
            val keep = mutableListOf<EdgeDropItem>()
            val drop = mutableListOf<EdgeDropItem>()
            for (it in itemsList) {
                if (it.isKept) keep.add(it) else drop.add(it)
            }
            if (drop.isEmpty()) return@synchronized emptyList<EdgeDropItem>()
            drop.forEach(::cleanupArtifacts)
            itemsList.clear()
            itemsList.addAll(keep)
            rebuildSigIndexLocked()
            drop
        }
        if (removed.isNotEmpty()) {
            forgetStagedTemp(removed)
            persistSync()
            publishItems()
        }
    }

    fun pruneExpired(hours: Int): Boolean {
        if (hours <= 0) return false
        val cutoff = System.currentTimeMillis() - hours * 3_600_000L
        val removed = synchronized(lock) {
            val keep = mutableListOf<EdgeDropItem>()
            val drop = mutableListOf<EdgeDropItem>()
            for (it in itemsList) {
                if (it.isKept || it.capturedAtMs >= cutoff) keep.add(it) else drop.add(it)
            }
            if (drop.isEmpty()) return@synchronized emptyList<EdgeDropItem>()
            drop.forEach(::cleanupArtifacts)
            itemsList.clear()
            itemsList.addAll(keep)
            rebuildSigIndexLocked()
            drop
        }
        if (removed.isNotEmpty()) {
            forgetStagedTemp(removed)
            persistSync()
            publishItems()
        }
        return removed.isNotEmpty()
    }

    /** Combine two compatible non-text cards (files / images) into a bundle stack up to [EDGE_DROP_MAX_STACK]. */
    fun merge(sourceId: String, targetId: String): MergeOutcome {
        if (sourceId == targetId) return MergeOutcome.Failed("Tidak dapat menggabungkan kartu yang sama.")
        val result = synchronized(lock) {
            val srcIdx = itemsList.indexOfFirst { it.id == sourceId }
            val tgtIdx = itemsList.indexOfFirst { it.id == targetId }
            if (srcIdx < 0 || tgtIdx < 0) return@synchronized MergeOutcome.Failed("Item tidak ditemukan.")

            val src = itemsList[srcIdx]
            val tgt = itemsList[tgtIdx]
            if (src.kind == EdgeItemKind.TEXT || tgt.kind == EdgeItemKind.TEXT) {
                return@synchronized MergeOutcome.Failed("Teks dan link tidak bisa digabung ke File Stack.")
            }

            val srcPureImg = src.kind == EdgeItemKind.IMAGE || src.kind == EdgeItemKind.IMAGE_COLLECTION
            val tgtPureImg = tgt.kind == EdgeItemKind.IMAGE || tgt.kind == EdgeItemKind.IMAGE_COLLECTION

            val mergedTarget: EdgeDropItem = if (srcPureImg && tgtPureImg) {
                val combined = (tgt.images + src.images).distinctBy { it.imageId }
                if (combined.size > EDGE_DROP_MAX_STACK) {
                    return@synchronized MergeOutcome.Failed("Maksimal $EDGE_DROP_MAX_STACK gambar dalam 1 stack.")
                }
                tgt.copy(
                    kind = EdgeItemKind.IMAGE_COLLECTION,
                    images = combined,
                    capturedAtMs = System.currentTimeMillis(),
                    note = mergeNotes(tgt.note, src.note),
                )
            } else {
                val combinedFiles = (itemToFileEntries(tgt) + itemToFileEntries(src)).distinctBy { it.path.lowercase(Locale.ROOT) }
                if (combinedFiles.size > EDGE_DROP_MAX_STACK) {
                    return@synchronized MergeOutcome.Failed("Maksimal $EDGE_DROP_MAX_STACK file dalam 1 stack.")
                }
                tgt.copy(
                    kind = EdgeItemKind.FILES,
                    images = emptyList(),
                    files = combinedFiles,
                    capturedAtMs = System.currentTimeMillis(),
                    note = mergeNotes(tgt.note, src.note),
                )
            }

            itemsList[tgtIdx] = mergedTarget
            itemsList.removeAt(srcIdx)
            rebuildSigIndexLocked()
            MergeOutcome.Success
        }
        if (result == MergeOutcome.Success) {
            schedulePersist()
            publishItems()
        }
        return result
    }

    /** Detach one sub-item out of a stack into its own top-level card. */
    fun splitSubItem(req: DragSubRequest): Boolean {
        val ok = synchronized(lock) {
            val idx = itemsList.indexOfFirst { it.id == req.itemId }
            if (idx < 0) return@synchronized false
            val parent = itemsList[idx]
            when {
                req.imageId != null && parent.kind == EdgeItemKind.IMAGE_COLLECTION -> {
                    val img = parent.images.firstOrNull { it.imageId == req.imageId } ?: return@synchronized false
                    val remaining = parent.images.filterNot { it.imageId == req.imageId }
                    if (remaining.isEmpty()) {
                        itemsList.removeAt(idx)
                    } else {
                        itemsList[idx] = parent.copy(
                            kind = if (remaining.size == 1) EdgeItemKind.IMAGE else EdgeItemKind.IMAGE_COLLECTION,
                            images = remaining,
                        )
                    }
                    itemsList.add(
                        idx.coerceAtMost(itemsList.size),
                        EdgeDropItem(
                            id = newId(),
                            kind = EdgeItemKind.IMAGE,
                            capturedAtMs = System.currentTimeMillis(),
                            images = listOf(img),
                        ),
                    )
                    rebuildSigIndexLocked()
                    true
                }
                req.subPath != null && parent.kind == EdgeItemKind.FILES -> {
                    val entry = parent.files.firstOrNull { it.path == req.subPath } ?: return@synchronized false
                    val remaining = parent.files.filterNot { it.path == req.subPath }
                    if (remaining.isEmpty()) {
                        itemsList.removeAt(idx)
                    } else {
                        itemsList[idx] = parent.copy(files = remaining)
                    }
                    itemsList.add(
                        idx.coerceAtMost(itemsList.size),
                        EdgeDropItem(
                            id = newId(),
                            kind = EdgeItemKind.FILES,
                            capturedAtMs = System.currentTimeMillis(),
                            files = listOf(entry),
                        ),
                    )
                    rebuildSigIndexLocked()
                    true
                }
                else -> false
            }
        }
        if (ok) {
            schedulePersist()
            publishItems()
        }
        return ok
    }

    fun removeSubItem(req: DragSubRequest): Boolean {
        val removed = synchronized(lock) {
            val idx = itemsList.indexOfFirst { it.id == req.itemId }
            if (idx < 0) return@synchronized null
            val parent = itemsList[idx]
            when {
                req.imageId != null && (parent.kind == EdgeItemKind.IMAGE_COLLECTION || parent.kind == EdgeItemKind.IMAGE) -> {
                    val target = parent.images.firstOrNull { it.imageId == req.imageId } ?: return@synchronized null
                    deleteImageFile(target.imageId, target.ext)
                    val remaining = parent.images.filterNot { it.imageId == req.imageId }
                    if (remaining.isEmpty()) {
                        itemsList.removeAt(idx)
                    } else {
                        itemsList[idx] = parent.copy(
                            kind = if (remaining.size == 1) EdgeItemKind.IMAGE else EdgeItemKind.IMAGE_COLLECTION,
                            images = remaining,
                        )
                    }
                    rebuildSigIndexLocked()
                    parent
                }
                req.subPath != null && parent.kind == EdgeItemKind.FILES -> {
                    val remaining = parent.files.filterNot { it.path == req.subPath }
                    if (remaining.size == parent.files.size) return@synchronized null
                    if (remaining.isEmpty()) itemsList.removeAt(idx) else itemsList[idx] = parent.copy(files = remaining)
                    rebuildSigIndexLocked()
                    parent
                }
                else -> null
            }
        }
        if (removed != null) {
            forgetStagedTemp(listOf(removed))
            schedulePersist()
            publishItems()
            return true
        }
        return false
    }

    /** Stage real files inside [tempDir] for native drag-out or Explorer copy, tracked for later reaping. */
    fun stageFilesForTransfer(req: DragSubRequest): List<Path> {
        val item = get(req.itemId) ?: return emptyList()
        ensureDirectories()
        val staged = when {
            req.subPath != null -> {
                val p = Path.of(req.subPath)
                if (Files.exists(p)) listOf(p) else emptyList()
            }
            req.imageId != null -> {
                val img = item.images.firstOrNull { it.imageId == req.imageId }
                val idx = item.images.indexOfFirst { it.imageId == req.imageId }.coerceAtLeast(0)
                if (img != null) listOfNotNull(stageSingleImageToTemp(img, item.capturedAtMs, idx + 1)) else emptyList()
            }
            item.kind == EdgeItemKind.FILES -> item.files.mapNotNull { entry ->
                val p = Path.of(entry.path)
                if (Files.exists(p)) p else null
            }
            item.kind == EdgeItemKind.IMAGE || item.kind == EdgeItemKind.IMAGE_COLLECTION -> {
                item.images.mapIndexedNotNull { idx, img ->
                    stageSingleImageToTemp(img, item.capturedAtMs, if (item.images.size > 1) idx + 1 else null)
                }
            }
            item.kind == EdgeItemKind.TEXT -> {
                val content = getFullText(item.id)
                val dest = tempDir.resolve("Snippet_${item.id.take(8)}.txt")
                writeAtomicText(dest, content)
                listOf(dest)
            }
            else -> emptyList()
        }
        val ownTemp = staged.filter { it.toAbsolutePath().normalize().startsWith(tempDir.toAbsolutePath().normalize()) }
        if (ownTemp.isNotEmpty()) {
            recordStagedTemp(item, ownTemp)
        }
        return staged
    }

    fun saveItemImagesToDownloads(id: String): List<Path> {
        val item = get(id) ?: return emptyList()
        val downloads = Path.of(System.getProperty("user.home"), "Downloads")
        runCatching { Files.createDirectories(downloads) }
        val saved = mutableListOf<Path>()
        item.images.forEachIndexed { idx, img ->
            val src = resolveImagePath(img.imageId, img.ext) ?: return@forEachIndexed
            val targetName = formatImageFileName(img, item.capturedAtMs, if (item.images.size > 1) idx + 1 else null)
            val dest = resolveUniquePath(downloads, targetName)
            runCatching {
                Files.copy(src, dest, StandardCopyOption.REPLACE_EXISTING)
                saved.add(dest)
            }
        }
        return saved
    }

    private fun stageSingleImageToTemp(img: EdgeImageEntry, capturedAtMs: Long, indexSuffix: Int?): Path? {
        val src = resolveImagePath(img.imageId, img.ext) ?: return null
        val fileName = formatImageFileName(img, capturedAtMs, indexSuffix)
        val dest = resolveUniqueTempImagePath(fileName, src)
        if (!Files.exists(dest) || runCatching { Files.mismatch(src, dest) != -1L }.getOrDefault(true)) {
            runCatching { Files.copy(src, dest, StandardCopyOption.REPLACE_EXISTING) }.getOrNull() ?: return null
        }
        return dest
    }

    private fun formatImageFileName(img: EdgeImageEntry, capturedAtMs: Long, indexSuffix: Int?): String {
        val cleanExt = img.ext.trimStart('.').ifBlank { "png" }
        val suffix = if (indexSuffix != null && indexSuffix > 1) " ($indexSuffix)" else ""
        val customBase = img.fileName
            ?.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), "_")
            ?.trim()
            ?.substringBeforeLast('.')
            ?.takeIf { it.isNotBlank() }
        val base = customBase ?: run {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date(capturedAtMs))
            val prefix = if (img.source == "screenshot") "Screenshot" else "Image"
            "$prefix $stamp"
        }
        return "$base$suffix.$cleanExt"
    }

    private fun resolveUniqueTempImagePath(fileName: String, src: Path): Path {
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "png")
        var candidate = tempDir.resolve("$base.$ext")
        if (!Files.exists(candidate)) return candidate
        if (runCatching { Files.mismatch(src, candidate) == -1L }.getOrDefault(false)) {
            return candidate
        }
        var n = 2
        while (Files.exists(candidate) && n < 1000) {
            candidate = tempDir.resolve("$base ($n).$ext")
            if (Files.exists(candidate) && runCatching { Files.mismatch(src, candidate) == -1L }.getOrDefault(false)) {
                return candidate
            }
            n++
        }
        return candidate
    }

    private fun resolveUniquePath(dir: Path, fileName: String): Path {
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "png")
        var candidate = dir.resolve("$base.$ext")
        var n = 2
        while (Files.exists(candidate) && n < 1000) {
            candidate = dir.resolve("$base ($n).$ext")
            n++
        }
        return candidate
    }

    private fun itemToFileEntries(item: EdgeDropItem): List<EdgeFileEntry> = when (item.kind) {
        EdgeItemKind.FILES -> item.files
        EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> item.images.mapNotNull { img ->
            val p = resolveImagePath(img.imageId, img.ext) ?: return@mapNotNull null
            buildFileEntry(p)
        }
        EdgeItemKind.TEXT -> emptyList()
    }

    private fun insertSortedFront(item: EdgeDropItem) {
        if (item.pinned) {
            itemsList.add(0, item)
        } else {
            val firstUnpinned = itemsList.indexOfFirst { !it.pinned }
            if (firstUnpinned < 0) itemsList.add(item) else itemsList.add(firstUnpinned, item)
        }
    }

    private fun trimToLimitLocked(limit: Int) {
        var unpinnedCount = itemsList.count { !it.isKept }
        if (unpinnedCount <= limit) return
        val removed = mutableListOf<EdgeDropItem>()
        for (i in itemsList.lastIndex downTo 0) {
            if (unpinnedCount <= limit) break
            val it = itemsList[i]
            if (!it.isKept) {
                itemsList.removeAt(i)
                cleanupArtifacts(it)
                removed.add(it)
                unpinnedCount--
            }
        }
        if (removed.isNotEmpty()) {
            rebuildSigIndexLocked()
            forgetStagedTemp(removed)
        }
    }

    private fun cleanupArtifacts(item: EdgeDropItem) {
        if (item.hasFullPayload) deleteTextFile(item.id)
        item.images.forEach { deleteImageFile(it.imageId, it.ext) }
    }

    private fun deleteTextFile(id: String) {
        runCatching { Files.deleteIfExists(textDir.resolve("$id.txt")) }
    }

    private fun deleteImageFile(imageId: String, ext: String) {
        val p = resolveImagePath(imageId, ext) ?: return
        runCatching { Files.deleteIfExists(p) }
    }

    private fun rebuildSigIndexLocked() {
        sigToId.clear()
        for (it in itemsList) {
            val full = if (it.hasFullPayload) runCatching { Files.readString(textDir.resolve("${it.id}.txt")) }.getOrNull() else null
            sigToId[computeSignature(it, full)] = it.id
        }
    }

    private fun computeSignature(item: EdgeDropItem, fullText: String?): String = when (item.kind) {
        EdgeItemKind.TEXT -> sha256("text:${fullText ?: item.text}")
        EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION ->
            sha256("imgs:${item.images.joinToString("|") { "${it.width}x${it.height}:${it.bytes}:${it.imageId}" }}")
        EdgeItemKind.FILES ->
            sha256("files:${item.files.map { it.path.lowercase(Locale.ROOT) }.sorted().joinToString("\n")}")
    }

    private fun publishItems() {
        val snap = synchronized(lock) { itemsList.toList() }
        _items.value = snap
    }

    private fun schedulePersist() {
        pendingPersist?.cancel(false)
        pendingPersist = ioScheduler.schedule({ persistSync() }, 180, TimeUnit.MILLISECONDS)
    }

    fun persistSync(): Boolean {
        if (indexUnreadable) return false
        val plain = synchronized(lock) { json.encodeToString(EdgeItemsPlain(itemsList.toList())) }
        return runCatching {
            ensureDirectories()
            if (encryptAtRest) {
                val sealed = DesktopWindowsCrypto.protect(plain.toByteArray(StandardCharsets.UTF_8))
                if (sealed != null) {
                    val env = EdgeItemsIndexEnvelope(
                        v = 2,
                        encrypted = true,
                        payload = Base64.getEncoder().encodeToString(sealed),
                    )
                    writeAtomicText(indexFile, json.encodeToString(env))
                    indexEncrypted = true
                    return@runCatching true
                }
                if (indexEncrypted) {
                    DesktopTrackLog.log("EdgeDropStore: DPAPI unavailable, preserving encrypted history")
                    return@runCatching false
                }
            }
            val env = EdgeItemsIndexEnvelope(v = 2, encrypted = false, items = synchronized(lock) { itemsList.toList() })
            writeAtomicText(indexFile, json.encodeToString(env))
            true
        }.onFailure {
            DesktopTrackLog.log("EdgeDropStore: persistSync failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun loadSettings() {
        val loaded = runCatching {
            if (Files.isRegularFile(settingsFile)) {
                json.decodeFromString<EdgeDropSettings>(readRetrying(settingsFile).toString(StandardCharsets.UTF_8)).normalized()
            } else {
                EdgeDropSettings()
            }
        }.getOrElse { EdgeDropSettings() }
        _settings.value = loaded
    }

    private fun loadEmojiRecents() {
        val loaded = runCatching {
            if (Files.isRegularFile(emojiRecentsFile)) {
                json.decodeFromString<List<String>>(readRetrying(emojiRecentsFile).toString(StandardCharsets.UTF_8))
            } else emptyList()
        }.getOrElse { emptyList() }
        _emojiRecents.value = loaded.take(32)
    }

    private fun loadIndex() {
        indexUnreadable = false
        indexEncrypted = false
        synchronized(lock) { itemsList.clear() }
        if (!Files.isRegularFile(indexFile)) {
            rebuildSigIndexLocked()
            return
        }
        val raw = runCatching { readRetrying(indexFile) }.getOrElse {
            indexUnreadable = true
            return
        }
        if (raw.isEmpty()) return
        val parsed = runCatching {
            val env = json.decodeFromString<EdgeItemsIndexEnvelope>(raw.toString(StandardCharsets.UTF_8).trim())
            if (env.encrypted && !env.payload.isNullOrBlank()) {
                indexEncrypted = true
                val bytes = Base64.getDecoder().decode(env.payload)
                val decrypted = DesktopWindowsCrypto.unprotect(bytes)?.toString(StandardCharsets.UTF_8)
                    ?: throw IllegalStateException("DPAPI decrypt returned null")
                json.decodeFromString<EdgeItemsPlain>(decrypted).items
            } else {
                env.items ?: emptyList()
            }
        }
        parsed.fold(
            onSuccess = { loaded ->
                synchronized(lock) {
                    itemsList.addAll(loaded.sortedWith(compareByDescending<EdgeDropItem> { it.pinned }.thenByDescending { it.capturedAtMs }))
                    rebuildSigIndexLocked()
                }
            },
            onFailure = {
                val backup = rootDir.resolve("items.json.unreadable-${System.currentTimeMillis()}.bak")
                runCatching { Files.write(backup, raw) }.onFailure {
                    indexUnreadable = true
                }
                DesktopTrackLog.log("EdgeDropStore: unreadable index quarantined to ${backup.name}")
            },
        )
    }

    private fun recordStagedTemp(owner: EdgeDropItem, newFiles: List<Path>) {
        val sig = computeSignature(owner, null)
        val newPaths = newFiles.map { it.toAbsolutePath().normalize().toString() }
        ioScheduler.execute {
            val reg = loadTempRegistry().toMutableList()
            val existing = reg.indexOfFirst { it.sig == sig }
            if (existing >= 0) {
                val combined = (reg[existing].files + newPaths).distinct()
                reg[existing] = StagedTempEntry(sig, combined)
            } else {
                reg.add(StagedTempEntry(sig, newPaths))
                while (reg.size > 512) {
                    val dropped = reg.removeAt(0)
                    dropped.files.forEach { runCatching { Files.deleteIfExists(Path.of(it)) } }
                }
            }
            saveTempRegistry(reg)
        }
    }

    private fun forgetStagedTemp(removed: List<EdgeDropItem>) {
        val sigs = removed.mapTo(HashSet()) { computeSignature(it, null) }
        ioScheduler.execute {
            val reg = loadTempRegistry()
            val keep = mutableListOf<StagedTempEntry>()
            for (entry in reg) {
                if (entry.sig in sigs) {
                    entry.files.forEach { runCatching { Files.deleteIfExists(Path.of(it)) } }
                } else {
                    keep.add(entry)
                }
            }
            if (keep.size != reg.size) saveTempRegistry(keep)
        }
    }

    private fun reconcileTempRegistryOnStartup() {
        ensureDirectories()
        val liveSigs = synchronized(lock) { sigToId.keys.toSet() }
        val reg = loadTempRegistry()
        val keptEntries = reg.filter { it.sig in liveSigs }
        val trackedLiveFiles = keptEntries.flatMapTo(HashSet()) { e -> e.files.map { Path.of(it).toAbsolutePath().normalize().toString() } }
        if (keptEntries.size != reg.size) {
            saveTempRegistry(keptEntries)
        }
        runCatching {
            Files.list(tempDir).use { stream ->
                stream.forEach { p ->
                    val norm = p.toAbsolutePath().normalize().toString()
                    if (norm !in trackedLiveFiles) {
                        runCatching { Files.deleteIfExists(p) }
                    }
                }
            }
        }
    }

    private fun loadTempRegistry(): List<StagedTempEntry> = runCatching {
        if (!Files.isRegularFile(tempRegistryFile)) return emptyList()
        json.decodeFromString<StagedTempRegistryFile>(Files.readString(tempRegistryFile, StandardCharsets.UTF_8)).entries
    }.getOrElse { emptyList() }

    private fun saveTempRegistry(entries: List<StagedTempEntry>) {
        runCatching {
            writeAtomicText(tempRegistryFile, json.encodeToString(StagedTempRegistryFile(entries = entries)))
        }
    }

    private fun ensureDirectories() {
        runCatching {
            Files.createDirectories(rootDir)
            Files.createDirectories(imagesDir)
            Files.createDirectories(textDir)
            Files.createDirectories(tempDir)
        }
    }

    private fun buildFileEntry(path: Path): EdgeFileEntry {
        val abs = path.toAbsolutePath().normalize()
        val isDir = abs.isDirectory()
        val ext = if (isDir) "" else abs.extension.lowercase(Locale.ROOT)
        val size = if (!isDir && abs.isRegularFile()) runCatching { Files.size(abs) }.getOrDefault(0L) else 0L
        return EdgeFileEntry(
            path = abs.toString(),
            name = abs.name.ifBlank { abs.toString() },
            ext = ext,
            sizeBytes = size,
            isImage = !isDir && ext in IMAGE_EXTS,
            isDirectory = isDir,
        )
    }

    private fun mergeNotes(targetNote: String?, sourceNote: String?): String? {
        val parts = listOfNotNull(targetNote?.trim()?.takeIf { it.isNotEmpty() }, sourceNote?.trim()?.takeIf { it.isNotEmpty() }).distinct()
        return parts.joinToString(" · ").take(240).takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val TEXT_PREVIEW_CHARS = 300
        private const val MAX_THUMBNAIL_EDGE_PX = 240
        private const val THUMBNAIL_LRU_MAX = 64
        private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "avif")

        fun defaultRootDirectory(): Path {
            val isWindows = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)
            if (isWindows) {
                val preferred = Path.of("C:\\LuminaChord\\EdgeDrop")
                if (canEnsureDir(preferred)) return preferred
            }
            return Path.of(System.getProperty("user.home"), "LuminaChord", "EdgeDrop")
        }

        private fun canEnsureDir(dir: Path): Boolean = runCatching {
            Files.createDirectories(dir)
            Files.isWritable(dir)
        }.getOrDefault(false)

        private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

        private fun sha256(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(StandardCharsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun writeAtomicText(file: Path, text: String) {
            writeAtomicBytes(file, text.toByteArray(StandardCharsets.UTF_8))
        }

        private fun writeAtomicBytes(file: Path, bytes: ByteArray) {
            file.parent?.let { Files.createDirectories(it) }
            val tmp = file.resolveSibling(".${file.fileName}.${System.nanoTime()}.tmp")
            try {
                FileChannel.open(
                    tmp,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                ).use { channel ->
                    channel.write(ByteBuffer.wrap(bytes))
                    channel.force(true)
                }
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                runCatching { Files.deleteIfExists(tmp) }
            }
        }

        private fun readRetrying(file: Path): ByteArray {
            var lastErr: Throwable? = null
            repeat(3) { attempt ->
                try {
                    return Files.readAllBytes(file)
                } catch (t: Throwable) {
                    lastErr = t
                    if (attempt < 2) Thread.sleep(80L)
                }
            }
            throw (lastErr ?: IllegalStateException("Cannot read $file"))
        }

        private fun decodeScaledBufferedImage(path: Path, maxEdge: Int): BufferedImage? = runCatching {
            val raw = EdgeDropMultiSelect.decodeBufferedImage(path) ?: return null
            val w = raw.width
            val h = raw.height
            if (w <= maxEdge && h <= maxEdge) return raw
            val scale = maxEdge.toDouble() / maxOf(w, h).toDouble()
            val nw = (w * scale).toInt().coerceAtLeast(1)
            val nh = (h * scale).toInt().coerceAtLeast(1)
            val resized = BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB)
            val g = resized.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(raw.getScaledInstance(nw, nh, Image.SCALE_SMOOTH), 0, 0, null)
            g.dispose()
            resized
        }.getOrNull()

        fun encodePng(img: BufferedImage): ByteArray {
            val baos = ByteArrayOutputStream()
            ImageIO.write(img, "png", baos)
            return baos.toByteArray()
        }

        fun decodeImageBytes(bytes: ByteArray): BufferedImage? = runCatching {
            ImageIO.read(ByteArrayInputStream(bytes))
        }.getOrNull()
    }
}
