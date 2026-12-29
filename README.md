# Inkpress

**Direct Scribd-to-PDF tool.**

Inkpress is a monochrome Android app (Kotlin, Jetpack Compose) that takes a public Scribd document link, reads the document page in a hidden WebView, fetches every page image from Scribd's asset host, and binds them into a PDF on your phone. The PDF is built on-device; nothing is uploaded.

## Install

Download the latest release APK from the [releases page](https://github.com/smassus/inkpress/releases). Requires Android 8.0+ (API 26).

## Use

1. Paste a public Scribd document link (e.g. `https://www.scribd.com/document/<id>/<title>`).
2. Pick a page format: **Auto** (default — detects the closest standard size from the first scan) or **A4 / Letter / Legal / A5** manually.
3. Tap **PULL PAGES**.
4. The black status block shows live progress (animated text swaps + progress bar), and the proof sheet lays out every page as thumbnails stream in.
5. Tap **SAVE PDF**. The bar fills as pages are fetched and bound, then the check mark draws in and the status swaps to *Pressed to PDF*.
6. When the press finishes, use **Open PDF** or **Share** to view or share the result. On Android 10+ the PDF goes to Downloads → Inkpress; on Android 8/9 it lands in app-specific storage (the **Open PDF** button needs the file provider).

## Design

Monochrome only: ink `#0A0A0A`, paper `#EBEBEB`, grey ink, grey fills. Display serif (DM Serif Display) + JetBrains Mono for labels, numbers and logs.

## How it works

- `ScribdResolver` loads the Scribd page in a real WebView (desktop UA, off-screen) and extracts `docManager.addPage` URLs from the rendered DOM via a JavaScript probe.
- `ScribdRepository` downloads each page JPEG in parallel (4 at a time) from `https://html.scribd.com/<doc>/images/<n>-<hash>.jpg` (the original scan), falling back to `html.scribdassets.com` with cookies, referer and retries if the first host refuses the request.
- `PdfBuilder` writes a minimal PDF 1.4 with each JPEG embedded via `/Filter /DCTDecode`, so the scans are stored losslessly. Pages are fitted to A4 and centered.
- Saving uses MediaStore (Android 10+) or app-specific storage (older), with a FileProvider for sharing/opening.

Only public, ungated Scribd documents are supported. Respect document rights and share only what you have the right to.

## Build from source

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Signing uses the committed `debug.keystore` (store password `android`, alias `androiddebugkey`); release secrets can override via `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`.

## Formats

| Option | Sheet (points, portrait) |
|---|---|
| Auto | closest ratio of A4 / Letter / Legal |
| A4 | 595.28 × 841.89 |
| Letter | 612 × 792 |
| Legal | 612 × 1008 |
| A5 | 419.53 × 595.28 |

## Layout

```text
app/src/main/java/com/smashsus/inkpress/
├── MainActivity.kt
├── InkpressController.kt
├── data/          # WebView resolver, image repository
├── pdf/           # minimal PDF writer
└── ui/            # Compose screen (monochrome press UI)
```
