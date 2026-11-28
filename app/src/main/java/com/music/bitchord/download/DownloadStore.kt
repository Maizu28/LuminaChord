package com.music.bitchord.download

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.music.bitchord.R
import com.music.bitchord.data.DebugLog as Log
import com.music.bitchord.data.LocalMediaRepository
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.settings.AppSettings
import java.io.File
import java.io.OutputStream
import java.util.Locale

/**
 * Where a downloaded track goes, and how it gets there.
 *
 * Downloads save outside app-private data so songs survive app reinstalls and stay easy to find:
 *
 *  - When **Local music folder** has been chosen via SAF, files are staged locally for
 *    transcoding/tagging and committed directly into that picked folder via [DocumentsContract].
 *  - When **Local music folder** is unset (`All audio folders`), files save directly to
 *    `/storage/emulated/0/LuminaChord/Music` (and are scanned by `MediaScannerConnection`).
 */
object DownloadStore {

    private const val TAG = "BitChord"

    /** Legacy subfolder kept for migrating older `Music/BitChord` downloads. */
    const val FOLDER = "BitChord"

    /** Default public home subfolder used when Local Music is set to "All audio folders". */
    const val DEFAULT_PUBLIC_RELATIVE_PATH = "LuminaChord/Music"
    const val DEFAULT_PUBLIC_PATH_LABEL = "/storage/emulated/0/LuminaChord/Music"

    fun defaultPublicDirectory(): File =
        File(Environment.getExternalStorageDirectory(), DEFAULT_PUBLIC_RELATIVE_PATH)

    fun folderDisplayLabel(context: Context): String {
        val treeUri = AppSettings.localMusicFolderUri.value
        if (treeUri.isBlank()) return DEFAULT_PUBLIC_PATH_LABEL
        return LocalMediaRepository.selectedFolderAbsolutePath(treeUri)
            ?: LocalMediaRepository.selectedFolderLabel(treeUri)
            ?: context.getString(R.string.local_music_folder)
    }

    /** Whether API <= 29 runtime `WRITE_EXTERNAL_STORAGE` should be requested instead of All Files Access. */
    fun needsLegacyPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R

    /** Whether Android 11+ `MANAGE_EXTERNAL_STORAGE` is required because default home storage is active. */
    fun needsAllFilesPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && AppSettings.localMusicFolderUri.value.isBlank()

