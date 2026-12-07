package com.music.bitchord.desktop.edgedrop

import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---------------------------------------------------------------------------
// 1. 3-Pillar Seam-Aware Edge Probe (ported from Edge-Drop stickProbe.ts)
// ---------------------------------------------------------------------------

data class EdgeWorkArea(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val scaleX: Double = 1.0,
    val isPrimary: Boolean = true,
)

data class SeamTrackerState(
    val lastX: Int? = null,
    val lastY: Int? = null,
    val lastDist: Int? = null,
    val lastTimeMs: Long? = null,
    val crossPending: Boolean = false,
    val restStreak: Int = 0,
)

data class SeamProbeVerdict(
    val clientX: Int,
    val clientY: Int,
    val distFromEdge: Int,
    val armedInEdge: Boolean,
    val garbage: Boolean,
    val nextState: SeamTrackerState,
)

object EdgeDropStickProbe {
    const val FAST_POLL_PROXIMITY_PX = 450
    const val REST_FRAMES_REQUIRED = 3
    const val MAX_INTENT_SPEED_PX_PER_MS = 1.5
    const val BOUNDS_TOLERANCE_PX = 8

    fun probe(
        cursorX: Int,
        cursorY: Int,
        workArea: EdgeWorkArea,
        edge: StickEdge,
        hotZoneWidthPx: Int,
        nowMs: Long,
        state: SeamTrackerState,
    ): SeamProbeVerdict {
        val clientX = cursorX - workArea.x
        val clientY = cursorY - workArea.y
        val garbage = clientX < -5000 || clientX > 15000 || clientY < -5000 || clientY > 15000
        if (garbage) {
            return SeamProbeVerdict(
                clientX = clientX,
                clientY = clientY,
                distFromEdge = Int.MAX_VALUE,
                armedInEdge = false,
                garbage = true,
                nextState = state,
            )
        }

        val dist = when (edge) {
            StickEdge.LEFT -> clientX
            StickEdge.RIGHT -> workArea.width - clientX
            StickEdge.TOP -> clientY
        }

        var speedPxPerMs: Double? = null
        if (state.lastX != null && state.lastY != null && state.lastTimeMs != null) {
            val dt = (nowMs - state.lastTimeMs).coerceIn(1L, 250L)
            val dx = (cursorX - state.lastX).toDouble()
            val dy = (cursorY - state.lastY).toDouble()
            speedPxPerMs = sqrt(dx * dx + dy * dy) / dt.toDouble()
        }
        val slowEnough = speedPxPerMs == null || speedPxPerMs <= MAX_INTENT_SPEED_PX_PER_MS

        val crossedNow = state.lastDist != null &&
            ((state.lastDist < 0 && dist >= 0) || (state.lastDist >= 0 && dist < 0))

        var crossPending = state.crossPending
        var restStreak = state.restStreak
        val inOwnBand = dist in 0..hotZoneWidthPx

        if (crossedNow) {
            crossPending = true
            restStreak = 0
        } else if (crossPending) {
            if (inOwnBand && slowEnough) restStreak++ else restStreak = 0
            if (restStreak >= REST_FRAMES_REQUIRED) crossPending = false
        }

        val armedInEdge = !crossPending && inOwnBand && slowEnough

        return SeamProbeVerdict(
            clientX = clientX,
            clientY = clientY,
            distFromEdge = dist,
            armedInEdge = armedInEdge,
            garbage = false,
            nextState = SeamTrackerState(
                lastX = cursorX,
                lastY = cursorY,
                lastDist = dist,
                lastTimeMs = nowMs,
                crossPending = crossPending,
                restStreak = restStreak,
            ),
        )
    }

    /**
     * Resolves the dwell duration before opening from hover: dragging files in stays responsive,
     * while normal cursor hover honors the user's configured delay (minimum 40 ms anti-jitter floor).
     */
    fun effectiveHoverDelayMs(configuredDelayMs: Int, externalDrag: Boolean): Long =
        if (externalDrag) {
            minOf(configuredDelayMs.coerceAtLeast(40).toLong(), 140L)
        } else {
            configuredDelayMs.coerceIn(0, EDGE_DROP_MAX_HOVER_DELAY_MS).let {
                if (it <= 0) 40L else it.toLong()
            }
        }

    /**
     * Starting a hover dwell requires passing the seam/speed intent gate ([SeamProbeVerdict.armedInEdge]);
     * once dwelling has begun, staying within a small edge tolerance preserves the countdown cleanly
     * against minor hand micro-movement without firing after the user pulls away.
     */
    fun shouldMaintainHoverDwell(
        probe: SeamProbeVerdict,
        hotZoneWidthPx: Int,
        inHotZoneAxis: Boolean,
        externalDrag: Boolean,
        alreadyDwelling: Boolean,
    ): Boolean {
        if (!inHotZoneAxis) return false
        if (externalDrag) return probe.distFromEdge in 0..48
        if (!alreadyDwelling) return probe.armedInEdge
        return probe.distFromEdge in 0..(hotZoneWidthPx + 4)
    }

    fun resolvePreferredMonitor(
        displays: List<EdgeWorkArea>,
        savedX: Int?,
        savedY: Int?,
        savedW: Int?,
        savedH: Int?,
    ): EdgeWorkArea? {
        if (displays.isEmpty()) return null
        if (savedX != null && savedY != null && savedW != null && savedH != null) {
            val fuzzy = displays.filter { d ->
                abs(d.x - savedX) <= BOUNDS_TOLERANCE_PX &&
                    abs(d.y - savedY) <= BOUNDS_TOLERANCE_PX &&
                    abs(d.width - savedW) <= BOUNDS_TOLERANCE_PX &&
                    abs(d.height - savedH) <= BOUNDS_TOLERANCE_PX
            }
            if (fuzzy.isNotEmpty()) {
                return fuzzy.firstOrNull { it.isPrimary } ?: fuzzy.first()
            }
        }
        return displays.firstOrNull { it.isPrimary } ?: displays.first()
    }
}

