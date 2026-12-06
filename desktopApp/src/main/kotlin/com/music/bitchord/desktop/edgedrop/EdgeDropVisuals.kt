package com.music.bitchord.desktop.edgedrop

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Exact design tokens ported from C:\coding\Edge-Drop (`src/styles/tokens.css`, `panel.css`, `item.css`).
 */
internal object EdgeTheme {
    val Black = Color(0xFF000000)
    val CardBg = Color(0xFF141414)
    val CardBgHover = Color(0xFF1C1C1C)
    val CardBgFocus = Color(0xFF222222)
    val PinnedCardBg = Color(0xFF181818)
    val ViewportBg = Color(0xFF1B1B1B)
    val MenuBg = Color(0xFF1C1C1C)
    val ActionSurface = Color(0xFF262626)
    val ActionSurfaceHover = Color(0xFF333333)
    val Divider = Color(0x14FFFFFF)
    val Hairline = Color(0x0FFFFFFF)
    val StrongEdge = Color(0x1FFFFFFF)

    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xC7FFFFFF) // 0.78
    val TextTertiary = Color(0x7AFFFFFF)  // 0.48
    val TextQuaternary = Color(0x59FFFFFF) // 0.35

    val ActInk = Color(0xC7FFFFFF)
    val ActHover = Color(0x1FFFFFFF)
    val ActOn = Color(0xFFFFFFFF)
    val ActOnInk = Color(0xFF000000)
    val Danger = Color(0xFFFF6B6B)
    val DangerBg = Color(0x29FF6B6B)

    val BlueGlow = Color(0xFF0A84FF)
    val CodeAccent = Color(0xFF38BDF8)
    val ImageBadgeCyan = Color(0xFF06B6D4)
    val PairedGreen = Color(0xFF4ADE80)
}

internal val EDGE_BLADE_WIDTH = 286.dp
internal val EDGE_FLYOUT_WIDTH = 440.dp
internal val EDGE_FLYOUT_GAP = 12.dp
internal val EDGE_FLARE_SIZE = 30.dp
internal val EDGE_TOP_DOCK_HEIGHT = 210.dp

internal fun computeEffectiveTopDockHeightDp(
    activeTab: EdgeDrawerTab,
    inBladeSettings: Boolean,
    lyricTextScalePercent: Int,
    maxWorkAreaHeightDp: Float,
): Float = EDGE_TOP_DOCK_HEIGHT.value.coerceAtMost(maxWorkAreaHeightDp.coerceAtLeast(EDGE_TOP_DOCK_HEIGHT.value))

internal data class SpecularHighlightGeometry(
    val clampedCursor: Offset,
    val topFocusX: Float,
    val topRimAlpha: Float,
    val hoverRadius: Float,
)

internal fun computeSpecularHighlightGeometry(
    width: Float,
    height: Float,
    cursor: Offset?,
    hoverAlpha: Float,
): SpecularHighlightGeometry {
    val safeW = width.coerceAtLeast(1f)
    val safeH = height.coerceAtLeast(1f)
    val t = hoverAlpha.coerceIn(0f, 1f)
    val cx = (cursor?.x ?: (safeW * 0.5f)).coerceIn(0f, safeW)
    val cy = (cursor?.y ?: (safeH * 0.5f)).coerceIn(0f, safeH)
    val topFocusX = (safeW * 0.5f) + (cx - safeW * 0.5f) * t
    val topProximity = 1f - (cy / safeH) * 0.40f
    val topRimAlpha = (0.22f + 0.18f * t * topProximity).coerceIn(0f, 0.45f)
    val hoverRadius = (maxOf(safeW, safeH) * 0.56f).coerceAtLeast(64f)
    return SpecularHighlightGeometry(
        clampedCursor = Offset(cx, cy),
        topFocusX = topFocusX,
        topRimAlpha = topRimAlpha,
        hoverRadius = hoverRadius,
    )
}

/**
 * Draws Edge-Drop's subtle specular glass reflection (`.item::before` rim + hover directional glow):
 * rests cleanly centered along the top edge, and smoothly tracks the mouse cursor across the card
 * surface and perimeter rim when hovered.
 */
