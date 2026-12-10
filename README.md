<div align="center">
  <img src="docs/abdict-logo.svg" width="112" height="112" alt="ABdict — Alexandria Library Logo" />

  <h1>ABdict</h1>

  <p>
    <strong>An instant, lightweight, ad-free, and open-source Material You Expressive pop-up offline dictionary for Android.</strong>
  </p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL v3" /></a>
    <img src="https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white" alt="Android API 26+" />
    <img src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Version-1.0.4-orange" alt="Version 1.0.4" />
  </p>
</div>

---

## Overview

**ABdict** turns dictionary lookups on Android into a frictionless, zero-distraction experience. Instead of switching apps, waiting for heavy screens to load, or dealing with network latency and ads, ABdict opens directly as a **translucent floating Material You Expressive card**—whether launched from your home screen or invoked straight from Android's universal text-selection menu (`ACTION_PROCESS_TEXT`) over any browser, e-reader, PDF viewer, or messaging app.

Out of the box, ABdict ships with the complete open-source **Open English WordNet 2025** (~135,900 English entries with IPA pronunciations, definitions, usage examples, and synonyms, indexed asynchronously on first launch via WorkManager) and lets you import massive offline dictionaries in **Babylon (`.bgl`)**, **Lingoes (`.ld2`)**, **StarDict (`.ifo` / `.dict.dz` / `.tar.bz2` / `.tbz2`)**, and **TSV (`.tsv` / `.tab` / `.tsv.gz`)** formats, indexed locally via **SQLite FTS5**.

---

## Key Features

- **Instant Floating Pop-up Window (Phone, Tablet & Samsung DeX Ready)**
  - Opens instantaneously as a high-contrast opaque Material You card (`24dp` rounded corners, zero jitter) over a `45%` dim backdrop on phones and full-screen tablets (`320dp–460dp` responsive width, equal-width top tabs `[ 🔍 ]`, `Saved Words`, `Dictionaries`).
  - Automatically adapts to **Samsung DeX (New & Classic)** and freeform/multi-window modes by filling the compact `420dp × 320dp` resizable desktop window cleanly without outer gray borders.
- **Native Offline Audio Pronunciation (Android TTS)**
  - Pronounce any looked-up word with a single tap on the compact speaker button (`🔊`) right next to Copy and Favorites, powered by lazily initialized Android `TextToSpeech` with automatic dictionary language selection and zero extra permissions.
- **Universal Android Text Selection (`ACTION_PROCESS_TEXT`)**
  - Select any word or short phrase in any Android app and tap **"Define in ABdict"** from the floating context menu.
  - Supports instant in-place word replacement when invoked from editable text fields.
- **Dynamic Material You Expressive Design**
  - Adapts seamlessly to your wallpaper palette (`dynamicLightColorScheme` / `dynamicDarkColorScheme`) with physics-based spring animations.
  - Custom Alexandria Library + book-and-ribbon vector **Adaptive Icon** (including a negative-space monochrome layer for Android 13+ themed icons) and a `Canvas`-drawn internal `ABdictLogoIcon` mapped live to `MaterialTheme.colorScheme` tokens.
- **Ultra-Fast Offline Search via Room 3 & SQLite FTS5**
  - Powered by `androidx.sqlite:sqlite-bundled` and Room 3 `@Fts5` external-content virtual tables (zero duplicate text storage on disk).
  - Diacritic- and case-insensitive `unicode61` tokenization (`remove_diacritics 2`), weighted `bm25()` relevance ranking with exact-headword boosting, and highlighted `snippet()` excerpts.
- **Multi-Format Streaming Dictionary Engine**
  - **Babylon (`.bgl`)**: GZIP payload streaming, metadata & legacy codepage decoding (`UTF-8`, `Windows-1252`, etc.), standard (`1`, `7`, `10`) and extended 32-bit (`11`) entry blocks, phonetics, and part-of-speech tags.
  - **Lingoes (`.ld2`)**: Disk-backed Zlib/Deflate streaming decompression, 10-byte offset index tables, cross-reference resolution, and `UTF-8` / `UTF-16LE` / `UTF-16BE` / `EUC-JP` decoding without loading whole archives into RAM.
  - **StarDict (`.tar.bz2`, `.tbz2`, `.ifo`, `.dict.dz`, `.stardict.zip`)**: Streaming `BZip2CompressorInputStream` + `TarArchiveInputStream` extraction to temporary cache storage with guaranteed `finally` cleanup.
  - **Tab-Separated Values (`.tsv`, `.tab`, `.tsv.gz`)**: Lightweight plain-text and GZIP-compressed glossary streaming with `#key=value` metadata headers.
  - Background indexing via **WorkManager** in atomic **1,000-entry SQLite transactions** followed by FTS5 B-tree index optimization.
