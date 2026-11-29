package com.music.bitchord.desktop.edgedrop

import com.music.bitchord.desktop.DesktopPlatform
import com.music.bitchord.desktop.DesktopTrackLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.EventQueue
import java.awt.Window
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

        scheduler.schedule({
            if (needRestore) {
                EdgeDropWin32.restoreExternalForeground(win)
            }
            Thread.sleep(60L)
            if (DesktopPlatform.isWindows && !EdgeDropWin32.isOwnWindowForeground(win)) {
                EdgeDropWin32.sendCtrlV()
            } else {
                showToast("Disalin ke clipboard (tekan Ctrl+V untuk menempel)")
            }
        }, 70L, TimeUnit.MILLISECONDS)
    }

    /** Pastes a Unicode emoji directly into the active app without forcing drawer shutdown if pinned. */
    fun pasteEmoji(emojiUnicode: String) {
        store.recordEmojiUse(emojiUnicode)
        clipboardWatcher.writeTextToClipboard(emojiUnicode, bypassRecord = true)
        val win = overlayWindow
        val needRestore = EdgeDropWin32.isOwnWindowForeground(win) || keyboardHoldCount > 0
        scheduler.schedule({
            if (needRestore) EdgeDropWin32.restoreExternalForeground(win)
            Thread.sleep(45L)
            if (DesktopPlatform.isWindows && !EdgeDropWin32.isOwnWindowForeground(win)) {
                EdgeDropWin32.sendCtrlV()
            } else {
                showToast("$emojiUnicode disalin")
            }
        }, 35L, TimeUnit.MILLISECONDS)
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