internal fun Modifier.edgeCardSpecular(cornerRadius: Dp = 18.dp): Modifier = composed {
    var pointerPos by remember { mutableStateOf<Offset?>(null) }
    var hovered by remember { mutableStateOf(false) }
    val hoverAlpha by animateFloatAsState(
        targetValue = if (hovered) 1f else 0f,
        animationSpec = tween(durationMillis = if (hovered) 110 else 240),
        label = "edgeCardSpecularHover",
    )

    this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pos = event.changes.firstOrNull()?.position
                    when (event.type) {
                        PointerEventType.Enter -> {
                            hovered = true
                            if (pos != null) pointerPos = pos
                        }
                        PointerEventType.Move -> {
                            hovered = true
                            if (pos != null) pointerPos = pos
                        }
                        PointerEventType.Exit -> {
                            hovered = false
                        }
                    }
                }
            }
        }
        .drawWithContent {
            drawContent()
            val r = cornerRadius.toPx()
            val geom = computeSpecularHighlightGeometry(
                width = size.width,
                height = size.height,
                cursor = pointerPos,
                hoverAlpha = hoverAlpha,
            )

            // Subtle cursor-following frosted glass surface sheen on hover
            if (hoverAlpha > 0.005f) {
                val surfaceBrush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.068f * hoverAlpha),
                        Color.White.copy(alpha = 0.022f * hoverAlpha),
                        Color.Transparent,
                    ),
                    center = geom.clampedCursor,
                    radius = geom.hoverRadius,
                )
                drawRoundRect(
                    brush = surfaceBrush,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(r, r),
                )

                // Directional perimeter rim highlight illuminated nearest the hovered mouse cursor
                val rimStrokePx = 1.4f
                val halfStroke = rimStrokePx * 0.5f
                val rimBrush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to Color.White.copy(alpha = 0.44f * hoverAlpha),
                        0.45f to Color.White.copy(alpha = 0.14f * hoverAlpha),
                        1f to Color.Transparent,
                    ),
                    center = geom.clampedCursor,
                    radius = geom.hoverRadius * 0.92f,
                )
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = Offset(halfStroke, halfStroke),
                    size = Size(
                        (size.width - rimStrokePx).coerceAtLeast(0f),
                        (size.height - rimStrokePx).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius((r - halfStroke).coerceAtLeast(0f), (r - halfStroke).coerceAtLeast(0f)),
                    style = Stroke(width = rimStrokePx),
                )
            }

            // Signature top edge specular line (centered at rest, smoothly follows pointer X on hover)
            val topBrush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = geom.topRimAlpha),
                    Color.White.copy(alpha = 0.08f + 0.05f * hoverAlpha),
                    Color.Transparent,
                ),
                center = Offset(geom.topFocusX, 0.5f),
                radius = (size.width * 0.42f).coerceAtLeast(16f),
            )
            drawLine(
                brush = topBrush,
                start = Offset(r * 0.45f, 0.5f),
                end = Offset((size.width - r * 0.45f).coerceAtLeast(r * 0.5f), 0.5f),
                strokeWidth = 1f,
            )

            val bottomBrush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0f to Color.Transparent,
                    0.2f to Color.White.copy(alpha = 0.035f),
                    0.8f to Color.White.copy(alpha = 0.035f),
                    1f to Color.Transparent,
                ),
            )
            drawLine(
                brush = bottomBrush,
                start = Offset(0f, size.height - 0.5f),
                end = Offset(size.width, size.height - 0.5f),
                strokeWidth = 1f,
            )
        }
}

internal enum class FlareCorner {
    LEFT_TOP,
    LEFT_BOTTOM,
    RIGHT_TOP,
    RIGHT_BOTTOM,
    TOP_LEFT,
    TOP_RIGHT,
}

/**
 * Draws the exact concave quarter-circle reverse curve connecting the black blade to the monitor edge.
 */
