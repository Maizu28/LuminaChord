package com.music.bitchord.desktop.edgedrop

import com.music.bitchord.desktop.DesktopPlatform
import com.music.bitchord.desktop.DesktopTrackLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.EventQueue
import java.awt.Window
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Coordinates Edge-Drop's full lifecycle when enabled from LuminaChord Settings:
 *  - [EdgeDropStore] (atomic + DPAPI)
 *  - [EdgeDropClipboardWatcher] (low-lock Win32 seq watcher + privacy exclusion)
 *  - Adaptive cursor hover poll + 3-pillar seam-aware + dual-threshold hysteresis
 *  - Fullscreen game/movie suppress + external SysDragImage detector
 *  - Verified foreground tracking for Click-to-AutoPaste (`Ctrl+V`)
 */
object EdgeDropManager {
    val store: EdgeDropStore by lazy { EdgeDropStore() }
    val clipboardWatcher: EdgeDropClipboardWatcher by lazy { EdgeDropClipboardWatcher(store) }

    private val _initialized = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> get() = store.settings.value.let { _enabledFlow }.asStateFlow()

    private val _enabledFlow = MutableStateFlow(false)
    val isOpen = MutableStateFlow(false)
    val isPinnedOpen = MutableStateFlow(false)
    val activeTab = MutableStateFlow(EdgeDrawerTab.CLIPBOARD)
    val filterType = MutableStateFlow(EdgeFilterType.ALL)
    val searchQuery = MutableStateFlow("")
    val previewItemId = MutableStateFlow<String?>(null)
    val editingNoteItemId = MutableStateFlow<String?>(null)
    val mergingSourceId = MutableStateFlow<String?>(null)
    val externalDragActive = MutableStateFlow(false)
    val dragOverDrawer = MutableStateFlow(false)
    val toastMessage = MutableStateFlow<String?>(null)
    val workArea = MutableStateFlow(EdgeWorkArea(0, 0, 1920, 1080, 1.0, true))
    val copyFlareTick = MutableStateFlow(0L)
    val fullscreenSuppressed = MutableStateFlow(false)
    val settingsDialogOpen = MutableStateFlow(false)
    val inBladeSettings = MutableStateFlow(false)
    val inBladeSettingsTab = MutableStateFlow(0)
    val activeCardMenuId = MutableStateFlow<String?>(null)
    val expandedStackId = MutableStateFlow<String?>(null)
    val selectedItemIds = MutableStateFlow<List<String>>(emptyList())
    val selectionAnchorId = MutableStateFlow<String?>(null)
    val hoverDwellState = MutableStateFlow<HoverDwellState?>(null)

    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "LuminaChord-EdgeDrop-Hover").apply { isDaemon = true }
    }

    private var initializedOnce = false
    private var started = false
    private var pollTask: ScheduledFuture<*>? = null
    private var fullscreenTask: ScheduledFuture<*>? = null
    private var toastTask: ScheduledFuture<*>? = null
    private var dwellTask: ScheduledFuture<*>? = null
    private var graceTask: ScheduledFuture<*>? = null

    @Volatile
    private var overlayWindow: Window? = null
    @Volatile
    private var seamState = SeamTrackerState()
    @Volatile
    private var isFastPoll = false
    @Volatile
    private var lastProximityExitMs = 0L
    @Volatile
    private var boostUntilMs = 0L
    @Volatile
    private var keyboardHoldCount = 0
    @Volatile
    private var lastToggleAtMs = 0L
    @Volatile
    private var lastAutoPasteAtMs = 0L

    fun ensureInitialized(): EdgeDropSettings {
        if (!initializedOnce) {
            initializedOnce = true
            store.initialize()
            _enabledFlow.value = store.settings.value.enabled
            _initialized.value = true
        }
        return store.settings.value
    }

    fun startIfEnabled() {
        val cfg = ensureInitialized()
        _enabledFlow.value = cfg.enabled
        if (cfg.enabled) startServices() else stopServices()
    }

    fun setFeatureEnabled(enable: Boolean): EdgeDropSettings {
        ensureInitialized()
        val updated = store.updateSettings { it.copy(enabled = enable) }
        _enabledFlow.value = updated.enabled
        if (updated.enabled) {
            startServices()
        } else {
            stopServices()
        }
        return updated
    }

    fun updateSettings(transform: (EdgeDropSettings) -> EdgeDropSettings): EdgeDropSettings {
        val prev = ensureInitialized()
        val updated = store.updateSettings(transform)
        _enabledFlow.value = updated.enabled
        if (updated.enabled && prev.hotkey != updated.hotkey) {
            EdgeDropWin32.startGlobalHotkey(updated.hotkey) { toggleFromHotkeyOrTray() }
        }
        if (updated.stickPosition != prev.stickPosition) {
            seamState = SeamTrackerState()
        }
        if (updated.hoverOpenDelayMs != prev.hoverOpenDelayMs ||
            updated.hoverActivation != prev.hoverActivation ||
            updated.stickPosition != prev.stickPosition
        ) {
            cancelDwell()
        }
        if (updated.enabled && !started) {
            startServices()
        } else if (!updated.enabled && started) {
            stopServices()
        }
        return updated
    }

    fun attachOverlayWindow(window: Window) {
        overlayWindow = window
        EdgeDropDragBridge.installDropTarget(
            window = window,
            onDragHoverChanged = { over ->
                dragOverDrawer.value = over
                if (over) {
                    cancelGraceClose()
                    openDrawer()
                }
            },
            onFilesDropped = { files ->
                dragOverDrawer.value = false
                val paths = files.map { it.absolutePath }
                val stacks = store.addFiles(paths)
                if (stacks > 1) {
                    showToast("Dibagi ke $stacks stack file (maks $EDGE_DROP_MAX_STACK per stack)")
                } else {
                    showToast("${paths.size} file ditambahkan ke Lumina Drop")
                }
            },
            onTextDropped = { text ->
                dragOverDrawer.value = false
                store.addText(text)
                showToast("Teks / tautan ditambahkan ke Lumina Drop")
            },
        )
        syncWindowInteractivity()
    }

    fun detachOverlayWindow() {
        overlayWindow = null
    }

    private fun startServices() {
        if (started) return
        started = true
        refreshWorkArea()
        boostUntilMs = System.currentTimeMillis() + 8_000L
        clipboardWatcher.start()
        EdgeDropWin32.startGlobalHotkey(store.settings.value.hotkey) {
            toggleFromHotkeyOrTray()
        }
        scheduleCursorPoll(fast = true)
        fullscreenTask = scheduler.scheduleWithFixedDelay(
            {
                if (!started) return@scheduleWithFixedDelay
                val sup = store.settings.value.suppressInFullscreen && EdgeDropWin32.isFullscreenAppActive()
                fullscreenSuppressed.value = sup
                if (sup && isOpen.value && !isPinnedOpen.value) {
                    closeDrawerImmediate()
                }
            },
            300L,
            800L,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun stopServices() {
        if (!started) return
        started = false
        closeDrawerImmediate()
        pollTask?.cancel(false)
        pollTask = null
        fullscreenTask?.cancel(false)
        fullscreenTask = null
        cancelDwell()
        graceTask?.cancel(false)
        graceTask = null
        EdgeDropWin32.stopGlobalHotkey()
        clipboardWatcher.stop()
    }

    fun shutdown() {
        stopServices()
        clipboardWatcher.shutdown()
        store.shutdown()
        scheduler.shutdownNow()
    }

    fun refreshWorkArea() {
        val displays = EdgeDropWin32.getWorkAreas()
        if (displays.isEmpty()) return
        val s = store.settings.value
        val resolved = EdgeDropStickProbe.resolvePreferredMonitor(
            displays = displays,
            savedX = s.savedWorkAreaX,
            savedY = s.savedWorkAreaY,
            savedW = s.savedWorkAreaW,
            savedH = s.savedWorkAreaH,
        ) ?: return
        workArea.value = resolved
        if (s.savedWorkAreaX != resolved.x || s.savedWorkAreaW != resolved.width) {
            store.updateSettings {
                it.copy(
                    savedWorkAreaX = resolved.x,
                    savedWorkAreaY = resolved.y,
                    savedWorkAreaW = resolved.width,
                    savedWorkAreaH = resolved.height,
                )
            }
        }
    }

    fun toggleFromHotkeyOrTray(tab: EdgeDrawerTab? = null) {
        val now = System.currentTimeMillis()
        if (now - lastToggleAtMs < 350L) return
        lastToggleAtMs = now
        if (!store.settings.value.enabled) {
            setFeatureEnabled(true)
        }
        if (tab != null) activeTab.value = tab
        if (isOpen.value && tab == null) {
            closeDrawerImmediate()
        } else {
            EdgeDropWin32.captureExternalForeground(overlayWindow)
            openDrawer()
        }
    }

    fun openDrawer() {
        cancelDwell()
        cancelGraceClose()
        if (!isOpen.value) {
            EdgeDropWin32.captureExternalForeground(overlayWindow)
            isOpen.value = true
            syncWindowInteractivity()
        }
    }

    fun closeDrawerImmediate() {
        cancelDwell()
        cancelGraceClose()
        releaseAllKeyboard()
        previewItemId.value = null
        editingNoteItemId.value = null
        mergingSourceId.value = null
        activeCardMenuId.value = null
        selectedItemIds.value = emptyList()
        selectionAnchorId.value = null
        inBladeSettings.value = false
        isPinnedOpen.value = false
        if (isOpen.value) {
            isOpen.value = false
            syncWindowInteractivity()
        }
    }

    fun togglePinnedOpen() {
        isPinnedOpen.value = !isPinnedOpen.value
        if (isPinnedOpen.value) cancelGraceClose()
    }

    /** Borrows keyboard focus cleanly for Search / Note editing while panel stays non-stealing otherwise. */
    fun acquireKeyboardFocus() {
        keyboardHoldCount++
        val win = overlayWindow ?: return
        EventQueue.invokeLater {
            win.focusableWindowState = true
            EdgeDropWin32.applyEdgeWindowStyles(win, clickThrough = false, noActivate = false)
            win.toFront()
            win.requestFocus()
        }
    }

    fun releaseKeyboardFocus() {
        keyboardHoldCount = (keyboardHoldCount - 1).coerceAtLeast(0)
        if (keyboardHoldCount > 0) return
        scheduler.schedule({
            if (keyboardHoldCount > 0) return@schedule
            val win = overlayWindow ?: return@schedule
            EventQueue.invokeLater {
                win.focusableWindowState = false
                EdgeDropWin32.applyEdgeWindowStyles(win, clickThrough = !isOpen.value, noActivate = true)
            }
        }, 150L, TimeUnit.MILLISECONDS)
    }

    private fun releaseAllKeyboard() {
        keyboardHoldCount = 0
        val win = overlayWindow ?: return
        EventQueue.invokeLater {
            win.focusableWindowState = false
            EdgeDropWin32.applyEdgeWindowStyles(win, clickThrough = !isOpen.value, noActivate = true)
        }
    }

    private fun syncWindowInteractivity() {
        val win = overlayWindow ?: return
        val interactive = isOpen.value
        EventQueue.invokeLater {
            if (!interactive) win.focusableWindowState = false
            EdgeDropWin32.applyEdgeWindowStyles(
                window = win,
                clickThrough = !interactive,
                noActivate = keyboardHoldCount <= 0,
            )
            if (interactive) win.toFront()
        }
    }

    /** Copy 1 item (or sub-item) onto system clipboard without triggering Ctrl+V. */
    fun copyItem(item: EdgeDropItem, subRequest: DragSubRequest? = null) {
        val ok = clipboardWatcher.writeItemToClipboard(item, subRequest)
        if (ok) {
            showToast("Disalin ke clipboard")
        } else {
            showToast("Sumber file / gambar sudah tidak ada")
        }
    }

    /** Copy raw string (e.g., color HEX/RGB/HSL or clean link) onto clipboard without recording duplicate. */
    fun copyRawText(text: String, toast: String = "Disalin") {
        if (clipboardWatcher.writeTextToClipboard(text, bypassRecord = true)) {
            showToast(toast)
        }
    }

    /**
     * Click-to-AutoPaste (`Ctrl+V`): writes item to clipboard, closes drawer cleanly,
     * verifies focus returned to previous active app window, and injects `Ctrl+V` via Win32 SendInput.
     */
    fun autoPasteItem(item: EdgeDropItem, subRequest: DragSubRequest? = null) {
        val now = System.currentTimeMillis()
        if (now - lastAutoPasteAtMs < 250L) return
        lastAutoPasteAtMs = now

        val cfg = store.settings.value
        if (!cfg.autoPasteOnClick) {
            copyItem(item, subRequest)
            return
        }

        val ok = clipboardWatcher.writeItemToClipboard(item, subRequest)
        if (!ok) {
            showToast("Konten tidak lagi tersedia")
            return
        }
        if (cfg.movePastedToTop && subRequest?.subPath == null && subRequest?.imageId == null) {
            store.touch(item.id)
        }

        val win = overlayWindow
        val needRestore = EdgeDropWin32.isOwnWindowForeground(win) || keyboardHoldCount > 0
        closeDrawerImmediate()
        dispatchPasteShortcut(needRestore = needRestore, initialDelayMs = 70L, settleAfterRestoreMs = 60L)
    }

    /** Pastes a Unicode emoji directly into the active app without forcing drawer shutdown if pinned. */
    fun pasteEmoji(emojiUnicode: String) {
        store.recordEmojiUse(emojiUnicode)
        clipboardWatcher.writeTextToClipboard(emojiUnicode, bypassRecord = true)
        val win = overlayWindow
        val needRestore = EdgeDropWin32.isOwnWindowForeground(win) || keyboardHoldCount > 0
        dispatchPasteShortcut(
            needRestore = needRestore,
            initialDelayMs = 35L,
            settleAfterRestoreMs = 45L,
            fallbackToast = "$emojiUnicode disalin",
        )
    }

    private fun dispatchPasteShortcut(
        needRestore: Boolean,
        targetHwnd: com.sun.jna.platform.win32.WinDef.HWND? = null,
        initialDelayMs: Long,
        settleAfterRestoreMs: Long,
        fallbackToast: String = "Disalin ke clipboard (tekan Ctrl+V untuk menempel)",
    ) {
        val win = overlayWindow
        scheduler.schedule({
            if (needRestore) {
                EdgeDropWin32.restoreWindowForeground(targetHwnd, win)
            }
            Thread.sleep(settleAfterRestoreMs)
            if (DesktopPlatform.isWindows && (!EdgeDropWin32.isOwnWindowForeground(win) || EdgeDropWin32.restoreWindowForeground(targetHwnd, win))) {
                EdgeDropWin32.sendCtrlV()
            } else {
                showToast(fallbackToast)
            }
        }, initialDelayMs, TimeUnit.MILLISECONDS)
    }

    // -----------------------------------------------------------------------
    // Single-Item OS Open / Open With / Reveal
    // -----------------------------------------------------------------------

    fun openItemDefault(item: EdgeDropItem) {
        when (item.kind) {
            EdgeItemKind.TEXT -> {
                if (item.isUrl) {
                    val url = EdgeDropUrlParser.parse(item.text)?.cleanUrl ?: item.text.trim()
                    EdgeDropOsActions.openUrl(url)
                    showToast("Membuka tautan di browser")
                } else {
                    val ok = EdgeDropOsActions.openTextFile(store.tempDirectory(), store.getFullText(item.id), openWith = false)
                    if (!ok) showToast("Gagal membuka teks")
                }
            }
            EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> {
                val img = item.images.firstOrNull()
                val path = img?.let { store.resolveImagePath(it.imageId, it.ext) }
                if (path == null || !EdgeDropOsActions.openPath(path)) {
                    showToast("File gambar tidak ditemukan")
                }
            }
            EdgeItemKind.FILES -> {
                val path = item.files.firstOrNull()?.path?.let { Path.of(it) }
                if (path == null || !EdgeDropOsActions.openPath(path)) {
                    showToast("File atau folder sudah tidak ada")
                }
            }
        }
    }

    fun openItemWith(item: EdgeDropItem) {
        val ok = when (item.kind) {
            EdgeItemKind.TEXT -> EdgeDropOsActions.openTextFile(
                store.tempDirectory(),
                store.getFullText(item.id),
                openWith = true,
            )
            EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> {
                val img = item.images.firstOrNull()
                val path = img?.let { store.resolveImagePath(it.imageId, it.ext) }
                path != null && EdgeDropOsActions.openWithPath(path)
            }
            EdgeItemKind.FILES -> {
                val path = item.files.firstOrNull()?.path?.let { Path.of(it) }
                path != null && EdgeDropOsActions.openWithPath(path)
            }
        }
        if (!ok) showToast("Tidak dapat membuka dialog Open With")
    }

    fun revealItemInExplorer(item: EdgeDropItem) {
        val path = when (item.kind) {
            EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> {
                val img = item.images.firstOrNull()
                img?.let { store.resolveImagePath(it.imageId, it.ext)?.toAbsolutePath()?.toString() }
            }
            EdgeItemKind.FILES -> item.files.firstOrNull()?.path
            EdgeItemKind.TEXT -> null
        }
        if (path != null) {
            revealInExplorer(path)
        } else {
            showToast("Lokasi file tidak tersedia")
        }
    }

    // -----------------------------------------------------------------------
    // Ordered Multi-Select & Combined Paste (1, 2, 3, 4...)
    // -----------------------------------------------------------------------

    fun toggleSelectItem(itemId: String) {
        selectedItemIds.value = EdgeDropMultiSelect.toggleOrderedSelection(selectedItemIds.value, itemId)
        selectionAnchorId.value = if (itemId in selectedItemIds.value) itemId else selectedItemIds.value.lastOrNull()
    }

    fun rangeSelectToItem(targetId: String, visibleIds: List<String>) {
        val anchor = selectionAnchorId.value ?: visibleIds.firstOrNull()
        selectedItemIds.value = EdgeDropMultiSelect.rangeSelectOrdered(
            current = selectedItemIds.value,
            visibleIds = visibleIds,
            anchorId = anchor,
            targetId = targetId,
        )
        selectionAnchorId.value = targetId
    }

    fun selectAllVisible(visibleIds: List<String>) {
        if (visibleIds.isEmpty()) return
        val existing = selectedItemIds.value
        val merged = existing + visibleIds.filterNot { it in existing }
        selectedItemIds.value = merged
        selectionAnchorId.value = merged.lastOrNull()
    }

    fun clearSelection() {
        selectedItemIds.value = emptyList()
        selectionAnchorId.value = null
    }

    fun selectedItemsOrdered(): List<EdgeDropItem> {
        val all = store.items.value.associateBy { it.id }
        return selectedItemIds.value.mapNotNull { all[it] }
    }

    fun copyCombinedToClipboard(numberedText: Boolean = false) {
        val ordered = selectedItemsOrdered()
        if (ordered.isEmpty()) return
        if (writeCombinedPayloadToClipboard(ordered, numberedText)) {
            showToast("Disalin gabungan ${ordered.size} item ke clipboard")
        } else {
            showToast("Item campuran: gunakan Apply Berurutan untuk menempel")
        }
    }

    /**
     * Primary `Apply` action when items are selected:
     * - Multiple texts -> joins in pick order `1..N`
     * - Multiple images -> pastes all selected images `1 -> 2 -> 3 -> 4` (or `CF_HDROP` in Explorer)
     * - Mixed / files -> `CF_HDROP` for pure file sets, sequential paste for mixed items
     */
    fun applyPasteAllSelected() {
        val ordered = selectedItemsOrdered()
        if (ordered.isEmpty()) return
        val single = ordered.singleOrNull()
        if (single != null) {
            val isMultiItemStack = (single.kind == EdgeItemKind.IMAGE_COLLECTION && single.images.size > 1) ||
                (single.kind == EdgeItemKind.FILES && single.files.size > 1)
            if (!isMultiItemStack) {
                autoPasteItem(single)
                return
            }
        }
        val allText = ordered.all { it.kind == EdgeItemKind.TEXT }
        val allImages = ordered.all { EdgeDropMultiSelect.isPureImageItem(it) }
        val allNonText = ordered.none { it.kind == EdgeItemKind.TEXT }
        when {
            allText -> applyPasteCombined(numberedText = false)
            allImages -> {
                if (EdgeDropWin32.isFileExplorerForeground(overlayWindow)) {
                    applyPasteAsFileList()
                } else {
                    applyPasteSequential()
                }
            }
            allNonText -> applyPasteAsFileList()
            else -> applyPasteSequential()
        }
    }

    fun applyPasteCombined(numberedText: Boolean = false) {
        val ordered = selectedItemsOrdered()
        if (ordered.isEmpty()) return
        if (ordered.size == 1 && !numberedText) {
            val single = ordered.first()
            val multiImagesInSingle = EdgeDropMultiSelect.isPureImageItem(single) &&
                EdgeDropMultiSelect.resolveItemImagePaths(single) { id, ext -> store.resolveImagePath(id, ext) }.size > 1
            if (!multiImagesInSingle) {
                autoPasteItem(single)
                return
            }
        }
        val allText = ordered.all { it.kind == EdgeItemKind.TEXT }
        val allImages = ordered.all { EdgeDropMultiSelect.isPureImageItem(it) }
        val allNonText = ordered.none { it.kind == EdgeItemKind.TEXT }
        if (!allText && !allImages && !allNonText) {
            applyPasteSequential()
            return
        }

        val ok = writeCombinedPayloadToClipboard(ordered, numberedText)
        if (!ok) {
            showToast("Gagal menyiapkan gabungan ${ordered.size} item")
            return
        }
        touchOrderedInSettingsOrder(ordered)
        val win = overlayWindow
        val targetHwnd = EdgeDropWin32.currentExternalForeground(win)
        val needRestore = EdgeDropWin32.isOwnWindowForeground(win) || keyboardHoldCount > 0
        closeDrawerImmediate()
        dispatchPasteShortcut(
            needRestore = needRestore,
            targetHwnd = targetHwnd,
            initialDelayMs = 70L,
            settleAfterRestoreMs = 60L,
        )
    }

    fun applyPasteAsFileList() {
        val ordered = selectedItemsOrdered()
        if (ordered.isEmpty()) return
        val paths = collectNonTextPathsInOrder(ordered)
        if (paths.isEmpty()) {
            applyPasteSequential()
            return
        }
        if (!clipboardWatcher.writeFileListToClipboard(paths)) {
            showToast("Gagal menyalin daftar file ke clipboard")
            return
        }
        touchOrderedInSettingsOrder(ordered)
        val win = overlayWindow
        val targetHwnd = EdgeDropWin32.currentExternalForeground(win)
        val needRestore = EdgeDropWin32.isOwnWindowForeground(win) || keyboardHoldCount > 0
        closeDrawerImmediate()
        dispatchPasteShortcut(
            needRestore = needRestore,
            targetHwnd = targetHwnd,
            initialDelayMs = 70L,
            settleAfterRestoreMs = 60L,
        )
    }

    fun applyPasteSequential() {
        val ordered = selectedItemsOrdered()
        if (ordered.isEmpty()) return
        val steps = EdgeDropMultiSelect.buildOrderedPasteSteps(
            ordered = ordered,
            resolveStoredImage = { id, ext -> store.resolveImagePath(id, ext) },
            resolveFullText = { id -> store.getFullText(id) },
        )
        if (steps.isEmpty()) {
            showToast("Konten terpilih sudah tidak tersedia")
            return
        }

        val win = overlayWindow
        val targetHwnd = EdgeDropWin32.currentExternalForeground(win)
        val needRestore = EdgeDropWin32.isOwnWindowForeground(win) || keyboardHoldCount > 0
        touchOrderedInSettingsOrder(ordered)
        closeDrawerImmediate()

        scheduler.schedule({
            clipboardWatcher.beginSelfWriteBatch()
            try {
                if (needRestore || EdgeDropWin32.isOwnWindowForeground(win)) {
                    EdgeDropWin32.restoreWindowForeground(targetHwnd, win)
                }
                Thread.sleep(85L)
                if (!DesktopPlatform.isWindows || (EdgeDropWin32.isOwnWindowForeground(win) && !EdgeDropWin32.restoreWindowForeground(targetHwnd, win))) {
                    showToast("Tidak bisa fokus ke jendela target")
                    return@schedule
                }
                for ((idx, step) in steps.withIndex()) {
                    if (EdgeDropWin32.isOwnWindowForeground(win)) {
                        EdgeDropWin32.restoreWindowForeground(targetHwnd, win)
                    }
                    val wrote = when (step) {
                        is PasteStep.Text -> clipboardWatcher.writeTextToClipboard(
                            text = step.text,
                            bypassRecord = true,
                            managePause = false,
                        )
                        is PasteStep.ImagePath -> clipboardWatcher.writeImageFileToClipboard(
                            path = step.path,
                            managePause = false,
                        )
                        is PasteStep.FileList -> clipboardWatcher.writeFileListToClipboard(
                            paths = step.paths,
                            managePause = false,
                        )
                    }
                    if (!wrote) {
                        DesktopTrackLog.log("EdgeDrop applyPasteSequential skipped step #$idx: write failed")
                        continue
                    }
                    val settleMs = if (step is PasteStep.Text) 75L else 150L
                    Thread.sleep(settleMs)
                    if (EdgeDropWin32.isOwnWindowForeground(win)) {
                        EdgeDropWin32.restoreWindowForeground(targetHwnd, win)
                    }
                    EdgeDropWin32.sendCtrlV()
                    if (idx + 1 < steps.size) {
                        val gapMs = if (step is PasteStep.Text) 150L else 520L
                        Thread.sleep(gapMs)
                    }
                }
            } finally {
                clipboardWatcher.endSelfWriteBatch(settleDelayMs = 500L)
            }
        }, 70L, TimeUnit.MILLISECONDS)
    }

    private fun touchOrderedInSettingsOrder(ordered: List<EdgeDropItem>) {
        if (store.settings.value.movePastedToTop) {
            ordered.asReversed().forEach { store.touch(it.id) }
        }
    }

    private fun collectNonTextPathsInOrder(ordered: List<EdgeDropItem>): List<Path> {
        val orderedPaths = ArrayList<Path>()
        for (item in ordered) {
            when (item.kind) {
                EdgeItemKind.FILES -> item.files.forEach { f ->
                    val p = Path.of(f.path)
                    if (Files.exists(p)) orderedPaths.add(p)
                }
                EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> {
                    orderedPaths.addAll(store.stageFilesForTransfer(DragSubRequest(itemId = item.id)))
                }
                EdgeItemKind.TEXT -> {}
            }
        }
        return orderedPaths
    }

    fun mergeSelectedIntoStack() {
        val ordered = selectedItemsOrdered()
        val compatible = ordered.filter { it.kind != EdgeItemKind.TEXT }
        if (compatible.size < 2) {
            showToast("Pilih minimal 2 gambar atau file untuk digabung")
            return
        }
        var targetId = compatible.first().id
        var mergedCount = 1
        for (item in compatible.drop(1)) {
            if (store.merge(item.id, targetId) == MergeOutcome.Success) {
                mergedCount++
            }
        }
        clearSelection()
        if (mergedCount > 1) {
            showToast("Berhasil menggabungkan $mergedCount item ke stack")
        } else {
            showToast("Gagal menggabungkan item terpilih")
        }
    }

    fun openSelectedItems() {
        val ordered = selectedItemsOrdered()
        if (ordered.isEmpty()) return
        var opened = 0
        ordered.take(8).forEach { item ->
            when (item.kind) {
                EdgeItemKind.TEXT -> if (item.isUrl) {
                    val url = EdgeDropUrlParser.parse(item.text)?.cleanUrl ?: item.text.trim()
                    EdgeDropOsActions.openUrl(url)
                    opened++
                }
                EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> {
                    val img = item.images.firstOrNull()
                    val path = img?.let { store.resolveImagePath(it.imageId, it.ext) }
                    if (path != null && EdgeDropOsActions.openPath(path)) opened++
                }
                EdgeItemKind.FILES -> {
                    val path = item.files.firstOrNull()?.path?.let { Path.of(it) }
                    if (path != null && EdgeDropOsActions.openPath(path)) opened++
                }
            }
        }
        showToast(if (opened > 0) "Membuka $opened item" else "Tidak ada item yang bisa dibuka langsung")
    }

    fun pinSelectedItems(pinned: Boolean) {
        val ordered = selectedItemsOrdered()
        ordered.forEach { store.setPinned(it.id, pinned) }
        showToast(if (pinned) "${ordered.size} item disematkan" else "Pin dilepas untuk ${ordered.size} item")
    }

    fun deleteSelectedItems() {
        val ordered = selectedItemsOrdered()
        val preview = previewItemId.value
        ordered.forEach { item ->
            if (preview == item.id) previewItemId.value = null
            store.delete(item.id)
        }
        clearSelection()
        showToast("${ordered.size} item dihapus")
    }

    private fun writeCombinedPayloadToClipboard(ordered: List<EdgeDropItem>, numberedText: Boolean): Boolean {
        val allText = ordered.all { it.kind == EdgeItemKind.TEXT }
        val allImages = ordered.all { EdgeDropMultiSelect.isPureImageItem(it) }
        val allNonText = ordered.none { it.kind == EdgeItemKind.TEXT }

        if (allText) {
            val combined = EdgeDropMultiSelect.combineTexts(
                ordered.map { store.getFullText(it.id) },
                numbered = numberedText,
            )
            return combined.isNotEmpty() && clipboardWatcher.writeTextToClipboard(combined, bypassRecord = true)
        }

        if (allImages) {
            val loadedImages = ArrayList<BufferedImage>()
            for (item in ordered) {
                val paths = EdgeDropMultiSelect.resolveItemImagePaths(item) { id, ext ->
                    store.resolveImagePath(id, ext)
                }
                for (path in paths) {
                    EdgeDropMultiSelect.decodeBufferedImage(path)?.let { loadedImages.add(it) }
                }
            }
            val stitched = EdgeDropMultiSelect.stitchImagesVertically(loadedImages) ?: return false
            return clipboardWatcher.writeImageToClipboard(stitched)
        }

        if (allNonText) {
            val orderedPaths = collectNonTextPathsInOrder(ordered)
            if (orderedPaths.isEmpty()) return false
            return clipboardWatcher.writeFileListToClipboard(orderedPaths)
        }

        return false
    }

    fun showToast(msg: String) {
        toastMessage.value = msg
        toastTask?.cancel(false)
        toastTask = scheduler.schedule({ toastMessage.value = null }, 2600L, TimeUnit.MILLISECONDS)
    }

    private fun scheduleCursorPoll(fast: Boolean) {
        pollTask?.cancel(false)
        isFastPoll = fast
        val periodMs = if (fast) 16L else 85L
        pollTask = scheduler.scheduleAtFixedRate(
            { runCatching { cursorPollTick() } },
            0L,
            periodMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun cursorPollTick() {
        if (!started) return
        val cfg = store.settings.value
        if (cfg.suppressInFullscreen && fullscreenSuppressed.value) return

        val pt = EdgeDropWin32.getCursorScreenPoint() ?: return
        val wa = workArea.value
        val now = System.currentTimeMillis()

        val probe = EdgeDropStickProbe.probe(
            cursorX = pt.first,
            cursorY = pt.second,
            workArea = wa,
            edge = cfg.edge,
            hotZoneWidthPx = cfg.hotZoneWidthPx,
            nowMs = now,
            state = seamState,
        )
        seamState = probe.nextState
        if (probe.garbage) return

        val near = probe.distFromEdge <= EdgeDropStickProbe.FAST_POLL_PROXIMITY_PX || now < boostUntilMs
        if (near || isOpen.value) {
            lastProximityExitMs = 0L
            if (!isFastPoll) {
                scheduleCursorPoll(fast = true)
                return
            }
        } else if (isFastPoll) {
            if (lastProximityExitMs == 0L) lastProximityExitMs = now
            if (now - lastProximityExitMs >= 1500L) {
                scheduleCursorPoll(fast = false)
                return
            }
        }

        val extDrag = EdgeDropWin32.isExternalDragActive()
        if (externalDragActive.value != extDrag) {
            externalDragActive.value = extDrag
        }

        val inHotZoneAxis = isInHotZoneAxis(probe.clientX, probe.clientY, wa, cfg)
        if (!isOpen.value && cfg.hoverActivation) {
            val triggerNow = EdgeDropStickProbe.shouldMaintainHoverDwell(
                probe = probe,
                hotZoneWidthPx = cfg.hotZoneWidthPx,
                inHotZoneAxis = inHotZoneAxis,
                externalDrag = extDrag,
                alreadyDwelling = dwellTask != null,
            )
            if (triggerNow) {
                if (dwellTask == null) {
                    val delay = EdgeDropStickProbe.effectiveHoverDelayMs(cfg.hoverOpenDelayMs, extDrag)
                    hoverDwellState.value = if (delay >= 150L) HoverDwellState(now, delay) else null
                    dwellTask = scheduler.schedule({
                        dwellTask = null
                        hoverDwellState.value = null
                        if (started && !isOpen.value && !fullscreenSuppressed.value) {
                            openDrawer()
                        }
                    }, delay, TimeUnit.MILLISECONDS)
                }
            } else {
                cancelDwell()
            }
        } else {
            cancelDwell()
            if (isOpen.value) {
                checkHysteresisClose(probe.clientX, probe.clientY, wa, cfg, extDrag)
            }
        }
    }

    private fun cancelDwell() {
        dwellTask?.cancel(false)
        dwellTask = null
        if (hoverDwellState.value != null) {
            hoverDwellState.value = null
        }
    }

    private fun isInHotZoneAxis(clientX: Int, clientY: Int, wa: EdgeWorkArea, cfg: EdgeDropSettings): Boolean =
        when (cfg.edge) {
            StickEdge.TOP -> {
                val band = (wa.width * cfg.hotZoneHeight).toInt().coerceAtLeast(160)
                val mid = wa.width / 2
                abs(clientX - mid) <= band / 2
            }
            StickEdge.LEFT, StickEdge.RIGHT -> {
                val band = (wa.height * cfg.hotZoneHeight).toInt().coerceAtLeast(160)
                val mid = wa.height / 2
                abs(clientY - mid) <= band / 2
            }
        }

    private fun checkHysteresisClose(
        clientX: Int,
        clientY: Int,
        wa: EdgeWorkArea,
        cfg: EdgeDropSettings,
        extDrag: Boolean,
    ) {
        if (isPinnedOpen.value || settingsDialogOpen.value || inBladeSettings.value ||
            dragOverDrawer.value || extDrag || editingNoteItemId.value != null || activeCardMenuId.value != null
        ) {
            cancelGraceClose()
            return
        }
        val baseWideDp = if (previewItemId.value != null) {
            (EDGE_BLADE_WIDTH + EDGE_FLYOUT_GAP + EDGE_FLYOUT_WIDTH).value.toInt()
        } else {
            EDGE_BLADE_WIDTH.value.toInt()
        }
        val panelWidePx = (baseWideDp * wa.scaleX).toInt()
        val keepOpenPx = panelWidePx - (15 * wa.scaleX).toInt()
        val startClosePx = panelWidePx + (24 * wa.scaleX).toInt()

        val distPerp = when (cfg.edge) {
            StickEdge.LEFT -> clientX
            StickEdge.RIGHT -> wa.width - clientX
            StickEdge.TOP -> clientY
        }

        val panelAxisOk = when (cfg.edge) {
            StickEdge.TOP -> {
                val topW = minOf((wa.width - (60 * wa.scaleX).toInt()), (1080 * wa.scaleX).toInt())
                val margin = (wa.width - topW) / 2 - (32 * wa.scaleX).toInt()
                clientX in margin..(wa.width - margin)
            }
            StickEdge.LEFT, StickEdge.RIGHT -> {
                val pH = (wa.height * cfg.panelHeight).toInt()
                val top = (wa.height - pH) / 2 - (30 * wa.scaleX).toInt()
                val bottom = top + pH + (60 * wa.scaleX).toInt()
                clientY in top..bottom
            }
        }

        val topMaxPx = if (cfg.edge == StickEdge.TOP) ((if (previewItemId.value != null) 620 else 218) * wa.scaleX).toInt() else startClosePx
        val keepTopPx = if (cfg.edge == StickEdge.TOP) topMaxPx - (24 * wa.scaleX).toInt() else keepOpenPx
        val closeThreshold = if (cfg.edge == StickEdge.TOP) topMaxPx else startClosePx

        if (panelAxisOk && distPerp <= keepTopPx) {
            cancelGraceClose()
        } else if (!panelAxisOk || distPerp > closeThreshold) {
            scheduleGraceClose()
        }
    }

    private fun scheduleGraceClose() {
        if (graceTask != null) return
        graceTask = scheduler.schedule({
            graceTask = null
            if (!isPinnedOpen.value && !dragOverDrawer.value && keyboardHoldCount <= 0) {
                closeDrawerImmediate()
            }
        }, 260L, TimeUnit.MILLISECONDS)
    }

    private fun cancelGraceClose() {
        graceTask?.cancel(false)
        graceTask = null
    }

    fun noteClipboardFlare() {
        copyFlareTick.value = System.currentTimeMillis()
    }
}