// ---------------------------------------------------------------------------
// 2. Color Parser (Hex / RGB / RGBA / HSL / HSLA + Luminance + Formats)
// ---------------------------------------------------------------------------

data class EdgeColorInfo(
    val r: Int,
    val g: Int,
    val b: Int,
    val a: Float,
    val hex: String,
    val rgb: String,
    val hsl: String,
    val isLight: Boolean,
) {
    val allFormats: List<Pair<String, String>>
        get() = listOf("HEX" to hex, "RGB" to rgb, "HSL" to hsl)
}

object EdgeDropColorParser {
    private val HEX_RE = Regex("^#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
    private val RGB_COMMA_RE = Regex("^rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})(?:\\s*,\\s*([\\d.]+)\\s*)?\\)$", RegexOption.IGNORE_CASE)
    private val RGB_SPACE_RE = Regex("^rgba?\\(\\s*(\\d{1,3})\\s+(\\d{1,3})\\s+(\\d{1,3})(?:\\s*/\\s*([\\d.]+%?)\\s*)?\\)$", RegexOption.IGNORE_CASE)
    private val HSL_COMMA_RE = Regex("^hsla?\\(\\s*(\\d{1,3})(?:deg)?\\s*,\\s*(\\d{1,3})%\\s*,\\s*(\\d{1,3})%(?:\\s*,\\s*([\\d.]+)\\s*)?\\)$", RegexOption.IGNORE_CASE)
    private val HSL_SPACE_RE = Regex("^hsla?\\(\\s*(\\d{1,3})(?:deg)?\\s+(\\d{1,3})%\\s+(\\d{1,3})%(?:\\s*/\\s*([\\d.]+%?)\\s*)?\\)$", RegexOption.IGNORE_CASE)

    fun parse(raw: String?): EdgeColorInfo? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        HEX_RE.matchEntire(s)?.let { m ->
            val body = m.groupValues[1]
            var r = 0
            var g = 0
            var b = 0
            var a = 1f
            when (body.length) {
                3 -> {
                    r = ("${body[0]}${body[0]}").toInt(16)
                    g = ("${body[1]}${body[1]}").toInt(16)
                    b = ("${body[2]}${body[2]}").toInt(16)
                }
                4 -> {
                    r = ("${body[0]}${body[0]}").toInt(16)
                    g = ("${body[1]}${body[1]}").toInt(16)
                    b = ("${body[2]}${body[2]}").toInt(16)
                    a = ("${body[3]}${body[3]}").toInt(16) / 255f
                }
                6 -> {
                    r = body.substring(0, 2).toInt(16)
                    g = body.substring(2, 4).toInt(16)
                    b = body.substring(4, 6).toInt(16)
                }
                8 -> {
                    r = body.substring(0, 2).toInt(16)
                    g = body.substring(2, 4).toInt(16)
                    b = body.substring(4, 6).toInt(16)
                    a = body.substring(6, 8).toInt(16) / 255f
                }
            }
            return buildInfo(r, g, b, a)
        }

        (RGB_COMMA_RE.matchEntire(s) ?: RGB_SPACE_RE.matchEntire(s))?.let { m ->
            val r = m.groupValues[1].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val g = m.groupValues[2].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val b = m.groupValues[3].toIntOrNull()?.coerceIn(0, 255) ?: return null
            val a = parseAlpha(m.groupValues.getOrNull(4))
            return buildInfo(r, g, b, a)
        }

        (HSL_COMMA_RE.matchEntire(s) ?: HSL_SPACE_RE.matchEntire(s))?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val sat = m.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return null
            val lig = m.groupValues[3].toIntOrNull()?.coerceIn(0, 100) ?: return null
            val a = parseAlpha(m.groupValues.getOrNull(4))
            val (r, g, b) = hslToRgb(h, sat, lig)
            return buildInfo(r, g, b, a)
        }

        return null
    }

    private fun parseAlpha(raw: String?): Float {
        if (raw.isNullOrBlank()) return 1f
        return if (raw.endsWith("%")) {
            (raw.removeSuffix("%").toFloatOrNull() ?: 100f).div(100f).coerceIn(0f, 1f)
        } else {
            (raw.toFloatOrNull() ?: 1f).coerceIn(0f, 1f)
        }
    }

    private fun buildInfo(r: Int, g: Int, b: Int, a: Float): EdgeColorInfo {
        val hexAlpha = if (a < 0.999f) "%02X".format((a * 255f).roundToInt().coerceIn(0, 255)) else ""
        val hex = "#%02X%02X%02X%s".format(r, g, b, hexAlpha)
        val aRounded = (a * 100f).roundToInt() / 100f
        val rgb = if (a < 0.999f) "rgba($r, $g, $b, $aRounded)" else "rgb($r, $g, $b)"
        val (h, sat, lig) = rgbToHsl(r, g, b)
        val hsl = if (a < 0.999f) "hsla($h, $sat%, $lig%, $aRounded)" else "hsl($h, $sat%, $lig%)"
        val perceived = (r * 299 + g * 587 + b * 114) / 1000f
        val effectiveBrightness = perceived * a + 20f * (1f - a)
        return EdgeColorInfo(r, g, b, a, hex, rgb, hsl, effectiveBrightness >= 140f)
    }

    private fun hslToRgb(hDeg: Int, sPct: Int, lPct: Int): Triple<Int, Int, Int> {
        val h = (((hDeg % 360) + 360) % 360) / 360f
        val s = sPct.coerceIn(0, 100) / 100f
        val l = lPct.coerceIn(0, 100) / 100f
        if (s == 0f) {
            val v = (l * 255f).roundToInt()
            return Triple(v, v, v)
        }
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        fun hue2rgb(tIn: Float): Float {
            var t = tIn
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        return Triple(
            (hue2rgb(h + 1f / 3f) * 255f).roundToInt().coerceIn(0, 255),
            (hue2rgb(h) * 255f).roundToInt().coerceIn(0, 255),
            (hue2rgb(h - 1f / 3f) * 255f).roundToInt().coerceIn(0, 255),
        )
    }

    private fun rgbToHsl(r: Int, g: Int, b: Int): Triple<Int, Int, Int> {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val mx = max(rf, max(gf, bf))
        val mn = min(rf, min(gf, bf))
        val l = (mx + mn) / 2f
        if (mx == mn) return Triple(0, 0, (l * 100f).roundToInt())
        val d = mx - mn
        val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            rf -> ((gf - bf) / d + (if (gf < bf) 6f else 0f))
            gf -> ((bf - rf) / d + 2f)
            else -> ((rf - gf) / d + 4f)
        } / 6f
        return Triple((h * 360f).roundToInt(), (s * 100f).roundToInt(), (l * 100f).roundToInt())
    }
}

