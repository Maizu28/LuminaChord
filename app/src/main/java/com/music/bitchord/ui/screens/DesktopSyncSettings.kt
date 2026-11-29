package com.music.bitchord.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.bitchord.R
import com.music.bitchord.sync.DesktopSyncManager
import com.music.bitchord.sync.DesktopSyncStatus
import com.music.bitchord.ui.components.PillTextField
import com.music.bitchord.ui.icons.SfIcons

/**
 * Settings entry row for LuminaChord for Desktop: placed directly below
 * LuminaChord for Wear OS.
 */
@Composable
internal fun DesktopSyncSettingsRow(onClick: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DesktopSyncManager.init(context) }
    val status by DesktopSyncManager.status.collectAsStateWithLifecycle()
    val syncEnabled by DesktopSyncManager.syncEnabled.collectAsStateWithLifecycle()

    SettingsRow(
        icon = SfIcons.Desktop,
        title = stringResource(R.string.desktop_sync_section),
        value = when {
            !syncEnabled -> "Nonaktif"
            status is DesktopSyncStatus.Connected -> stringResource(R.string.desktop_sync_status_connected)
            status is DesktopSyncStatus.Searching -> stringResource(R.string.desktop_sync_status_searching)
            status is DesktopSyncStatus.Connecting -> stringResource(R.string.desktop_sync_status_searching)
            else -> stringResource(R.string.desktop_sync_status_disconnected)
        },
        onClick = onClick,
    )
}

/**
 * Settings -> LuminaChord for Desktop: page for pairing, audio output switching, library sync,
 * and local music merge with Windows desktop.
 */