    fun hasWriteAccess(context: Context): Boolean {
        val treeUri = AppSettings.localMusicFolderUri.value
        if (treeUri.isNotBlank()) {
            return hasTreeWritePermission(context, treeUri)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasTreeWritePermission(context: Context, treeUriString: String): Boolean {
        if (treeUriString.isBlank()) return false
        val parsed = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        return context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == parsed && perm.isWritePermission
        }
    }

    private val nameLock = Any()
    private val reservedNames = HashSet<String>()

    /** First `Name (n).ext` not already present in the download folder. */
    fun nextAvailableName(context: Context, name: String): String = nextAvailableName(name) { existing(context, it) != null }

    /**
     * Reserve a destination name and begin writing it, atomically.
     *
     * Two workers can finish downloads with the same artist/title at once; both
     * seeing "no file yet" and choosing the same name would make one overwrite
     * the other. The reservation closes the gap between choosing and writing,
     * and is released by [Pending.commit] or [Pending.abort].
     */
    fun reserveAndBegin(context: Context, baseName: String, mimeType: String): Pending = synchronized(nameLock) {
        val dot = baseName.lastIndexOf('.')
        val stem = if (dot > 0) baseName.substring(0, dot) else baseName
        val extension = if (dot > 0) baseName.substring(dot) else ""
        var candidate = baseName
        var suffix = 2
        while (candidate in reservedNames || existing(context, candidate) != null) {
            candidate = "$stem (${suffix++})$extension"
        }
        reservedNames += candidate
        try {
            begin(context, candidate, mimeType).also { pending ->
                pending.releaseReservation = { synchronized(nameLock) { reservedNames.remove(candidate) } }
            }
        } catch (t: Throwable) {
            reservedNames.remove(candidate)
            throw t
        }
    }

    /** Distinct from a network failure: a full device must say so. */
    internal fun requireFreeSpace(availableBytes: Long, minimumBytes: Long) {
        if (availableBytes < minimumBytes) {
            throw InsufficientSpaceException(
                "Not enough free storage — ${minimumBytes / (1024 * 1024)} MB is required before downloading",
            )
        }
    }

    /**
     * Extra room a transfer must leave beside the bytes it still has to write.
     *
     * Tagging rewrites the finished file with the cover and lyrics embedded, so
     * the last thing a download does needs somewhere to put a second copy of
     * itself. Eight megabytes covers a full-size cover and a long lyric sheet;
     * anything larger would start refusing downloads that would in fact have
     * finished.
     */
    internal const val TRANSFER_HEADROOM_BYTES = 8L * 1024 * 1024

    /**
     * Whether a transfer with [remainingBytes] still to write fits in
     * [availableBytes].
     *
     * A null or negative remainder means the length is not known — a chunked
     * response, or a manifest being fetched segment by segment — and only the
     * headroom is required. That is deliberately the conservative choice in the
     * other direction: refusing a download because of a guess is worse than
     * letting it run and failing at ENOSPC, which [Downloads] now reports as a
     * storage fault rather than a network one.
     */
    internal fun transferFits(availableBytes: Long, remainingBytes: Long?): Boolean {
        val remaining = (remainingBytes ?: 0L).coerceAtLeast(0L)
        return availableBytes >= remaining + TRANSFER_HEADROOM_BYTES
    }

    /** Free space on the volume downloads are currently being written to. */
    fun availableBytes(context: Context): Long = StatFs(freeSpacePath(context)).availableBytes

    /**
     * Fail a transfer that cannot finish, before it writes the bytes it would
     * have to throw away.
     *
     * The check at [begin] is a snapshot taken before the first byte; a queue of
     * four lossless albums can fill the device long before the last one starts.
     * This is the same question asked again mid-flight, which is the only way a
     * download that is *already* doomed stops early enough to say why.
     */
    fun requireTransferSpace(context: Context, remainingBytes: Long?) {
        val available = availableBytes(context)
        if (transferFits(available, remainingBytes)) return
        val needed = ((remainingBytes ?: 0L).coerceAtLeast(0L) + TRANSFER_HEADROOM_BYTES) / (1024 * 1024)
        throw InsufficientSpaceException(
            "Not enough free storage to finish this download — $needed MB still to write",
        )
    }

    // ---- Naming -------------------------------------------------------------

    /**
     * What the file is called: `Artist - Title.ext`.
     */
    fun fileNameFor(song: Song, extension: String): String {
        val artist = sanitise(song.artist)
        val title = sanitise(song.title)
        val stem = when {
            artist.isEmpty() -> title
            title.isEmpty() -> artist
            else -> "$artist - $title"
        }.ifEmpty { song.videoId }
        return "${stem.take(MAX_STEM_CHARS).trimEnd()}.$extension"
    }

    private fun sanitise(raw: String): String = raw
        .replace(ILLEGAL, " ")
        .replace(WHITESPACE, " ")
        .trim()
        .trim('.')

    private val ILLEGAL = Regex("""[\\/:*?"<>|\x00-\x1F]""")
    private val WHITESPACE = Regex("""\s+""")
    private const val MAX_STEM_CHARS = 120

    /** Name allocation that never overwrites an unrelated recording. */
    internal fun nextAvailableName(name: String, taken: (String) -> Boolean): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var suffix = 2
        while (true) {
            val candidate = "$stem ($suffix)$extension"
            if (!taken(candidate)) return candidate
            suffix++
        }
    }

    /** Free space required before starting a new download. */
    private const val MIN_FREE_BYTES = 64L * 1024 * 1024

    class InsufficientSpaceException(message: String) : IllegalStateException(message)

    /** What a file of some codec is called and what the store is told it is. */
    class Storable(val extension: String, val mimeType: String)

    fun storable(codec: String?): Storable? = when (codec?.lowercase(Locale.ROOT)?.trim()) {
        "flac", "x-flac" -> Storable("flac", "audio/flac")
        "wav", "x-wav", "wave" -> Storable("wav", "audio/x-wav")
        "alac", "m4a", "mp4", "eac3-joc", "ec3-joc", "dolby-atmos" -> Storable("m4a", "audio/mp4")
        else -> null
    }

    // ---- Lookup -------------------------------------------------------------

    fun existing(context: Context, name: String): Uri? {
        val treeUri = AppSettings.localMusicFolderUri.value
        if (treeUri.isNotBlank()) {
            return findDocumentInTree(context, treeUri, name)
        }
        val direct = File(defaultPublicDirectory(), name)
        if (direct.isFile && direct.length() > 0L) return Uri.fromFile(direct)
        return null
    }

