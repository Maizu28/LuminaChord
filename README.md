<div align="center">

<br/>
<br/>

<img src="Logo.png" alt="LuminaChord app icon" width="180" />

# LuminaChord

### Multi-Platform YouTube Music & Local Audio Client with Cross-Device Sync and Lumina Drop

By [**@Maizu28**](https://github.com/Maizu28) · Forked from [**BitChord**](https://github.com/kushagrasinghx/BitChord) by [**@kushagrasinghx**](https://github.com/kushagrasinghx)

<br/>

> [!NOTE]
> **Fork & Upstream Credit Notice:**
> **LuminaChord** is a derivative project / fork built upon [**BitChord**](https://github.com/kushagrasinghx/BitChord), created by [**kushagrasinghx**](https://github.com/kushagrasinghx) and the BitChord contributors.
> Core foundation credit belongs to the BitChord project. Under the **GNU GPL v3.0**, LuminaChord documents its additions clearly and links directly to the [upstream repository](https://github.com/kushagrasinghx/BitChord).

<br/>

[**What's New in LuminaChord**](#luminachord-features) · [**Core Features**](#core-features) · [**Download & Build**](#download--build) · [**Credits & Upstream**](#credits--upstream-attribution) · [**License**](#license)

<br/>

</div>

> [!IMPORTANT]
> LuminaChord is an independent, community-maintained third-party client licensed under GPLv3. It is **not** affiliated with, endorsed by, or connected to Google LLC, YouTube Music, Spotify, Discord, or any third-party content providers.

---

<div align="center">

<img src="Banner.png" alt="LuminaChord banner" width="100%" />

</div>

## <a id="luminachord-features"></a>What's Added & Customized in LuminaChord

On top of the [BitChord](https://github.com/kushagrasinghx/BitChord) codebase, **LuminaChord** focuses on continuity between **Android** (`:app`) and **Windows Desktop** (`:desktopApp`):

- **LuminaChord Sync (Desktop ↔ Mobile Continuity)**
  - **Pairing**: Connects Android and Windows over Wi-Fi LAN auto-discovery, an in-app CameraX QR code scanner, or a USB ADB tunnel (`127.0.0.1`).
  - **Bidirectional Local Music Merge**: Compares and syncs local audio libraries between Windows and Android (`Music/LuminaChord`) over LAN or USB.
  - **Audio Output Handoff (`Desktop ↔ Mobile`)**: Switches playback output from the Player **Audio Output** sheet, Android's *LuminaChord for Desktop* screen, or Windows' *Hubungkan dengan Mobile* menu, transferring the active track, queue, shuffle/repeat state, and playback timestamp.
  - **Remote Playback & Queue Control**: Controls play/pause, skip, 60fps RTT-compensated seekbar, shuffle, repeat, favorites, Desktop volume, and queue editing (*Play Next*, *Add to Queue*, reorder, remove, clear) from Android, while inspecting or controlling Mobile playback from Windows.
  - **Synced Lyrics on Mobile**: Reads live word/line-synced lyrics on Android while playing audio on Windows Desktop (tap any line to seek PC).
- **Lumina Drop (Windows Floating Edge Blade & Mini-Player)**
  - **Edge-Docked Overlay**: Docks to the `Left`, `Right`, or `Top` edge of your monitor, opens on cursor hover dwell or global hotkey (`Alt+C` by default, configurable), suppresses during fullscreen apps or games, and accepts dragged files and images.
  - **Clipboard Watcher & Encrypted Storage**: Tracks copied text, links, colors, images, and dropped files (`50–2000` history limit, Windows DPAPI protection, pinning, inline notes, search, and type filters), with horizontal and vertical mouse-wheel scrolling.
  - **Numbered Multi-Select & Context Actions**: Supports `Ctrl+Click` / `Shift+Click` numbered selection (`1, 2, 3...`), right-click actions (*Open in browser*, *Open image*, *Open with*, *Delete*), ordered **Apply** paste into focused apps or File Explorer, and vertical image stitching (*Paste Gabung 1 Gambar*).
  - **Music Mini-Player & Emoji Tab**: Displays synced playback controls and live lyrics inside the blade with independent lyric font scaling (`60%–200%`) at a fixed dock height, alongside a categorized emoji picker.
- **Windows Desktop Quality-of-Life & Installer**
  - **Startup, Tray & Clean Shutdown**: Single-instance lock (`SingleInstanceLock`), optional Windows startup registration with `--minimized` launch to system tray, fast shutdown hooks so background tray services never block Windows logoff/restart, and multi-profile YouTube Music browser cookie sign-in (`DesktopYouTubeAuth`).
  - **Auto End-Task Setup Installer**: Native Inno Setup installer (`LuminaChord-Windows-x64-Setup.exe`) automatically terminates running `LuminaChord.exe` launcher and JVM child processes before replacing or uninstalling files.
- **Android Home Screen Lyric Widgets**: Two **Liquid Glass** widget layouts (**4×2 Full Player & Lyric** and **4×1 Lyric Only**).
- **Listen Together**: Synchronized listening rooms across Android Mobile and Desktop (default relay or configurable server).

---

## <a id="core-features"></a>Core Features (Inherited & Synced from Upstream BitChord)

<table>
  <tr>
    <td width="50%" valign="top">

#### Playback & Audio
- **Search, browse & play** music and videos via YouTube Music.
- **Hi-Res lossless audio** (FLAC/ALAC) from pluggable module sources, with YouTube Music fallback.
- **Gapless playback, crossfade** (0–12s), and **Automix** DJ-style beat-matched transitions.
- **Bit-perfect USB DAC exclusive output** on Android, preserving source sample rate and bit depth. Thanks to [Mornye](https://github.com/mornyeapp/Mornye) for the reference.
- **Local library integration** and **offline downloads** with embedded tags and artwork.
- **Playback controls**: per-network quality ceilings (Wi-Fi vs mobile data), speed control (`0.5×–2.0×`), skip silence, sleep timer, and system equalizer integration.

#### Connectivity & Ecosystem
- **Google / YouTube Music account sign-in** for library and personalized feeds.
- **Spotify playlist & Liked Songs import**.
- **Discord Rich Presence** with live track metadata and progress.
- **Scrobbling** to **Last.fm** and **ListenBrainz**.
- **Kotlin Multiplatform targets**: actively maintained and tested on **Android Mobile** (`:app`) and **Windows Desktop** (`:desktopApp`); upstream `:tv` (Android TV) and `:wearos` (Wear OS) modules remain included.

    </td>
    <td width="50%" valign="top">

#### Visual & Lyrics Experience
- **Animated album canvas** and dynamic artwork-extracted Material 3 palettes.
- **Liquid Glass & frosted-glass UI** surfaces (Haze backdrop sampling on Android and Compose Multiplatform on Desktop).
- **Synced lyrics animation** with word/syllable-level timing, translation, and romanization.
- **Active lyrics providers**: [lrc.red](https://lrc.red), [BiniLyrics](https://github.com/binimum), [BetterLyrics](https://github.com/better-lyrics/better-lyrics) (including Portato), [LyricsPlus](https://github.com/ibratabian17/YouLyPlus), [Unison](https://unison.boidu.dev), YouTube captions, YouTube Music, [KuGou](https://www.kugou.com), [LRCLIB](https://lrclib.net), and [Genius](https://genius.com).
- **Stats for nerds**: live codec, bit depth, sample rate, cache source, and telemetry overlays.

#### Web Player, Extension & Electron Workspace (`web/`)
- **React 19 Web Player** (`web/app`) with glass surfaces, equal-power crossfade, audio pipeline inspection, and playback quality badges.
- **Browser Extension** (`web/extension`) for Chromium and Firefox (MV3 via WXT).
- **Electron Desktop Wrapper** (`web/desktop`) synced from upstream BitChord (`#2250`), coexisting separately from the Kotlin/Compose `:desktopApp` builds.

    </td>
  </tr>
</table>

---

## <a id="download--build"></a>Download & Build

### Releases
Pre-built releases in this fork target the actively tested platforms:
- **Android Mobile**: `LuminaChord-v<version>-arm64-v8a.apk`, `armeabi-v7a`, `x86_64`, or `universal` APK
- **Windows (x64 Setup)**: `LuminaChord-Windows-x64-Setup-*.exe` (Inno Setup installer with automatic process end-task on update/uninstall)
- **Windows (x64 Portable)**: `LuminaChord-v*-Portable-*.exe`

Available on the [**LuminaChord Releases**](https://github.com/Maizu28/LuminaChord/releases) page. *(Looking for the original upstream releases? Visit [**kushagrasinghx/BitChord Releases**](https://github.com/kushagrasinghx/BitChord/releases).)*

### Building from Source

**Android & Kotlin Desktop (Java 21):**

```bash
# Run Compose Desktop app (Windows / macOS / Linux)
./gradlew :desktopApp:run

# Build Windows Setup Installer (.exe, requires Inno Setup 6) and Portable EXE (requires WiX 3)
./gradlew :desktopApp:windowsInstaller :desktopApp:packageExe

# Build Android APK (requires Android SDK in local.properties / ANDROID_HOME;
# ADDON_AUTH_SERVER in local.properties is optional for addon attestation)
./gradlew :app:assembleProdDebug
```

See [DESKTOP.md](DESKTOP.md) for platform-specific Compose packaging details.

**Web Player, Extension & Electron App (Node 22+ & Corepack):**

```bash
corepack pnpm --dir web install
corepack pnpm --dir web/app dev
```

See [web/README.md](web/README.md) and [web/desktop/README.md](web/desktop/README.md) for extension and Electron build instructions.

---

## <a id="credits--upstream-attribution"></a>Credits & Upstream Attribution

**LuminaChord** exists thanks to open-source work by the original **BitChord** author and ecosystem contributors:

- **Original Project & Creator**: [**BitChord**](https://github.com/kushagrasinghx/BitChord) by [**@kushagrasinghx**](https://github.com/kushagrasinghx) and all [upstream BitChord contributors](MAINTAINERS.md).
- **Synced Lyrics Animation Reference**: [binimum/am-lyrics](https://github.com/binimum/am-lyrics)
- **USB Bit-Perfect Audio Reference**: [Mornye](https://github.com/mornyeapp/Mornye)
- **Lyrics Providers**: [lrc.red](https://lrc.red), [BiniLyrics](https://github.com/binimum), [BetterLyrics](https://github.com/better-lyrics/better-lyrics), [LyricsPlus](https://github.com/ibratabian17/YouLyPlus), [Unison](https://unison.boidu.dev), [KuGou](https://www.kugou.com), [LRCLIB](https://lrclib.net), and [Genius](https://genius.com).

To follow or support the original upstream author directly, visit [**github.com/kushagrasinghx/BitChord**](https://github.com/kushagrasinghx/BitChord).

---

## Contributing & Security

Bug reports, ideas, and pull requests for LuminaChord-specific features can be opened on [**Maizu28/LuminaChord**](https://github.com/Maizu28/LuminaChord). Review [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and [SECURITY.md](SECURITY.md) before contributing or reporting vulnerabilities.

---

## <a id="disclaimer"></a>Disclaimer & Legal Notice

LuminaChord is an independent, non-commercial derivative audio player and third-party client maintained at [**Maizu28/LuminaChord**](https://github.com/Maizu28/LuminaChord). It is **not** associated with Google LLC, YouTube Music, Spotify, Discord, Telegram, or any of their parent companies.

* **No Media Hosting:** LuminaChord does not host, upload, or distribute copyrighted music files. It operates as a client for local device storage, LAN sync, or user-initiated streaming from third-party APIs.
* **Fair Use & Responsibility:** Users are solely responsible for ensuring their use complies with local laws and third-party Terms of Service.
* **No Warranty:** Distributed "AS IS" without warranty of any kind, under the terms of the GNU General Public License v3.0.

---

## <a id="license"></a>License

Both upstream **BitChord** and this derivative project **LuminaChord** are licensed under the **GNU General Public License v3.0 (GPLv3)**.
In accordance with GPLv3 Section 5, this notice states that LuminaChord contains modifications and extensions on top of [BitChord](https://github.com/kushagrasinghx/BitChord), and full source code remains available under the same GPLv3 license. See [LICENSE](LICENSE) for complete terms.