@Composable
internal fun EdgeReverseCurveFlare(
    corner: FlareCorner,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(width = if (corner == FlareCorner.TOP_LEFT || corner == FlareCorner.TOP_RIGHT) 32.dp else 30.dp, height = 30.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            when (corner) {
                FlareCorner.LEFT_TOP -> {
                    // Matches: M 0 0 L 0 30 L 30 30 A 30 30 0 0 1 0 0 Z
                    moveTo(0f, 0f)
                    lineTo(0f, h)
                    lineTo(w, h)
                    arcTo(
                        rect = Rect(0f, -h, w * 2f, h),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                FlareCorner.LEFT_BOTTOM -> {
                    // Matches: M 0 30 L 0 0 L 30 0 A 30 30 0 0 0 0 30 Z
                    moveTo(0f, h)
                    lineTo(0f, 0f)
                    lineTo(w, 0f)
                    arcTo(
                        rect = Rect(0f, 0f, w * 2f, h * 2f),
                        startAngleDegrees = 270f,
                        sweepAngleDegrees = -90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                FlareCorner.RIGHT_TOP -> {
                    // Matches: M 30 0 L 30 30 L 0 30 A 30 30 0 0 0 30 0 Z
                    moveTo(w, 0f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    arcTo(
                        rect = Rect(-w, -h, w, h),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = -90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                FlareCorner.RIGHT_BOTTOM -> {
                    // Matches: M 30 30 L 30 0 L 0 0 A 30 30 0 0 1 30 30 Z
                    moveTo(w, h)
                    lineTo(w, 0f)
                    lineTo(0f, 0f)
                    arcTo(
                        rect = Rect(-w, 0f, w, h * 2f),
                        startAngleDegrees = 270f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    close()
                }
                FlareCorner.TOP_LEFT -> {
                    // Matches: M 0 0 C 13.43 0 30 16.57 30 30 L 32 30 L 32 0 Z
                    val sx = w / 32f
                    val sy = h / 30f
                    moveTo(0f, 0f)
                    cubicTo(13.43f * sx, 0f, 30f * sx, 16.57f * sy, 30f * sx, 30f * sy)
                    lineTo(w, h)
                    lineTo(w, 0f)
                    close()
                }
                FlareCorner.TOP_RIGHT -> {
                    // Matches: M 2 30 C 2 16.57 18.57 0 32 0 L 0 0 L 0 30 Z
                    val sx = w / 32f
                    val sy = h / 30f
                    moveTo(2f * sx, 30f * sy)
                    cubicTo(2f * sx, 16.57f * sy, 18.57f * sx, 0f, w, 0f)
                    lineTo(0f, 0f)
                    lineTo(0f, h)
                    close()
                }
            }
        }
        drawPath(path, color = EdgeTheme.Black)
    }
}

internal data class SegmentedSlot<T>(
    val value: T,
    val label: String,
    val icon: ImageVector,
    val badgeColor: Color? = null,
)

/**
 * Exact Compose port of `SegmentedControl.tsx` + `SegmentedControl.css`:
 * borderless `#141414` pill track, 26.dp square slots, 30.dp height, and a sliding `#FFFFFF` pill thumb
 * that switches the covered icon ink to `#000000`.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun <T> EdgeSegmentedControl(
    items: List<SegmentedSlot<T>>,
    selectedValue: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    slotWidth: Dp = 26.dp,
    height: Dp = 30.dp,
) {
    val selectedIdx = items.indexOfFirst { it.value == selectedValue }
    val thumbHidden = selectedIdx < 0
    var lastIdx by remember { mutableStateOf(0) }
    if (selectedIdx >= 0) lastIdx = selectedIdx
    val targetIdx = if (selectedIdx >= 0) selectedIdx else lastIdx

    val pad = 2.dp
    val thumbX by animateDpAsState(
        targetValue = slotWidth * targetIdx,
        animationSpec = spring(stiffness = 650f, dampingRatio = 0.86f),
        label = "segThumbX",
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (thumbHidden) 0f else 1f,
        animationSpec = tween(160),
        label = "segThumbAlpha",
    )

    Box(
        modifier = modifier
            .height(height)
            .width(slotWidth * items.size + pad * 2)
            .clip(CircleShape)
            .background(EdgeTheme.CardBg)
            .padding(pad),
    ) {
        // White sliding pill thumb
        if (thumbAlpha > 0.01f) {
            Box(
                Modifier
                    .offset(x = thumbX)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = thumbAlpha }
                    .clip(CircleShape)
                    .background(EdgeTheme.ActOn),
            )
        }

        // Fixed slots
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { idx, slot ->
                val isSelected = idx == selectedIdx
                var hovered by remember(slot.value) { mutableStateOf(false) }
                val ink = when {
                    isSelected -> EdgeTheme.ActOnInk
                    hovered -> EdgeTheme.TextPrimary
                    else -> Color.White.copy(alpha = 0.72f)
                }
                Box(
                    Modifier
                        .width(slotWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .onPointerEvent(PointerEventType.Enter) { hovered = true }
                        .onPointerEvent(PointerEventType.Exit) { hovered = false }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(slot.value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = slot.icon,
                        contentDescription = slot.label,
                        tint = ink,
                        modifier = Modifier.size(14.dp),
                    )
                    if (slot.badgeColor != null && !isSelected) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 3.dp)
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(slot.badgeColor),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Circular toggle pill sitting next to `EdgeSegmentedControl` in the header (Emoji / Musik),
 * matching `.emoji-mode-btn` in `SegmentedControl.css`.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun EdgeHeaderCircleToggle(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg = if (active) EdgeTheme.ActOn else EdgeTheme.CardBg
    val ink = when {
        active -> EdgeTheme.ActOnInk
        hovered -> EdgeTheme.TextPrimary
        else -> Color.White.copy(alpha = 0.72f)
    }
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bg)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = ink, modifier = Modifier.size(14.dp))
        if (badgeColor != null && !active) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
        }
    }
}

/**
 * Draws Edge-Drop's solid curved folder flap silhouette behind the card's bottom label zone
 * (Exact cubic silhouette from `ClipboardItem.tsx`: `M 0,74 L 0,6 Q 0,0 6,0 L 64,0 C 74,0 80,6 85,12 C 90,18 96,24 106,24 L 234,24 Q 240,24 240,30 L 240,74 Z`).
 */
@Composable
internal fun EdgeFolderFlapSurface(
    hovered: Boolean,
    pinned: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val fillColor = when {
        hovered -> EdgeTheme.CardBgHover
        pinned -> EdgeTheme.PinnedCardBg
        else -> EdgeTheme.CardBg
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sx = w / 240f
        val sy = h / 74f
        val path = Path().apply {
            moveTo(0f, h)
            lineTo(0f, 6f * sy)
            quadraticTo(0f, 0f, 6f * sx, 0f)
            lineTo(64f * sx, 0f)
            cubicTo(74f * sx, 0f, 80f * sx, 6f * sy, 85f * sx, 12f * sy)
            cubicTo(90f * sx, 18f * sy, 96f * sx, 24f * sy, 106f * sx, 24f * sy)
            lineTo(234f * sx, 24f * sy)
            quadraticTo(240f * sx, 24f * sy, 240f * sx, 30f * sy)
            lineTo(240f * sx, h)
            close()
        }
        drawPath(path, color = fillColor)
    }
}

internal data class EdgeFileKindVisual(
    val badge: String,
    val color: Color,
    val accentBg: Color,
)

internal fun resolveFileKindVisual(file: EdgeFileEntry?): EdgeFileKindVisual {
    if (file == null) return EdgeFileKindVisual("file", Color(0xFFE2E8F0), Color(0xFF475569))
    if (file.isDirectory) return EdgeFileKindVisual("folder", Color(0xFFF59E0B), Color(0xFFD97706))
    return when (file.ext.lowercase()) {
        "pdf" -> EdgeFileKindVisual("pdf", Color(0xFFEF4444), Color(0xFFDC2626))
        "doc", "docx", "rtf", "odt" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF3B82F6), Color(0xFF2563EB))
        "xls", "xlsx", "csv", "ods" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF10B981), Color(0xFF059669))
        "ppt", "pptx", "key" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFFF97316), Color(0xFFEA580C))
        "zip", "rar", "7z", "tar", "gz" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFFA855F7), Color(0xFF9333EA))
        "mp3", "wav", "flac", "aac", "ogg", "m4a", "opus" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFFEC4899), Color(0xFFDB2777))
        "mp4", "mkv", "mov", "avi", "webm" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF8B5CF6), Color(0xFF7C3AED))
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF06B6D4), Color(0xFF0891B2))
        "kt", "java", "ts", "tsx", "js", "jsx", "py", "rs", "go", "cpp", "c", "h", "json", "yaml", "yml", "xml", "html", "css", "sh", "ps1", "sql" ->
            EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF38BDF8), Color(0xFF0284C7))
        "exe", "msi", "apk", "bat" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF6366F1), Color(0xFF4F46E5))
        "txt", "md", "log" -> EdgeFileKindVisual(file.ext.lowercase(), Color(0xFF94A3B8), Color(0xFF64748B))
        else -> EdgeFileKindVisual(file.ext.lowercase().ifBlank { "file" }, Color(0xFFE2E8F0), Color(0xFF64748B))
    }
}

