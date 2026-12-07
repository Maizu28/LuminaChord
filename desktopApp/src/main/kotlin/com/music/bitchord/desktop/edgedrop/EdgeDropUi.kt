package com.music.bitchord.desktop.edgedrop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SentimentSatisfiedAlt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.desktop.DesktopExternalLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path

/**
 * Main Blade surface ported 1:1 from C:\coding\Edge-Drop (`Panel.tsx`, `Header.tsx`, `ItemList.tsx`,
 * `ClipboardItem.tsx`, `ShelfSearch.tsx`, `ClearMenu.tsx`, `CardMenu.tsx`).
 * Pure `#000000` glass blade anchored flush to the screen edge with monochrome white active pills,
 * borderless Search pill, Folder-Flap Image/File/Stack cards, Color-filled cards, Hover Action pills,
 * Right-Click Card Menu, and LuminaChord Music & Lyrics integration.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun EdgeDropBladeContent(
    edge: StickEdge,
    isHorizontal: Boolean,
    onDragOutItem: (DragSubRequest) -> Unit,
    onDragOutLocalAudio: (Path) -> Unit,
    onOpenSettingsPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val store = EdgeDropManager.store
    val items by store.items.collectAsState()
    val settings by store.settings.collectAsState()
    val activeTab by EdgeDropManager.activeTab.collectAsState()
    val filter by EdgeDropManager.filterType.collectAsState()
    val query by EdgeDropManager.searchQuery.collectAsState()
    val pinnedOpen by EdgeDropManager.isPinnedOpen.collectAsState()
    val previewId by EdgeDropManager.previewItemId.collectAsState()
    val noteItemId by EdgeDropManager.editingNoteItemId.collectAsState()
    val mergingSourceId by EdgeDropManager.mergingSourceId.collectAsState()
    val cardMenuId by EdgeDropManager.activeCardMenuId.collectAsState()
    val expandedStackId by EdgeDropManager.expandedStackId.collectAsState()
    val selectedIds by EdgeDropManager.selectedItemIds.collectAsState()
    val inBladeSettings by EdgeDropManager.inBladeSettings.collectAsState()
    val inSettingsTab by EdgeDropManager.inBladeSettingsTab.collectAsState()
    val dragOverDrawer by EdgeDropManager.dragOverDrawer.collectAsState()
    val externalDrag by EdgeDropManager.externalDragActive.collectAsState()
    val toast by EdgeDropManager.toastMessage.collectAsState()
    val musicSnapshot by EdgeDropMusicBridge.snapshot.collectAsState()

    val filtered = remember(items, filter, query) {
        filterEdgeClipboardItems(items = items, filter = filter, query = query)
    }
    val hasPinned = remember(items) { items.any { it.pinned } }
    val clearable = remember(filtered) { filtered.filter { !it.isKept } }

    var clearMenuOpen by remember { mutableStateOf(false) }

    // Edge-Drop flush asymmetric corner rounding
    val bladeShape = when (edge) {
        StickEdge.LEFT -> RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
        StickEdge.RIGHT -> RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        StickEdge.TOP -> RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
    }

    val filterSlots = remember(hasPinned) {
        listOf(
            SegmentedSlot(EdgeFilterType.ALL, "Terbaru", Icons.Rounded.Schedule),
            SegmentedSlot(
                value = EdgeFilterType.PINNED,
                label = "Di-pin",
                icon = Icons.Rounded.PushPin,
                badgeColor = if (hasPinned) EdgeTheme.ActOn else null,
            ),
            SegmentedSlot(EdgeFilterType.TEXT, "Teks", Icons.Rounded.TextFields),
            SegmentedSlot(EdgeFilterType.LINKS, "Link", Icons.Rounded.Link),
            SegmentedSlot(EdgeFilterType.IMAGES, "Gambar", Icons.Rounded.Image),
            SegmentedSlot(EdgeFilterType.FILES, "File", Icons.Rounded.Layers),
            SegmentedSlot(EdgeFilterType.COLORS, "Warna", Icons.Rounded.Palette),
        )
    }

    Box(
        modifier = modifier
            .clip(bladeShape)
            .background(EdgeTheme.Black),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── Header (exact Header.tsx match) ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(if (isHorizontal) 40.dp else 48.dp)
                    .padding(
                        start = if (isHorizontal) 14.dp else 10.dp,
                        end = if (isHorizontal) 14.dp else 8.dp,
                        top = if (isHorizontal) 2.dp else 10.dp,
                        bottom = if (isHorizontal) 2.dp else 4.dp,
                    ),
            ) {
                if (isHorizontal && !inBladeSettings && activeTab == EdgeDrawerTab.CLIPBOARD) {
                    EdgeSearchPill(
                        query = query,
                        onQueryChange = { EdgeDropManager.searchQuery.value = it },
                        compact = true,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .width(260.dp),
                    )
                }

                Row(
                    Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (inBladeSettings) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (isHorizontal) "SETTINGS" else "Settings",
                                color = if (isHorizontal) Color.White else Color(0xFF8E8E93),
                                fontSize = if (isHorizontal) 12.sp else 13.sp,
                                fontWeight = if (isHorizontal) FontWeight.Bold else FontWeight.SemiBold,
                            )
                            if (isHorizontal) {
                                listOf("Perilaku", "Posisi", "Tampilan").forEachIndexed { idx, lbl ->
                                    val act = inSettingsTab == idx
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(if (act) EdgeTheme.ActOn else EdgeTheme.CardBg)
                                            .clickable { EdgeDropManager.inBladeSettingsTab.value = idx }
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            lbl,
                                            color = if (act) EdgeTheme.ActOnInk else Color.White.copy(alpha = 0.72f),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Left: Filter SegmentedControl + Emoji circle + Musik & Lirik circle
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (isHorizontal) 5.dp else 4.dp),
                        ) {
                            EdgeSegmentedControl(
                                items = filterSlots,
                                selectedValue = if (activeTab == EdgeDrawerTab.CLIPBOARD) filter else null,
                                onSelect = { picked ->
                                    EdgeDropManager.activeTab.value = EdgeDrawerTab.CLIPBOARD
                                    EdgeDropManager.filterType.value = picked
                                    EdgeDropManager.activeCardMenuId.value = null
                                },
                                slotWidth = if (isHorizontal) 23.dp else 20.dp,
                                height = 28.dp,
                            )
                            EdgeHeaderCircleToggle(
                                icon = Icons.Rounded.SentimentSatisfiedAlt,
                                contentDescription = "Emoji",
                                active = activeTab == EdgeDrawerTab.EMOJI,
                                onClick = {
                                    EdgeDropManager.activeTab.value =
                                        if (activeTab == EdgeDrawerTab.EMOJI) EdgeDrawerTab.CLIPBOARD else EdgeDrawerTab.EMOJI
                                },
                                modifier = Modifier.size(if (isHorizontal) 28.dp else 26.dp),
                            )
                            EdgeHeaderCircleToggle(
                                icon = Icons.Rounded.MusicNote,
                                contentDescription = "Musik & Lirik",
                                active = activeTab == EdgeDrawerTab.MUSIC,
                                badgeColor = if (musicSnapshot.isPlaying) EdgeTheme.PairedGreen else null,
                                onClick = {
                                    EdgeDropManager.activeTab.value =
                                        if (activeTab == EdgeDrawerTab.MUSIC) EdgeDrawerTab.CLIPBOARD else EdgeDrawerTab.MUSIC
                                },
                                modifier = Modifier.size(if (isHorizontal) 28.dp else 26.dp),
                            )
                        }
                    }

                    // Right controls: in horizontal dock shows count + Clear; always shows Lock-open + Settings Gear (swaps to X when in settings)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isHorizontal) 4.dp else 2.dp),
                    ) {
                        if (isHorizontal && !inBladeSettings && activeTab == EdgeDrawerTab.CLIPBOARD) {
                            Box(
                                Modifier
                                    .height(26.dp)
                                    .clip(CircleShape)
                                    .background(EdgeTheme.CardBg)
                                    .padding(horizontal = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${filtered.size}", color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                            ClearPillButton(
                                disabled = clearable.isEmpty(),
                                active = clearMenuOpen,
                                onClick = { clearMenuOpen = !clearMenuOpen },
                            )
                        }
                        val rightBtnSize = if (isHorizontal) 28.dp else 26.dp
                        if (!inBladeSettings) {
                            HeaderIconBtn(
                                icon = if (pinnedOpen) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                desc = if (pinnedOpen) "Lepas kunci panel" else "Kunci panel tetap terbuka",
                                tint = if (pinnedOpen) Color.White else EdgeTheme.TextSecondary,
                                size = rightBtnSize,
                                onClick = { EdgeDropManager.togglePinnedOpen() },
                            )
                        }
                        HeaderIconBtn(
                            icon = if (inBladeSettings) Icons.Rounded.Close else Icons.Rounded.Settings,
                            desc = if (inBladeSettings) "Tutup Pengaturan" else "Pengaturan Lumina Drop",
                            tint = Color.White,
                            size = rightBtnSize,
                            onClick = {
                                if (inBladeSettings) {
                                    EdgeDropManager.inBladeSettings.value = false
                                } else {
                                    EdgeDropManager.previewItemId.value = null
                                    EdgeDropManager.activeCardMenuId.value = null
                                    EdgeDropManager.inBladeSettings.value = true
                                }
                            },
                        )
                    }
                }
            }

            // ── Main Content Body ──
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    inBladeSettings -> EdgeDropInBladeSettings(
                        isHorizontal = isHorizontal,
                        onOpenMainSettings = {
                            EdgeDropManager.inBladeSettings.value = false
                            onOpenSettingsPage()
                        },
                        onClose = { EdgeDropManager.inBladeSettings.value = false },
                    )
                    activeTab == EdgeDrawerTab.MUSIC -> EdgeMusicPlayerTab(
                        isHorizontal = isHorizontal,
                        onDragLocalTrackOut = onDragOutLocalAudio,
                    )
                    activeTab == EdgeDrawerTab.EMOJI -> EdgeEmojiPickerView(isHorizontal = isHorizontal)
                    else -> Column(Modifier.fillMaxSize()) {
                        if (!isHorizontal) {
                            EdgeSearchPill(
                                query = query,
                                onQueryChange = { EdgeDropManager.searchQuery.value = it },
                                compact = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 6.dp),
                            )
                        }

                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            EdgeClipboardList(
                                isHorizontal = isHorizontal,
                                compact = settings.compactMode,
                                items = filtered,
                                hasQuery = query.isNotBlank(),
                                filter = filter,
                                previewId = previewId,
                                expandedStackId = expandedStackId,
                                mergingSourceId = mergingSourceId,
                                selectedIds = selectedIds,
                                autoPaste = settings.autoPasteOnClick,
                                onDragOutItem = onDragOutItem,
                            )
                        }

                        // Vertical dock clean Edge-Drop Footer (.footer-capsule + ClearMenu)
                        if (!isHorizontal) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .height(28.dp)
                                        .clip(CircleShape)
                                        .background(EdgeTheme.CardBg)
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "${filtered.size}",
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                ClearPillButton(
                                    disabled = clearable.isEmpty(),
                                    active = clearMenuOpen,
                                    onClick = { clearMenuOpen = !clearMenuOpen },
                                )
                            }
                        }
                    }
                }

                // Clear Popup Menu (.clear-menu)
                EdgeClearMenuPopup(
                    visible = clearMenuOpen,
                    isHorizontal = isHorizontal,
                    recent = clearable,
                    clearable = clearable,
                    onDismiss = { clearMenuOpen = false },
                )

                // Drop Overlay (exact C:\coding\Edge-Drop black veil + bottom #0A84FF radial glow + dashed white well)
                androidx.compose.animation.AnimatedVisibility(
                    visible = dragOverDrawer || (externalDrag && !inBladeSettings && activeTab == EdgeDrawerTab.CLIPBOARD),
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    EdgeDropZoneOverlay(isOver = dragOverDrawer, isHorizontal = isHorizontal)
                }
            }
        }

        // Right-click Card Context Menu (.card-menu) — switches cleanly between Multi-Select & Single-Item menus
        val menuTarget = cardMenuId?.let { id -> items.firstOrNull { it.id == id } }
        if (menuTarget != null) {
            val orderedSelected = remember(selectedIds, items) {
                val byId = items.associateBy { it.id }
                selectedIds.mapNotNull { byId[it] }
            }
            if (orderedSelected.isNotEmpty()) {
                EdgeMultiSelectContextMenu(
                    selected = orderedSelected,
                    visibleIds = filtered.map { it.id },
                    isHorizontal = isHorizontal,
                    onDismiss = { EdgeDropManager.activeCardMenuId.value = null },
                )
            } else {
                EdgeCardContextMenu(
                    item = menuTarget,
                    mergingActive = mergingSourceId != null,
                    isHorizontal = isHorizontal,
                    onDismiss = { EdgeDropManager.activeCardMenuId.value = null },
                )
            }
        }

        // Ordered Multi-Selection Floating Bar (`1, 2, 3, 4...` -> Apply / Menu / Delete / Cancel)
        if (selectedIds.isNotEmpty() && mergingSourceId == null && cardMenuId == null && !inBladeSettings && activeTab == EdgeDrawerTab.CLIPBOARD) {
            EdgeSelectionActionBar(
                selectedCount = selectedIds.size,
                isHorizontal = isHorizontal,
                onApply = { EdgeDropManager.applyPasteAllSelected() },
                onOpenMenu = { EdgeDropManager.activeCardMenuId.value = selectedIds.lastOrNull() },
                onDelete = { EdgeDropManager.deleteSelectedItems() },
                onClear = { EdgeDropManager.clearSelection() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (isHorizontal) 10.dp else 44.dp, start = 12.dp, end = 12.dp),
            )
        }

        // Merge source selection bar
        if (mergingSourceId != null) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(EdgeTheme.ActOn)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Klik kartu file/gambar lain untuk gabung stack",
                    color = EdgeTheme.ActOnInk,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Rounded.Close,
                    "Batal",
                    tint = EdgeTheme.ActOnInk,
                    modifier = Modifier.size(15.dp).clickable { EdgeDropManager.mergingSourceId.value = null },
                )
            }
        }

        // Note Editor Modal
        val noteTarget = noteItemId?.let { id -> items.firstOrNull { it.id == id } }
        if (noteTarget != null) {
            EdgeNoteEditorOverlay(
                item = noteTarget,
                onDismiss = { EdgeDropManager.editingNoteItemId.value = null },
            )
        }

        // Bottom monochrome Toast pill
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (isHorizontal) 12.dp else 46.dp, start = 16.dp, end = 16.dp),
        ) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(EdgeTheme.CardBg)
                    .border(1.dp, EdgeTheme.Divider, CircleShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(toast.orEmpty(), color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HeaderIconBtn(
    icon: ImageVector,
    desc: String,
    tint: Color,
    size: Dp = 28.dp,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (hovered) EdgeTheme.CardBg else Color.Transparent)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = if (hovered) Color.White else tint, modifier = Modifier.size(15.dp))
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun EdgeSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    var hovered by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> EdgeTheme.CardBgFocus
        hovered -> EdgeTheme.CardBgHover
        else -> EdgeTheme.CardBg
    }
    Row(
        modifier
            .height(if (compact) 28.dp else 34.dp)
            .clip(CircleShape)
            .background(bg)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Search,
            null,
            tint = if (focused || query.isNotEmpty()) Color.White.copy(alpha = 0.85f) else EdgeTheme.TextTertiary,
            modifier = Modifier.size(if (compact) 12.dp else 14.dp),
        )
        Spacer(Modifier.width(7.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    "Cari di clipboard…",
                    color = EdgeTheme.TextTertiary,
                    fontSize = if (compact) 11.5.sp else 12.5.sp,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    color = Color.White,
                    fontSize = if (compact) 12.sp else 13.sp,
                ),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) EdgeDropManager.acquireKeyboardFocus() else EdgeDropManager.releaseKeyboardFocus()
                    },
            )
        }
        if (query.isNotEmpty()) {
            Box(
                Modifier
                    .size(if (compact) 15.dp else 17.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.30f))
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Bersihkan pencarian", tint = EdgeTheme.CardBg, modifier = Modifier.size(10.dp))
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ClearPillButton(
    disabled: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = if ((hovered || active) && !disabled) EdgeTheme.CardBgHover else EdgeTheme.CardBg
    Row(
        Modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(bg)
            .alpha(if (disabled) 0.35f else 1f)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(enabled = !disabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            Icons.Rounded.Delete,
            null,
            tint = if ((hovered || active) && !disabled) EdgeTheme.Danger else Color.White.copy(alpha = 0.75f),
            modifier = Modifier.size(13.dp),
        )
        Text(
            "Bersihkan",
            color = if ((hovered || active) && !disabled) Color.White else Color.White.copy(alpha = 0.75f),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun BoxScope.EdgeClearMenuPopup(
    visible: Boolean,
    isHorizontal: Boolean,
    recent: List<EdgeDropItem>,
    clearable: List<EdgeDropItem>,
    onDismiss: () -> Unit,
) {
    var confirmAll by remember(visible) { mutableStateOf(false) }
    if (!visible) return
    val store = EdgeDropManager.store

    Box(
        Modifier
            .fillMaxSize()
            .clickable(enabled = true) { onDismiss() },
    ) {
        Column(
            Modifier
                .align(if (isHorizontal) Alignment.TopEnd else Alignment.BottomEnd)
                .padding(
                    end = 14.dp,
                    top = if (isHorizontal) 4.dp else 0.dp,
                    bottom = if (isHorizontal) 0.dp else 40.dp,
                )
                .width(190.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(EdgeTheme.CardBg)
                .border(1.dp, EdgeTheme.Divider, RoundedCornerShape(16.dp))
                .clickable(enabled = false) {}
                .padding(5.dp),
        ) {
            listOf(
                "1 jam terakhir" to 1L,
                "6 jam terakhir" to 6L,
                "24 jam terakhir" to 24L,
            ).forEach { (label, hrs) ->
                ClearMenuRow(label) {
                    val cutoff = System.currentTimeMillis() - hrs * 3_600_000L
                    recent.filter { !it.isKept && it.capturedAtMs >= cutoff }.forEach { store.delete(it.id) }
                    onDismiss()
                }
            }
            HorizontalDivider(color = EdgeTheme.Divider, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            ClearMenuRow(
                label = if (confirmAll) "Konfirmasi Hapus Semua (${clearable.size})?" else "Hapus Semua Non-Pin",
                color = if (confirmAll) EdgeTheme.Danger else Color.White.copy(alpha = 0.88f),
                bold = confirmAll,
            ) {
                if (!confirmAll) {
                    confirmAll = true
                } else {
                    store.clearUnpinned()
                    onDismiss()
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ClearMenuRow(
    label: String,
    color: Color = Color.White.copy(alpha = 0.85f),
    bold: Boolean = false,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = color,
            fontSize = 12.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun EdgeDropZoneOverlay(
    isOver: Boolean,
    isHorizontal: Boolean,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(EdgeTheme.Black)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        EdgeTheme.BlueGlow.copy(alpha = if (isOver) 0.38f else 0.24f),
                        EdgeTheme.BlueGlow.copy(alpha = if (isOver) 0.14f else 0.08f),
                        Color.Transparent,
                    ),
                ),
            )
            .padding(12.dp),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EdgeDashedOutline(
                color = Color.White.copy(alpha = if (isOver) 0.85f else 0.55f),
                cornerRadius = 16.dp,
                strokeWidth = 2.dp,
            )
            if (isHorizontal) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Icon(Icons.Rounded.Download, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(28.dp))
                    Column {
                        Text("Lepas di sini untuk simpan", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text("File, gambar, teks, atau tautan", color = EdgeTheme.TextTertiary, fontSize = 11.5.sp)
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Icon(Icons.Rounded.Download, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(30.dp))
                    Text("Lepas di sini untuk simpan", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Text("File, gambar, teks, atau tautan otomatis tersimpan", color = EdgeTheme.TextTertiary, fontSize = 11.5.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

internal fun filterEdgeClipboardItems(
    items: List<EdgeDropItem>,
    filter: EdgeFilterType,
    query: String,
): List<EdgeDropItem> {
    val q = query.trim().lowercase()
    return items.filter { itMatch ->
        val kindOk = when (filter) {
            EdgeFilterType.ALL -> !itMatch.pinned
            EdgeFilterType.PINNED -> itMatch.pinned
            EdgeFilterType.TEXT -> itMatch.kind == EdgeItemKind.TEXT && !itMatch.isUrl && !itMatch.isColor
            EdgeFilterType.LINKS -> itMatch.kind == EdgeItemKind.TEXT && itMatch.isUrl
            EdgeFilterType.IMAGES -> itMatch.kind == EdgeItemKind.IMAGE || itMatch.kind == EdgeItemKind.IMAGE_COLLECTION
            EdgeFilterType.FILES -> itMatch.kind == EdgeItemKind.FILES
            EdgeFilterType.COLORS -> itMatch.kind == EdgeItemKind.TEXT && itMatch.isColor
        }
        if (!kindOk) return@filter false
        if (q.isEmpty()) return@filter true
        itMatch.text.lowercase().contains(q) ||
            itMatch.note.orEmpty().lowercase().contains(q) ||
            itMatch.linkTitle.orEmpty().lowercase().contains(q) ||
            itMatch.linkService.orEmpty().lowercase().contains(q) ||
            itMatch.files.any { f -> f.name.lowercase().contains(q) || f.path.lowercase().contains(q) }
    }
}

@Composable
private fun EdgeClipboardList(
    isHorizontal: Boolean,
    compact: Boolean,
    items: List<EdgeDropItem>,
    hasQuery: Boolean,
    filter: EdgeFilterType,
    previewId: String?,
    expandedStackId: String?,
    mergingSourceId: String?,
    selectedIds: List<String>,
    autoPaste: Boolean,
    onDragOutItem: (DragSubRequest) -> Unit,
) {
    val vListState = rememberLazyListState()
    val hListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val visibleIds = remember(items) { items.map { it.id } }
    val selectionOrderMap = remember(selectedIds) {
        selectedIds.withIndex().associate { (i, id) -> id to (i + 1) }
    }
    val anySelected = selectedIds.isNotEmpty()

    if (items.isEmpty()) {
        val (title, hint) = remember(hasQuery, filter) {
            if (hasQuery) {
                "Tidak ditemukan" to "Coba kata kunci atau filter lain"
            } else {
                when (filter) {
                    EdgeFilterType.ALL -> "Recent masih kosong" to "Salin teks, gambar, atau seret file ke sini (Ctrl+C)"
                    EdgeFilterType.PINNED -> "Belum ada item yang di-pin" to "Klik ikon pin pada kartu untuk menyimpannya di sini"
                    EdgeFilterType.TEXT -> "Belum ada teks" to "Potongan teks atau kode yang disalin akan muncul di sini"
                    EdgeFilterType.LINKS -> "Belum ada tautan" to "Salin URL untuk membuat kartu link otomatis"
                    EdgeFilterType.IMAGES -> "Belum ada gambar" to "Screenshot atau gambar yang disalin tersimpan di sini"
                    EdgeFilterType.FILES -> "Belum ada file" to "Salin atau seret file/folder ke Lumina Drop"
                    EdgeFilterType.COLORS -> "Belum ada warna" to "Salin #HEX, rgb(), atau hsl() untuk preview swatch"
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text(hint, color = EdgeTheme.TextTertiary, fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
            }
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        if (isHorizontal) {
            LazyRow(
                state = hListState,
                modifier = Modifier
                    .fillMaxSize()
                    .edgeHorizontalWheelScroll(hListState, scope),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 6.dp,
                    bottom = if (anySelected) 48.dp else 6.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(items, key = { it.id }) { item ->
                    EdgeDropItemCard(
                        item = item,
                        isHorizontal = true,
                        compact = compact,
                        isPreviewing = previewId == item.id,
                        expanded = expandedStackId == item.id,
                        mergingSourceId = mergingSourceId,
                        visibleIds = visibleIds,
                        selectionOrder = selectionOrderMap[item.id],
                        anySelected = anySelected,
                        autoPaste = autoPaste,
                        onDragOut = onDragOutItem,
                    )
                }
            }
        } else {
            LazyColumn(
                state = vListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 2.dp,
                    bottom = if (anySelected) 54.dp else 8.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    EdgeDropItemCard(
                        item = item,
                        isHorizontal = false,
                        compact = compact,
                        isPreviewing = previewId == item.id,
                        expanded = expandedStackId == item.id,
                        mergingSourceId = mergingSourceId,
                        visibleIds = visibleIds,
                        selectionOrder = selectionOrderMap[item.id],
                        anySelected = anySelected,
                        autoPaste = autoPaste,
                        onDragOut = onDragOutItem,
                    )
                }
            }

            // Scroll-to-top floating circular button (matching `.scroll-top-btn`)
            if (vListState.firstVisibleItemIndex > 1) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 10.dp)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(EdgeTheme.ActionSurface)
                        .clickable { scope.launch { vListState.animateScrollToItem(0) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.KeyboardArrowUp, "Ke atas", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun EdgeDropItemCard(
    item: EdgeDropItem,
    isHorizontal: Boolean,
    compact: Boolean,
    isPreviewing: Boolean,
    expanded: Boolean,
    mergingSourceId: String?,
    visibleIds: List<String>,
    selectionOrder: Int?,
    anySelected: Boolean,
    autoPaste: Boolean,
    onDragOut: (DragSubRequest) -> Unit,
) {
    val store = EdgeDropManager.store
    val isBundle = (item.kind == EdgeItemKind.FILES && item.files.size > 1) ||
        (item.kind == EdgeItemKind.IMAGE_COLLECTION && item.images.size > 1)
    val isFolderStyle = item.kind == EdgeItemKind.IMAGE || item.kind == EdgeItemKind.IMAGE_COLLECTION || item.kind == EdgeItemKind.FILES

    val colorInfo = remember(item.text, item.isColor) {
        if (item.kind == EdgeItemKind.TEXT && item.isColor) EdgeDropColorParser.parse(item.text) else null
    }
    var hovered by remember(item.id) { mutableStateOf(false) }
    var copiedFlash by remember { mutableStateOf(false) }
    LaunchedEffect(copiedFlash) {
        if (copiedFlash) {
            delay(900L)
            copiedFlash = false
        }
    }

    val mergeMode = mergingSourceId != null
    val isMergeCandidate = mergeMode && mergingSourceId != item.id && item.kind != EdgeItemKind.TEXT
    val showActions = (hovered || isPreviewing) && !(isBundle && expanded) && !mergeMode

    val cardBg = when {
        colorInfo != null -> Color(colorInfo.r, colorInfo.g, colorInfo.b, (colorInfo.a * 255).toInt())
        hovered -> EdgeTheme.CardBgHover
        item.pinned -> EdgeTheme.PinnedCardBg
        else -> EdgeTheme.CardBg
    }
    val cardShape = RoundedCornerShape(if (compact) 14.dp else 18.dp)

    val sizeMod = when {
        isHorizontal && isBundle && expanded -> Modifier
            .width(minOf(48 + maxOf(item.files.size, item.images.size) * 116, 620).dp)
            .fillMaxHeight()
        isHorizontal -> Modifier.width(208.dp).fillMaxHeight()
        isFolderStyle && !(isBundle && expanded) -> Modifier.fillMaxWidth().height(if (compact) 172.dp else 205.dp)
        else -> Modifier.fillMaxWidth()
    }

    val dragMod = if (item.kind != EdgeItemKind.TEXT && !(isBundle && expanded)) {
        Modifier.pointerInput(item.id, isPreviewing) {
            detectDragGestures(
                onDragStart = {
                    if (!isPreviewing) {
                        onDragOut(DragSubRequest(itemId = item.id))
                    }
                },
                onDrag = { change, _ -> change.consume() },
            )
        }
    } else Modifier

    var lastPressCtrl by remember(item.id) { mutableStateOf(false) }
    var lastPressShift by remember(item.id) { mutableStateOf(false) }

    val rightClickMod = Modifier.pointerInput(item.id) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                if (ev.type == PointerEventType.Press) {
                    if (ev.buttons.isSecondaryPressed) {
                        ev.changes.forEach { it.consume() }
                        EdgeDropManager.activeCardMenuId.value =
                            if (EdgeDropManager.activeCardMenuId.value == item.id) null else item.id
                    } else if (ev.buttons.isPrimaryPressed) {
                        lastPressCtrl = ev.keyboardModifiers.isCtrlPressed || EdgeDropWin32.isCtrlKeyDown()
                        lastPressShift = ev.keyboardModifiers.isShiftPressed || EdgeDropWin32.isShiftKeyDown()
                    }
                }
            }
        }
    }

    fun handleCardClick() {
        val ctrl = lastPressCtrl || EdgeDropWin32.isCtrlKeyDown()
        val shift = lastPressShift || EdgeDropWin32.isShiftKeyDown()
        lastPressCtrl = false
        lastPressShift = false

        if (mergeMode) {
            if (mergingSourceId == item.id) {
                EdgeDropManager.mergingSourceId.value = null
            } else if (isMergeCandidate) {
                val res = store.merge(mergingSourceId, item.id)
                EdgeDropManager.mergingSourceId.value = null
                when (res) {
                    MergeOutcome.Success -> EdgeDropManager.showToast("Digabung ke stack")
                    is MergeOutcome.Failed -> EdgeDropManager.showToast(res.message)
                }
            } else {
                EdgeDropManager.showToast("Hanya file/gambar dapat digabung")
            }
            return
        }
        if (shift) {
            EdgeDropManager.rangeSelectToItem(item.id, visibleIds)
            return
        }
        if (ctrl || anySelected) {
            EdgeDropManager.toggleSelectItem(item.id)
            return
        }
        val curPreview = EdgeDropManager.previewItemId.value
        if (curPreview == item.id || isPreviewing) {
            EdgeDropManager.previewItemId.value = null
            return
        }
        if (curPreview != null) {
            EdgeDropManager.previewItemId.value = null
        }
        if (isBundle) {
            EdgeDropManager.expandedStackId.value = if (expanded) null else item.id
        } else {
            EdgeDropManager.expandedStackId.value = null
            EdgeDropManager.autoPasteItem(item)
        }
    }

    val isSelected = selectionOrder != null

    Box(
        modifier = sizeMod
            .clip(cardShape)
            .background(cardBg)
            .let {
                if (isSelected) it.border(2.dp, Color.White, cardShape)
                else it
            }
            .let { if (colorInfo == null && !(isFolderStyle && !(isBundle && expanded))) it.edgeCardSpecular(if (compact) 14.dp else 18.dp) else it }
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .then(rightClickMod)
            .then(dragMod)
            .clickable { handleCardClick() },
    ) {
        // Card Content (blurred/dimmed slightly if actively previewing, exact Edge-Drop behavior)
        val bodyMod = if (isPreviewing) Modifier.fillMaxSize().alpha(0.45f).blur(2.dp) else Modifier.fillMaxSize()

        if (isFolderStyle) {
            FolderFlapCardBody(
                item = item,
                hovered = hovered,
                isHorizontal = isHorizontal,
                expanded = expanded,
                copiedFlash = copiedFlash,
                bodyModifier = bodyMod,
                onDragOut = onDragOut,
                onCopy = {
                    EdgeDropManager.copyItem(item)
                    copiedFlash = true
                },
                onDelete = {
                    if (EdgeDropManager.previewItemId.value == item.id) EdgeDropManager.previewItemId.value = null
                    store.delete(item.id)
                },
                onCollapse = { EdgeDropManager.expandedStackId.value = null },
            )
        } else {
            TextOrRichCardBody(
                item = item,
                colorInfo = colorInfo,
                compact = compact,
                isHorizontal = isHorizontal,
                copiedFlash = copiedFlash,
                hideExtrasForActions = showActions && !isHorizontal,
                modifier = bodyMod,
            )
        }

        // Merge target dashed outline ring
        if (isMergeCandidate || mergingSourceId == item.id) {
            EdgeDashedOutline(
                color = if (mergingSourceId == item.id) Color.White else EdgeTheme.PairedGreen,
                cornerRadius = 14.dp,
                strokeWidth = 2.dp,
            )
        }

        // Numbered selection order badge (`1`, `2`, `3`, `4`...)
        if (selectionOrder != null) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.dp, Color.Black.copy(alpha = 0.2f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$selectionOrder",
                    color = Color.Black,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Hover Actions Pill (`.actions` -> sits at flap shoulder on folder cards, bottom-right on text/link/color)
        AnimatedVisibility(
            visible = showActions,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = 8.dp,
                    bottom = if (isFolderStyle) (if (isHorizontal) 28.dp else 37.dp) else (if (isHorizontal) 26.dp else 6.dp),
                ),
        ) {
            Row(
                Modifier
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(EdgeTheme.ActionSurface)
                    .padding(horizontal = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlyoutActionPill(
                    icon = Icons.Rounded.PushPin,
                    desc = if (item.pinned) "Lepas Pin" else "Sematkan",
                    active = item.pinned,
                    onClick = { store.setPinned(item.id, !item.pinned) },
                )
                FlyoutActionPill(
                    icon = if (isPreviewing) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                    desc = if (isPreviewing) "Tutup Preview" else "Preview",
                    active = isPreviewing,
                    onClick = { EdgeDropManager.previewItemId.value = if (isPreviewing) null else item.id },
                )
                FlyoutActionPill(
                    icon = Icons.Rounded.ContentCopy,
                    desc = "Salin",
                    onClick = {
                        EdgeDropManager.copyItem(item)
                        copiedFlash = true
                    },
                )
                if (item.kind == EdgeItemKind.TEXT && item.isUrl) {
                    FlyoutActionPill(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        desc = "Buka Tautan",
                        onClick = {
                            val url = EdgeDropUrlParser.parse(item.text)?.cleanUrl ?: item.text.trim()
                            DesktopExternalLinks.open(url)
                        },
                    )
                }
                Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(14.dp).background(EdgeTheme.Divider))
                FlyoutActionPill(
                    icon = Icons.Rounded.Delete,
                    desc = "Hapus",
                    danger = true,
                    onClick = {
                        if (EdgeDropManager.previewItemId.value == item.id) EdgeDropManager.previewItemId.value = null
                        store.delete(item.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun TextOrRichCardBody(
    item: EdgeDropItem,
    colorInfo: EdgeColorInfo?,
    compact: Boolean,
    isHorizontal: Boolean,
    copiedFlash: Boolean,
    hideExtrasForActions: Boolean,
    modifier: Modifier = Modifier,
) {
    val lightInk = colorInfo?.isLight == true
    val mainInk = if (lightInk) Color.Black else Color.White
    val subInk = if (lightInk) Color.Black.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.48f)

    Column(modifier) {
        // Optional user Note caption at top (`.item-note`)
        if (!item.note.isNullOrBlank()) {
            Text(
                item.note.orEmpty(),
                color = if (lightInk) Color.Black.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.82f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (lightInk) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.06f))
                    .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = 4.dp),
            )
        }

        Box(
            Modifier
                .let { if (isHorizontal) it.weight(1f) else it }
                .fillMaxWidth()
                .padding(
                    start = if (compact) 12.dp else 16.dp,
                    end = if (compact) 12.dp else 16.dp,
                    top = if (compact) 9.dp else 13.dp,
                    bottom = if (compact) 3.dp else 5.dp,
                ),
            contentAlignment = if (colorInfo != null) Alignment.CenterStart else Alignment.TopStart,
        ) {
            when {
                colorInfo != null -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        colorInfo.hex,
                        color = mainInk,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        colorInfo.rgb,
                        color = subInk,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item.isUrl -> {
                    val info = remember(item.text) { EdgeDropUrlParser.parse(item.text) }
                    val topLabel = listOfNotNull(info?.serviceName, info?.subtitle).joinToString(" · ").ifBlank { item.linkService ?: "Tautan" }
                    val clean = info?.displayUrl ?: item.text.trim()
                    val title = (item.linkTitle ?: info?.title)?.takeIf { it.isNotBlank() && !it.equals(clean, true) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(
                                if (info?.isPlayableMusicUrl == true) Icons.Rounded.MusicNote else Icons.Rounded.Link,
                                null,
                                tint = Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                topLabel,
                                color = EdgeTheme.TextTertiary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            title ?: clean,
                            color = Color.White,
                            fontSize = if (compact) 12.5.sp else 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 18.sp,
                            maxLines = if (isHorizontal) 2 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (title != null) {
                            Text(
                                clean,
                                color = Color.White.copy(alpha = 0.42f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                else -> {
                    val code = remember(item.text) { EdgeDropCodeDetector.detect(item.text) }
                    if (code.isCode) {
                        val codeLines = remember(item.text) { item.text.trim().replace("\r\n", "\n").lines().take(if (isHorizontal) 4 else 5) }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            codeLines.forEachIndexed { idx, ln ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "${idx + 1}",
                                        color = Color.White.copy(alpha = 0.25f),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                    )
                                    Text(
                                        ln,
                                        color = Color.White.copy(alpha = 0.90f),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            item.text.trim().replace("\r\n", "\n"),
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = if (compact) 12.sp else 13.sp,
                            lineHeight = 18.sp,
                            maxLines = if (isHorizontal) 4 else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (!isHorizontal) Spacer(Modifier.height(4.dp))

        // Clean single-line Card Footer (`.item-footer`)
        val codeBadge = remember(item.text) {
            if (item.kind == EdgeItemKind.TEXT && !item.isUrl && colorInfo == null) EdgeDropCodeDetector.detect(item.text) else null
        }
        val kindText = when {
            colorInfo != null -> "warna"
            item.isUrl -> "link"
            codeBadge?.isCode == true -> codeBadge.displayName.lowercase()
            else -> "teks"
        }
        val kindColor = when {
            colorInfo != null -> subInk
            codeBadge?.isCode == true -> EdgeTheme.CodeAccent
            else -> if (lightInk) subInk else Color.White.copy(alpha = 0.65f)
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = if (compact) 12.dp else 16.dp,
                    end = if (compact) 12.dp else 16.dp,
                    top = 2.dp,
                    bottom = if (compact) 8.dp else 11.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(kindText, color = kindColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                if (!hideExtrasForActions && item.isUrl && !item.linkService.isNullOrBlank()) {
                    Text("· ${item.linkService}", color = subInk, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!hideExtrasForActions && item.hitCount > 1) {
                    Text(
                        "×${item.hitCount}",
                        color = mainInk.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(mainInk.copy(alpha = 0.08f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                if (copiedFlash) {
                    Text("· disalin", color = mainInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (!hideExtrasForActions) {
                Text(formatRelativeTimeShort(item.capturedAtMs), color = subInk.copy(alpha = 0.85f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun FolderFlapCardBody(
    item: EdgeDropItem,
    hovered: Boolean,
    isHorizontal: Boolean,
    expanded: Boolean,
    copiedFlash: Boolean,
    bodyModifier: Modifier,
    onDragOut: (DragSubRequest) -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onCollapse: () -> Unit,
) {
    val store = EdgeDropManager.store
    val isBundle = (item.kind == EdgeItemKind.FILES && item.files.size > 1) ||
        (item.kind == EdgeItemKind.IMAGE_COLLECTION && item.images.size > 1)

    if (isBundle && expanded) {
        // Expanded Stack Panel inside Card (`.image-folder-expanded-content`)
        Column(
            bodyModifier
                .padding(6.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(EdgeTheme.ViewportBg)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onCollapse() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(EdgeTheme.ActionSurface)
                        .clickable { onCollapse() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.KeyboardArrowUp, "Tutup stack", tint = Color.White, modifier = Modifier.size(15.dp))
                }
                val count = if (item.kind == EdgeItemKind.IMAGE_COLLECTION) item.images.size else item.files.size
                val title = if (item.kind == EdgeItemKind.IMAGE_COLLECTION) "$count gambar" else "$count file"
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text("$count / $EDGE_DROP_MAX_STACK", color = EdgeTheme.TextTertiary, fontSize = 10.sp)
                }
                FlyoutActionPill(Icons.Rounded.ContentCopy, "Salin semua", onClick = onCopy)
                FlyoutActionPill(Icons.Rounded.Delete, "Hapus stack", danger = true, onClick = onDelete)
            }

            if (isHorizontal) {
                val stackHState = rememberLazyListState()
                val stackHScope = rememberCoroutineScope()
                LazyRow(
                    state = stackHState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .edgeHorizontalWheelScroll(stackHState, stackHScope),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.kind == EdgeItemKind.FILES) {
                        items(item.files, key = { it.path }) { f ->
                            StackSubTileHorizontal(
                                title = f.name,
                                subtitle = formatFileSize(f.sizeBytes),
                                visual = resolveFileKindVisual(f),
                                onClick = { EdgeDropManager.autoPasteItem(item, DragSubRequest(item.id, subPath = f.path)) },
                                onDrag = { onDragOut(DragSubRequest(item.id, subPath = f.path)) },
                                onUngroup = { store.splitSubItem(DragSubRequest(item.id, subPath = f.path)) },
                            )
                        }
                    } else {
                        items(item.images, key = { it.imageId }) { img ->
                            val bmp by produceState<ImageBitmap?>(null, img.imageId) {
                                value = withContext(Dispatchers.IO) { store.thumbnailBitmap(img.imageId, true, img.ext) }
                            }
                            StackSubTileHorizontal(
                                title = img.fileName ?: "${img.width}×${img.height}",
                                subtitle = formatFileSize(img.bytes),
                                visual = null,
                                bitmap = bmp,
                                onClick = { EdgeDropManager.autoPasteItem(item, DragSubRequest(item.id, imageId = img.imageId)) },
                                onDrag = { onDragOut(DragSubRequest(item.id, imageId = img.imageId)) },
                                onUngroup = { store.splitSubItem(DragSubRequest(item.id, imageId = img.imageId)) },
                            )
                        }
                    }
                }
            } else {
                val stackVScroll = rememberScrollState()
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(stackVScroll),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (item.kind == EdgeItemKind.FILES) {
                        item.files.forEach { f ->
                            StackSubRowVertical(
                                title = f.name,
                                subtitle = "${resolveFileKindVisual(f).badge} · ${formatFileSize(f.sizeBytes)}",
                                visual = resolveFileKindVisual(f),
                                onClick = { EdgeDropManager.autoPasteItem(item, DragSubRequest(item.id, subPath = f.path)) },
                                onDrag = { onDragOut(DragSubRequest(item.id, subPath = f.path)) },
                                onUngroup = { store.splitSubItem(DragSubRequest(item.id, subPath = f.path)) },
                            )
                        }
                    } else {
                        item.images.forEachIndexed { idx, img ->
                            val bmp by produceState<ImageBitmap?>(null, img.imageId) {
                                value = withContext(Dispatchers.IO) { store.thumbnailBitmap(img.imageId, true, img.ext) }
                            }
                            StackSubRowVertical(
                                title = img.fileName ?: "Gambar #${idx + 1}",
                                subtitle = "${img.width}×${img.height} · ${formatFileSize(img.bytes)}",
                                visual = null,
                                bitmap = bmp,
                                onClick = { EdgeDropManager.autoPasteItem(item, DragSubRequest(item.id, imageId = img.imageId)) },
                                onDrag = { onDragOut(DragSubRequest(item.id, imageId = img.imageId)) },
                                onUngroup = { store.splitSubItem(DragSubRequest(item.id, imageId = img.imageId)) },
                            )
                        }
                    }
                }
            }
        }
        return
    }

    // Collapsed Folder Flap Layout (`padding 5.dp`, top textured `#1B1B1B` viewport + bottom curved solid `#141414` flap)
    Box(bodyModifier.padding(5.dp).clip(RoundedCornerShape(13.dp))) {
        EdgeTexturedViewport(
            hovered = hovered,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isHorizontal) 34.dp else 44.dp),
        ) {
            when (item.kind) {
                EdgeItemKind.IMAGE -> {
                    val img = item.images.firstOrNull()
                    val thumb by produceState<ImageBitmap?>(null, img?.imageId) {
                        value = if (img != null) withContext(Dispatchers.IO) { store.thumbnailBitmap(img.imageId, true, img.ext) } else null
                    }
                    if (thumb != null) {
                        Image(
                            thumb!!,
                            null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .fillMaxSize()
                                .graphicsLayer {
                                    val s = if (hovered) 1.03f else 1f
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(RoundedCornerShape(7.dp)),
                        )
                    } else {
                        Icon(Icons.Rounded.Image, null, tint = EdgeTheme.TextTertiary, modifier = Modifier.size(34.dp))
                    }
                }
                EdgeItemKind.IMAGE_COLLECTION -> {
                    val topImgs = item.images.take(4)
                    val tileW = if (isHorizontal) 84.dp else 118.dp
                    val tileH = if (isHorizontal) 56.dp else 80.dp
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        topImgs.asReversed().forEachIndexed { revIdx, img ->
                            val idx = topImgs.size - 1 - revIdx
                            val bmp by produceState<ImageBitmap?>(null, img.imageId) {
                                value = withContext(Dispatchers.IO) { store.thumbnailBitmap(img.imageId, true, img.ext) }
                            }
                            val (dx, dy, rot) = when (idx) {
                                0 -> Triple(0f, if (hovered) -1f else 2f, if (hovered) -2.5f else -1.5f)
                                1 -> Triple(if (hovered) 20f else 13f, if (hovered) -6f else -3f, if (hovered) 12f else 8f)
                                2 -> Triple(if (hovered) -22f else -14f, if (hovered) -9f else -5f, if (hovered) -14f else -9f)
                                else -> Triple(if (hovered) 24f else 18f, if (hovered) -12f else -8f, if (hovered) 17f else 11f)
                            }
                            Box(
                                Modifier
                                    .size(tileW, tileH)
                                    .graphicsLayer {
                                        translationX = dx
                                        translationY = dy
                                        rotationZ = rot
                                        val s = if (idx == 0 && hovered) 1.03f else (1f - idx * 0.04f)
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(Color(0xFF18181B)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (bmp != null) {
                                    Image(bmp!!, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
                EdgeItemKind.FILES -> {
                    val count = item.files.size
                    if (count <= 1) {
                        val f = item.files.firstOrNull()
                        val vis = remember(f) { resolveFileKindVisual(f) }
                        EdgeFileHeroIcon(
                            visual = vis,
                            hovered = hovered,
                            size = if (isHorizontal) 76.dp else 108.dp,
                        )
                    } else {
                        // Fanned cascade of file folder icons (`.is-file-deck`)
                        val topFiles = item.files.take(4)
                        val iconSize = if (isHorizontal) 70.dp else 96.dp
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            topFiles.asReversed().forEachIndexed { revIdx, f ->
                                val idx = topFiles.size - 1 - revIdx
                                val vis = remember(f) { resolveFileKindVisual(f) }
                                val dx = when (idx) {
                                    0 -> 0f
                                    1 -> if (hovered) 36f else 28f
                                    2 -> if (hovered) -36f else -28f
                                    else -> 0f
                                }
                                val dy = when (idx) {
                                    0 -> 3f
                                    1, 2 -> if (hovered) -7f else -3f
                                    else -> if (hovered) -18f else -12f
                                }
                                EdgeFileHeroIcon(
                                    visual = vis,
                                    hovered = hovered && idx == 0,
                                    dimmedAlpha = when (idx) {
                                        0 -> 1f
                                        1, 2 -> 0.74f
                                        else -> 0.58f
                                    },
                                    size = iconSize,
                                    modifier = Modifier.graphicsLayer {
                                        translationX = dx
                                        translationY = dy
                                        val s = when (idx) {
                                            0 -> 1f
                                            1, 2 -> 0.84f
                                            else -> 0.74f
                                        }
                                        scaleX = s
                                        scaleY = s
                                    },
                                )
                            }
                        }
                    }
                }
                else -> {}
            }
        }

        // Solid Curved Folder Flap anchored to the bottom of the card
        val flapH = if (isHorizontal) 48.dp else 66.dp
        val (badgeLabel, badgeColor, displayTitle) = remember(item) {
            when (item.kind) {
                EdgeItemKind.IMAGE -> Triple(
                    "gambar",
                    EdgeTheme.ImageBadgeCyan,
                    item.images.firstOrNull()?.fileName ?: "Screenshot",
                )
                EdgeItemKind.IMAGE_COLLECTION -> Triple(
                    "${item.images.size} gambar",
                    EdgeTheme.ImageBadgeCyan,
                    "${item.images.size} Gambar Stack",
                )
                EdgeItemKind.FILES -> {
                    val cnt = item.files.size
                    val lead = item.files.firstOrNull()
                    val vis = resolveFileKindVisual(lead)
                    Triple(
                        if (cnt > 1) "$cnt file" else vis.badge,
                        if (cnt > 1) Color.White.copy(alpha = 0.78f) else vis.color,
                        if (cnt > 1) item.files.take(2).joinToString { it.name } else (lead?.name ?: "File"),
                    )
                }
                else -> Triple("", Color.White, "")
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(flapH),
        ) {
            EdgeFolderFlapSurface(
                hovered = hovered,
                pinned = item.pinned,
                modifier = Modifier.fillMaxSize(),
            )
            Column(Modifier.fillMaxSize()) {
                // Raised Tab Label inside flap notch
                Box(
                    Modifier
                        .height(if (isHorizontal) 18.dp else 24.dp)
                        .width(108.dp)
                        .padding(start = 10.dp, top = 2.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        badgeLabel,
                        color = badgeColor,
                        fontSize = if (isHorizontal) 9.sp else 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Flap Footer: File name / Note on left + relative time on right
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 11.dp, end = 11.dp, top = if (isHorizontal) 4.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        item.note ?: displayTitle,
                        color = if (!item.note.isNullOrBlank()) Color.White else Color.White.copy(alpha = 0.88f),
                        fontSize = if (isHorizontal) 11.sp else 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (copiedFlash) {
                        Text("disalin", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                    } else if (item.hitCount > 1) {
                        Text("×${item.hitCount}", color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        formatRelativeTimeShort(item.capturedAtMs),
                        color = Color.White.copy(alpha = 0.42f),
                        fontSize = if (isHorizontal) 10.sp else 11.sp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun StackSubRowVertical(
    title: String,
    subtitle: String,
    visual: EdgeFileKindVisual?,
    bitmap: ImageBitmap? = null,
    onClick: () -> Unit,
    onDrag: () -> Unit,
    onUngroup: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.04f))
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .pointerInput(title) {
                detectDragGestures(
                    onDragStart = { onDrag() },
                    onDrag = { ch, _ -> ch.consume() },
                )
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(7.dp)))
        } else if (visual != null) {
            EdgeFileHeroIcon(visual = visual, size = 34.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color.White.copy(alpha = 0.45f), fontSize = 10.sp, maxLines = 1)
        }
        if (hovered) {
            FlyoutActionPill(Icons.Rounded.Remove, "Pisahkan dari stack", onClick = onUngroup)
        }
    }
}

@Composable
private fun StackSubTileHorizontal(
    title: String,
    subtitle: String,
    visual: EdgeFileKindVisual?,
    bitmap: ImageBitmap? = null,
    onClick: () -> Unit,
    onDrag: () -> Unit,
    onUngroup: () -> Unit,
) {
    Column(
        Modifier
            .width(106.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .pointerInput(title) {
                detectDragGestures(
                    onDragStart = { onDrag() },
                    onDrag = { ch, _ -> ch.consume() },
                )
            }
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            FlyoutActionPill(Icons.Rounded.Remove, "Pisahkan", onClick = onUngroup)
        }
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
        } else if (visual != null) {
            EdgeFileHeroIcon(visual = visual, size = 48.dp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = EdgeTheme.TextTertiary, fontSize = 9.5.sp, maxLines = 1)
        }
    }
}

/** Right-click Card Context Menu with rich type-aware Open / Open With / Select / Paste options. */
@Composable
private fun BoxScope.EdgeCardContextMenu(
    item: EdgeDropItem,
    mergingActive: Boolean,
    isHorizontal: Boolean,
    onDismiss: () -> Unit,
) {
    val store = EdgeDropManager.store
    val colorInfo = remember(item.text, item.isColor) {
        if (item.kind == EdgeItemKind.TEXT && item.isColor) EdgeDropColorParser.parse(item.text) else null
    }
    val openLabel = when {
        item.kind == EdgeItemKind.TEXT && item.isUrl -> "Open in Browser"
        item.kind == EdgeItemKind.IMAGE || item.kind == EdgeItemKind.IMAGE_COLLECTION -> "Open Image"
        item.kind == EdgeItemKind.FILES && item.files.firstOrNull()?.isDirectory == true -> "Open Folder"
        item.kind == EdgeItemKind.FILES -> "Open File"
        else -> "Buka di Editor Teks"
    }
    val openIcon = when {
        item.kind == EdgeItemKind.TEXT && item.isUrl -> Icons.AutoMirrored.Rounded.OpenInNew
        item.kind == EdgeItemKind.IMAGE || item.kind == EdgeItemKind.IMAGE_COLLECTION -> Icons.Rounded.Image
        else -> Icons.Rounded.FolderOpen
    }
    val canReveal = item.kind == EdgeItemKind.FILES || item.kind == EdgeItemKind.IMAGE || item.kind == EdgeItemKind.IMAGE_COLLECTION
    val isSingleFileTarget = !(item.kind == EdgeItemKind.FILES && item.files.firstOrNull()?.isDirectory == true) &&
        !(item.kind == EdgeItemKind.TEXT && item.isUrl)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .width(if (isHorizontal) 252.dp else 234.dp)
                .heightIn(max = if (isHorizontal) 204.dp else 440.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, EdgeTheme.Divider, RoundedCornerShape(18.dp))
                .clickable(enabled = false) {},
            color = EdgeTheme.MenuBg,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
            ) {
                ContextMenuRow(Icons.Rounded.ContentPaste, "Tempel Sekarang") {
                    onDismiss()
                    EdgeDropManager.autoPasteItem(item)
                }
                ContextMenuRow(Icons.Rounded.ContentCopy, "Salin ke Clipboard") {
                    EdgeDropManager.copyItem(item)
                    onDismiss()
                }
                if (colorInfo != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        colorInfo.allFormats.forEach { (fmt, v) ->
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        EdgeDropManager.copyRawText(v, "$fmt disalin")
                                        onDismiss()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(fmt, color = Color.White.copy(alpha = 0.9f), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                HorizontalDivider(color = EdgeTheme.Divider, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                ContextMenuRow(openIcon, openLabel) {
                    EdgeDropManager.openItemDefault(item)
                    onDismiss()
                }
                if (isSingleFileTarget) {
                    ContextMenuRow(Icons.Rounded.Apps, "Open With...") {
                        EdgeDropManager.openItemWith(item)
                        onDismiss()
                    }
                }
                if (canReveal) {
                    ContextMenuRow(Icons.Rounded.FolderOpen, "Buka Lokasi di Explorer") {
                        EdgeDropManager.revealItemInExplorer(item)
                        onDismiss()
                    }
                }
                HorizontalDivider(color = EdgeTheme.Divider, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                ContextMenuRow(Icons.Rounded.CheckCircle, "Select Item (#1)") {
                    EdgeDropManager.toggleSelectItem(item.id)
                    onDismiss()
                }
                ContextMenuRow(Icons.Rounded.OpenInFull, "Lihat Preview Lengkap") {
                    EdgeDropManager.previewItemId.value = item.id
                    onDismiss()
                }
                ContextMenuRow(Icons.Rounded.Edit, if (item.note.isNullOrBlank()) "Tambah Catatan" else "Ubah Catatan") {
                    EdgeDropManager.editingNoteItemId.value = item.id
                    onDismiss()
                }
                if (item.kind != EdgeItemKind.TEXT) {
                    ContextMenuRow(
                        Icons.AutoMirrored.Rounded.CallMerge,
                        if (mergingActive) "Batalkan Gabung Stack" else "Gabungkan ke Stack",
                    ) {
                        EdgeDropManager.mergingSourceId.value = if (mergingActive) null else item.id
                        onDismiss()
                    }
                }
                ContextMenuRow(Icons.Rounded.PushPin, if (item.pinned) "Lepas Pin" else "Sematkan di Atas") {
                    store.setPinned(item.id, !item.pinned)
                    onDismiss()
                }
                HorizontalDivider(color = EdgeTheme.Divider, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                ContextMenuRow(Icons.Rounded.Delete, "Delete", danger = true) {
                    if (EdgeDropManager.previewItemId.value == item.id) EdgeDropManager.previewItemId.value = null
                    store.delete(item.id)
                    onDismiss()
                }
            }
        }
    }
}

/** Right-click Multi-Select Context Menu respecting the exact pick order (1, 2, 3, 4...). */
@Composable
private fun BoxScope.EdgeMultiSelectContextMenu(
    selected: List<EdgeDropItem>,
    visibleIds: List<String>,
    isHorizontal: Boolean,
    onDismiss: () -> Unit,
) {
    val allText = selected.all { it.kind == EdgeItemKind.TEXT }
    val allImages = selected.all { EdgeDropMultiSelect.isPureImageItem(it) }
    val allNonText = selected.none { it.kind == EdgeItemKind.TEXT }
    val compatibleForStack = selected.count { it.kind != EdgeItemKind.TEXT } >= 2
    val hasOpenable = selected.any { it.kind != EdgeItemKind.TEXT || it.isUrl }
    val totalImageCount = if (allImages) {
        selected.sumOf { item ->
            if (item.kind == EdgeItemKind.FILES) item.files.size.coerceAtLeast(1) else item.images.size.coerceAtLeast(1)
        }
    } else {
        selected.size
    }
    val applyLabel = when {
        allText -> "Apply — Paste Jadi 1 Teks (${selected.size})"
        allImages -> "Apply — Paste Semua Gambar (1→$totalImageCount)"
        allNonText -> "Apply — Paste Multi-File (${selected.size})"
        else -> "Apply — Paste Berurutan (1→${selected.size})"
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .width(if (isHorizontal) 284.dp else 252.dp)
                .heightIn(max = if (isHorizontal) 204.dp else 440.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, EdgeTheme.Divider, RoundedCornerShape(18.dp))
                .clickable(enabled = false) {},
            color = EdgeTheme.MenuBg,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(6.dp),
            ) {
                Text(
                    "${selected.size} item dipilih (urutan 1–${selected.size})",
                    color = EdgeTheme.TextTertiary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                ContextMenuRow(Icons.Rounded.Check, applyLabel, accent = true) {
                    onDismiss()
                    EdgeDropManager.applyPasteAllSelected()
                }
                if (allImages) {
                    ContextMenuRow(Icons.Rounded.Image, "Apply — Paste Gabung 1 Gambar ($totalImageCount)") {
                        onDismiss()
                        EdgeDropManager.applyPasteCombined(numberedText = false)
                    }
                    ContextMenuRow(Icons.Rounded.Layers, "Apply — Paste Multi-File ($totalImageCount)") {
                        onDismiss()
                        EdgeDropManager.applyPasteAsFileList()
                    }
                }
                if (allText) {
                    ContextMenuRow(Icons.Rounded.ContentPaste, "Apply — Paste Bernomor (1. 2. 3.)") {
                        onDismiss()
                        EdgeDropManager.applyPasteCombined(numberedText = true)
                    }
                }
                if (!allImages && allNonText) {
                    ContextMenuRow(Icons.Rounded.ContentPaste, "Apply — Paste Satu-per-Satu (1→${selected.size})") {
                        onDismiss()
                        EdgeDropManager.applyPasteSequential()
                    }
                }
                if (allText || allNonText) {
                    ContextMenuRow(Icons.Rounded.ContentCopy, "Salin Gabungan ke Clipboard") {
                        EdgeDropManager.copyCombinedToClipboard(numberedText = false)
                        onDismiss()
                    }
                }
                HorizontalDivider(color = EdgeTheme.Divider, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                if (hasOpenable) {
                    ContextMenuRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open Semua Terpilih") {
                        EdgeDropManager.openSelectedItems()
                        onDismiss()
                    }
                }
                if (compatibleForStack) {
                    ContextMenuRow(Icons.AutoMirrored.Rounded.CallMerge, "Gabung Jadi 1 Stack (${selected.size})") {
                        EdgeDropManager.mergeSelectedIntoStack()
                        onDismiss()
                    }
                }
                ContextMenuRow(Icons.Rounded.PushPin, "Sematkan Semua") {
                    EdgeDropManager.pinSelectedItems(true)
                    onDismiss()
                }
                if (visibleIds.size > selected.size) {
                    ContextMenuRow(Icons.Rounded.Layers, "Pilih Semua (${visibleIds.size})") {
                        EdgeDropManager.selectAllVisible(visibleIds)
                        onDismiss()
                    }
                }
                ContextMenuRow(Icons.Rounded.Close, "Batal Pilih") {
                    EdgeDropManager.clearSelection()
                    onDismiss()
                }
                HorizontalDivider(color = EdgeTheme.Divider, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                ContextMenuRow(Icons.Rounded.Delete, "Delete Terpilih (${selected.size})", danger = true) {
                    EdgeDropManager.deleteSelectedItems()
                    onDismiss()
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun EdgeSelectionActionBar(
    selectedCount: Int,
    isHorizontal: Boolean,
    onApply: () -> Unit,
    onOpenMenu: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(EdgeTheme.MenuBg)
            .border(1.dp, EdgeTheme.Divider, CircleShape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isHorizontal) 8.dp else 6.dp),
    ) {
        Text(
            "$selectedCount dipilih",
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 6.dp),
        )
        Row(
            Modifier
                .clip(CircleShape)
                .background(EdgeTheme.ActOn)
                .clickable(onClick = onApply)
                .padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Rounded.Check, null, tint = EdgeTheme.ActOnInk, modifier = Modifier.size(13.dp))
            Text("Apply", color = EdgeTheme.ActOnInk, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier
                .clip(CircleShape)
                .background(EdgeTheme.CardBg)
                .clickable(onClick = onOpenMenu)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Menu", color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(EdgeTheme.CardBg)
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Delete, "Hapus terpilih", tint = EdgeTheme.Danger, modifier = Modifier.size(14.dp))
        }
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(EdgeTheme.CardBg)
                .clickable(onClick = onClear),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, "Batal pilih", tint = EdgeTheme.TextSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ContextMenuRow(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = when {
        danger && hovered -> EdgeTheme.DangerBg
        accent && hovered -> EdgeTheme.ActOn
        accent -> Color.White.copy(alpha = 0.14f)
        hovered -> Color.White.copy(alpha = 0.08f)
        else -> Color.Transparent
    }
    val ink = when {
        danger -> EdgeTheme.Danger
        accent && hovered -> EdgeTheme.ActOnInk
        accent -> Color.White
        hovered -> Color.White
        else -> Color.White.copy(alpha = 0.86f)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(14.dp))
        Text(label, color = ink, fontSize = 12.sp, fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatRelativeTimeShort(timestampMs: Long): String {
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "Baru saja"
        diffSec < 3600L -> "${diffSec / 60L}m"
        diffSec < 86_400L -> "${diffSec / 3600L}j"
        else -> "${diffSec / 86_400L}h"
    }
}
