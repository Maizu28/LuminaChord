package com.music.bitchord.desktop.edgedrop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.desktop.DesktopSettingsPageFrame
import com.music.bitchord.desktop.DesktopShortcutSettings
import java.awt.event.KeyEvent as AwtKeyEvent
import kotlin.math.roundToInt

/**
 * Full-page Settings host view rendered inside LuminaChord's Settings frame.
 */
@Composable
fun DesktopEdgeDropSettingsScreen(onDismiss: () -> Unit) {
    DesktopSettingsPageFrame {
        Box(Modifier.padding(vertical = 20.dp)) {
            DesktopEdgeDropSettingsDialog(onDismiss = onDismiss)
        }
    }
}

/**
 * In-blade compact Settings UI matching C:\coding\Edge-Drop (`Settings.tsx` & `settings.css`):
 * pure `#000000` canvas, `#141414` pill segmented tabs (`Perilaku | Posisi | Tampilan`),
 * white active pill (`#FFFFFF` / ink `#000000`), `#141414` setting cards with specular highlight.
 */
@Composable
internal fun EdgeDropInBladeSettings(
    isHorizontal: Boolean,
    onOpenMainSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by EdgeDropManager.store.settings.collectAsState()
    val tab by EdgeDropManager.inBladeSettingsTab.collectAsState()
    var recordingHotkey by remember { mutableStateOf(false) }
    val hotkeyFocus = remember { FocusRequester() }

    LaunchedEffect(recordingHotkey) {
        EdgeDropWin32.setHotkeyPaused(recordingHotkey)
        DesktopShortcutSettings.isRecording = recordingHotkey
        if (recordingHotkey) {
            EdgeDropManager.acquireKeyboardFocus()
            runCatching { hotkeyFocus.requestFocus() }
        } else {
            EdgeDropManager.releaseKeyboardFocus()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            EdgeDropWin32.setHotkeyPaused(false)
            DesktopShortcutSettings.isRecording = false
        }
    }

    val tabs = listOf("Perilaku", "Posisi", "Tampilan")

    Column(modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 4.dp)) {
        if (!isHorizontal) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tabs.forEachIndexed { idx, title ->
                    val selected = tab == idx
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(if (selected) EdgeTheme.ActOn else EdgeTheme.CardBg)
                            .clickable { EdgeDropManager.inBladeSettingsTab.value = idx },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            title,
                            color = if (selected) EdgeTheme.ActOnInk else Color.White.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        if (isHorizontal) {
            LazyRow(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (tab == 0) {
                    item {
                        BladeSettingCard(Modifier.width(240.dp)) {
                            BladeToggleItem("Auto-Paste Klik", "Tempel otomatis Ctrl+V", settings.autoPasteOnClick) { v ->
                                EdgeDropManager.updateSettings { it.copy(autoPasteOnClick = v) }
                            }
                            BladeToggleItem("Hover Tepi Layar", "Buka otomatis di tepi", settings.hoverActivation) { v ->
                                EdgeDropManager.updateSettings { it.copy(hoverActivation = v) }
                            }
                        }
                    }
                    item {
                        BladeSettingCard(Modifier.width(240.dp)) {
                            BladeToggleItem("Mode Inkognito", "Jeda rekam clipboard", settings.incognito) { v ->
                                EdgeDropManager.updateSettings { it.copy(incognito = v) }
                            }
                            BladeToggleItem("Pindah ke Atas", "Naikkan item ter-paste", settings.movePastedToTop) { v ->
                                EdgeDropManager.updateSettings { it.copy(movePastedToTop = v) }
                            }
                        }
                    }
                } else if (tab == 1) {
                    item {
                        BladeSettingCard(Modifier.width(260.dp)) {
                            PlacementPillsCard(settings)
                        }
                    }
                } else {
                    item {
                        BladeSettingCard(Modifier.width(250.dp)) {
                            BladeToggleItem("Bilah Tepi Layar", "Garis indikator saat tertutup", settings.showEdgeBarIndicator) { v ->
                                EdgeDropManager.updateSettings { it.copy(showEdgeBarIndicator = v) }
                            }
                            BladeToggleItem("Mode Padat", "Kartu lebih ringkas", settings.compactMode) { v ->
                                EdgeDropManager.updateSettings { it.copy(compactMode = v) }
                            }
                        }
                    }
                    item {
                        BladeSettingCard(Modifier.width(250.dp)) {
                            LyricTextSizeSettingBlock(settings = settings, compact = true)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (tab) {
                    0 -> {
                        item {
                            BladeSettingCard {
                                BladeToggleItem("Auto-Paste saat klik", "Otomatis salin & Ctrl+V ke app aktif", settings.autoPasteOnClick) { v ->
                                    EdgeDropManager.updateSettings { it.copy(autoPasteOnClick = v) }
                                }
                                HorizontalDivider(color = EdgeTheme.Divider)
                                BladeToggleItem("Pindah ter-paste ke atas", "Item yang dipakai naik ke urutan #1", settings.movePastedToTop) { v ->
                                    EdgeDropManager.updateSettings { it.copy(movePastedToTop = v) }
                                }
                                HorizontalDivider(color = EdgeTheme.Divider)
                                BladeToggleItem("Mode Inkognito", "Jeda sementara pencatatan copy baru", settings.incognito) { v ->
                                    EdgeDropManager.updateSettings { it.copy(incognito = v) }
                                }
                            }
                        }
                        item {
                            BladeSettingCard {
                                HotkeyRecorderRow(
                                    hotkey = settings.hotkey,
                                    recording = recordingHotkey,
                                    focusRequester = hotkeyFocus,
                                    onToggleRecord = { recordingHotkey = !recordingHotkey },
                                    onCancel = { recordingHotkey = false },
                                )
                            }
                        }
                        item {
                            BladeSettingCard {
                                Text("Batas Riwayat", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(100, 250, 500, 1000).forEach { limit ->
                                        BladeChoicePill(
                                            label = "$limit",
                                            selected = settings.historyLimit == limit,
                                            modifier = Modifier.weight(1f),
                                            onClick = { EdgeDropManager.updateSettings { it.copy(historyLimit = limit) } },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        item {
                            BladeSettingCard {
                                PlacementPillsCard(settings)
                            }
                        }
                        item {
                            BladeSettingCard {
                                BladeToggleItem("Buka otomatis saat hover", "Geser kursor ke tepi untuk membuka", settings.hoverActivation) { v ->
                                    EdgeDropManager.updateSettings { it.copy(hoverActivation = v) }
                                }
                                HorizontalDivider(color = EdgeTheme.Divider)
                                Text("Jeda Hover: ${settings.hoverOpenDelayMs} ms", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Slider(
                                    value = settings.hoverOpenDelayMs.toFloat(),
                                    onValueChange = { v ->
                                        val snapped = ((v / 50f).roundToInt() * 50).coerceIn(0, 1000)
                                        EdgeDropManager.updateSettings { it.copy(hoverOpenDelayMs = snapped) }
                                    },
                                    valueRange = 0f..1000f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                                    ),
                                )
                            }
                        }
                        item {
                            BladeSettingCard {
                                Text("Tinggi Panel", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(0.45f to "Pendek", 0.68f to "Normal", 0.86f to "Tinggi").forEach { (frac, lbl) ->
                                        val selected = kotlin.math.abs(settings.panelHeight - frac) < 0.05f
                                        BladeChoicePill(
                                            label = lbl,
                                            selected = selected,
                                            modifier = Modifier.weight(1f),
                                            onClick = { EdgeDropManager.updateSettings { it.copy(panelHeight = frac) } },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        item {
                            BladeSettingCard {
                                BladeToggleItem("Bilah tepi layar", "Tampilkan strip hitam tipis di tepi layar", settings.showEdgeBarIndicator) { v ->
                                    EdgeDropManager.updateSettings { it.copy(showEdgeBarIndicator = v) }
                                }
                                HorizontalDivider(color = EdgeTheme.Divider)
                                BladeToggleItem("Sembunyikan di Fullscreen", "Jeda saat game/film fullscreen aktif", settings.suppressInFullscreen) { v ->
                                    EdgeDropManager.updateSettings { it.copy(suppressInFullscreen = v) }
                                }
                                HorizontalDivider(color = EdgeTheme.Divider)
                                BladeToggleItem("Mode Ringkas (Compact)", "Kurangi tinggi jarak kartu", settings.compactMode) { v ->
                                    EdgeDropManager.updateSettings { it.copy(compactMode = v) }
                                }
                                HorizontalDivider(color = EdgeTheme.Divider)
                                BladeToggleItem("Hapus non-pin saat tutup", "Bersihkan riwayat biasa saat app keluar", settings.clearUnpinnedOnRestart) { v ->
                                    EdgeDropManager.updateSettings { it.copy(clearUnpinnedOnRestart = v) }
                                }
                            }
                        }
                        item {
                            BladeSettingCard {
                                LyricTextSizeSettingBlock(settings = settings, compact = true)
                            }
                        }
                        item {
                            BladeSettingCard {
                                Text("Ketebalan Bilah Tepi: ${settings.hotZoneWidthPx} px", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(2, 3, 5, 7).forEach { px ->
                                        BladeChoicePill(
                                            label = "${px}px",
                                            selected = settings.hotZoneWidthPx == px,
                                            modifier = Modifier.weight(1f),
                                            onClick = { EdgeDropManager.updateSettings { it.copy(hotZoneWidthPx = px) } },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(EdgeTheme.CardBg)
                            .clickable {
                                onClose()
                                onOpenMainSettings()
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Pengaturan Lengkap di LuminaChord", color = EdgeTheme.TextSecondary, fontSize = 11.5.sp)
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = EdgeTheme.TextSecondary, modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlacementPillsCard(settings: EdgeDropSettings) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Posisi Laci Tepi Layar", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                StickEdge.LEFT to "Kiri",
                StickEdge.TOP to "Atas",
                StickEdge.RIGHT to "Kanan",
            ).forEach { (pos, lbl) ->
                BladeChoicePill(
                    label = lbl,
                    selected = settings.edge == pos,
                    modifier = Modifier.weight(1f),
                    onClick = { EdgeDropManager.updateSettings { it.copy(stickPosition = pos.id) } },
                )
            }
        }
    }
}

@Composable
private fun BladeSettingCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(EdgeTheme.CardBg)
            .edgeCardSpecular(16.dp)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
private fun BladeToggleItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = EdgeTheme.TextTertiary, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = EdgeTheme.ActOnInk,
                checkedTrackColor = EdgeTheme.ActOn,
                uncheckedThumbColor = Color.White.copy(alpha = 0.72f),
                uncheckedTrackColor = EdgeTheme.ActionSurface,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun BladeChoicePill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(if (selected) EdgeTheme.ActOn else Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) EdgeTheme.ActOnInk else Color.White.copy(alpha = 0.78f),
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LyricTextSizeSettingBlock(
    settings: EdgeDropSettings,
    compact: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (compact) {
                "Ukuran Teks Lirik: ${settings.lyricTextScalePercent}%"
            } else {
                "Ukuran Teks Lirik Edge-Drop: ${settings.lyricTextScalePercent}%"
            },
            color = Color.White,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = if (compact) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (!compact) {
            Text(
                "Teks yang melebihi lebar kartu otomatis pindah ke baris baru dan tetap aman di dalam batas tepi",
                color = EdgeTheme.TextTertiary,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
            listOf(80, 100, 125, 150).forEach { pct ->
                BladeChoicePill(
                    label = "$pct%",
                    selected = settings.lyricTextScalePercent == pct,
                    modifier = Modifier.weight(1f),
                    onClick = { EdgeDropManager.updateSettings { it.copy(lyricTextScalePercent = pct) } },
                )
            }
        }
        Slider(
            value = settings.lyricTextScalePercent.toFloat(),
            onValueChange = { v ->
                val snapped = ((v / 5f).roundToInt() * 5).coerceIn(60, 180)
                EdgeDropManager.updateSettings { it.copy(lyricTextScalePercent = snapped) }
            },
            valueRange = 60f..180f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
            ),
        )
    }
}

/**
 * Full Edge-Drop configuration dialog inside LuminaChord main Settings (`DesktopSettingsPage.EDGE_DROP`),
 * styled cleanly in Edge-Drop's pure monochrome palette.
 */
@Composable
fun DesktopEdgeDropSettingsDialog(onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { EdgeDropManager.ensureInitialized() }
    val settings by EdgeDropManager.store.settings.collectAsState()
    var recordingHotkey by remember { mutableStateOf(false) }
    val hotkeyFocus = remember { FocusRequester() }

    DisposableEffect(Unit) {
        EdgeDropManager.settingsDialogOpen.value = true
        onDispose {
            EdgeDropManager.settingsDialogOpen.value = false
            EdgeDropWin32.setHotkeyPaused(false)
            DesktopShortcutSettings.isRecording = false
        }
    }

    LaunchedEffect(recordingHotkey) {
        EdgeDropWin32.setHotkeyPaused(recordingHotkey)
        DesktopShortcutSettings.isRecording = recordingHotkey
        if (recordingHotkey) runCatching { hotkeyFocus.requestFocus() }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, EdgeTheme.Hairline, RoundedCornerShape(20.dp)),
        color = EdgeTheme.Black,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pengaturan Edge-Drop", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "Laci clipboard, drag-drop, preview, emoji & mini-player tepi layar Windows",
                        color = EdgeTheme.TextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Tutup", tint = EdgeTheme.TextSecondary)
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = EdgeTheme.Divider)

            LazyColumn(
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { Spacer(Modifier.height(4.dp)) }

                item {
                    BladeSettingCard {
                        BladeToggleItem(
                            title = "Aktifkan Edge-Drop di LuminaChord",
                            subtitle = "Menampilkan laci tepi layar + pemantau clipboard + shortcut global",
                            checked = settings.enabled,
                            onCheckedChange = { EdgeDropManager.setFeatureEnabled(it) },
                        )
                    }
                }

                item {
                    BladeSettingCard {
                        PlacementPillsCard(settings)
                    }
                }

                item {
                    BladeSettingCard {
                        BladeToggleItem(
                            title = "Auto-Paste saat klik kartu (Ctrl+V)",
                            subtitle = "Jika nonaktif, klik kartu hanya menyalin ke clipboard tanpa Ctrl+V otomatis",
                            checked = settings.autoPasteOnClick,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(autoPasteOnClick = v) } },
                        )
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Buka otomatis saat kursor menempel di tepi",
                            subtitle = "Jika dimatikan, laci hanya dibuka lewat hotkey global",
                            checked = settings.hoverActivation,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(hoverActivation = v) } },
                        )
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Sembunyikan saat Game / Video Fullscreen",
                            subtitle = "Deteksi Direct3D & presentasi via SHQueryUserNotificationState",
                            checked = settings.suppressInFullscreen,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(suppressInFullscreen = v) } },
                        )
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Mode Inkognito (Jeda Perekaman Clipboard)",
                            subtitle = "Menjeda sementara pencatatan copy baru tanpa menghapus riwayat lama",
                            checked = settings.incognito,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(incognito = v) } },
                        )
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Pindahkan item ter-paste ke paling atas",
                            subtitle = "Item yang baru di-paste naik ke posisi teratas",
                            checked = settings.movePastedToTop,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(movePastedToTop = v) } },
                        )
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Tampilkan bilah garis tipis tepi layar",
                            subtitle = "Strip penanda lokasi zona hover saat laci tertutup",
                            checked = settings.showEdgeBarIndicator,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(showEdgeBarIndicator = v) } },
                        )
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Mode Kartu Ringkas (Compact)",
                            subtitle = "Tampilan kartu lebih rapat untuk menampung lebih banyak item",
                            checked = settings.compactMode,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(compactMode = v) } },
                        )
                    }
                }

                item {
                    BladeSettingCard {
                        Text(
                            "Jeda Hover Sebelum Membuka: ${settings.hoverOpenDelayMs} ms",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Slider(
                            value = settings.hoverOpenDelayMs.toFloat(),
                            onValueChange = { v ->
                                val snapped = ((v / 50f).roundToInt() * 50).coerceIn(0, 1000)
                                EdgeDropManager.updateSettings { it.copy(hoverOpenDelayMs = snapped) }
                            },
                            valueRange = 0f..1000f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                            ),
                        )
                    }
                }

                item {
                    BladeSettingCard {
                        LyricTextSizeSettingBlock(settings = settings, compact = false)
                    }
                }

                item {
                    BladeSettingCard {
                        Text("Kapasitas Riwayat & Auto-Delete", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(100, 250, 500, 1000).forEach { limit ->
                                BladeChoicePill(
                                    label = "$limit item",
                                    selected = settings.historyLimit == limit,
                                    modifier = Modifier.weight(1f),
                                    onClick = { EdgeDropManager.updateSettings { it.copy(historyLimit = limit) } },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "Tak pernah", 1 to "1 Jam", 6 to "6 Jam", 24 to "24 Jam", 168 to "7 Hari").forEach { (hrs, lbl) ->
                                BladeChoicePill(
                                    label = lbl,
                                    selected = settings.autoDeleteHours == hrs,
                                    modifier = Modifier.weight(1f),
                                    onClick = { EdgeDropManager.updateSettings { it.copy(autoDeleteHours = hrs) } },
                                )
                            }
                        }
                        HorizontalDivider(color = EdgeTheme.Divider)
                        BladeToggleItem(
                            title = "Hapus item tidak ter-pin saat app ditutup/restart",
                            subtitle = "Item yang di-Pin atau diberi Catatan tetap disimpan aman",
                            checked = settings.clearUnpinnedOnRestart,
                            onCheckedChange = { v -> EdgeDropManager.updateSettings { it.copy(clearUnpinnedOnRestart = v) } },
                        )
                    }
                }

                item {
                    BladeSettingCard {
                        HotkeyRecorderRow(
                            hotkey = settings.hotkey,
                            recording = recordingHotkey,
                            focusRequester = hotkeyFocus,
                            onToggleRecord = { recordingHotkey = !recordingHotkey },
                            onCancel = { recordingHotkey = false },
                        )
                    }
                }

                item {
                    BladeSettingCard {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .clickable { revealInExplorer(EdgeDropManager.store.directoryLabel()) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                Text("Folder (${EdgeDropManager.store.directoryLabel()})", color = Color.White, fontSize = 12.sp)
                            }
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(EdgeTheme.DangerBg)
                                    .clickable {
                                        EdgeDropManager.store.clearUnpinned()
                                        EdgeDropManager.showToast("Semua item non-pin dihapus")
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteSweep, null, tint = EdgeTheme.Danger, modifier = Modifier.size(15.dp))
                                Text("Bersihkan Non-Pin", color = EdgeTheme.Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(EdgeTheme.ActOn)
                        .clickable { onDismiss() }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Text("Selesai", color = EdgeTheme.ActOnInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HotkeyRecorderRow(
    hotkey: EdgeDropHotkey,
    recording: Boolean,
    focusRequester: FocusRequester,
    onToggleRecord: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (!recording || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = event.awtEventOrNull?.keyCode ?: return@onPreviewKeyEvent false
                if (code == AwtKeyEvent.VK_ESCAPE) {
                    onCancel()
                    return@onPreviewKeyEvent true
                }
                if (code in setOf(AwtKeyEvent.VK_CONTROL, AwtKeyEvent.VK_ALT, AwtKeyEvent.VK_SHIFT, AwtKeyEvent.VK_META)) {
                    return@onPreviewKeyEvent true
                }
                if (event.isAltPressed || event.isCtrlPressed || event.isShiftPressed || code in AwtKeyEvent.VK_F1..AwtKeyEvent.VK_F12) {
                    EdgeDropManager.updateSettings {
                        it.copy(
                            hotkey = EdgeDropHotkey(
                                keyCode = code,
                                ctrl = event.isCtrlPressed,
                                alt = event.isAltPressed,
                                shift = event.isShiftPressed,
                            ),
                        )
                    }
                    onCancel()
                    return@onPreviewKeyEvent true
                }
                false
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Keyboard, null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("Shortcut Global Buka/Tutup", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            Text(
                if (recording) "Tekan kombinasi tombol sekarang…" else "Aktif: ${hotkey.formatLabel()}",
                color = if (recording) Color.White else EdgeTheme.TextTertiary,
                fontSize = 11.sp,
            )
        }
        Box(
            Modifier
                .clip(CircleShape)
                .background(if (recording) EdgeTheme.ActOn else Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onToggleRecord)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                if (recording) "Merekam…" else "Ubah",
                color = if (recording) EdgeTheme.ActOnInk else Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