    private fun findDocumentInTree(context: Context, treeUriString: String, name: String): Uri? = runCatching {
        val treeUri = Uri.parse(treeUriString)
        val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            if (idCol < 0 || nameCol < 0) return@use null
            while (cursor.moveToNext()) {
                val docName = cursor.getString(nameCol) ?: continue
                if (docName.equals(name, ignoreCase = false)) {
                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 1L
                    if (size > 0L) {
                        return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
                    }
                }
            }
            null
        }
    }.onFailure { Log.w(TAG, "SAF lookup failed for $name: ${it.message}") }.getOrNull()

    fun exists(context: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File) ?: return false
            return file.isFile && file.length() > 0L
        }
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            pfd.statSize != 0L
        } == true
    }.getOrDefault(false)

    fun delete(context: Context, uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") {
            uri.path?.let { path ->
                val file = File(path)
                if (file.name == "playlist.m3u8" && file.parentFile?.parentFile?.name == "offline-hls") {
                    file.parentFile?.deleteRecursively() == true
                } else {
                    file.delete()
                }
            } == true
        } else if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } else {
            context.contentResolver.delete(uri, null, null) > 0
        }
    }.onFailure { Log.w(TAG, "could not delete $uri: ${it.message}") }.getOrDefault(false)

    /** True when [uri] already lives inside the currently selected destination directory. */
    fun isInCurrentTarget(context: Context, uri: Uri): Boolean {
        val treeUri = AppSettings.localMusicFolderUri.value
        if (treeUri.isNotBlank()) {
            val parsedTree = Uri.parse(treeUri)
            val treeId = runCatching { DocumentsContract.getTreeDocumentId(parsedTree) }.getOrNull()
            if (uri.scheme == "content" && uri.authority == parsedTree.authority &&
                treeId != null && DocumentsContract.isDocumentUri(context, uri)
            ) {
                val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                if (docId != null && docId.substringBeforeLast('/', "") == treeId) return true
            }
            val selectedPath = LocalMediaRepository.selectedFolderAbsolutePath(treeUri)
            val filePath = uri.takeIf { it.scheme == "file" }?.path
            if (selectedPath != null && filePath != null) {
                val targetCanonical = runCatching { File(selectedPath).canonicalPath }.getOrNull()
                val fileParentCanonical = runCatching { File(filePath).parentFile?.canonicalPath }.getOrNull()
                if (targetCanonical != null && targetCanonical.equals(fileParentCanonical, ignoreCase = true)) {
                    return true
                }
            }
            return false
        }
        if (uri.scheme != "file") return false
        val parent = uri.path?.let(::File)?.parentFile ?: return false
        return runCatching {
            parent.canonicalPath.equals(defaultPublicDirectory().canonicalPath, ignoreCase = true)
        }.getOrDefault(false)
    }

    // ---- Writing ------------------------------------------------------------

    /**
     * Stages bytes inside app cache first so conversion ([DownloadEncoder]) and metadata tagging
     * ([MediaTagger]) always operate on a local seekable file before atomic publication to either
     * `/storage/emulated/0/LuminaChord/Music` or the user's SAF `Local music folder`.
     */
    class Pending internal constructor(
        private val context: Context,
        val name: String,
        private val mimeType: String,
        val stagingFile: File,
        private val treeUriString: String,
    ) {
        internal var releaseReservation: (() -> Unit)? = null
        private var reservationReleased = false

        private fun releaseOnce() {
            if (reservationReleased) return
            reservationReleased = true
            releaseReservation?.invoke()
            releaseReservation = null
        }

        val tagUri: Uri get() = Uri.fromFile(stagingFile)

        fun openStream(): OutputStream {
            stagingFile.parentFile?.mkdirs()
            return stagingFile.outputStream().buffered()
        }

        fun commit(): Uri {
            try {
                return commitNow()
            } finally {
                releaseOnce()
                stagingFile.delete()
            }
        }

        private fun commitNow(): Uri {
            check(stagingFile.isFile && stagingFile.length() > 0L) {
                "Download failed: nothing was written"
            }
            if (treeUriString.isNotBlank()) {
                check(hasTreeWritePermission(context, treeUriString)) {
                    "Local music folder lacks write access — re-select the folder in Settings"
                }
                val treeUri = Uri.parse(treeUriString)
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                    treeUri,
                    DocumentsContract.getTreeDocumentId(treeUri),
                )
                findDocumentInTree(context, treeUriString, name)?.let { existingUri ->
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, existingUri) }
                }
                val created = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    mimeType,
                    name,
                ) ?: error("Could not create $name in selected Local music folder")
                try {
                    context.contentResolver.openOutputStream(created, "w")?.use { out ->
                        stagingFile.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                    } ?: error("Could not open $name for writing")
                } catch (e: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, created) }
                    throw e
                }
                return created
            }

            check(hasWriteAccess(context)) {
                context.getString(R.string.all_files_permission_required_save)
            }
            val dir = defaultPublicDirectory()
            if (!dir.exists() && !dir.mkdirs()) {
                error("Could not create ${dir.absolutePath}")
            }
            val target = File(dir, name)
            val part = File(dir, ".$name.part")
            part.delete()
            try {
                stagingFile.inputStream().use { input ->
                    part.outputStream().buffered().use { out -> input.copyTo(out, 64 * 1024) }
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) error("Could not finish writing $name")
            } catch (e: Throwable) {
                part.delete()
                throw e
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(target.absolutePath),
                arrayOf(mimeType),
                null,
            )
            return Uri.fromFile(target)
        }

        fun abort() {
            try {
                stagingFile.delete()
            } finally {
                releaseOnce()
            }
        }
    }

    fun begin(context: Context, name: String, mimeType: String): Pending {
        requireFreeSpace(StatFs(freeSpacePath(context)).availableBytes, MIN_FREE_BYTES)
        val treeUri = AppSettings.localMusicFolderUri.value
        if (treeUri.isNotBlank()) {
            check(hasTreeWritePermission(context, treeUri)) {
                "Local music folder lacks write access — re-select the folder in Settings"
            }
        } else {
            check(hasWriteAccess(context)) {
                context.getString(R.string.all_files_permission_required_save)
            }
        }
        val stageDir = File(context.cacheDir, "download-stage").apply { mkdirs() }
        val safeStageName = "stage-${System.nanoTime()}-${name.replace(ILLEGAL, "_")}"
        val stageFile = File(stageDir, safeStageName)
        stageFile.delete()
        return Pending(
            context = context,
            name = name,
            mimeType = mimeType,
            stagingFile = stageFile,
            treeUriString = treeUri,
        )
    }

    /** Copies an existing [sourceUri] into the active destination folder and returns its new [Uri]. */
    fun importFile(context: Context, sourceUri: Uri, name: String, mimeType: String): Uri? {
        if (!hasWriteAccess(context)) return null
        existing(context, name)?.let { return it }
        var pending: Pending? = null
        return runCatching {
            val dest = begin(context, name, mimeType)
            pending = dest
            val input = if (sourceUri.scheme == "file") {
                File(requireNotNull(sourceUri.path)).inputStream()
            } else {
                context.contentResolver.openInputStream(sourceUri)
            } ?: return null
            input.use { src ->
                dest.openStream().use { out -> src.copyTo(out, 64 * 1024) }
            }
            val committed = dest.commit()
            pending = null
            committed
        }.onFailure {
            pending?.abort()
            Log.w(TAG, "migration copy failed for $name: ${it.message}")
        }.getOrNull()
    }

    /** Where offline HLS and DASH packages live — one directory each. */
    private fun packageRoot(context: Context): File = File(context.filesDir, "offline-hls")

    /**
     * A package directory younger than this is assumed to be a download that is
     * still running.
     */
    internal const val ORPHAN_MIN_AGE_MS = 24L * 60 * 60 * 1000L

    internal fun orphanedPackages(
        root: File,
        referenced: Set<String>,
        nowMillis: Long,
        minAgeMillis: Long = ORPHAN_MIN_AGE_MS,
    ): List<File> {
        val entries = root.listFiles() ?: return emptyList()
        return entries.filter { entry ->
            entry.isDirectory &&
                entry.name !in referenced &&
                nowMillis - entry.lastModified() >= minAgeMillis
        }
    }

    internal fun removePackages(packages: List<File>): Int =
        packages.count { it.deleteRecursively() }

    fun reclaimOrphanedPackages(
        context: Context,
        referenced: Set<String>,
        nowMillis: Long = System.currentTimeMillis(),
        minAgeMillis: Long = ORPHAN_MIN_AGE_MS,
    ): Int {
        val orphans = orphanedPackages(packageRoot(context), referenced, nowMillis, minAgeMillis)
        val removed = removePackages(orphans)
        if (removed > 0) Log.d(TAG, "reclaimed $removed orphaned offline packages")
        return removed
    }

    private fun freeSpacePath(context: Context): String {
        val treeUri = AppSettings.localMusicFolderUri.value
        if (treeUri.isNotBlank()) {
            val selected = LocalMediaRepository.selectedFolderAbsolutePath(treeUri)?.let(::File)
            if (selected != null && selected.exists()) return selected.path
            return context.cacheDir.path
        }
        @Suppress("DEPRECATION")
        return Environment.getExternalStorageDirectory().path
    }
}
