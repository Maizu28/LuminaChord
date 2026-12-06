package com.music.bitchord.desktop.edgedrop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.music.bitchord.desktop.desktopColorScheme
import com.music.bitchord.desktop.desktopTypography
import kotlinx.coroutines.delay

/**
 * Hosts Edge-Drop's floating transparent overlay window anchored flush to the monitor edge,
 * reproducing C:\coding\Edge-Drop's exact pure-black glass blade, 30dp concave edge flares,
 * slim resting edge bar, liquid copy indicator tab, and side/bottom Preview Flyout.
 */
@Composable
fun DesktopEdgeDropOverlayWindow(
    onOpenSettingsPage: () -> Unit,
) {
    val store = EdgeDropManager.store
    val settings by store.settings.collectAsState()
    val workArea by EdgeDropManager.workArea.collectAsState()
    val isOpen by EdgeDropManager.isOpen.collectAsState()
    val items by store.items.collectAsState()
    val previewId by EdgeDropManager.previewItemId.collectAsState()
    val externalDrag by EdgeDropManager.externalDragActive.collectAsState()
    val hoverDwell by EdgeDropManager.hoverDwellState.collectAsState()
    val captureHint by EdgeDropManager.clipboardWatcher.captureHintTick.collectAsState()
    val fullscreenSuppressed by EdgeDropManager.fullscreenSuppressed.collectAsState()
    val activeTab by EdgeDropManager.activeTab.collectAsState()
    val inBladeSettings by EdgeDropManager.inBladeSettings.collectAsState()

    var showCopyPulse by remember { mutableStateOf(false) }
    LaunchedEffect(captureHint) {
        if (captureHint > 0L) {
            showCopyPulse = true
            delay(850L)
            showCopyPulse = false
        }
    }
    val copyProgress by animateFloatAsState(
        targetValue = if (showCopyPulse && !isOpen) 1f else 0f,
        animationSpec = if (showCopyPulse && !isOpen) {
            spring(stiffness = 340f, dampingRatio = 0.72f)
        } else {
            tween(240)
        },
        label = "copyCurve",
    )

    val previewItem = previewId?.let { id -> items.firstOrNull { it.id == id } }
    val scale = workArea.scaleX.coerceAtLeast(1.0)
    val waXdp = (workArea.x / scale).toFloat()
    val waYdp = (workArea.y / scale).toFloat()
    val waWdp = (workArea.width / scale).toFloat().coerceAtLeast(640f)
    val waHdp = (workArea.height / scale).toFloat().coerceAtLeast(480f)

    val edge = settings.edge
    val hasPreview = previewItem != null && isOpen
    val flareDp = EDGE_FLARE_SIZE.value
    val bladeWdp = EDGE_BLADE_WIDTH.value
    val flyoutWdp = EDGE_FLYOUT_WIDTH.value
    val flyoutGapDp = EDGE_FLYOUT_GAP.value

    // Side docks: blade + gap + flyout + 12dp breathing room.
    // Top dock: min(waWdp - 60, 1080) + 64dp for horizontal concave flares on each side.
    val sideTotalW = if (hasPreview) (bladeWdp + flyoutGapDp + flyoutWdp + 12f) else (bladeWdp + 56f)
    val topShelfW = minOf(waWdp - 60f, 1080f)
    val winWdp = when (edge) {
        StickEdge.LEFT, StickEdge.RIGHT -> sideTotalW
        StickEdge.TOP -> minOf(waWdp, topShelfW + 64f)
    }

    val panelHdp = (waHdp * settings.panelHeight).coerceIn(340f, waHdp - flareDp * 2f)
    val sideTotalH = minOf(waHdp, maxOf(panelHdp + flareDp * 2f, waHdp * settings.hotZoneHeight + 12f))
    val targetTopDockH = computeEffectiveTopDockHeightDp(
        activeTab = activeTab,
        inBladeSettings = inBladeSettings,
        lyricTextScalePercent = settings.lyricTextScalePercent,
        maxWorkAreaHeightDp = waHdp,
    )
    val animatedTopDockH by animateDpAsState(
        targetValue = targetTopDockH.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "topDockHeight",
    )
    val topDockH = maxOf(targetTopDockH, animatedTopDockH.value)
    val winHdp = when (edge) {
        StickEdge.LEFT, StickEdge.RIGHT -> sideTotalH
        StickEdge.TOP -> if (hasPreview) minOf(waHdp - 20f, topDockH + flyoutGapDp + 440f) else topDockH + 56f
    }

    // Flush against monitor workArea edge (0px gap)
    val winXdp = when (edge) {
        StickEdge.LEFT -> waXdp
        StickEdge.RIGHT -> waXdp + waWdp - winWdp
        StickEdge.TOP -> waXdp + (waWdp - winWdp) / 2f
    }
    val winYdp = when (edge) {
        StickEdge.LEFT, StickEdge.RIGHT -> waYdp + (waHdp - winHdp) / 2f
        StickEdge.TOP -> waYdp
    }

    val winState = rememberWindowState(
        position = WindowPosition(winXdp.dp, winYdp.dp),
        size = DpSize(winWdp.dp, winHdp.dp),
    )
    LaunchedEffect(winXdp, winYdp, winWdp, winHdp) {
        winState.position = WindowPosition(winXdp.dp, winYdp.dp)
        winState.size = DpSize(winWdp.dp, winHdp.dp)
    }

    Window(
        onCloseRequest = { EdgeDropManager.closeDrawerImmediate() },
        visible = !fullscreenSuppressed,
        state = winState,
        title = "Lumina Drop",
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = false,
    ) {
        val awtWindow = window
        LaunchedEffect(awtWindow) {
            awtWindow.background = java.awt.Color(0, 0, 0, 0)
            awtWindow.contentPane.background = java.awt.Color(0, 0, 0, 0)
            (awtWindow.contentPane as? javax.swing.JComponent)?.isOpaque = false
            awtWindow.rootPane.isOpaque = false
            EdgeDropManager.attachOverlayWindow(awtWindow)
        }
        DisposableEffect(awtWindow) {
            onDispose { EdgeDropManager.detachOverlayWindow() }
        }

        val handleDragItem: (DragSubRequest) -> Unit = { req ->
            EdgeDropDragBridge.startNativeDragOut(
                ownerWindow = awtWindow,
                store = store,
                request = req,
                onComplete = { droppedOutside ->
                    if (droppedOutside) {
                        if (store.settings.value.movePastedToTop && req.subPath == null && req.imageId == null) {
                            store.touch(req.itemId)
                        }
                        EdgeDropManager.showToast("Item dikirim ke aplikasi tujuan")
                    }
                },
            )
        }
        val handleDragLocalTrack: (java.nio.file.Path) -> Unit = { trackPath ->
            EdgeDropDragBridge.startNativeFilesOrTextDrag(
                ownerWindow = awtWindow,
                files = listOf(trackPath),
                onComplete = { ok ->
                    if (ok) EdgeDropManager.showToast("File lagu dikirim ke tujuan")
                },
            )
        }

        MaterialTheme(
            colorScheme = desktopColorScheme(),
            typography = desktopTypography(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // 1. Resting Pure-Black Edge Bar Pill + Hover Dwell Progress + External Drag Swell + Liquid Copy Indicator Curve
                if (!isOpen && settings.showEdgeBarIndicator) {
                    val baseThick = settings.hotZoneWidthPx.dp
                    val barThickness by animateDpAsState(
                        targetValue = when {
                            externalDrag -> baseThick + 8.dp
                            hoverDwell != null -> baseThick + 2.dp
                            else -> baseThick
                        },
                        animationSpec = spring(stiffness = 450f, dampingRatio = 0.8f),
                        label = "edgeBarThick",
                    )
                    val dwellProgress = remember { Animatable(0f) }
                    LaunchedEffect(hoverDwell) {
                        val active = hoverDwell
                        if (active == null) {
                            dwellProgress.snapTo(0f)
                        } else {
                            dwellProgress.snapTo(0f)
                            dwellProgress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = active.durationMs.toInt().coerceAtLeast(1),
                                    easing = LinearEasing,
                                ),
                            )
                        }
                    }
                    val hotFrac = (settings.hotZoneHeight / settings.panelHeight).coerceIn(0.28f, 0.96f)
                    when (edge) {
                        StickEdge.LEFT -> {
                            Box(Modifier.align(Alignment.CenterStart)) {
                                Box(
                                    Modifier
                                        .align(Alignment.CenterStart)
                                        .width(barThickness)
                                        .height((panelHdp * hotFrac * if (externalDrag) 1.08f else 1f).dp)
                                        .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
                                        .background(EdgeTheme.Black),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (hoverDwell != null && dwellProgress.value > 0f) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(dwellProgress.value.coerceIn(0f, 1f))
                                                .background(Color.White.copy(alpha = 0.88f)),
                                        )
                                    }
                                }
                                EdgeCopyLiquidTab(
                                    edge = StickEdge.LEFT,
                                    progress = copyProgress,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .width(44.dp)
                                        .height(92.dp),
                                )
                            }
                        }
                        StickEdge.RIGHT -> {
                            Box(Modifier.align(Alignment.CenterEnd)) {
                                Box(
                                    Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(barThickness)
                                        .height((panelHdp * hotFrac * if (externalDrag) 1.08f else 1f).dp)
                                        .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
                                        .background(EdgeTheme.Black),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (hoverDwell != null && dwellProgress.value > 0f) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(dwellProgress.value.coerceIn(0f, 1f))
                                                .background(Color.White.copy(alpha = 0.88f)),
                                        )
                                    }
                                }
                                EdgeCopyLiquidTab(
                                    edge = StickEdge.RIGHT,
                                    progress = copyProgress,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(44.dp)
                                        .height(92.dp),
                                )
                            }
                        }
                        StickEdge.TOP -> {
                            Box(Modifier.align(Alignment.TopCenter)) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopCenter)
                                        .height(barThickness)
                                        .width((topShelfW * settings.hotZoneHeight * if (externalDrag) 1.08f else 1f).dp.coerceIn(220.dp, topShelfW.dp))
                                        .clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                                        .background(EdgeTheme.Black),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (hoverDwell != null && dwellProgress.value > 0f) {
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(dwellProgress.value.coerceIn(0f, 1f))
                                                .background(Color.White.copy(alpha = 0.88f)),
                                        )
                                    }
                                }
                                EdgeCopyLiquidTab(
                                    edge = StickEdge.TOP,
                                    progress = copyProgress,
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .width(92.dp)
                                        .height(44.dp),
                                )
                            }
                        }
                    }
                }

                // 2. Expanded Pure-Black Spring Blade with Concave Edge Flares + Side/Bottom Preview Flyout
                val align = when (edge) {
                    StickEdge.LEFT -> Alignment.CenterStart
                    StickEdge.RIGHT -> Alignment.CenterEnd
                    StickEdge.TOP -> Alignment.TopCenter
                }
                val enterAnim = when (edge) {
                    StickEdge.LEFT -> expandHorizontally(
                        spring(stiffness = 480f, dampingRatio = 0.86f),
                        expandFrom = Alignment.Start,
                    ) + fadeIn(tween(150))
                    StickEdge.RIGHT -> expandHorizontally(
                        spring(stiffness = 480f, dampingRatio = 0.86f),
                        expandFrom = Alignment.End,
                    ) + fadeIn(tween(150))
                    StickEdge.TOP -> expandVertically(
                        spring(stiffness = 480f, dampingRatio = 0.86f),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(150))
                }
                val exitAnim = when (edge) {
                    StickEdge.LEFT -> shrinkHorizontally(tween(180), shrinkTowards = Alignment.Start) + fadeOut(tween(120))
                    StickEdge.RIGHT -> shrinkHorizontally(tween(180), shrinkTowards = Alignment.End) + fadeOut(tween(120))
                    StickEdge.TOP -> shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(120))
                }

                AnimatedVisibility(
                    visible = isOpen,
                    enter = enterAnim,
                    exit = exitAnim,
                    modifier = Modifier.align(align),
                ) {
                    when (edge) {
                        StickEdge.LEFT -> Row(
                            Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier.width(EDGE_BLADE_WIDTH),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.Start,
                            ) {
                                EdgeReverseCurveFlare(FlareCorner.LEFT_TOP)
                                EdgeDropBladeContent(
                                    edge = StickEdge.LEFT,
                                    isHorizontal = false,
                                    onDragOutItem = handleDragItem,
                                    onDragOutLocalAudio = handleDragLocalTrack,
                                    onOpenSettingsPage = onOpenSettingsPage,
                                    modifier = Modifier
                                        .width(EDGE_BLADE_WIDTH)
                                        .height(panelHdp.dp),
                                )
                                EdgeReverseCurveFlare(FlareCorner.LEFT_BOTTOM)
                            }
                            if (previewItem != null) {
                                Spacer(Modifier.width(EDGE_FLYOUT_GAP))
                                EdgePreviewFlyoutPanel(
                                    item = previewItem,
                                    onClose = { EdgeDropManager.previewItemId.value = null },
                                    onDragOut = handleDragItem,
                                    onEditNote = { EdgeDropManager.editingNoteItemId.value = previewItem.id },
                                    modifier = Modifier
                                        .width(EDGE_FLYOUT_WIDTH)
                                        .height((panelHdp - 24f).coerceAtLeast(280f).dp),
                                )
                            }
                        }
                        StickEdge.RIGHT -> Row(
                            Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (previewItem != null) {
                                EdgePreviewFlyoutPanel(
                                    item = previewItem,
                                    onClose = { EdgeDropManager.previewItemId.value = null },
                                    onDragOut = handleDragItem,
                                    onEditNote = { EdgeDropManager.editingNoteItemId.value = previewItem.id },
                                    modifier = Modifier
                                        .width(EDGE_FLYOUT_WIDTH)
                                        .height((panelHdp - 24f).coerceAtLeast(280f).dp),
                                )
                                Spacer(Modifier.width(EDGE_FLYOUT_GAP))
                            }
                            Column(
                                Modifier.width(EDGE_BLADE_WIDTH),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.End,
                            ) {
                                EdgeReverseCurveFlare(FlareCorner.RIGHT_TOP, Modifier.align(Alignment.End))
                                EdgeDropBladeContent(
                                    edge = StickEdge.RIGHT,
                                    isHorizontal = false,
                                    onDragOutItem = handleDragItem,
                                    onDragOutLocalAudio = handleDragLocalTrack,
                                    onOpenSettingsPage = onOpenSettingsPage,
                                    modifier = Modifier
                                        .width(EDGE_BLADE_WIDTH)
                                        .height(panelHdp.dp),
                                )
                                EdgeReverseCurveFlare(FlareCorner.RIGHT_BOTTOM, Modifier.align(Alignment.End))
                            }
                        }
                        StickEdge.TOP -> Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Top,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                EdgeReverseCurveFlare(FlareCorner.TOP_LEFT)
                                EdgeDropBladeContent(
                                    edge = StickEdge.TOP,
                                    isHorizontal = true,
                                    onDragOutItem = handleDragItem,
                                    onDragOutLocalAudio = handleDragLocalTrack,
                                    onOpenSettingsPage = onOpenSettingsPage,
                                    modifier = Modifier
                                        .width(topShelfW.dp)
                                        .height(animatedTopDockH),
                                )
                                EdgeReverseCurveFlare(FlareCorner.TOP_RIGHT)
                            }
                            if (previewItem != null) {
                                Spacer(Modifier.height(EDGE_FLYOUT_GAP))
                                EdgePreviewFlyoutPanel(
                                    item = previewItem,
                                    onClose = { EdgeDropManager.previewItemId.value = null },
                                    onDragOut = handleDragItem,
                                    onEditNote = { EdgeDropManager.editingNoteItemId.value = previewItem.id },
                                    modifier = Modifier
                                        .width(minOf(topShelfW - 24f, 680f).coerceAtLeast(440f).dp)
                                        .height(minOf(waHdp - topDockH - 44f, 430f).coerceAtLeast(240f).dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
