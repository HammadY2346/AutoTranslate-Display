# AutoTranslate Display

A **Dual-Mode Android Live Screen Translator** (`com.autotranslate.display`) built for **CoolApk (酷安)** and other Chinese Android apps (Bilibili, Xiaohongshu, Taobao, IdleFish, Weibo, Zhihu, Douyin, etc.).

Instead of manually taking screenshots or tapping floating bubbles, AutoTranslate Display replaces Chinese UI text **live as you browse and scroll**.

---

## Key Features

### 1. Dual-Mode Live UI Translation (CoolApk & RedMagic BBS)
- **Mode A — LSPosed In-Place Hook (Root / Zygisk + LSPosed, Recommended):**
  - Hooks `TextView.setText`, `TextView.append`, `TextView.onPreDraw`, `TextView.setHint`, `Toast.makeText`, `Toolbar.setTitle`/`setSubtitle`, `StaticLayout`/`BoringLayout`/`Layout.draw`, custom **RedMagic BBS (`cn.nubia.bbs`)** widgets (`LabelTextView.setOriginalText`, `ExpandableTextView.setOriginalText`, `updateForRecyclerView`), and optional `WebView` DOM text inside scoped apps.
  - Replaces Chinese text **directly inside the app's native UI widgets** with zero touch blocking. Translates `Spanned` posts containing emojis or inline link icons via `SpannedSegmenter` while keeping embedded drawables and clickable links intact.
  - Uses a **3-tier IPC fallback** from inside the hooked app:
    1. `ContentProvider` (`content://com.autotranslate.display.provider`)
    2. Loopback TCP JSON Bridge (`127.0.0.1:18923` via `TranslationHubService` — bypasses Android 11+ package visibility and app cleartext blocks)
    3. Direct HTTPS fallback (`GoogleFreeEngine` / `CustomApiEngine`) if the Hub service is stopped.

- **Mode B — Accessibility Live Overlay (Fallback / Non-LSPosed):**
  - Uses `AccessibilityService` + `TYPE_ACCESSIBILITY_OVERLAY` to draw crisp, non-touchable (`FLAG_NOT_TOUCHABLE`) translated labels over visible Chinese text nodes on screen.
  - Includes **Root 1-Tap Auto-Enable** (`su -c ...`) so rooted devices can enable Accessibility, Overlay, and Notification permissions in one tap.

### 2. Floating Assist Bubble: Live Image OCR & Smart Chinese Search
Tap **Start Floating Bubble (Image OCR & Search)** in AutoTranslate Display to get a draggable `译 • Assist` pill over CoolApk, RedMagic BBS, or any Chinese app:
- **Live On-Screen Image Translation (`Scan Images`):** Captures the current screen (`su -c screencap -p`, or Accessibility `takeScreenshot` fallback), runs bundled on-device **ML Kit Chinese OCR**, and displays English translation cards directly over text inside images, screenshots, and banners (tap any card to copy).
- **Smart Chinese Search Helper:** Type what you are looking for in plain English (e.g., `redmagic 10 pro custom rom wifi fix`) and generate 3–5 idiomatic Chinese forum/CoolApk/BBS search queries using built-in Chinese modding/tech slang (`红魔10Pro`, `刷机`, `类原生`, `面具`, `解BL`, `救砖`, `充电分离`, `断流`) + EN→ZH translation (plus optional OpenAI/Gemini API refinement). Tap **Auto-Fill Search** (when Accessibility is enabled) or **Copy** to search immediately.

### 2. Multi-Engine Chinese → English Pipeline
Every string passes through a 4-stage pipeline:
1. **CoolApk & Chinese App Glossary** (`GlossaryManager`: 100+ built-in tech/modding/UI terms like `酷安 -> CoolApk`, `刷机 -> Flashing ROM`, `面具 -> Magisk`, `评论区 -> Comments`, plus user custom overrides).
2. **In-Memory `LruCache`** (0ms synchronous replacement for previously seen strings).
3. **Persistent SQLite Cache** (`translation_cache.db`, eliminates repeat network calls across sessions).
4. **Selectable Translation Engine**:
   - **Google Translate (Free)** — Fast batched HTTPS endpoint (`translate.googleapis.com`), zero API key required.
   - **ML Kit Offline** — On-device Google ML Kit `CHINESE -> ENGLISH` model (~30 MB download inside the app, private & zero rate limits).
   - **Custom API** — Bring your own OpenAI-compatible (`/v1/chat/completions`), Google Gemini, or DeepL API key.

### 3. Companion Controls & Quick Settings Tile
- **Quick Settings Tile** (`AutoTranslate`) to pause/resume live translation from the notification shade while inside CoolApk.
- **Target Apps Picker** pre-seeded with popular Chinese apps.
- **Live Translation Tester** built into the main screen.

---

## Setup Guide

### Option 1: Root + LSPosed (Best Experience for CoolApk)
1. Install `AutoTranslateDisplay-debug.apk` on your Android device (Android 8.0+ / API 26+).
2. Open **LSPosed Manager** → **Modules** → enable **AutoTranslate Display**.
3. Under **Scope**, check **CoolApk (`com.coolapk.market`)** and any other Chinese apps you use.
4. *(Recommended)* Open **AutoTranslate Display** and tap **Start Hub Bridge Service** so all hooked apps share the persistent SQLite cache and your selected engine (including ML Kit Offline).
5. Force-stop and reopen **CoolApk** — UI labels, tabs, posts, and comments will translate live in place!

### Option 2: Accessibility Live Overlay (with Root 1-Tap or Manual)
1. Open **AutoTranslate Display**.
2. Tap **Root Auto-Enable** (if rooted) or **Accessibility Settings** to enable **AutoTranslate Live Overlay**.
3. Open **Target Apps** and ensure your Chinese apps are toggled ON.
4. Open **CoolApk** and scroll normally — translated labels appear automatically after scrolling settles.

---

## Building via GitHub Actions CI

This repository includes `.github/workflows/build.yml`, which automatically runs:
```bash
gradle testDebugUnitTest assembleDebug assembleRelease --no-daemon --stacktrace
```
on every push to `main` and publishes `AutoTranslateDisplay-debug.apk` and `app-release-unsigned.apk` to the repository's **GitHub Releases (`latest-build`)**.

---

## Project Structure

- `app/src/main/java/com/autotranslate/display/xposed/` — LSPosed `MainHook` & `HookTranslationClient`
- `app/src/main/java/com/autotranslate/display/accessibility/` — `ScreenTranslateAccessibilityService` & `OverlayRenderer`
- `app/src/main/java/com/autotranslate/display/ipc/` — `TranslationContentProvider` & `TranslationHubService` (127.0.0.1 TCP bridge)
- `app/src/main/java/com/autotranslate/display/engine/` — `GoogleFreeEngine`, `MlKitOfflineEngine`, `CustomApiEngine`, `TranslationRepository`
- `app/src/main/java/com/autotranslate/display/data/` — `PrefsManager`, `GlossaryManager`, `TranslationCacheDb`
- `app/src/main/java/com/autotranslate/display/ui/` — `MainActivity`, `AppListActivity`, `GlossaryActivity`, `SettingsActivity`
- `app/src/main/java/com/autotranslate/display/tile/` — `AutoTranslateTileService`
