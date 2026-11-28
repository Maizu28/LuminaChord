package com.music.bitchord.desktop.edgedrop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FrontHand
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.bitchord.desktop.DesktopExternalLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rich side/bottom Preview Flyout matching C:\coding\Edge-Drop (`PreviewFlyout.tsx` & `previewFlyout.css`):
 * Pure black `#000000` body, 1px subtle inner rim, slim header (`title · detail · time` + circular pills),
 * borderless monospace Color format rows, syntax-aware Code block with line numbers, cleaned URL card,
 * large Image fit + Save to Downloads, and Files list with Reveal in Explorer / Ungroup / Drag.
 */
@Composable
internal fun EdgePreviewFlyoutPanel(
    item: EdgeDropItem,
    onClose: () -> Unit,
    onDragOut: (DragSubRequest) -> Unit,
    onEditNote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val store = EdgeDropManager.store
    val shape = RoundedCornerShape(20.dp)
    val timeFmt = remember { SimpleDateFormat("HH:mm · dd MMM", Locale.getDefault()) }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .clip(shape)
            .border(1.dp, EdgeTheme.Hairline, shape),
        color = EdgeTheme.Black,
        shape = shape,
    ) {
        Column(Modifier.fillMaxSize()) {
            // Slim Edge-Drop Flyout Header (.pf-head)
            val (headTitle, headIcon, headDetail) = remember(item) {
                previewHeaderInfo(item)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(headIcon, null, tint = Color.White.copy(alpha = 0.70f), modifier = Modifier.size(14.dp))
                Text(
                    headTitle,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!headDetail.isNullOrBlank()) {
                    Text(
                        "· $headDetail",
                        color = EdgeTheme.TextTertiary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    "· ${timeFmt.format(Date(item.capturedAtMs))}",
                    color = EdgeTheme.TextTertiary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))

                FlyoutActionPill(
                    icon = Icons.Rounded.Edit,
                    desc = "Catatan",
                    active = !item.note.isNullOrBlank(),
                    onClick = onEditNote,
                )
                FlyoutActionPill(
                    icon = Icons.Rounded.PushPin,
                    desc = "Pin",
                    active = item.pinned,
                    onClick = { store.setPinned(item.id, !item.pinned) },
                )
                FlyoutActionPill(
                    icon = Icons.Rounded.ContentCopy,
                    desc = "Salin",
                    onClick = { EdgeDropManager.copyItem(item) },
                )
                FlyoutActionPill(
                    icon = Icons.Rounded.ContentPaste,
                    desc = "Tempel",
                    onClick = { EdgeDropManager.autoPasteItem(item) },
                )
                Box(Modifier.width(1.dp).height(14.dp).background(EdgeTheme.Divider))
                FlyoutActionPill(
                    icon = Icons.Rounded.Close,
                    desc = "Tutup Preview",
                    onClick = onClose,
                )
            }

            if (!item.note.isNullOrBlank()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(EdgeTheme.CardBg)
                        .edgeCardSpecular(10.dp)
                        .clickable { onEditNote() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        item.note.orEmpty(),
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 12.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Body (.pf-scroll)
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                when (item.kind) {
                    EdgeItemKind.TEXT -> TextFlyoutBody(item)
                    EdgeItemKind.IMAGE, EdgeItemKind.IMAGE_COLLECTION -> ImageFlyoutBody(item, onDragOut)
                    EdgeItemKind.FILES -> FilesFlyoutBody(item, onDragOut)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FlyoutActionPill(
    icon: ImageVector,
    desc: String,
    active: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val circleBg = when {
        active -> EdgeTheme.ActOn
        danger && hovered -> EdgeTheme.DangerBg
        hovered -> EdgeTheme.ActHover
        else -> Color.Transparent
    }
    val ink = when {
        active -> EdgeTheme.ActOnInk
        danger && hovered -> EdgeTheme.Danger
        hovered -> EdgeTheme.TextPrimary
        else -> EdgeTheme.ActInk
    }
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(circleBg)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = ink, modifier = Modifier.size(14.dp))
    }
}

private data class PreviewHeadMeta(
    val title: String,
    val icon: ImageVector,
    val detail: String? = null,
)

private fun previewHeaderInfo(item: EdgeDropItem): PreviewHeadMeta = when (item.kind) {
    EdgeItemKind.TEXT -> when {
        item.isColor -> PreviewHeadMeta("Warna", Icons.Rounded.Palette)
        item.isUrl -> PreviewHeadMeta(
            item.linkService ?: "Tautan",
            Icons.Rounded.Link,
            item.linkSubtitle,
        )
        else -> {
            val code = EdgeDropCodeDetector.detect(item.text)
            if (code.isCode) PreviewHeadMeta(code.displayName, Icons.Rounded.Code)
            else PreviewHeadMeta("Teks", Icons.AutoMirrored.Rounded.InsertDriveFile)
        }
    }
    EdgeItemKind.IMAGE -> {
        val lead = item.images.firstOrNull()
        val dims = if (lead != null && lead.width > 0) "${lead.width}×${lead.height}" else null
        PreviewHeadMeta(lead?.fileName ?: "Gambar", Icons.Rounded.Image, dims)
    }
    EdgeItemKind.IMAGE_COLLECTION -> PreviewHeadMeta(
        "${item.images.size} Gambar",
        Icons.Rounded.Image,
        formatFileSize(item.images.sumOf { it.bytes }),
    )
    EdgeItemKind.FILES -> PreviewHeadMeta(
        if (item.files.size > 1) "${item.files.size} File Stack" else (item.files.firstOrNull()?.name ?: "File"),
        Icons.Rounded.FolderOpen,
        formatFileSize(item.files.sumOf { it.sizeBytes }),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TextFlyoutBody(item: EdgeDropItem) {
    val store = EdgeDropManager.store
    val fullText by produceState(item.text, item.id, item.hasFullPayload) {
        value = if (item.hasFullPayload) withContext(Dispatchers.IO) { store.getFullText(item.id) } else item.text
    }

    // 1. Color Swatch + Borderless Format Rows (.pf-swatch & .pf-formats)
    val colorInfo = remember(fullText) { EdgeDropColorParser.parse(fullText) }
    if (colorInfo != null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val swatchInk = if (colorInfo.isLight) Color.Black else Color.White
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(colorInfo.r, colorInfo.g, colorInfo.b, (colorInfo.a * 255).toInt()))
                    .clickable { EdgeDropManager.copyRawText(colorInfo.hex, "${colorInfo.hex} disalin") },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    colorInfo.hex,
                    color = swatchInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    letterSpacing = 0.6.sp,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                colorInfo.allFormats.forEach { (fmt, valStr) ->
                    var rowHovered by remember(fmt) { mutableStateOf(false) }
                    var done by remember(fmt) { mutableStateOf(false) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (rowHovered) EdgeTheme.CardBg else Color.Transparent)
                            .onPointerEvent(PointerEventType.Enter) { rowHovered = true }
                            .onPointerEvent(PointerEventType.Exit) { rowHovered = false }
                            .clickable {
                                EdgeDropManager.copyRawText(valStr, "$fmt disalin")
                                done = true
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            fmt,
                            color = EdgeTheme.TextTertiary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(34.dp),
                        )
                        Text(
                            valStr,
                            color = if (rowHovered) Color.White else Color.White.copy(alpha = 0.86f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (rowHovered || done) {
                            Icon(
                                if (done) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                null,
                                tint = if (done) EdgeTheme.PairedGreen else Color.White.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
        return
    }

    // 2. Link Card (.pf-link-title, .pf-link-sub, full URL, Actions)
    val urlInfo = remember(fullText, item.isUrl) {
        if (item.isUrl || EdgeDropUrlParser.isUrl(fullText)) EdgeDropUrlParser.parse(fullText) else null
    }
    if (urlInfo != null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(16.dp)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        listOfNotNull(urlInfo.serviceName, urlInfo.subtitle).joinToString(" · ").uppercase(),
                        color = Color.White.copy(alpha = 0.66f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp,
                    )
                }
                Text(
                    item.linkTitle ?: urlInfo.title ?: urlInfo.host,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                )
                Text(
                    urlInfo.cleanUrl,
                    color = EdgeTheme.TextTertiary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { DesktopExternalLinks.open(urlInfo.cleanUrl) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buka Link", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { EdgeDropManager.copyRawText(urlInfo.cleanUrl, "Link bersih disalin") },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = EdgeTheme.CardBg, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Salin Clean URL", fontSize = 12.sp)
                }
            }
            if (urlInfo.isPlayableMusicUrl) {
                Button(
                    onClick = { EdgeDropMusicBridge.callbacks.onOpenExternalMusicLink(urlInfo.cleanUrl) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = EdgeTheme.CardBgHover, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = EdgeTheme.PairedGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Putar di LuminaChord", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        return
    }

    // 3. Code Block / Plain Text
    val code = remember(fullText) { EdgeDropCodeDetector.detect(fullText) }
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val lines = remember(fullText) { fullText.lines() }
    Column(Modifier.fillMaxSize()) {
        if (code.isCode) {
            Column(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0E0E12))
                    .border(1.dp, EdgeTheme.Divider, RoundedCornerShape(16.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.03f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${code.displayName.lowercase()} · ${lines.size} baris",
                        color = EdgeTheme.CodeAccent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Salin kode",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(EdgeTheme.ActionSurface)
                            .clickable { EdgeDropManager.copyRawText(fullText, "Kode disalin") }
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp)
                        .verticalScroll(vScroll)
                        .horizontalScroll(hScroll),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(horizontalAlignment = Alignment.End) {
                            lines.take(500).forEachIndexed { i, _ ->
                                Text(
                                    "${i + 1}",
                                    color = Color.White.copy(alpha = 0.28f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                        Text(
                            fullText.take(60_000),
                            color = Color.White.copy(alpha = 0.94f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(vScroll),
            ) {
                Text(
                    fullText.take(60_000),
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.5.sp,
                    lineHeight = 22.sp,
                )
            }
        }
    }
}

@Composable
private fun ImageFlyoutBody(
    item: EdgeDropItem,
    onDragOut: (DragSubRequest) -> Unit,
) {
    val store = EdgeDropManager.store
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val lead = item.images.firstOrNull()
            val dims = if (lead != null && lead.width > 0) "${lead.width}×${lead.height} · ${formatFileSize(lead.bytes)}" else "${item.images.size} gambar"
            Text(dims, color = EdgeTheme.TextTertiary, fontSize = 11.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(EdgeTheme.CardBg)
                        .clickable { onDragOut(DragSubRequest(item.id)) }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text("Drag Keluar", color = Color.White.copy(alpha = 0.86f), fontSize = 11.5.sp)
                }
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(EdgeTheme.ActOn)
                        .clickable {
                            val saved = store.saveItemImagesToDownloads(item.id)
                            if (saved.isNotEmpty()) EdgeDropManager.showToast("Tersimpan ${saved.size} gambar ke Downloads")
                            else EdgeDropManager.showToast("Gagal menyimpan gambar")
                        }
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Download, null, tint = EdgeTheme.ActOnInk, modifier = Modifier.size(13.dp))
                    Text("Simpan", color = EdgeTheme.ActOnInk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (item.images.size <= 1) {
            val img = item.images.firstOrNull()
            val bitmap by produceState<ImageBitmap?>(null, img?.imageId) {
                value = if (img != null) withContext(Dispatchers.IO) { store.fullImageBitmap(img.imageId, img.ext) } else null
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(EdgeTheme.CardBg)
                    .clickable { onDragOut(DragSubRequest(item.id)) },
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap!!,
                        null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp).clip(RoundedCornerShape(10.dp)),
                    )
                } else {
                    Text("Memuat gambar…", color = EdgeTheme.TextTertiary, fontSize = 12.sp)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItems(item.images, key = { it.imageId }) { img ->
                    val bitmap by produceState<ImageBitmap?>(null, img.imageId) {
                        value = withContext(Dispatchers.IO) { store.thumbnailBitmap(img.imageId, true, img.ext) }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(EdgeTheme.CardBg)
                            .edgeCardSpecular(16.dp)
                            .clickable { EdgeDropManager.autoPasteItem(item, DragSubRequest(item.id, imageId = img.imageId)) },
                    ) {
                        if (bitmap != null) {
                            Image(bitmap!!, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Row(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.72f))
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            FlyoutActionPill(
                                icon = Icons.AutoMirrored.Rounded.CallSplit,
                                desc = "Pisahkan",
                                onClick = { store.splitSubItem(DragSubRequest(item.id, imageId = img.imageId)) },
                            )
                            FlyoutActionPill(
                                icon = Icons.Rounded.ContentCopy,
                                desc = "Drag",
                                onClick = { onDragOut(DragSubRequest(item.id, imageId = img.imageId)) },
                            )
                        }
                        Text(
                            "${img.width}×${img.height}",
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilesFlyoutBody(
    item: EdgeDropItem,
    onDragOut: (DragSubRequest) -> Unit,
) {
    val store = EdgeDropManager.store
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 158.dp),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItems(item.files, key = { it.path }) { f ->
            val vis = remember(f) { resolveFileKindVisual(f) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(EdgeTheme.CardBg)
                    .edgeCardSpecular(16.dp)
                    .clickable { EdgeDropManager.autoPasteItem(item, DragSubRequest(item.id, subPath = f.path)) }
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlyoutActionPill(
                        icon = Icons.Rounded.FolderOpen,
                        desc = "Buka di Explorer",
                        onClick = { revealInExplorer(f.path) },
                    )
                    if (item.files.size > 1) {
                        FlyoutActionPill(
                            icon = Icons.AutoMirrored.Rounded.CallSplit,
                            desc = "Pisahkan dari stack",
                            onClick = { store.splitSubItem(DragSubRequest(item.id, subPath = f.path)) },
                        )
                        FlyoutActionPill(
                            icon = Icons.Rounded.Delete,
                            desc = "Hapus",
                            danger = true,
                            onClick = { store.removeSubItem(DragSubRequest(item.id, subPath = f.path)) },
                        )
                    }
                }
                EdgeFileHeroIcon(visual = vis, size = 66.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        f.name,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${vis.badge} · ${formatFileSize(f.sizeBytes)}",
                        color = EdgeTheme.TextTertiary,
                        fontSize = 10.5.sp,
                    )
                }
            }
        }
    }
}

/** Inline Note editor matching Edge-Drop `.card-menu.is-editing`. */
@Composable
internal fun EdgeNoteEditorOverlay(
    item: EdgeDropItem,
    onDismiss: () -> Unit,
) {
    var draft by remember(item.id) { mutableStateOf(item.note.orEmpty()) }
    DisposableEffect(item.id) {
        EdgeDropManager.acquireKeyboardFocus()
        onDispose { EdgeDropManager.releaseKeyboardFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable { onDismiss() }
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, EdgeTheme.Divider, RoundedCornerShape(18.dp))
                .clickable(enabled = false) {},
            color = EdgeTheme.MenuBg,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Catatan Item", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 66.dp, max = 120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(10.dp),
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 240) draft = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) EdgeDropManager.acquireKeyboardFocus() },
                    )
                    if (draft.isEmpty()) {
                        Text("Tambahkan catatan / kata kunci…", color = EdgeTheme.TextTertiary, fontSize = 12.sp)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Hapus",
                        color = EdgeTheme.Danger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                EdgeDropManager.store.setNote(item.id, null)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Batal",
                            color = EdgeTheme.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onDismiss() }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                        Text(
                            "Simpan",
                            color = EdgeTheme.ActOnInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(EdgeTheme.ActOn)
                                .clickable {
                                    EdgeDropManager.store.setNote(item.id, draft)
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Categorized Emoji Picker matching C:\coding\Edge-Drop (`EmojiPicker.tsx` & `emoji.css`). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun EdgeEmojiPickerView(
    isHorizontal: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val store = EdgeDropManager.store
    val settings by store.settings.collectAsState()
    val recents by store.emojiRecents.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Ekspresi") }

    val catSlots = remember {
        listOf(
            SegmentedSlot("Sering", "Sering", Icons.Rounded.Schedule),
            SegmentedSlot("Ekspresi", "Ekspresi", Icons.Rounded.Mood),
            SegmentedSlot("Gestur", "Gestur", Icons.Rounded.FrontHand),
            SegmentedSlot("Musik", "Musik", Icons.Rounded.MusicNote),
            SegmentedSlot("Alam", "Alam", Icons.Rounded.Park),
            SegmentedSlot("Makanan", "Makanan", Icons.Rounded.Restaurant),
            SegmentedSlot("Aktivitas", "Aktivitas", Icons.Rounded.SportsEsports),
            SegmentedSlot("Simbol", "Simbol", Icons.Rounded.Tag),
        )
    }

    val filtered = remember(query, selectedCategory, recents) {
        val q = query.trim().lowercase()
        when {
            q.isNotEmpty() -> EdgeDropEmojiCatalog.all.filter {
                it.name.lowercase().contains(q) || it.keywords.lowercase().contains(q) || it.unicode.contains(q)
            }
            selectedCategory == "Sering" -> recents.mapNotNull { u ->
                EdgeDropEmojiCatalog.all.firstOrNull { it.unicode == u } ?: EdgeEmojiItem(u, "Emoji", "Sering", "")
            }
            else -> EdgeDropEmojiCatalog.all.filter { it.category == selectedCategory }
        }
    }

    Column(
        modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = if (isHorizontal) 2.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Centered SegmentedControl category bar + skin tones row
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            EdgeSegmentedControl(
                items = catSlots,
                selectedValue = if (query.isBlank()) selectedCategory else null,
                onSelect = {
                    query = ""
                    selectedCategory = it
                },
                slotWidth = 23.dp,
                height = 28.dp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                val skinColors = listOf(
                    Color(0xFFFFCC4D),
                    Color(0xFFF7D7C4),
                    Color(0xFFE0BB95),
                    Color(0xFFBF8F68),
                    Color(0xFF9B643D),
                    Color(0xFF5A4637),
                )
                skinColors.forEachIndexed { idx, clr ->
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(clr)
                            .border(
                                if (settings.skinToneIndex == idx) 1.5.dp else 0.dp,
                                if (settings.skinToneIndex == idx) Color.White else Color.Transparent,
                                CircleShape,
                            )
                            .clickable { EdgeDropManager.updateSettings { it.copy(skinToneIndex = idx) } },
                    )
                }
            }
        }

        // Borderless search pill
        var searchFocused by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(CircleShape)
                .background(if (searchFocused) EdgeTheme.CardBgFocus else EdgeTheme.CardBg)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = EdgeTheme.TextTertiary, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Cari emoji…", color = EdgeTheme.TextTertiary, fontSize = 12.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = Color.White, fontSize = 12.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged {
                            searchFocused = it.isFocused
                            if (it.isFocused) EdgeDropManager.acquireKeyboardFocus() else EdgeDropManager.releaseKeyboardFocus()
                        },
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.30f))
                        .clickable { query = "" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "Hapus", tint = EdgeTheme.CardBg, modifier = Modifier.size(10.dp))
                }
            }
        }

        // Clean 7-col Grid (or dense multi-column in TOP horizontal mode)
        if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (selectedCategory == "Sering") "Belum ada emoji yang dipakai" else "Emoji tidak ditemukan",
                    color = EdgeTheme.TextTertiary,
                    fontSize = 12.5.sp,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = if (isHorizontal) GridCells.Adaptive(minSize = 36.dp) else GridCells.Fixed(7),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                gridItems(filtered, key = { "${it.category}:${it.unicode}:${it.name}" }) { entry ->
                    val glyph = EdgeDropEmojiCatalog.withSkinTone(entry, settings.skinToneIndex)
                    var hovered by remember(entry.unicode) { mutableStateOf(false) }
                    val bg by animateColorAsState(
                        targetValue = if (hovered) Color.White.copy(alpha = 0.14f) else Color.Transparent,
                        animationSpec = tween(120),
                        label = "emojiHover",
                    )
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(bg)
                            .onPointerEvent(PointerEventType.Enter) { hovered = true }
                            .onPointerEvent(PointerEventType.Exit) { hovered = false }
                            .clickable { EdgeDropManager.pasteEmoji(glyph) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(glyph, fontSize = 20.sp)
                    }
                }
            }
        }
    }
}

internal fun revealInExplorer(pathStr: String) {
    val file = File(pathStr)
    if (!file.exists()) return
    runCatching {
        if (System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) {
            ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
        } else if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(if (file.isDirectory) file else file.parentFile)
        }
    }
}

internal fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
