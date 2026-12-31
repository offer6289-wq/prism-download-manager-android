# Prism Download Manager for Android (v1.4.5)

**One beam. Many rays.** — A native Kotlin + Jetpack Compose Android adaptation of [FortoGraphy/prism-download-manager](https://github.com/FortoGraphy/prism-download-manager) `v1.4.5`.

## Download APK

- **Direct APK**: [`dist/Prism-Android-v1.4.5.apk`](dist/Prism-Android-v1.4.5.apk) (`v1.4.5.1` / build `146` · 11.0 MiB · Android 8.0+ / API 26–35 · v2 signed)
- **SHA-256**: `08584f606db0e0d91208052937c553faa43a47c841ab66f593c46b368a8ef113` (see [`dist/SHA256SUMS.txt`](dist/SHA256SUMS.txt))
- **Releases & Builds**: [GitHub Releases](https://github.com/offer6289-wq/prism-download-manager-android/releases) · [Actions Artifacts](https://github.com/offer6289-wq/prism-download-manager-android/actions)

## Features Included (Android-compatible)

- **Multi-Connection Dynamic Segmentation Engine**
  - Up to **32 parallel HTTP/HTTPS connections** with IDM-style **work stealing** (splits largest remaining segment at midpoint, 4 KiB aligned).
  - **Single-round-trip Probe** (`GET Range: bytes=0-`) with automatic **single-piece fallback** when servers refuse partial requests (v1.4.5 fix).
  - **Direct positioned writes** into `<filename>.prismpart` — no slow segment merge step.
  - **Crash-safe resume** with `If-Range` (`ETag` / `Last-Modified`) and SQLite WAL checkpointing every 2s.
  - **Safe Delete / Download Again** (v1.4.5 fix): tracks Prism's own files explicitly so unrelated files of the same name are never deleted.
  - **Per-host connection limit adaptation** (`429` / `503` / `403`), exponential backoff with jitter, live hierarchical **speed limiter**, **Refresh URL**, custom **Proxy (HTTP/SOCKS5)**, **Basic Auth**, **Referer**, and **Cookies**.
  - **Video cookie cleanup** on completion (v1.4.5 fix).
  - **Connection drop diagnostics log** (v1.4.5 feature).
- **HLS (`.m3u8`) Stream Downloader**: Master/variant selection, parallel segment download, AES-128-CBC decryption, and seamless merge.
- **Built-in Web Sniffer Browser**: Replaces the desktop browser extension on Android — intercepts downloads (with cookies, Referer, User-Agent), skips Google Photos *Download all* (v1.4.5 fix), and sniffs direct MP4/WebM/MP3/HLS `.m3u8` streams.
- **Tools**:
  - **Import links from `.txt` file** (v1.4.5 feature) with **Range Select** (touch equivalent of Shift+click).
  - **Batch URL Pattern expansion** (`file[001-100].zip`, `[a-z]`).
  - **Site / Page Link Grabber**.
  - **Queues & Daily Scheduler** (with Wi-Fi-only option & boot restore).
  - **Custom Categories** + built-in categories (`Video`, `Music`, `Documents`, `Apps & Files`, `Compressed`, `Images`, `Other`).
- **Download Details Screen**:
  - Signature **Prism-spectrum live segment map**.
  - Real-time **Speed Chart** with **`MB/s` axis labels** (v1.4.5 fix).
  - **Hash Verification** (`MD5`, `SHA-1`, `SHA-256`) + **ZIP Peek & Extract**.
  - Live connection table & Diagnostics event log.
- **Android Integration**: Foreground Service (`dataSync`) with live notification & *Pause All* control, Share/Open intents (`ACTION_SEND` / `ACTION_VIEW`), Clipboard monitor on resume, APK installer (`FileProvider`), and Dark (`Obsidian`) / Light (`Porcelain`) / System themes with all **6 Prism accent colors**.

## Desktop-Only Features Omitted on Android

These desktop components cannot run directly on Android and are intentionally left out:
- Desktop browser MV3 extension & `prism-native-host` IPC (replaced by the built-in Web Sniffer Browser + Android Share intent).
- Desktop `yt-dlp` / `ffmpeg` executable management.
- Embedded Rust `librqbit` BitTorrent daemon.
- Desktop `Prism Send` LAN mDNS daemon, CLI / MCP server, Hugging Face LM Studio integration.
- Desktop antivirus CLI (`MpCmdRun` / `clamscan`), OS shutdown/hibernate/sleep/lock actions, and floating desktop mini window.

## Build from Source

Requires JDK 17+ and Android SDK 35.

```bash
gradle :app:assembleRelease
```

The signed APK is output to `app/build/outputs/apk/release/app-release.apk`.

## License

MIT License — adapted from `FortoGraphy/prism-download-manager`.
