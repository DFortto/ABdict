<div align="center">
  <img src="docs/abdict-logo.svg" width="112" height="112" alt="ABdict — Alexandria Library Logo" />

  <h1>ABdict</h1>

  <p>
    <strong>A fast, ad-free, open-source offline pop-up dictionary for Android.</strong>
  </p>

  <p>
    <a href="https://github.com/DFortto/ABdict/releases/latest">
      <img src="https://img.shields.io/badge/Download_APK-Latest_Release-2EA44F?style=for-the-badge&logo=android&logoColor=white" alt="Download APK — Latest Release" />
    </a>
  </p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL v3" /></a>
    <img src="https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white" alt="Android API 26+" />
    <img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <a href="https://github.com/DFortto/ABdict/releases/latest"><img src="https://img.shields.io/badge/Version-1.0.10-orange" alt="Version 1.0.10" /></a>
  </p>
</div>

---

## Download

Download the official signed Android APK from the **[Latest Release](https://github.com/DFortto/ABdict/releases/latest)** page:

- **[`ABdict-v1.0.10.apk`](https://github.com/DFortto/ABdict/releases/latest/download/ABdict-v1.0.10.apk)** (`io.github.dfortto.abdict`)  
  Works via Android's text selection menu (**Define in ABdict** / `ACTION_PROCESS_TEXT`), the Share menu (**Share → ABdict** / `ACTION_SEND`), and standard e-book reader dictionary intents (`colordict.intent.action.SEARCH` / `ACTION_DEFINE`), with no invasive permissions (no Accessibility, Overlay, or Storage permissions).

---

## How to Install

1. **Download the APK:** Open the [Latest Release](https://github.com/DFortto/ABdict/releases/latest) page, expand **Assets** if collapsed, and tap `ABdict-v1.0.10.apk`.
2. **Allow APK installation (first time only):** Tap the downloaded file in your browser or file manager. If Android asks, tap **Settings** and enable **Allow from this source** (*Install unknown apps*) for your browser or file manager.
3. **Install & open ABdict:** Tap **Install** and open the app.
4. **Download your dictionaries:** Go to the **Dictionaries** tab → **Open Dictionaries Catalog** to download free offline dictionaries (**Wiktionary**, **Open StarDict**, **reader.dict**, **FreeDict**), or import your own StarDict / BGL / LD2 / TSV files.

> **Optional integrity check:** You can verify the APK against the [`SHA256SUMS.txt`](https://github.com/DFortto/ABdict/releases/latest/download/SHA256SUMS.txt) file included in the release **Assets**.

---

## Overview

**ABdict** opens directly as a **compact floating Material You card** over any browser, e-reader, PDF viewer, or messaging app—whether launched from your home screen, Android's text-selection menu (`ACTION_PROCESS_TEXT`), or **Share → ABdict** (`ACTION_SEND`).

Out of the box, ABdict ships with **Open English WordNet 2025** (~135,909 English entries with IPA pronunciations, definitions, usage examples, and synonyms, indexed asynchronously on first launch via WorkManager), includes a built-in **on-demand Open Dictionary Catalog** (**Wiktionary**, **Open StarDict**, **reader.dict**, and **FreeDict**) for downloading bilingual and monolingual offline dictionaries, and lets you import your own offline dictionaries in **Babylon (`.bgl`)**, **Lingoes (`.ld2`)**, **StarDict (`.tar.zst` / `.tar.xz` / `.tar.bz2` / `.tar.gz` / `.zip` / `.ifo` / `.dict.dz`)**, and **TSV (`.tsv` / `.tab` / `.tsv.gz`)** formats—all searched 100% locally via **SQLite FTS5**.

---

## Key Features

- **Compact Floating Pop-up Window (Phone, Tablet & Samsung DeX Ready)**
  - Opens instantaneously as a high-contrast Material You card (`24dp` rounded corners, zero jitter) with a capped definition viewport (~1 meaning at a time) and a sleek native vertical scrollbar when multiple meanings or dictionaries match.
  - Adapts seamlessly to **Samsung DeX (New & Classic)** and freeform/multi-window modes—filling standalone compact `420dp × 320dp` DeX windows while staying a clean floating card over DeX browsers when invoked via `ACTION_PROCESS_TEXT`.
- **Built-in Open Dictionary Catalog & Guided First-Launch Onboarding**
  - Browse and download free, open-source bilingual and monolingual dictionaries on demand from **Wiktionary StarDict** (`.tar.zst`), curated **Open StarDict** bilingual packages (`.zip` / `.tar.gz`, including **English ↔ Bengali**, **English ↔ Ukrainian**, **English ↔ Persian / Dari**, **Wolof → English**, and **Bambara → English**, alongside **Turkish**, **Somali**, and dozens of major world languages), **reader.dict** (`.zip`), and **FreeDict** (`.tar.xz`), with locale-aware sorting, multilingual search aliases, category chips (`Popular`, `Bilingual`, `Monolingual`, `All`), live download/indexing progress, and cancellation.
  - Clean first-launch onboarding lets new users download extra dictionaries or skip straight into the app (never blocking `ACTION_PROCESS_TEXT` instant lookups).
  - Privacy-respecting: `INTERNET` is used **only** when you explicitly browse or download from the catalog—zero analytics, zero ads, and zero background network activity.
- **Custom Dictionary Priority & Individual Enable/Disable Toggles**
  - Reorder installed dictionaries via native drag-and-drop (`DragHandle` with haptic feedback) in the **Dictionaries** tab—definitions and filter chips immediately follow your custom priority order.
  - Temporarily disable or re-enable any dictionary with a compact Material 3 `Switch` without deleting it.
- **Native Offline Audio Pronunciation (Android TTS) & Per-Dictionary Voices**
  - Pronounce any looked-up word with a single tap on the compact speaker button (`🔊`) right next to Copy and Favorites. Respects your configured Android TTS voice and regional accent (e.g., `en-GB`), and lets you bind a specific installed device voice to each dictionary from the `⋮` menu (**Pronunciation voices**) with inline audio preview (`🔊`) and `Offline` / `Online` labels.
- **Universal Android Text Selection (`ACTION_PROCESS_TEXT`) & Share (`ACTION_SEND`)**
  - Select any word or short phrase in any Android app and tap **"Define in ABdict"** from the floating context menu (with instant in-place replacement in editable fields), or tap **Share → ABdict** from any app, browser, or e-reader.
- **Saved Words with Highlighter Colors & 2-Column CSV Export**
  - Bookmark any entry with a single tap—newly saved words automatically receive a balanced random highlighter color (`Yellow`, `Green`, `Blue`, `Pink`, avoiding consecutive duplicates), with a compact 5-dot manual color picker (`None` included) and quick color filter dots.
  - Export your saved vocabulary anytime as an Excel/Sheets-ready UTF-8 BOM **2-column `.csv` spreadsheet** (`Word,Meaning`, RFC 4180 escaped) using Android's native Storage Access Framework (zero storage permissions).
- **Ultra-Fast Offline Search via Room 3 & SQLite FTS5**
  - Powered by `androidx.sqlite:sqlite-bundled` and Room 3 `@Fts5` external-content virtual tables (zero duplicate text storage on disk), `unicode61` diacritic-insensitive tokenization, and weighted `bm25()` ranking.
- **Multi-Format Streaming Dictionary Engine**
  - **Babylon (`.bgl`)**: GZIP payload streaming, legacy codepage decoding (`UTF-8`, `Windows-1252`, etc.), standard & extended 32-bit entry blocks, phonetics, and part-of-speech tags.
  - **Lingoes (`.ld2`)**: Disk-backed Zlib/Deflate streaming decompression, 10-byte offset index tables, cross-reference resolution, and multi-charset decoding.
  - **StarDict (`.tar.zst`, `.tar.xz`, `.tar.bz2`, `.tbz2`, `.tar.gz`, `.zip`, `.ifo`, `.dict.dz`)**: Streaming extraction with recursive subfolder discovery, zip-slip protection, and guaranteed temporary cache cleanup.
  - **Tab-Separated Values (`.tsv`, `.tab`, `.tsv.gz`)**: Lightweight plain-text and GZIP-compressed glossary streaming with `#key=value` metadata headers.
  - Background indexing via **WorkManager** in atomic **1,000-entry SQLite transactions** followed by FTS5 B-tree index optimization.
- **Cross-Reference Navigation (`bword://`) & Material You HTML Renderer**
  - Custom Compose HTML/XML renderer that strips legacy hardcoded `<font color>` and inline CSS colors, applying Material You colors and intercepting `bword://` / `entry://` links right inside the pop-up.
- **19-Language Localization (Android 13+ Per-App Language Ready)**
  - Follows the Android system language automatically and supports per-app language selection (`locales_config.xml`) across **19 locales**: English, Portuguese (`pt`, `pt-BR`), Spanish, French, German, Italian, Russian, Japanese, Korean, Simplified Chinese, Indonesian, Malay, Hebrew, Greek, Turkish, Arabic, Hindi, and Bengali.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language** | Kotlin `2.2.10` (Coroutines & Flow) |
| **UI & Design** | Jetpack Compose (`BOM 2026.06.00`), Material 3 (Dynamic Color & Expressive Motion) |
| **Database & Search** | AndroidX Room `3.0.3` (`@Fts5`, safe incremental schema migrations) + `androidx.sqlite:sqlite-bundled` (`2.7.0`) |
| **Background Work** | AndroidX WorkManager (`work-runtime-ktx 2.10.1`) |
| **Archive Streaming** | Java `GZIPInputStream` / `ZipInputStream`, Apache Commons Compress (`1.27.1`), `org.tukaani:xz` (`1.10`), `com.github.luben:zstd-jni` (`1.5.7-12`) |
| **Build & Shrinker** | Android Gradle Plugin `8.13.0`, KSP, R8 Hardening (`compileSdk 36`, `minSdk 26`, F-Droid clean `dependenciesInfo`) |
| **Testing** | JUnit 4 + Kotlinx Coroutines Test |

---

## Project Structure

```text
app/src/main/java/io/github/dfortto/abdict/
├── data/
│   ├── catalog/      # Multi-source Open Dictionary Catalog (Wiktionary, Open StarDict, reader.dict, FreeDict)
│   ├── export/       # Pure-Kotlin RFC 4180 UTF-8 BOM 2-column CSV exporter for Saved Words
│   ├── local/        # Room 3 AppDatabase (v7 migrations), DAOs, Entities, HighlightColor & @Fts5
│   ├── parser/       # BglParser, Ld2Parser, StarDictParser, multi-archive extractor & TsvParser
│   ├── repository/   # Streaming 1,000-entry transactional importer & FTS5 lookup repository
│   └── worker/       # WorkManager CoroutineWorker for background dictionary indexing
├── domain/parser/    # DictionaryParser interface, models & unified DictionaryParserRegistry
├── security/         # AppIntegrityChecker (install-source & optional SHA-256 signature check)
└── ui/
    ├── components/   # ABdictLogoIcon (Canvas), BabylonHtmlRenderer (bword://), FTS highlighter
    ├── onboarding/   # First-launch Material 3 onboarding with open dictionary catalog picker
    ├── popup/        # Unified PopupTranslateOverlay, SavedWords, Dictionaries, TtsVoices, Feedback & About
    ├── theme/        # Material You Dynamic Color & Expressive typography/shapes
    └── tts/          # Native Android TextToSpeech manager & per-dictionary voice selector
```

---

## Building from Source

### Prerequisites
- **JDK 17** or newer
- **Android SDK** (`API 36` platform & build-tools)

### Clone & Build

```bash
git clone https://github.com/DFortto/ABdict.git
cd ABdict
./gradlew assembleRelease
```

The generated release APK will be located at:
```text
app/build/outputs/apk/release/app-release.apk
```

For a debug build:
```bash
./gradlew assembleDebug
```

### Run JVM Unit Tests

```bash
./gradlew testDebugUnitTest
```

---

## License & Author

- **Author / Developer:** **DFortto**
- **Application License:** Distributed under the **GNU General Public License v3.0 (GPLv3)**. See [LICENSE](LICENSE) for the full license text.
- **Privacy Policy:** Offline-first with zero data collection and optional on-demand open dictionary downloads — see [PRIVACY_POLICY.md](PRIVACY_POLICY.md) or the [hosted policy page](https://dfortto.github.io/ABdict/privacy-policy.html).
- **Built-in English Dictionary Attribution:** Includes **Open English WordNet 2025** (`app/src/main/assets/default_dict/oewn_2025_en.tsvgz`, a GZIP-compressed TSV), created by the **Global WordNet Association** (derived from Princeton WordNet) and licensed under the **Creative Commons Attribution 4.0 International License ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/))**. Source: [globalwordnet/english-wordnet](https://github.com/globalwordnet/english-wordnet).
- **Optional Downloadable Catalog Sources:** **Wiktionary StarDict** (`xxyzz/wiktionary_stardict`, CC BY-SA 4.0), curated **Open StarDict** community packages (MIT / AGPL-3.0 / CC BY-SA 3.0), **reader.dict** (`reader-dict.com`, Wiktionary-based CC BY-SA), and **FreeDict** (`freedict.org`, open-source licenses per dictionary).