/**
 * Custom frosted-glass 3D folder hero icon rendered cleanly via Canvas (with animated opening papers on hover),
 * matching `CustomFileIcon.tsx` (`opening` papers + tilted glass front pocket + colored badge pill).
 */
@Composable
internal fun EdgeFileHeroIcon(
    visual: EdgeFileKindVisual,
    hovered: Boolean = false,
    dimmedAlpha: Float = 1f,
    size: Dp = 92.dp,
    modifier: Modifier = Modifier,
) {
    val lift by animateFloatAsState(
        targetValue = if (hovered) 1f else 0f,
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.78f),
        label = "folderHover",
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { alpha = dimmedAlpha },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f

            // 1. Folder back shell
            val backPath = Path().apply {
                val topY = h * 0.20f
                val botY = h * 0.86f
                val left = w * 0.10f
                val right = w * 0.90f
                val cr = w * 0.08f
                moveTo(left + cr, topY)
                lineTo(w * 0.42f, topY)
                quadraticTo(w * 0.47f, topY, w * 0.51f, topY + h * 0.06f)
                lineTo(right - cr, topY + h * 0.06f)
                quadraticTo(right, topY + h * 0.06f, right, topY + h * 0.06f + cr)
                lineTo(right, botY - cr)
                quadraticTo(right, botY, right - cr, botY)
                lineTo(left + cr, botY)
                quadraticTo(left, botY, left, botY - cr)
                lineTo(left, topY + cr)
                quadraticTo(left, topY, left + cr, topY)
                close()
            }
            drawPath(
                backPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        visual.color.copy(alpha = 0.70f),
                        visual.accentBg.copy(alpha = 0.88f),
                    ),
                ),
            )

            // 2. Three peeking glass/white document papers rising & fanning out on hover
            val paperW = w * 0.54f
            val paperH = h * 0.40f
            val paperTopBase = h * 0.25f
            val fanDx = w * 0.06f * lift
            val riseDy = h * 0.07f * lift

            // Left paper
            drawRoundRect(
                color = Color.White.copy(alpha = 0.65f),
                topLeft = Offset(cx - paperW / 2f - fanDx, paperTopBase - riseDy * 0.65f),
                size = Size(paperW, paperH),
                cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            )
            // Center paper
            drawRoundRect(
                color = Color.White.copy(alpha = 0.90f),
                topLeft = Offset(cx - paperW / 2f, paperTopBase - h * 0.03f - riseDy),
                size = Size(paperW, paperH),
                cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            )

            // 3. Front frosted glass pocket (tips forward slightly on hover)
            val pocketTop = h * (0.37f + 0.04f * lift)
            val pocketPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = w * 0.08f,
                        top = pocketTop,
                        right = w * 0.92f,
                        bottom = h * 0.87f,
                        cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
                    ),
                )
            }
            drawPath(
                pocketPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.28f),
                        visual.color.copy(alpha = 0.42f),
                        visual.accentBg.copy(alpha = 0.72f),
                    ),
                ),
            )
            drawPath(
                pocketPath,
                color = Color.White.copy(alpha = 0.22f),
                style = Stroke(width = 1.2f),
            )
        }

        // Centered extension label on the front pocket (not on pure directories)
        if (visual.badge != "folder") {
            Box(
                Modifier
                    .padding(top = size * 0.26f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = visual.badge.uppercase().take(5),
                    color = Color.White,
                    fontSize = (size.value * 0.115f).coerceIn(8f, 12f).sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                )
            }
        }
    }
}