@Composable
fun DesktopSyncScreen(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DesktopSyncManager.init(context) }

    val status by DesktopSyncManager.status.collectAsStateWithLifecycle()
    val hostIp by DesktopSyncManager.hostIp.collectAsStateWithLifecycle()
    val port by DesktopSyncManager.port.collectAsStateWithLifecycle()
    val pairingCode by DesktopSyncManager.pairingCode.collectAsStateWithLifecycle()
    val autoDiscover by DesktopSyncManager.autoDiscover.collectAsStateWithLifecycle()
    val syncPlaylists by DesktopSyncManager.syncPlaylists.collectAsStateWithLifecycle()
    val syncFavorites by DesktopSyncManager.syncFavorites.collectAsStateWithLifecycle()
    val syncHistory by DesktopSyncManager.syncHistory.collectAsStateWithLifecycle()
    val shareNowPlaying by DesktopSyncManager.shareNowPlaying.collectAsStateWithLifecycle()
    val isSyncing by DesktopSyncManager.isSyncing.collectAsStateWithLifecycle()
    val transferProgress by DesktopSyncManager.transferProgress.collectAsStateWithLifecycle()
    val lastSyncedTime by DesktopSyncManager.lastSyncedTime.collectAsStateWithLifecycle()
    val syncMessage by DesktopSyncManager.syncMessage.collectAsStateWithLifecycle()

    var inputIp by rememberSaveable { mutableStateOf(hostIp) }
    var inputPort by rememberSaveable { mutableStateOf(port.toString()) }
    var inputCode by rememberSaveable { mutableStateOf(pairingCode) }
    var showScanner by remember { mutableStateOf(false) }

    LaunchedEffect(hostIp) { if (hostIp.isNotBlank()) inputIp = hostIp }
    LaunchedEffect(port) { inputPort = port.toString() }
    LaunchedEffect(pairingCode) { if (pairingCode.isNotBlank()) inputCode = pairingCode }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) {
            showScanner = true
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) {
            DesktopSyncManager.mergeLocalMusicWithDesktop(context, twoWay = true)
        }
    }

    val playlistAllFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        com.music.bitchord.data.spotify.LocalPlaylistStore.refreshFromStorage(context)
        com.music.bitchord.data.OfflinePlaylists.refreshFromStorage(context)
        DesktopSyncManager.syncNow(context)
    }

    val playlistWritePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        com.music.bitchord.data.spotify.LocalPlaylistStore.refreshFromStorage(context)
        com.music.bitchord.data.OfflinePlaylists.refreshFromStorage(context)
        DesktopSyncManager.syncNow(context)
    }

    fun startPlaylistAwareSync() {
        if (syncPlaylists && !com.music.bitchord.data.PlaylistStorage.hasWriteAccess(context)) {
            if (com.music.bitchord.data.PlaylistStorage.needsAllFilesPermission() &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            ) {
                val intent = android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:${context.packageName}"),
                )
                val launched = runCatching { playlistAllFilesLauncher.launch(intent) }.isSuccess
                if (!launched) {
                    runCatching {
                        playlistAllFilesLauncher.launch(
                            android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                        )
                    }.onFailure { DesktopSyncManager.syncNow(context) }
                }
            } else {
                playlistWritePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            return
        }
        DesktopSyncManager.syncNow(context)
    }

    fun startLocalMusicMerge() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
            DesktopSyncManager.mergeLocalMusicWithDesktop(context, twoWay = true)
        } else {
            audioPermissionLauncher.launch(perm)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
    ) {
        SettingsPageTitle(stringResource(R.string.desktop_sync_page_title))

        // Connection Group
        SettingsGroup(header = stringResource(R.string.desktop_sync_connection_group)) {
            when (val s = status) {
                is DesktopSyncStatus.Connected -> {
                    SettingsRow(
                        icon = SfIcons.Desktop,
                        title = s.deviceName,
                        subtitle = "${s.host}:${s.port} · " + stringResource(R.string.desktop_sync_status_connected),
                        trailing = {
                            ActionPill(
                                text = stringResource(R.string.desktop_sync_disconnect),
                                onClick = { DesktopSyncManager.disconnect() },
                            )
                        },
                    )
                }
                is DesktopSyncStatus.Connecting -> {
                    SettingsRow(
                        icon = SfIcons.Desktop,
                        title = stringResource(R.string.desktop_sync_section),
                        subtitle = "Menghubungkan ke desktop...",
                        trailing = {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        },
                    )
                }
                is DesktopSyncStatus.Searching -> {
                    SettingsRow(
                        icon = SfIcons.Desktop,
                        title = stringResource(R.string.desktop_sync_section),
                        subtitle = stringResource(R.string.desktop_sync_status_searching),
                        trailing = {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        },
                    )
                }
                DesktopSyncStatus.Disconnected -> {
                    SettingsRow(
                        icon = SfIcons.Desktop,
                        title = stringResource(R.string.desktop_sync_section),
                        subtitle = stringResource(R.string.desktop_sync_subtitle),
                        trailing = {
                            ActionPill(
                                text = stringResource(R.string.desktop_sync_connect),
                                onClick = {
                                    val p = inputPort.toIntOrNull() ?: 8688
                                    DesktopSyncManager.connect(inputIp, p, inputCode)
                                },
                            )
                        },
                    )
                }
            }

            RowDivider()

            val syncEnabled by DesktopSyncManager.syncEnabled.collectAsStateWithLifecycle()

            SettingsSubRow(
                title = "Aktifkan LuminaChord Sync",
                subtitle = "Pairing & sinkronisasi otomatis dengan LuminaChord Desktop",
                checked = syncEnabled,
                onCheckedChange = { enabled ->
                    DesktopSyncManager.setSyncEnabled(enabled)
                },
            )

            RowDivider()

            SettingsSubRow(
                title = "Pairing Otomatis via Wi-Fi",
                subtitle = "Terhubung otomatis saat berada di jaringan Wi-Fi yang sama",
                checked = autoDiscover,
                enabled = syncEnabled,
                onCheckedChange = { enabled ->
                    DesktopSyncManager.setAutoDiscover(enabled)
                    if (enabled && syncEnabled && status is DesktopSyncStatus.Disconnected) {
                        DesktopSyncManager.autoDiscover()
                    }
                },
            )

            RowDivider()

            SettingsRow(
                icon = Icons.Rounded.Search,
                title = "Cari PC Otomatis (Wi-Fi)",
                subtitle = "Pindai jaringan Wi-Fi lokal secara otomatis",
                trailing = {
                    ActionPill(
                        text = "Cari PC",
                        onClick = {
                            if (syncEnabled) DesktopSyncManager.autoDiscover()
                        },
                    )
                },
                onClick = {
                    if (syncEnabled) DesktopSyncManager.autoDiscover()
                },
            )

            RowDivider()

            SettingsRow(
                icon = Icons.Rounded.QrCodeScanner,
                title = "Pindai QR Code Desktop (Kamera)",
                subtitle = "Scan QR Code di layar Windows dengan kamera untuk pairing instan",
                trailing = {
                    ActionPill(
                        text = "Scan QR",
                        onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                showScanner = true
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                    )
                },
                onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        showScanner = true
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
            )
        }

        // Audio Output Switcher when Connected (playback, lyrics & queue are controlled in Player)
        if (status is DesktopSyncStatus.Connected) {
            val desktopOutputActive by DesktopSyncManager.desktopOutputActive.collectAsStateWithLifecycle()

            Spacer(Modifier.height(16.dp))
            SettingsGroup(header = "Audio Output Aktif") {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val isDesktop = desktopOutputActive
                        Button(
                            onClick = { DesktopSyncManager.switchOutputToDesktop(handoffIfMobilePlaying = true) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isDesktop) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (isDesktop) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            ),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Computer, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Desktop (PC)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = {
                                if (desktopOutputActive) {
                                    DesktopSyncManager.switchOutputToMobile(handoffFromDesktop = true)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (!isDesktop) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (!isDesktop) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            ),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("HP Android", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (desktopOutputActive) {
                            "Player & Audio Output HP terhubung ke PC Windows — kontrol pemutaran, lirik tersinkron, dan antrean PC langsung dari Player."
                        } else {
                            "Ketuk Desktop (PC) untuk mengontrol musik, melihat lirik tersinkron, dan memindahkan pemutaran antara PC & HP."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Manual Connection Inputs if disconnected
        if (status is DesktopSyncStatus.Disconnected) {
            Spacer(Modifier.height(16.dp))
            SettingsGroup(header = "Koneksi Manual (IP & PIN)") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = stringResource(R.string.desktop_sync_ip_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    PillTextField(
                        value = inputIp,
                        onValueChange = { inputIp = it },
                        placeholder = stringResource(R.string.desktop_sync_ip_hint),
                        container = MaterialTheme.colorScheme.surfaceVariant,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.desktop_sync_port_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            PillTextField(
                                value = inputPort,
                                onValueChange = { inputPort = it.filter(Char::isDigit).take(5) },
                                placeholder = "8688",
                                container = MaterialTheme.colorScheme.surfaceVariant,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.desktop_sync_pairing_code_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            PillTextField(
                                value = inputCode,
                                onValueChange = { inputCode = it.filter(Char::isDigit).take(6) },
                                placeholder = stringResource(R.string.desktop_sync_pairing_code_hint),
                                container = MaterialTheme.colorScheme.surfaceVariant,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    PrimaryButton(
                        text = stringResource(R.string.desktop_sync_connect),
                        enabled = inputIp.isNotBlank(),
                        onClick = {
                            val p = inputPort.toIntOrNull() ?: 8688
                            DesktopSyncManager.connect(inputIp, p, inputCode)
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Sync Options Group
        SettingsGroup(header = stringResource(R.string.desktop_sync_options_header)) {
            SettingsSubRow(
                title = stringResource(R.string.desktop_sync_playlists),
                subtitle = "${stringResource(R.string.desktop_sync_playlists_sub)} · ${com.music.bitchord.data.PlaylistStorage.DEFAULT_PUBLIC_PATH_LABEL}",
                checked = syncPlaylists,
                onCheckedChange = DesktopSyncManager::setSyncPlaylists,
            )
            RowDivider()
            SettingsSubRow(
                title = stringResource(R.string.desktop_sync_favorites),
                subtitle = stringResource(R.string.desktop_sync_favorites_sub),
                checked = syncFavorites,
                onCheckedChange = DesktopSyncManager::setSyncFavorites,
            )
            RowDivider()
            SettingsSubRow(
                title = stringResource(R.string.desktop_sync_history),
                subtitle = stringResource(R.string.desktop_sync_history_sub),
                checked = syncHistory,
                onCheckedChange = DesktopSyncManager::setSyncHistory,
            )
            RowDivider()
            SettingsSubRow(
                title = stringResource(R.string.desktop_sync_now_playing),
                subtitle = stringResource(R.string.desktop_sync_now_playing_sub),
                checked = shareNowPlaying,
                onCheckedChange = DesktopSyncManager::setShareNowPlaying,
            )
        }

        // Local Music Sync & Merge Group
        Spacer(Modifier.height(16.dp))
        SettingsGroup(header = "Sinkronisasi Musik Lokal (Local Music)") {
            val desktopCount by DesktopSyncManager.desktopLocalMusicCount.collectAsStateWithLifecycle()
            SettingsRow(
                icon = Icons.Rounded.LibraryMusic,
                title = "Merge Koleksi Musik Lokal (2 Arah)",
                subtitle = if (desktopCount != null) "$desktopCount lagu di PC Windows · Satukan file audio antara HP & PC"
                else "Gabungkan dan salin file musik lokal antara HP dan PC Windows",
                trailing = {
                    ActionPill(
                        text = if (isSyncing) "..." else "Merge",
                        onClick = { if (!isSyncing) startLocalMusicMerge() },
                    )
                },
                onClick = { if (!isSyncing) startLocalMusicMerge() },
            )
        }

        Spacer(Modifier.height(20.dp))

        // Sync Now Button & Timestamp & Live Diagnostics
        Column(Modifier.padding(horizontal = 20.dp)) {
            val lastSyncedStr = if (lastSyncedTime != null) {
                stringResource(R.string.desktop_sync_last_synced, DesktopSyncManager.formatLastSynced(lastSyncedTime))
            } else {
                stringResource(R.string.desktop_sync_last_synced, stringResource(R.string.desktop_sync_never))
            }

            PrimaryButton(
                text = if (isSyncing) "Menyinkronkan…" else stringResource(R.string.desktop_sync_sync_now),
                enabled = !isSyncing && status is DesktopSyncStatus.Connected,
                onClick = ::startPlaylistAwareSync,
            )

            if (isSyncing) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                )
            }

            if (transferProgress != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = transferProgress.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = lastSyncedStr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )

            if (syncMessage != null) {
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = syncMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (showScanner) {
            DesktopQrCameraScanner(
                onCodeScanned = { qr -> DesktopSyncManager.parseAndConnectFromQr(qr) },
                onDismiss = { showScanner = false },
            )
        }
    }
}

/** The trailing action pill: small filled capsule. */
@Composable
private fun ActionPill(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onPrimary,
        )
    }
}