- **Cross-Reference Navigation (`bword://`) & Material You HTML Renderer**
  - Custom Compose HTML/XML renderer that strips legacy hardcoded `<font color>` and inline CSS colors from older Babylon/Lingoes dictionaries, applying Material You colors and intercepting `bword://` / `entry://` links to look up clicked words right inside the pop-up.
- **Saved Words (Favorites)**
  - Bookmark any entry with a single tap on the Material 3 star button, filter your saved vocabulary in real time, and tap any saved item to reopen its full definition.
- **Multilingual UI (Per-App Language Ready)**
  - Complete localization in **English** (default) and **Brazilian Portuguese (`pt-BR`)**, configured with `locales_config.xml` for Android 13+ per-app language preferences.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language** | Kotlin `2.2.10` (Coroutines & Flow) |
| **UI & Design** | Jetpack Compose (`BOM 2026.06.00`), Material 3 (Dynamic Color & Expressive Motion) |
| **Database & Search** | AndroidX Room `3.0.3` (`@Fts5`) + `androidx.sqlite:sqlite-bundled` (`2.7.0`) |
| **Background Work** | AndroidX WorkManager (`work-runtime-ktx 2.10.1`) |
| **Archive Streaming** | Java `GZIPInputStream` / `InflaterInputStream` + Apache Commons Compress (`1.27.1`) |
| **Build & Shrinker** | Android Gradle Plugin `8.13.0`, KSP, R8 Hardening (`compileSdk 36`, `minSdk 26`) |
| **Testing** | JUnit 4 + Kotlinx Coroutines Test |

---

## Project Structure

```text
app/src/main/java/io/github/dfortto/abdict/
├── data/
│   ├── local/        # Room 3 AppDatabase, DAOs, Entities, @Fts5 table & query sanitizer
│   ├── parser/       # BglParser, Ld2Parser, StarDictParser, TarBz2StarDictExtractor, TsvDictionaryParser
│   ├── repository/   # Streaming 1,000-entry transactional importer & FTS5 lookup repository
│   └── worker/       # WorkManager CoroutineWorker for background dictionary indexing
├── domain/parser/    # DictionaryParser interface, models & unified DictionaryParserRegistry
├── security/         # AppIntegrityChecker (install-source & optional SHA-256 signature check)
└── ui/
    ├── components/   # ABdictLogoIcon (Canvas), BabylonHtmlRenderer (bword://), FTS highlighter
    ├── popup/        # Unified PopupTranslateOverlay, SavedWords, Dictionaries, Feedback & About dialogs
    ├── theme/        # Material You Dynamic Color & Expressive typography/shapes
    └── tts/          # Native Android TextToSpeech manager with automatic locale resolution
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
./gradlew assembleDebug
```

The generated debug APK will be located at:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### Run JVM Unit Tests

```bash
./gradlew testDebugUnitTest
```

---

## License & Author

- **Author / Developer:** **DFortto**
- **Application License:** Distributed under the **GNU General Public License v3.0 (GPLv3)**. See [LICENSE](LICENSE) for the full license text.
- **Privacy Policy:** 100% offline with zero data collection — see [PRIVACY_POLICY.md](PRIVACY_POLICY.md).
- **Built-in English Dictionary Attribution:** Includes **Open English WordNet 2025** (`app/src/main/assets/default_dict/oewn_2025_en.tsvgz`, a GZIP-compressed TSV), created by the **Global WordNet Association** (derived from Princeton WordNet) and licensed under the **Creative Commons Attribution 4.0 International License ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/))**. Source: [globalwordnet/english-wordnet](https://github.com/globalwordnet/english-wordnet).