// ---------------------------------------------------------------------------
// 3. Heuristic Code Detector
// ---------------------------------------------------------------------------

data class EdgeCodeDetection(
    val isCode: Boolean,
    val language: String,
    val displayName: String,
)

object EdgeDropCodeDetector {
    fun detect(raw: String?): EdgeCodeDetection {
        if (raw.isNullOrBlank()) return EdgeCodeDetection(false, "text", "Teks")
        val text = raw.trim()
        if (text.length < 6) return EdgeCodeDetection(false, "text", "Teks")

        if ((text.startsWith("{") && text.endsWith("}")) || (text.startsWith("[") && text.endsWith("]"))) {
            if (text.contains(':') && (text.contains('\n') || text.length > 20)) {
                return EdgeCodeDetection(true, "json", "JSON")
            }
        }
        if (Regex("<!DOCTYPE\\s+html|<html\\b|<div\\b|<span\\b|<svg\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return EdgeCodeDetection(true, "html", "HTML")
        }
        if (Regex("(^|\\n)\\s*(SELECT|INSERT\\s+INTO|UPDATE\\s+\\w+\\s+SET|DELETE\\s+FROM|CREATE\\s+TABLE)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return EdgeCodeDetection(true, "sql", "SQL")
        }
        if (Regex("(^|\\n)\\s*(package\\s+[\\w.]+|fun\\s+\\w+\\s*\\(|data\\s+class\\s+\\w+|val\\s+\\w+\\s*=)").containsMatchIn(text)) {
            return EdgeCodeDetection(true, "kotlin", "Kotlin")
        }
        if (Regex("(^|\\n)\\s*(import\\s+.*from\\s+['\"]|export\\s+(default|const|function|interface|type)\\b|const\\s+\\w+\\s*=\\s*(\\(|\\{|\\[|async))").containsMatchIn(text)) {
            val isTs = Regex(":\\s*(string|number|boolean|Promise<|ReactNode)|interface\\s+\\w+").containsMatchIn(text)
            return EdgeCodeDetection(true, if (isTs) "typescript" else "javascript", if (isTs) "TypeScript" else "JavaScript")
        }
        if (Regex("(^|\\n)\\s*(def\\s+\\w+\\s*\\(|from\\s+[\\w.]+\\s+import\\s+|elif\\s+.*:)").containsMatchIn(text)) {
            return EdgeCodeDetection(true, "python", "Python")
        }
        if (Regex("(^|\\n)\\s*(#!/bin/(ba|z)?sh|(npm|pnpm|yarn|git|curl|docker|adb|gradlew)\\s+[\\w./:-]+)").containsMatchIn(text)) {
            return EdgeCodeDetection(true, "bash", "Shell")
        }
        if (Regex("(^|\\n)\\s*(fn\\s+\\w+\\(|let\\s+mut\\s+|impl\\s+\\w+)").containsMatchIn(text)) {
            return EdgeCodeDetection(true, "rust", "Rust")
        }
        if (Regex("(^|\\n)\\s*(func\\s+\\w+\\(|package\\s+main\\b)").containsMatchIn(text)) {
            return EdgeCodeDetection(true, "go", "Go")
        }
        if (text.contains('{') && text.contains('}') && Regex("[a-z-]+\\s*:\\s*[^;]+;", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return EdgeCodeDetection(true, "css", "CSS")
        }
        val lines = text.lines()
        if (lines.size >= 3 && lines.count { it.contains(';') || it.endsWith("{") || it.startsWith("  ") } >= 2 && !text.contains("http://") && !text.contains("https://")) {
            return EdgeCodeDetection(true, "code", "Code")
        }
        return EdgeCodeDetection(false, "text", "Teks")
    }
}

// ---------------------------------------------------------------------------
// 4. Offline URL Parser & Music Link Detector
// ---------------------------------------------------------------------------

data class EdgeUrlPreviewInfo(
    val url: String,
    val cleanUrl: String,
    val displayUrl: String,
    val host: String,
    val serviceName: String,
    val title: String?,
    val subtitle: String?,
    val isPlayableMusicUrl: Boolean,
)

object EdgeDropUrlParser {
    private val URL_RE = Regex("^(https?://|www\\.)[^\\s]+$", RegexOption.IGNORE_CASE)
    private val TRACKING_PARAMS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "fbclid", "gclid", "mc_cid", "mc_eid", "ref", "ref_src", "si", "feature",
    )

    private val BRANDS = mapOf(
        "music.youtube.com" to "YouTube Music",
        "youtube.com" to "YouTube",
        "youtu.be" to "YouTube",
        "open.spotify.com" to "Spotify",
        "github.com" to "GitHub",
        "gist.github.com" to "GitHub Gist",
        "gitlab.com" to "GitLab",
        "stackoverflow.com" to "Stack Overflow",
        "docs.google.com" to "Google Docs",
        "drive.google.com" to "Google Drive",
        "mail.google.com" to "Gmail",
        "figma.com" to "Figma",
        "notion.so" to "Notion",
        "reddit.com" to "Reddit",
        "x.com" to "X",
        "twitter.com" to "X / Twitter",
        "instagram.com" to "Instagram",
        "tiktok.com" to "TikTok",
        "web.whatsapp.com" to "WhatsApp",
        "discord.com" to "Discord",
        "wikipedia.org" to "Wikipedia",
    )

    fun isUrl(raw: String?): Boolean {
        val t = raw?.trim().orEmpty()
        return t.isNotEmpty() && !t.contains('\n') && URL_RE.matches(t)
    }

    fun isMusicLink(raw: String?): Boolean {
        val t = raw?.trim().orEmpty()
        if (!isUrl(t)) return false
        val uri = runCatching { URI(if (t.startsWith("www.", true)) "https://$t" else t) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return false
        return host == "music.youtube.com" ||
            host == "youtube.com" ||
            host == "youtu.be" ||
            host == "open.spotify.com" ||
            host == "spotify.link"
    }

    fun parse(raw: String): EdgeUrlPreviewInfo? {
        val trimmed = raw.trim()
        if (!isUrl(trimmed)) return null
        val full = if (trimmed.startsWith("www.", true)) "https://$trimmed" else trimmed
        val uri = runCatching { URI(full) }.getOrNull() ?: return null
        val rawHost = uri.host ?: return null
        val unicodeHost = runCatching { IDN.toUnicode(rawHost) }.getOrDefault(rawHost)
        val cleanHost = unicodeHost.lowercase().removePrefix("www.")

        val queryPairs = uri.rawQuery?.split('&')?.filter { it.isNotBlank() }?.filterNot { part ->
            val key = part.substringBefore('=').lowercase()
            key in TRACKING_PARAMS
        }?.takeIf { it.isNotEmpty() }?.joinToString("&")
        val cleanUri = runCatching {
            URI(uri.scheme, uri.authority, uri.path, queryPairs, uri.fragment).toASCIIString()
        }.getOrDefault(full)

        val service = BRANDS.entries.firstOrNull { (k, _) ->
            cleanHost == k || cleanHost.endsWith(".$k")
        }?.value ?: cleanHost.substringBefore('.').replaceFirstChar { it.uppercase() }

        val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }.map { seg ->
            runCatching { URLDecoder.decode(seg, StandardCharsets.UTF_8) }.getOrDefault(seg)
        }
        val (subtitle, title) = inferPageDetails(cleanHost, segments, uri.query)

        val pathPart = buildString {
            if (!uri.path.isNullOrBlank() && uri.path != "/") append(uri.path)
            if (!queryPairs.isNullOrBlank()) append("?").append(queryPairs)
        }
        val displayUrl = cleanHost + pathPart

        return EdgeUrlPreviewInfo(
            url = full,
            cleanUrl = cleanUri,
            displayUrl = displayUrl,
            host = cleanHost,
            serviceName = service,
            title = title,
            subtitle = subtitle,
            isPlayableMusicUrl = isMusicLink(full),
        )
    }

    private fun inferPageDetails(host: String, segs: List<String>, query: String?): Pair<String?, String?> {
        if (host == "music.youtube.com") {
            val v = queryValue(query, "v")
            val list = queryValue(query, "list")
            return when {
                v != null -> "Lagu / Track" to "YT Music ($v)"
                list != null -> "Playlist" to list
                else -> "YouTube Music" to segs.lastOrNull()
            }
        }
        if (host == "open.spotify.com" && segs.isNotEmpty()) {
            return when (segs.first()) {
                "track" -> "Lagu Spotify" to segs.getOrNull(1)
                "playlist" -> "Playlist Spotify" to segs.getOrNull(1)
                "album" -> "Album Spotify" to segs.getOrNull(1)
                "artist" -> "Artis Spotify" to segs.getOrNull(1)
                else -> "Spotify" to segs.lastOrNull()
            }
        }
        if (host == "github.com" && segs.size >= 2) {
            val repo = "${segs[0]}/${segs[1]}"
            val kind = when (segs.getOrNull(2)) {
                "issues" -> "Issue"
                "pull" -> "Pull Request"
                "blob", "tree" -> "Code"
                "releases" -> "Release"
                else -> "Repository"
            }
            return kind to repo
        }
        val readableSlug = segs.lastOrNull { seg ->
            seg.length in 3..80 && !seg.all(Char::isDigit) && seg.count { it == '-' || it == '_' } >= 1
        }?.replace('-', ' ')?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
        return null to readableSlug
    }

    private fun queryValue(query: String?, key: String): String? {
        if (query.isNullOrBlank()) return null
        return query.split('&')
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
    }
}

// ---------------------------------------------------------------------------
// 5. Built-in Categorized Unicode Emoji Catalog + Skin Tones
// ---------------------------------------------------------------------------

data class EdgeEmojiItem(
    val unicode: String,
    val name: String,
    val category: String,
    val keywords: String,
    val supportsSkinTone: Boolean = false,
)

object EdgeDropEmojiCatalog {
    val skinTones = listOf(
        "" to "Default",
        "\uD83C\uDFFB" to "Terang",
        "\uD83C\uDFFC" to "Cerah",
        "\uD83C\uDFFD" to "Sawo Matang",
        "\uD83C\uDFFE" to "Gelap Sedang",
        "\uD83C\uDFFF" to "Gelap",
    )

    val categories = listOf(
        "Sering",
        "Ekspresi",
        "Gestur",
        "Musik",
        "Alam",
        "Makanan",
        "Aktivitas",
        "Simbol",
    )

    val all: List<EdgeEmojiItem> = listOf(
        // Ekspresi (60)
        item("😀", "Senyum Lebar", "Ekspresi", "smile happy senang senyum"),
        item("😃", "Tersenyum", "Ekspresi", "grin happy"),
        item("😄", "Ketawa Senang", "Ekspresi", "laugh joy"),
        item("😁", "Nyengir", "Ekspresi", "beam"),
        item("😆", "Ketawa Lepas", "Ekspresi", "xd laugh haha"),
        item("😅", "Canggung", "Ekspresi", "sweat nervous haha"),
        item("😂", "Ngakak", "Ekspresi", "lol tears laugh ketawa"),
        item("🤣", "Ngakak Guling", "Ekspresi", "rofl laugh"),
        item("😊", "Malu Senang", "Ekspresi", "blush warm"),
        item("😇", "Malaikat", "Ekspresi", "angel halo"),
        item("🙂", "Senyum Tipis", "Ekspresi", "slight smile"),
        item("🙃", "Terbalik", "Ekspresi", "upside down silly"),
        item("😉", "Kedip", "Ekspresi", "wink"),
        item("😌", "Lega", "Ekspresi", "relieved calm santai"),
        item("😍", "Mata Hati", "Ekspresi", "love heart eyes suka"),
        item("🥰", "Penuh Cinta", "Ekspresi", "love adore"),
        item("😘", "Cium", "Ekspresi", "kiss love"),
        item("😗", "Cium Tipis", "Ekspresi", "kiss"),
        item("😋", "Nikmat", "Ekspresi", "yum delicious enak"),
        item("😛", "Melet", "Ekspresi", "tongue playful"),
        item("😜", "Melet Kedip", "Ekspresi", "wink tongue"),
        item("🤪", "Kocak", "Ekspresi", "zany crazy gila"),
        item("😎", "Keren", "Ekspresi", "cool sunglasses"),
        item("🤓", "Kutu Buku", "Ekspresi", "nerd glasses"),
        item("🧐", "Teliti", "Ekspresi", "monocle inspect"),
        item("🤩", "Kagum", "Ekspresi", "star struck wow"),
        item("🥳", "Pesta", "Ekspresi", "party celebrate"),
        item("😏", "Menyeringai", "Ekspresi", "smirk"),
        item("😒", "Kurang Suka", "Ekspresi", "unamused"),
        item("😞", "Kecewa", "Ekspresi", "disappointed sad"),
        item("😔", "Murung", "Ekspresi", "pensive"),
        item("😟", "Khawatir", "Ekspresi", "worried"),
        item("😕", "Bingung", "Ekspresi", "confused"),
        item("🫤", "Ragu", "Ekspresi", "diagonal mouth unsure"),
        item("😣", "Tertekan", "Ekspresi", "persevere"),
        item("😩", "Lelah", "Ekspresi", "weary tired capek"),
        item("🥱", "Menguap", "Ekspresi", "yawn sleepy ngantuk"),
        item("😴", "Ngantuk", "Ekspresi", "sleep tired tidur"),
        item("😪", "Terkantuk", "Ekspresi", "sleepy"),
        item("🤔", "Berpikir", "Ekspresi", "think hmm mikir"),
        item("🫡", "Hormat", "Ekspresi", "salute siap"),
        item("🤫", "Diam", "Ekspresi", "shush quiet ssst"),
        item("🤭", "Tutup Mulut", "Ekspresi", "giggle oops"),
        item("🫣", "Ngintip", "Ekspresi", "peeking shy"),
        item("🤨", "Curiga", "Ekspresi", "raised eyebrow"),
        item("😐", "Datar", "Ekspresi", "neutral meh"),
        item("😑", "Tanpa Ekspresi", "Ekspresi", "expressionless"),
        item("😶", "Membisu", "Ekspresi", "no mouth silent"),
        item("🫥", "Menghilang", "Ekspresi", "dotted invisible"),
        item("🙄", "Mutar Mata", "Ekspresi", "eye roll"),
        item("😬", "Meringis", "Ekspresi", "grimace awkward"),
        item("🫠", "Meleleh", "Ekspresi", "melting"),
        item("🤯", "Kaget Banget", "Ekspresi", "mind blown shocked"),
        item("😳", "Salah Tingkah", "Ekspresi", "flushed"),
        item("🥺", "Memohon", "Ekspresi", "pleading cute"),
        item("🥹", "Terharu", "Ekspresi", "holding tears touched"),
        item("😢", "Sedih", "Ekspresi", "cry sad nangis"),
        item("😭", "Nangis Kencang", "Ekspresi", "sob crying"),
        item("😤", "Kesal", "Ekspresi", "huff annoyed"),
        item("😡", "Marah", "Ekspresi", "angry mad"),
        item("😱", "Teriak Kaget", "Ekspresi", "scream scared"),
        item("🤒", "Sakit", "Ekspresi", "sick thermometer"),
        item("🤢", "Mual", "Ekspresi", "nausea"),
        item("👻", "Hantu", "Ekspresi", "ghost boo"),
        item("💀", "Tengkorak", "Ekspresi", "skull dead"),
        item("🤖", "Robot", "Ekspresi", "robot bot ai"),
        item("👽", "Alien", "Ekspresi", "alien ufo"),

        // Gestur (38)
        item("🤝", "Salaman", "Gestur", "handshake deal"),
        item("👍", "Jempol Atas", "Gestur", "thumbs up ok setuju", skinTone = true),
        item("👎", "Jempol Bawah", "Gestur", "thumbs down", skinTone = true),
        item("👏", "Tepuk Tangan", "Gestur", "clap applause", skinTone = true),
        item("🙌", "Angkat Tangan", "Gestur", "raise hands hooray", skinTone = true),
        item("👐", "Tangan Terbuka", "Gestur", "open hands", skinTone = true),
        item("🤲", "Menadah", "Gestur", "palms up together", skinTone = true),
        item("🙏", "Terima Kasih / Mohon", "Gestur", "pray thanks maaf makasih", skinTone = true),
        item("👋", "Dadahan", "Gestur", "wave hello halo", skinTone = true),
        item("🤚", "Punggung Tangan", "Gestur", "raised back of hand", skinTone = true),
        item("🖐️", "Lima Jari", "Gestur", "hand splayed stop", skinTone = true),
        item("✋", "Stop", "Gestur", "raised hand high five", skinTone = true),
        item("🖖", "Salam Vulcan", "Gestur", "vulcan salute", skinTone = true),
        item("👌", "Oke", "Gestur", "ok nice sip", skinTone = true),
        item("🤌", "Jepit Jari", "Gestur", "pinched fingers", skinTone = true),
        item("🤏", "Sedikit", "Gestur", "pinching tiny", skinTone = true),
        item("✌️", "Damai", "Gestur", "peace victory", skinTone = true),
        item("🤞", "Berharap", "Gestur", "fingers crossed luck", skinTone = true),
        item("🫰", "Saranghaeyo / Jentik", "Gestur", "finger heart snap", skinTone = true),
        item("🤟", "Love You", "Gestur", "love you gesture", skinTone = true),
        item("🤘", "Rock", "Gestur", "rock metal horns", skinTone = true),
        item("🤙", "Telepon / Santai", "Gestur", "call me shaka", skinTone = true),
        item("👈", "Tunjuk Kiri", "Gestur", "point left", skinTone = true),
        item("👉", "Tunjuk Kanan", "Gestur", "point right", skinTone = true),
        item("👆", "Tunjuk Atas Belakang", "Gestur", "point up", skinTone = true),
        item("👇", "Tunjuk Bawah", "Gestur", "point down", skinTone = true),
        item("☝️", "Tunjuk Atas", "Gestur", "point up one", skinTone = true),
        item("🫵", "Tunjuk Kamu", "Gestur", "point at user you", skinTone = true),
        item("✊", "Kepal Tangan", "Gestur", "fist power", skinTone = true),
        item("👊", "Tinju", "Gestur", "punch brofist", skinTone = true),
        item("🤛", "Tinju Kiri", "Gestur", "left fist", skinTone = true),
        item("🤜", "Tinju Kanan", "Gestur", "right fist", skinTone = true),
        item("🫶", "Hati Tangan", "Gestur", "heart hands love", skinTone = true),
        item("💪", "Kuat", "Gestur", "muscle strong semangat", skinTone = true),
        item("✍️", "Menulis", "Gestur", "writing hand", skinTone = true),
        item("💅", "Santai / Kuku", "Gestur", "nail polish slay", skinTone = true),
        item("👀", "Melirik", "Gestur", "eyes look lihat"),
        item("🧠", "Otak", "Gestur", "brain smart"),

        // Musik & Audio (35)
        item("🎵", "Not Musik", "Musik", "music note lagu audio"),
        item("🎶", "Nada Musik", "Musik", "music notes melody lagu"),
        item("🎼", "Partitur", "Musik", "score sheet"),
        item("🎙️", "Mikrofon Studio", "Musik", "studio mic podcast"),
        item("🎚️", "Level Slider", "Musik", "level slider mixer"),
        item("🎛️", "Kenop Audio", "Musik", "control knobs eq mixer"),
        item("🎤", "Mikrofon", "Musik", "mic sing karaoke lyrics"),
        item("🎧", "Headphone", "Musik", "headphones audio listen"),
        item("📻", "Radio", "Musik", "radio broadcast"),
        item("🎷", "Saksofon", "Musik", "sax jazz"),
        item("🪗", "Akordeon", "Musik", "accordion"),
        item("🎸", "Gitar", "Musik", "guitar rock band"),
        item("🎹", "Piano", "Musik", "piano keyboard keys"),
        item("🎺", "Terompet", "Musik", "trumpet"),
        item("🎻", "Biola", "Musik", "violin classic"),
        item("🪕", "Banjo", "Musik", "banjo"),
        item("🥁", "Drum", "Musik", "drum beat"),
        item("🪘", "Kendang / Conga", "Musik", "long drum percussion"),
        item("🪇", "Marakas", "Musik", "maracas percussion"),
        item("🪈", "Seruling", "Musik", "flute"),
        item("🪩", "Bola Disko", "Musik", "disco ball party"),
        item("🔊", "Volume Keras", "Musik", "speaker sound volume"),
        item("🔉", "Volume Sedang", "Musik", "speaker medium"),
        item("🔈", "Volume Kecil", "Musik", "speaker low"),
        item("🔇", "Mute", "Musik", "silent mute diam"),
        item("📢", "Toa / Pengumuman", "Musik", "loudspeaker announce"),
        item("📣", "Megafon", "Musik", "megaphone"),
        item("🔔", "Lonceng", "Musik", "bell notification"),
        item("🔕", "Lonceng Bisu", "Musik", "bell off mute"),
        item("💿", "CD / Album", "Musik", "cd album disc"),
        item("📀", "DVD", "Musik", "disc"),
        item("📼", "Kaset", "Musik", "vhs tape retro"),
        item("🎬", "Klip Video", "Musik", "clapperboard mv"),
        item("🎭", "Teater", "Musik", "theater drama"),
        item("🎫", "Tiket Konser", "Musik", "ticket concert"),

        // Alam & Cuaca (44)
        item("🔥", "Api / Keren", "Alam", "fire lit keren panas"),
        item("✨", "Kilau", "Alam", "sparkles magic shiny"),
        item("⭐", "Bintang", "Alam", "star favorite"),
        item("🌟", "Bintang Bersinar", "Alam", "glowing star"),
        item("💫", "Bintang Jatuh", "Alam", "dizzy shooting star"),
        item("💥", "Ledakan", "Alam", "boom collision"),
        item("⚡", "Petir / Cepat", "Alam", "lightning fast flash"),
        item("☀️", "Matahari", "Alam", "sun pagi"),
        item("🌤️", "Cerah Berawan", "Alam", "partly sunny"),
        item("⛅", "Berawan", "Alam", "cloudy"),
        item("🌧️", "Hujan", "Alam", "rain hujan"),
        item("⛈️", "Badai Petir", "Alam", "thunderstorm"),
        item("❄️", "Salju", "Alam", "snow cold dingin"),
        item("🌈", "Pelangi", "Alam", "rainbow"),
        item("🌙", "Bulan Sabit", "Alam", "moon malam night"),
        item("🌕", "Bulan Purnama", "Alam", "full moon"),
        item("🪐", "Planet", "Alam", "saturn planet space"),
        item("🌍", "Bumi", "Alam", "earth globe world"),
        item("🌊", "Ombak", "Alam", "wave ocean laut"),
        item("💧", "Tetes Air", "Alam", "droplet water"),
        item("🌸", "Sakura", "Alam", "flower blossom bunga"),
        item("🌹", "Mawar", "Alam", "rose flower"),
        item("🌺", "Kembang Sepatu", "Alam", "hibiscus flower"),
        item("🌻", "Bunga Matahari", "Alam", "sunflower"),
        item("🌷", "Tulip", "Alam", "tulip"),
        item("🍀", "Semanggi", "Alam", "clover lucky"),
        item("🌿", "Daun", "Alam", "leaf green"),
        item("🌱", "Tunas", "Alam", "seedling sprout"),
        item("🌲", "Pohon Cemara", "Alam", "evergreen tree"),
        item("🌵", "Kaktus", "Alam", "cactus"),
        item("🍁", "Daun Maple", "Alam", "maple leaf autumn"),
        item("🍄", "Jamur", "Alam", "mushroom"),
        item("🐈", "Kucing", "Alam", "cat meow"),
        item("🐱", "Wajah Kucing", "Alam", "cat face kitty"),
        item("🐕", "Anjing", "Alam", "dog"),
        item("🐶", "Wajah Anjing", "Alam", "puppy dog face"),
        item("🐇", "Kelinci", "Alam", "rabbit bunny"),
        item("🦊", "Rubah", "Alam", "fox"),
        item("🐻", "Beruang", "Alam", "bear"),
        item("🐼", "Panda", "Alam", "panda"),
        item("🦁", "Singa", "Alam", "lion"),
        item("🐧", "Penguin", "Alam", "penguin"),
        item("🦉", "Burung Hantu", "Alam", "owl"),
        item("🦋", "Kupu-kupu", "Alam", "butterfly"),

        // Makanan & Minuman (42)
        item("☕", "Kopi", "Makanan", "coffee kopi ngopi"),
        item("🍵", "Teh Hijau", "Makanan", "tea matcha teh"),
        item("🧋", "Boba", "Makanan", "boba milk tea"),
        item("🥤", "Minuman Gelas", "Makanan", "cup straw drink"),
        item("🧃", "Jus Kotak", "Makanan", "juice box"),
        item("🥛", "Susu", "Makanan", "milk glass"),
        item("🧊", "Es Batu", "Makanan", "ice cube"),
        item("🍺", "Bir", "Makanan", "beer"),
        item("🥂", "Toast", "Makanan", "cheers clink celebrate"),
        item("🍷", "Wine", "Makanan", "wine"),
        item("🍎", "Apel Merah", "Makanan", "apple fruit"),
        item("🍊", "Jeruk", "Makanan", "orange tangerine"),
        item("🍋", "Lemon", "Makanan", "lemon"),
        item("🍉", "Semangka", "Makanan", "watermelon"),
        item("🍇", "Anggur", "Makanan", "grapes"),
        item("🍓", "Stroberi", "Makanan", "strawberry"),
        item("🍒", "Ceri", "Makanan", "cherries"),
        item("🍑", "Persik", "Makanan", "peach"),
        item("🥭", "Mangga", "Makanan", "mango"),
        item("🍍", "Nanas", "Makanan", "pineapple"),
        item("🍌", "Pisang", "Makanan", "banana"),
        item("🥑", "Alpukat", "Makanan", "avocado"),
        item("🥐", "Croissant", "Makanan", "croissant bread"),
        item("🍞", "Roti", "Makanan", "bread"),
        item("🧀", "Keju", "Makanan", "cheese"),
        item("🍳", "Telur Goreng", "Makanan", "egg breakfast"),
        item("🥞", "Pancake", "Makanan", "pancakes"),
        item("🍕", "Pizza", "Makanan", "pizza makan"),
        item("🍔", "Burger", "Makanan", "burger"),
        item("🍟", "Kentang Goreng", "Makanan", "fries"),
        item("🌭", "Hot Dog", "Makanan", "hotdog"),
        item("🌮", "Taco", "Makanan", "taco"),
        item("🍜", "Mie / Ramen", "Makanan", "noodles ramen bakmi"),
        item("🍝", "Spaghetti", "Makanan", "pasta spaghetti"),
        item("🍣", "Sushi", "Makanan", "sushi"),
        item("🍱", "Bento", "Makanan", "bento"),
        item("🥟", "Dimsum / Pangsit", "Makanan", "dumpling"),
        item("🍦", "Es Krim", "Makanan", "ice cream"),
        item("🍩", "Donat", "Makanan", "donut"),
        item("🍪", "Kukis", "Makanan", "cookie"),
        item("🍰", "Kue", "Makanan", "cake birthday"),
        item("🍫", "Cokelat", "Makanan", "chocolate"),

        // Aktivitas, Kerja & Benda (44)
        item("💻", "Laptop", "Aktivitas", "laptop coding computer"),
        item("🖥️", "Desktop PC", "Aktivitas", "monitor desktop windows"),
        item("⌨️", "Keyboard", "Aktivitas", "keyboard typing shortcut"),
        item("🖱️", "Mouse", "Aktivitas", "mouse click"),
        item("🖨️", "Printer", "Aktivitas", "printer print"),
        item("📱", "HP Android", "Aktivitas", "phone mobile smartphone"),
        item("🔋", "Baterai", "Aktivitas", "battery power"),
        item("🔌", "Colokan", "Aktivitas", "plug power"),
        item("📷", "Kamera", "Aktivitas", "camera photo"),
        item("📸", "Kamera Flash", "Aktivitas", "snapshot"),
        item("💾", "Simpan / Disket", "Aktivitas", "save floppy disk"),
        item("📁", "Folder", "Aktivitas", "folder file directory"),
        item("📂", "Folder Terbuka", "Aktivitas", "open folder"),
        item("📄", "Dokumen", "Aktivitas", "document file page"),
        item("📋", "Clipboard", "Aktivitas", "clipboard paste copy"),
        item("📌", "Pin", "Aktivitas", "pin sematkan"),
        item("📍", "Lokasi Pin", "Aktivitas", "location pin"),
        item("📎", "Klip Kertas", "Aktivitas", "paperclip attach"),
        item("✂️", "Gunting / Cut", "Aktivitas", "scissors cut"),
        item("📝", "Catatan", "Aktivitas", "note edit write memo"),
        item("✏️", "Pensil", "Aktivitas", "pencil draw edit"),
        item("📖", "Buku Terbuka", "Aktivitas", "book read"),
        item("📚", "Tumpukan Buku", "Aktivitas", "books study"),
        item("🔍", "Cari", "Aktivitas", "search find"),
        item("🔗", "Link / Tautan", "Aktivitas", "link url tautan"),
        item("🔒", "Terkunci / Aman", "Aktivitas", "lock security dpapi"),
        item("🔓", "Terbuka", "Aktivitas", "unlock open"),
        item("🔑", "Kunci", "Aktivitas", "key password"),
        item("⚙️", "Pengaturan", "Aktivitas", "gear settings config"),
        item("🛠️", "Alat / Perbaikan", "Aktivitas", "tools build fix"),
        item("🧪", "Eksperimen / Test", "Aktivitas", "test tube lab"),
        item("🚀", "Roket / Rilis", "Aktivitas", "rocket launch fast"),
        item("✈️", "Pesawat", "Aktivitas", "airplane travel"),
        item("🚗", "Mobil", "Aktivitas", "car drive"),
        item("🏆", "Piala", "Aktivitas", "trophy win"),
        item("🥇", "Juara 1", "Aktivitas", "gold medal first"),
        item("🎯", "Target", "Aktivitas", "target bullseye goal"),
        item("🎮", "Game", "Aktivitas", "game controller play"),
        item("🕹️", "Joystick", "Aktivitas", "arcade joystick"),
        item("🎲", "Dadu", "Aktivitas", "dice random"),
        item("🧩", "Puzzle", "Aktivitas", "puzzle plugin extension"),
        item("🎨", "Palet Warna", "Aktivitas", "art palette color design"),
        item("🎁", "Hadiah", "Aktivitas", "gift present"),
        item("🎉", "Konfeti", "Aktivitas", "party tada confetti"),

        // Simbol, Hati & Bendera (48)
        item("❤️", "Hati Merah", "Simbol", "heart love suka"),
        item("🧡", "Hati Oranye", "Simbol", "orange heart"),
        item("💛", "Hati Kuning", "Simbol", "yellow heart"),
        item("💚", "Hati Hijau", "Simbol", "green heart"),
        item("💙", "Hati Biru", "Simbol", "blue heart"),
        item("💜", "Hati Ungu", "Simbol", "purple heart"),
        item("🩷", "Hati Pink", "Simbol", "pink heart"),
        item("🖤", "Hati Hitam", "Simbol", "black heart"),
        item("🤍", "Hati Putih", "Simbol", "white heart"),
        item("💔", "Patah Hati", "Simbol", "broken heart"),
        item("💖", "Hati Berkilau", "Simbol", "sparkling heart"),
        item("💘", "Hati Panah", "Simbol", "cupid heart"),
        item("💝", "Hati Pita", "Simbol", "heart ribbon"),
        item("✅", "Centang Hijau", "Simbol", "check done selesai berhasil"),
        item("✔️", "Centang", "Simbol", "check mark ok"),
        item("❌", "Silang", "Simbol", "cross error fail batal"),
        item("⭕", "Lingkaran", "Simbol", "circle"),
        item("⚠️", "Peringatan", "Simbol", "warning alert"),
        item("🚫", "Dilarang", "Simbol", "prohibited no"),
        item("💡", "Ide", "Simbol", "idea bulb"),
        item("❓", "Tanya", "Simbol", "question help"),
        item("❗", "Seru", "Simbol", "exclamation important"),
        item("‼️", "Seru Ganda", "Simbol", "double exclamation"),
        item("⁉️", "Seru Tanya", "Simbol", "interrobang"),
        item("💯", "Seratus Persen", "Simbol", "100 perfect"),
        item("💢", "Kesal Simbol", "Simbol", "anger symbol"),
        item("💬", "Balon Bicara", "Simbol", "speech bubble chat"),
        item("💭", "Balon Pikiran", "Simbol", "thought bubble"),
        item("➕", "Tambah", "Simbol", "plus add"),
        item("➖", "Kurang", "Simbol", "minus"),
        item("♻️", "Sync / Daur Ulang", "Simbol", "sync cycle refresh"),
        item("🔄", "Muat Ulang", "Simbol", "refresh reload"),
        item("🔁", "Ulangi", "Simbol", "repeat loop"),
        item("🔀", "Acak", "Simbol", "shuffle random"),
        item("▶️", "Putar", "Simbol", "play start"),
        item("⏸️", "Jeda", "Simbol", "pause"),
        item("⏭️", "Berikutnya", "Simbol", "next skip"),
        item("⏮️", "Sebelumnya", "Simbol", "previous back"),
        item("⬆️", "Panah Atas", "Simbol", "arrow up"),
        item("⬇️", "Panah Bawah", "Simbol", "arrow down"),
        item("➡️", "Panah Kanan", "Simbol", "arrow right"),
        item("⬅️", "Panah Kiri", "Simbol", "arrow left"),
        item("↗️", "Panah Kanan Atas", "Simbol", "arrow up right external"),
        item("🇮🇩", "Indonesia", "Simbol", "indonesia flag id"),
        item("🇯🇵", "Jepang", "Simbol", "japan flag jp"),
        item("🇰🇷", "Korea Selatan", "Simbol", "korea flag kr"),
        item("🇺🇸", "Amerika", "Simbol", "usa flag us"),
        item("🇬🇧", "Inggris", "Simbol", "uk flag gb"),
    )

    private fun item(
        unicode: String,
        name: String,
        category: String,
        keywords: String,
        skinTone: Boolean = false,
    ) = EdgeEmojiItem(unicode, name, category, keywords, skinTone)

    fun withSkinTone(entry: EdgeEmojiItem, skinToneIndex: Int): String {
        if (!entry.supportsSkinTone || skinToneIndex !in 1..5) return entry.unicode
        val mod = skinTones[skinToneIndex].first
        // Strip trailing VS16 (\uFE0F) before appending Fitzpatrick modifier (e.g. ✌️ / ☝️ / 🖐️).
        return entry.unicode.removeSuffix("\uFE0F") + mod
    }
}
