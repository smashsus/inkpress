# Inkpress

**Scribd, pressed to PDF.**

Inkpress is a monochrome Android app (Kotlin, Jetpack Compose) that takes a public Scribd document link, reads the document page in a hidden WebView, fetches every page image from Scribd's asset host, and binds them into an A4 PDF on your phone. The PDF is built on-device; nothing is uploaded.

## Install

Download the latest release APK from the [releases page](https://github.com/smassus/inkpress/releases). Requires Android 8.0+ (API 26).

## Use

1. Paste a public Scribd document link (e.g. `https://www.scribd.com/document/<id>/<title>`).
2. Tap **PULL PAGES**.
3. The proof sheet lays out every page; thumbnails stream in as they load.
4. Tap **SAVE PDF**. The button fills as pages are fetched and bound.
5. When the press finishes, use **Open PDF** or **Share** to view or share the result. On Android 10+ the PDF goes to Downloads → Inkpress; on Android 8/9 it lands in app-specific storage (the **Open PDF** button needs the file provider).

## Design

Monochrome only: ink `#0A0A0A`, paper `#EBEBEB`, grey ink, grey fills. Display serif (DM Serif Display) + JetBrains Mono for labels, numbers and logs.

## How it works

- `ScribdResolver` loads the Scribd page in a real WebView (desktop UA, off-screen) and extracts `docManager.addPage` URLs from the rendered DOM via a JavaScript probe.
- `ScribdRepository` downloads each page JPEG from `https://html.scribdassets.com/<doc>/images/<n>-<hash>.jpg` in parallel (6 at a time).
- `PdfBuilder` writes a minimal PDF 1.4 with each JPEG embedded via `/Filter /DCTDecode`, so the scans are stored losslessly. Pages are fitted to A4 and centered.
- Saving uses MediaStore (Android 10+) or app-specific storage (older), with a FileProvider for sharing/opening.

Only public, ungated Scribd documents are supported. Respect document rights and share only what you have the right to.

## Build from source

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Signing uses the committed `debug.keystore` (store password `android`, alias `androiddebugkey`); release secrets can override via `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`.

## Layout

```text
app/src/main/java/com/smashsus/inkpress/
├── MainActivity.kt
├── InkpressController.kt
├── data/          # WebView resolver, image repository
├── pdf/           # minimal PDF writer
└── ui/            # Compose screen (monochrome press UI)
```