/**
 * Dashed white outline matching `DashedOutline.tsx` (2px stroke, 8px dash, 10px gap, round cap).
 */
@Composable
internal fun EdgeDashedOutline(
    color: Color,
    cornerRadius: Dp = 16.dp,
    strokeWidth: Dp = 2.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.fillMaxSize()) {
        val sw = strokeWidth.toPx()
        val half = sw / 2f
        val r = cornerRadius.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(half, half),
            size = Size((size.width - sw).coerceAtLeast(0f), (size.height - sw).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(
                width = sw,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f),
            ),
        )
    }
}

/**
 * Textured dark viewport glow inside image/file folder cards (`.image-folder-viewport.is-textured`).
 */
@Composable
internal fun EdgeTexturedViewport(
    hovered: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val bg = if (hovered) EdgeTheme.CardBgFocus else EdgeTheme.ViewportBg
    Box(
        modifier = modifier
            .background(bg)
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.045f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.40f),
                        radius = (size.width * 0.65f).coerceAtLeast(24f),
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Signature Edge-Drop Copy Liquid Curve Tab (`CopyIndicatorCurve.tsx`) protruding from the edge bar
 * with a clean white tick when clipboard capture fires.
 */
@Composable
internal fun EdgeCopyLiquidTab(
    edge: StickEdge,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    if (progress <= 0.01f) return
    val p = progress.coerceIn(0f, 1f)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path()
        when (edge) {
            StickEdge.LEFT -> {
                val reach = w * p
                path.moveTo(0f, 0f)
                path.cubicTo(0f, h * 0.24f, reach, h * 0.16f, reach, h * 0.5f)
                path.cubicTo(reach, h * 0.84f, 0f, h * 0.76f, 0f, h)
                path.close()
                drawPath(path, EdgeTheme.Black)
                if (p > 0.45f) {
                    val tickAlpha = ((p - 0.45f) / 0.55f).coerceIn(0f, 1f)
                    val cx = reach * 0.55f
                    val cy = h * 0.5f
                    val tick = Path().apply {
                        moveTo(cx - 5.5f, cy + 0.5f)
                        lineTo(cx - 1.5f, cy + 4.5f)
                        lineTo(cx + 6f, cy - 4.5f)
                    }
                    drawPath(
                        tick,
                        color = Color.White.copy(alpha = tickAlpha),
                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            StickEdge.RIGHT -> {
                val reach = w * p
                path.moveTo(w, 0f)
                path.cubicTo(w, h * 0.24f, w - reach, h * 0.16f, w - reach, h * 0.5f)
                path.cubicTo(w - reach, h * 0.84f, w, h * 0.76f, w, h)
                path.close()
                drawPath(path, EdgeTheme.Black)
                if (p > 0.45f) {
                    val tickAlpha = ((p - 0.45f) / 0.55f).coerceIn(0f, 1f)
                    val cx = w - reach * 0.55f
                    val cy = h * 0.5f
                    val tick = Path().apply {
                        moveTo(cx - 5.5f, cy + 0.5f)
                        lineTo(cx - 1.5f, cy + 4.5f)
                        lineTo(cx + 6f, cy - 4.5f)
                    }
                    drawPath(
                        tick,
                        color = Color.White.copy(alpha = tickAlpha),
                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            StickEdge.TOP -> {
                val reach = h * p
                path.moveTo(0f, 0f)
                path.cubicTo(w * 0.24f, 0f, w * 0.16f, reach, w * 0.5f, reach)
                path.cubicTo(w * 0.84f, reach, w * 0.76f, 0f, w, 0f)
                path.close()
                drawPath(path, EdgeTheme.Black)
                if (p > 0.45f) {
                    val tickAlpha = ((p - 0.45f) / 0.55f).coerceIn(0f, 1f)
                    val cx = w * 0.5f
                    val cy = reach * 0.55f
                    val tick = Path().apply {
                        moveTo(cx - 5.5f, cy + 0.5f)
                        lineTo(cx - 1.5f, cy + 4.5f)
                        lineTo(cx + 6f, cy - 4.5f)
                    }
                    drawPath(
                        tick,
                        color = Color.White.copy(alpha = tickAlpha),
                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
        }
    }
}
