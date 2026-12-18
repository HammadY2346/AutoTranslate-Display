# AutoTranslate Display

[![Latest Release](https://img.shields.io/github/v/release/HammadY2346/AutoTranslate-Display?label=Download%20APK&color=22c55e)](https://github.com/HammadY2346/AutoTranslate-Display/releases/latest)
[![Build CI](https://github.com/HammadY2346/AutoTranslate-Display/actions/workflows/build.yml/badge.svg)](https://github.com/HammadY2346/AutoTranslate-Display/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-informational)](https://developer.android.com)

A **Dual-Mode Android Live Screen Translator** (`com.autotranslate.display`) built for **CoolApk (酷安)**, **RedMagic / Nubia BBS (`cn.nubia.bbs`)**, and other Chinese Android apps (Bilibili, Xiaohongshu, Taobao, IdleFish, Weibo, Zhihu, Douyin, etc.).

Instead of manually taking screenshots or tapping floating bubbles for every post, AutoTranslate Display translates Chinese UI text **live as you browse and scroll** — plus includes an over-screen **Smart Chinese Search Bubble** to turn your English questions into real Chinese forum keywords.

---

## Download

Get the latest signed, ready-to-install APK directly from **[GitHub Releases](https://github.com/HammadY2346/AutoTranslate-Display/releases/latest)** (`AutoTranslateDisplay-vX.Y.Z.apk`, Android 8.0+ / API 26+).

---

## Key Features

### 1. Dual-Mode Live UI Translation (CoolApk & RedMagic BBS)
- **Mode A — LSPosed In-Place Hook (Root / Zygisk + LSPosed, Recommended):**
  - Hooks `TextView.setText`, `TextView.append`, `TextView.onPreDraw`, `TextView.setHint`, `Toast.makeText`, `Toolbar.setTitle`/`setSubtitle`, `StaticLayout`/`BoringLayout`/`Layout.draw`, custom **RedMagic BBS (`cn.nubia.bbs`)** widgets (`LabelTextView.setOriginalText`, `ExpandableTextView.setOriginalText`, `updateForRecyclerView`), and optional `WebView` DOM text inside scoped apps.
  - Replaces Chinese text **directly inside native UI widgets** with zero touch blocking. Translates `Spanned` posts containing emojis or inline link icons via `SpannedSegmenter` while keeping embedded drawables and clickable links intact.
  - Uses a **3-tier IPC fallback** from inside hooked apps:
    1. `ContentProvider` (`content://com.autotranslate.display.provider`)
    2. Loopback TCP JSON Bridge (`127.0.0.1:18923` via `TranslationHubService` — bypasses Android 11+ package visibility and app cleartext blocks)
    3. Direct HTTPS fallback (`GoogleFreeEngine` / `CustomApiEngine`) if the Hub service is stopped.

- **Mode B — Accessibility Live Overlay (Fallback / Non-LSPosed):**
  - Uses `AccessibilityService` + `TYPE_ACCESSIBILITY_OVERLAY` to draw crisp, non-touchable (`FLAG_NOT_TOUCHABLE`) translated labels over visible Chinese text nodes on screen.
  - Includes **Root 1-Tap Auto-Enable** (`su -c ...`) so rooted devices can grant Accessibility, Overlay, and Notification permissions in one tap.

### 2. Floating Smart Chinese Search Bubble (`译 • Search`)
Tap **Start Floating Search Bubble** in AutoTranslate Display to keep a compact, draggable `译 • Search` pill over CoolApk, RedMagic BBS, or any Chinese app:
- Type what you are looking for in plain English (e.g., `redmagic 10 pro custom rom wifi fix`) and generate **3–5 idiomatic Chinese forum search queries** using built-in Chinese modding/device slang (`红魔10Pro`, `刷机`, `类原生`, `面具`, `解BL`, `救砖`, `充电分离`, `断流`) + EN→ZH translation (plus optional OpenAI/Gemini AI refinement).
- Tap **Auto-Fill Search** (when Accessibility is enabled) to insert the Chinese query directly into the active search bar, or **Copy** to paste manually.

### 3. Multi-Engine Chinese → English Pipeline + Glossary & Cache
Every string passes through a 4-stage pipeline:
1. **CoolApk & Modding Glossary** (`GlossaryManager`: 100+ built-in terms like `酷安 -> CoolApk`, `刷机 -> Flashing ROM`, `面具 -> Magisk`, `评论区 -> Comments`, plus custom user overrides).
2. **In-Memory `LruCache`** (0ms synchronous replacement for seen strings).
3. **Persistent SQLite Cache** (`translation_cache.db`, eliminates repeat network calls across sessions).
4. **Selectable Translation Engine**:
   - **Google Translate (Free)** — Fast batched HTTPS endpoint (`translate.googleapis.com`), zero API key required.
   - **ML Kit Offline** — On-device Google ML Kit `CHINESE -> ENGLISH` model (~30 MB download inside the app, private & zero rate limits).
   - **Custom API** — Bring your own OpenAI-compatible (`/v1/chat/completions`), Google Gemini, or DeepL API key.

### 4. Quick Settings Tile & Target App Picker
- **Quick Settings Tile** (`AutoTranslate`) to pause/resume live translation from the notification shade while inside any app.
- **Target Apps Picker** pre-seeded with popular Chinese apps and **Live Translation Tester** built into the dashboard.

---

## Setup Guide

### Option 1: Root + LSPosed (Best Experience for CoolApk & RedMagic BBS)
1. Install `AutoTranslateDisplay-v1.2.1.apk` on your Android device (Android 8.0+ / API 26+).
2. Open **LSPosed Manager** → **Modules** → enable **AutoTranslate Display**.
3. Under **Scope**, tap **⋮ → Hide → uncheck "System apps"** if needed (RedMagic BBS `cn.nubia.bbs` is often preinstalled as a system/partner app), then check **CoolApk (`com.coolapk.market`)**, **RedMagic BBS (`cn.nubia.bbs`)**, and any other Chinese apps you use.
4. Open **AutoTranslate Display**, make sure **Master Live Translation** is **ON**, and optionally tap **Start Hub Bridge Service** so all hooked apps share the SQLite cache and ML Kit offline engine.
5. **Force-stop** and reopen CoolApk / BBS — UI labels, tabs, posts, and comments will translate live in place!

### Option 2: Accessibility Live Overlay (with Root 1-Tap or Manual)
1. Open **AutoTranslate Display**.
2. Tap **Root Auto-Enable** (if rooted) or **Accessibility Settings** to enable **AutoTranslate Live Overlay**.
3. Open **Target Apps** and ensure your Chinese apps are toggled ON.
4. Open your target app and scroll normally — translated labels appear automatically after scrolling settles.

---

## Building via GitHub Actions CI

This repository includes [`.github/workflows/build.yml`](.github/workflows/build.yml), which automatically runs:
```bash
gradle testDebugUnitTest assembleRelease --no-daemon --stacktrace
```
on every push to `main` and publishes the signed `AutoTranslateDisplay-v<version>.apk` to GitHub Releases.

---

## Project Structure

- `app/src/main/java/com/autotranslate/display/xposed/` — LSPosed `MainHook` & `HookTranslationClient`
- `app/src/main/java/com/autotranslate/display/accessibility/` — `ScreenTranslateAccessibilityService` & `OverlayRenderer`
- `app/src/main/java/com/autotranslate/display/overlay/` — `FloatingAssistService` (Floating Smart Chinese Search Bubble)
- `app/src/main/java/com/autotranslate/display/search/` — `SmartChineseSearchEngine` (English → Chinese forum slang query generator)
- `app/src/main/java/com/autotranslate/display/ipc/` — `TranslationContentProvider` & `TranslationHubService` (`127.0.0.1` TCP bridge)
- `app/src/main/java/com/autotranslate/display/engine/` — `GoogleFreeEngine`, `MlKitOfflineEngine`, `CustomApiEngine`, `TranslationRepository`
- `app/src/main/java/com/autotranslate/display/data/` — `PrefsManager`, `GlossaryManager`, `TranslationCacheDb`
- `app/src/main/java/com/autotranslate/display/ui/` — `MainActivity`, `AppListActivity`, `GlossaryActivity`, `SettingsActivity`
- `app/src/main/java/com/autotranslate/display/tile/` — `AutoTranslateTileService`

---

## Disclaimer & License

- Built for personal convenience when reading and searching Chinese apps/forums. The built-in Google Translate free endpoint relies on Google's public web endpoint; for heavy use, privacy, or offline use, switch to **ML Kit Offline** or configure your own **OpenAI / Gemini / DeepL** API key in Settings.
- Released under the [MIT License](LICENSE).
