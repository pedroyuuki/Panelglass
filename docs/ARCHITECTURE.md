# System Architecture Guide

Panelglass is a single-activity Android application built with Kotlin, Jetpack Compose, and Dagger Hilt. This document specifies the architectural layers, system requirements, runtime components, storage schemas, concurrency models, and security boundaries.

For step-by-step translation execution, see [FLOW.md](FLOW.md). For vision models and OCR pipelines, see [DETECTION_AND_OCR.md](DETECTION_AND_OCR.md).

---

## Contents

- [Architectural Principles](#architectural-principles)
- [System Requirements & Test Traceability](#system-requirements--test-traceability)
  - [Functional Requirements (FR)](#functional-requirements-fr)
  - [Non-Functional Requirements (NFR)](#non-functional-requirements-nfr)
- [Module Topology & Dependency Boundaries](#module-topology--dependency-boundaries)
- [Runtime Component Interactions](#runtime-component-interactions)
- [AI Translation Engine Subsystem](#ai-translation-engine-subsystem)
- [Persistence, Schemas & Backup Architecture](#persistence-schemas--backup-architecture)
- [Concurrency, Watchdogs & Memory Budgets](#concurrency-watchdogs--memory-budgets)
- [Security Model & Sandboxing](#security-model--sandboxing)
- [Verification & Test Suites](#verification--test-suites)

---

## Architectural Principles

1. **Translate the Composited Screen:** Panelglass never scrapes or downloads comic image files behind the reader's back. It snapshots the hardware-accelerated viewport, ensuring compatibility with any comic reader site (canvas rendering, blob URLs, encrypted tiles).
2. **Single Pipeline Entry Point:** Every reader pixel transformation flows through `TranslationPipeline`; the Studio uses its detect and translate halves (`detectStudioPage`, `translateRegions`) and draws with its own renderer.
3. **Native Overlays over DOM Modification:** Translations are rendered as native WebP image patches pinned in page coordinates over the WebView. The webpage's DOM is never manipulated for comic translation.
4. **Deterministic Engine Routing:** An engine never silently falls back to another provider; engine failures surface typed errors (`EngineFailure`).
5. **Zero Secret Leakage:** User API keys are stored exclusively in the Android Keystore-backed encrypted storage and are never logged or exposed.

---

## System Requirements & Test Traceability

Every requirement maps directly to automated unit test evidence ([TESTING.md](TESTING.md)) or manual device verification checks.

### Functional Requirements (FR)

#### 1. Web Reader & Translation
| ID | Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **FR-1** | Open any web page over HTTPS; HTTP schemes are upgraded; all other schemes are blocked. | `WebUrlTest`, `NavigationPolicyTest` |
| **FR-2** | **Start** translates the visible screen: text is detected, read, translated, erased, and lettered in place. | `TranslationPipelineTest`, `RegionRendererTest`; Phone verification |
| **FR-3** | Rendered translations remain anchored to the artwork during scrolling, zooming, and dynamic layout shifts. | `PatchAnchorTest`; Phone verification |
| **FR-4** | Captures trigger automatically after settled scrolling, image download completion, page turns, and device rotation. | `ContentChangeTest`, `TranslationPipelineTest`; Phone verification |
| **FR-5** | **Re-translate** forces a fresh engine translation, bypassing cached patches. | `TranslationPipelineTest` |
| **FR-6** | Source language follows the page language (JA, KO, ZH) unless a site-specific override is configured. | `SessionLanguagesTest` |
| **FR-7** | Sound effects support *Keep* and *Replace* modes; unreadable effects are erased only when Replace is active. | `SfxDictionaryTest`, `DetectionStageTest`, `RetiredSfxModeTest` |
| **FR-8** | **Translate page** translates visible DOM HTML text; **Show original** restores original text. | `PageTranslatorTest`; Phone verification |

#### 2. Translation Engines & Quality
| ID | Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **FR-9** | Engine selection: Google Translate (ML Kit), Gemini (API key), Qwen 2.5 1.5B, or Gemma 4 E2B. Hardware-unsupported engines are hidden. | `EnginePickerTest`, `SettingsViewModelTest`, `ProviderEngineTest` |
| **FR-10** | Missing keys or provider outages return explicit typed `EngineFailure` instances; engines never swap silently. | `RegistryAndQwenTest`, `OfflineEnginesTest`, `HttpFailureWireTest` |
| **FR-11** | CJK language packs are pre-fetched on initial setup; other languages download on demand. | `LanguagePackStoreTest`, `GoogleTranslateEngineTest`, `StartupTasksTest` |
| **FR-12** | Character glossaries, pronoun tracking, and translation notes apply per series and trigger cache invalidation. | `SeriesMemoryTest`, `SeriesResolverTest`, `TranslationNotesTest`, `SettingsRepositoryTest` |

#### 3. Library, Bookmarks & Content Filtering
| ID | Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **FR-13** | Bookmarked sites store HTTPS addresses, custom language pairs, pin states, and ad-blocking rules. | `LibraryViewModelTest`, `LibraryScreenTest`, `SiteMatchTest` |
| **FR-14** | History tracks up to 15 recent visits with single or bulk removal. | `LibraryScreenTest` |
| **FR-15** | Ad, tracker, and popup hosts are blocked via daily-refreshed blocklists. | `BlockListTest`, `BlockListRepositoryTest`, `NavigationPolicyTest`, `SameSiteTest` |

#### 4. Studio (Local Chapters)
| ID | Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **FR-16** | Import comic archives (CBZ, ZIP, 7z, PDF, raw images) with `ComicInfo.xml` metadata extraction. | `StudioImporterTest`, `ImportViewModelTest`, `ArchiveImporterTest`, `ImageImporterTest`, `FolderChaptersTest` |
| **FR-17** | Chapter background translation service with progress notifications (Pause, Resume, Cancel) and crash recovery. | `StudioTranslatorTest`, `RunNotificationsTest`; Phone verification |
| **FR-18** | Interactive bubble review editor: source/translation editing, bubble creation, deletion, undo/redo. | `ReviewSavingTest`, `ReviewPanelsTest`, `PageCanvasGestureTest` |
| **FR-19** | Clean and letter comic pages: custom fonts, typography styling, bubble reshaping, and LaMa inpainting. | `PageCleanerTest`, `StudioRendererTest`, `SfxRendererTest`, `ReviewPanelsTest` |
| **FR-20** | Export translated or clean text-free chapters as CBZ, ZIP, or image sequences with `ComicInfo.xml`. | `StudioExporterTest`, `ExportViewModelTest`, `ExportScreenTest`, `ExportNamesTest` |
| **FR-21** | Font manager supporting bundled typography and custom TTF, OTF, and TTC user fonts. | `FontCatalogueTest`, `FontsViewModelTest` |

#### 5. App & Settings
| ID | Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **FR-22** | Manage on-device models (manga-ocr, LaMa, LLMs) and clear cached storage per manga. | `SystemDownloadsQueueTest`, `SettingsScreenTest` |
| **FR-23** | Daily GitHub release checks; downloads, verifies SHA-256, and hands APK to package installer. | `AppUpdatesTest`, `ReleaseInfoTest`, `UpdateDialogTest`; Phone verification |
| **FR-24** | Localized in 16 UI languages with RTL layout support and 4 theme variants, each in a light and a dark version (Light / Dark / Follow the phone). | `AppLocaleTest`, `SettingsScreenTest`, `PanelglassColorsTest` |
| **FR-25** | Settings › Backup & restore saves sites, glossaries, series notes and translation notes to a JSON file and merges them back; API keys and other settings are never included. | `AppBackupTest`, `SettingsBackupTest` |

---

### Non-Functional Requirements (NFR)

#### 1. Security & Privacy
| ID | Non-Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **NFR-1** | Zero Panelglass backend. App communicates strictly with user-visited sites, Gemini API, Hugging Face, Google ML Kit, and GitHub releases. | Code review; `OfflineEnginesTest` |
| **NFR-2** | Strict HTTPS: cleartext traffic is disabled, mixed content is refused. | `ManifestPolicyTest`, `WebUrlTest` |
| **NFR-3** | API keys are encrypted at rest with hardware-backed Android Keystore keys (AES-GCM); logs never hold secrets or page URLs. | `SecureKeyStoreInstrumentedTest`; Code review |
| **NFR-4** | Automated cloud backups and device-to-device transfers are disabled (`data_extraction_rules.xml`). Uninstall leaves zero data. | `ManifestPolicyTest` |
| **NFR-5** | Downloaded models are verified against hardcoded SHA-256 hashes; update APKs are verified before installation. | `ModelPinningTest`, `SystemDownloadsIntegrityTest`, `ReleaseInfoTest` |
| **NFR-6** | Web pages cannot reach app APIs: zero JavaScript interfaces, disabled local file access, frozen helper bridges. | `NavigationPolicyTest`, `LlmContractTest`; Code review |
| **NFR-7** | Untrusted input bounds: zip-slip path protection, memory caps on page-script replies (1 MB) and blocklists (32 MB). | `ArchiveImporterTest`, `ImageImporterTest`, `StudioDaoTest`, `BlockListRepositoryTest` |

#### 2. Reliability & Performance
| ID | Non-Functional Requirement | Test / Verification Evidence |
|---|---|---|
| **NFR-8** | Fully offline operation when on-device models/packs are installed. | `OfflineEnginesTest`, `StudioExporterTest` |
| **NFR-9** | Pipeline watchdogs: 50 s timeout per translate group in the reader, 240 s in Studio. Rate-limited replies are retried up to 3×, overloaded ones (HTTP 500/502/503/504/529) up to 2×, on the same engine. | `TranslationPipelineTest`, `StudioTranslatorTest`, `HttpFailureWireTest` |
| **NFR-10** | Downloads survive app termination using system `DownloadManager`. | `SystemDownloadsQueueTest`; Phone verification |
| **NFR-11** | Room database schema migrations are fully tested and backwards-compatible. | `Migration3To4Test`, `Migration4To5Test`, `UnmigratedVersionsTest` |
| **NFR-12** | Edits auto-save within 400 ms of typing; interrupted imports leave zero partial records. | `ReviewSavingTest`, `ImportViewModelTest`, `StudioImporterTest` |
| **NFR-13** | Main thread is never blocked: async model initialization, pre-warming, and isolated stage concurrency limits. | Code review; Phone verification |
| **NFR-14** | One on-device LLM loaded at a time; released when UI is hidden; CPU fallback for <6 GB RAM devices. | `RegistryAndQwenTest`, `SettingsViewModelTest`; [MEMORY_USAGE.md](MEMORY_USAGE.md) |
| **NFR-15** | Cloud tokens capped at 300+120 per bubble (max 8,192); notes capped at 500 characters. | `LlmContractTest`, `TranslationNotesTest` |
| **NFR-16** | Compatible with Android 12+ (minSdk 31, targetSdk 35); adaptive layout above 600 dp. | `WidthClassTest`; Build config |

---

## Module Topology & Dependency Boundaries

Dependencies strictly flow downwards. Feature modules never depend on other feature modules.

```mermaid
flowchart TD
    app[":app"]
    
    subgraph Features["Feature Modules"]
        browser[":feature:browser"]
        library[":feature:library"]
        settings[":feature:settings"]
        studio[":feature:studio"]
    end
    
    subgraph Core["Core Modules"]
        pipeline[":core:pipeline"]
        engine[":core:engine"]
        ocr[":core:ocr"]
        render[":core:render"]
        ui[":core:ui"]
        data[":core:data"]
        model[":core:model"]
    end

    app --> browser & library & settings & studio
    browser --> pipeline & engine & ocr & ui & data
    studio --> pipeline & render & engine & ocr & ui & data
    settings --> engine & ocr & ui & data
    library --> ui & data
    
    pipeline --> engine & ocr & render & data
    render --> ocr
    engine --> data
    ocr --> data
    data --> model
    ui --> model & render
```

### Module Responsibilities

| Module | Core Purpose | Key Classes & Interfaces |
|---|---|---|
| `:core:model` | Pure Kotlin domain vocabulary (zero Android dependencies) | `Lang`, `EngineId`, `EngineFailure`, `TextLine`, `TextRegion`, `RegionKind`, `TranslateConfig`, `Settings`, `Site`, `GlossaryEntry`, `Pronoun` |
| `:core:data` | SQLite storage, encrypted secrets, model downloads, backup engine | `PanelglassDb`, `SettingsRepository`, `SecureKeyStore`, `PatchCache`, `SystemDownloads`, `GlossaryRepository`, `AppBackup` |
| `:core:engine` | AI engine registry, LLM prompt builders, HTTP clients, SFX dictionary | `TranslationEngine`, `EngineRegistry`, `EngineRetry`, `BatchingTranslator`, `LlmContract`, `GeminiEngine`, `LocalLlmEngine`, `SfxDictionary` |
| `:core:ocr` | Visual text detection, OCR recognition, candidate clustering | `ComicTextDetector`, `MissedTextDetector`, `MangaOcrRecognizer`, `MlKitCropRecognizer`, `RegionBuilder`, `RegionClassifier` |
| `:core:render` | Inpainting, text erasing, balloon fitting, font typesetting | `TextEraser`, `RegionRenderer`, `PatchEncoder`, `BalloonFit`, `TextFit`, `PageCleaner`, `StudioRenderer`, `SfxRenderer`, `StudioFonts` |
| `:core:pipeline` | End-to-end translation pipeline, watchdog timers, cache lookups | `TranslationPipeline`, `RegionOfInterest`, `PipelineDump`, `TileDetection` |
| `:core:ui` | Design system, Compose components, typography, 16 UI translations | `PanelglassTheme`, `Tokens`, `EnginePicker`, `ApiKeyDialog`, `SeriesMemorySheet`, `FontBrowser` |
| `:feature:browser`| Reader WebView, surface capture, patch overlay, whole-page scanner | `ReaderScreen`, `ReaderViewModel`, `ScreenTranslate`, `ContentChange`, `MangaWebViewClient`, `NewWindows`, `mt.js`, `pt.js` |
| `:feature:studio` | Manga chapter import, background translation service, review editor | `StudioTranslator`, `ReviewViewModel`, `StudioImporter`, `StudioExporter`, `StudioRunService`, `PageComposer` |
| `:feature:library`| Bookmarked sites, history, series overrides | `LibraryScreen`, `HistoryScreen`, `LibraryViewModel` |
| `:feature:settings`| Engines, model management, translation notes, storage, backup & restore, updates | `SettingsScreen`, `SettingsViewModel` |
| `:app` | Application class, Hilt dependency root, navigation host, update dialog | `MainActivity`, `PanelglassApp`, `UpdateHost` |

---

### Theming: four themes, light and dark

`AppTheme` (Default, Panel Pop, Soft Bloom, Paper & Ink) and `ThemeMode` (Light, Dark, Follow the phone; default
Follow) are independent settings in `SettingsRepository`, so there are eight looks. `colorsFor(theme, dark)` returns
one of eight `PanelglassColors` palettes; `PanelglassTheme(theme, dark)` provides it (`LocalPanelglassColors`,
`LocalDarkTheme`) and a Material `colorScheme` built from it (`darkColorScheme` in dark), so dialogs, sheets, text
fields, switches and menus follow. `MainActivity` resolves Follow with `isSystemInDarkTheme()` (live) and flips the
status and navigation bar icons with `enableEdgeToEdge`. Screens never branch on the mode: they read **roles** from
`Tokens`.

Some roles exist because `Ink` and `Bg` swap places in dark and a colour used as a surface must not: `chrome` /
`chromeRaised` / `onChrome` (the reader's top and bottom bars, dark in both modes), `onYellow` (text and icons on the
accent, dark on the bright accents and light on Paper & Ink's indigo), `outline` / `badge` (Panel Pop's bold outlines
and banner, near-black in light and light ink in dark), `onTile` (letters on a pale tile) and `glow` (Soft Bloom's
glow, which replaces a shadow that does not show on a dark page). Text on an `Ink` fill uses `Card`, never a fixed
white. The Appearance page previews each theme card in the mode in force. Backups do not carry the theme or the mode.
Pages and patches over manga are not themed.

## Runtime Component Interactions

```mermaid
flowchart LR
    subgraph Browser["feature:browser"]
        WV["WebView + mt.js"]
        VM["ReaderViewModel"]
        OV["Patch Overlay"]
        WC["MangaWebViewClient"]
    end
    
    subgraph Pipeline["core:pipeline & core:ocr"]
        TP["TranslationPipeline"]
        DET["ComicTextDetector"]
        OCR["manga-ocr / ML Kit"]
        REN["RegionRenderer"]
    end
    
    subgraph EngineData["core:engine & core:data"]
        ENG["EngineRegistry"]
        PC[("PatchCache")]
        DB[("Room Database")]
    end

    WV -->|"PixelCopy + viewportMap()"| VM
    VM -->|"translate(bitmap, ROI)"| TP
    TP --> DET --> OCR
    TP --> ENG
    TP --> REN
    TP <--> PC
    TP -->|"Rendered patches"| VM --> OV
    WC -->|"Navigation Guard"| WV
    DB --> VM
```

- **`ReaderViewModel`**: Manages the reading session, the active `WebView` instance, dynamic zoom/scroll calculations, and triggers captures.
- **`mt.js` Bridge**: Injected via `WebViewCompat.addDocumentStartJavaScript` as a frozen, read-only object. Reports visible image coordinates and excludes floating website menus.
- **`MangaWebViewClient`**: Evaluates all network requests against daily-refreshed ad/tracker blocklists and enforces strict same-origin navigation rules.
- **`StudioRunService`**: Foreground service (`specialUse`) that keeps batch manga translation running while the app is in the background, obeying device temperature, battery saver, and charging constraints.

---

## AI Translation Engine Subsystem

| Engine | `EngineId` | Execution Runtime | Visual Crop Input |
|---|---|---|---|
| **Google Gemini** | `GEMINI` | Cloud API (User Key) | **Yes:** Direct image crops (multimodal transcription + translation) |
| **Custom AI** | `CUSTOM` | Self-hosted OpenAI endpoint | **No:** Text-only (reads via on-device OCR) |
| **Google Translate** | `GOOGLE` | On-Device (ML Kit) | **No:** Text-only |
| **Qwen 2.5 1.5B** | `QWEN15_LOCAL` | On-Device (LiteRT-LM) | **No:** Text-only |
| **Gemma 4 E2B** | `GEMMA4_LOCAL` | On-Device (LiteRT-LM, 8 GB+ RAM) | **No:** Text-only |

### Per-Site Engine & Model
A site card can carry its own engine and model. The value flows `Site.model` → `TranslateConfig.model` → `TranslateRequest.model` → the engines, which use it instead of the global model when it is not empty; `SettingsResolve` picks the site's value over the global one. `PatchCache` appends `|m:<model>` to the key when a model is set, so two models never share patches. Models are never downloaded or chosen silently: an engine still fails with a typed `EngineFailure` rather than falling back.

### Custom AI Endpoint Guardrails
- **HTTPS Enforcement:** Only secure HTTPS addresses are accepted.
- **Address Sanitization:** Pasted `.../chat/completions` paths are stripped to the base hostname; requests are formatted strictly as `<base>/chat/completions`.
- **Self-Contained Retries:** If a home server returns malformed JSON, `LlmContract.salvage` re-requests missing items in a self-contained prompt (`selfContainedRetry`).

### LiteRT-LM On-Device Execution
- **GPU OpenCL Backend:** LiteRT-LM loads OpenCL dynamically. Manifest declarations (`<uses-native-library>`) ensure compatibility with Android 12+ vendor drivers.
- **CPU Backend Fallback:** Automatically activated for Qwen on devices with less than 6 GB RAM, keeping weights memory-mapped to conserve RAM.

---

## Persistence, Schemas & Backup Architecture

| Data Entity | Storage Mechanism | Schema / Retention Notes |
|---|---|---|
| **Sites & History** | Room (`PanelglassDb`, v7) | Last 15 history entries; `sites` also holds the favorite flag, folder id, per-site model and reading progress (chapter address and title, image key, offset, scroll fraction); `MIGRATION_5_6` adds those columns, keeps every site and turns a pinned site into a favorite |
| **Folders** | Room (`FolderDao`, table `folders`, v6) | One level of site folders (name and sort order); a site points to its folder by id. At the root, folders and sites outside any folder share one `sortOrder` sequence (a tie lists the folder first); the Sites list is free-order: `SiteRepository.reorder` rewrites `sortOrder = index` for the visible list in one transaction with partial updates, a new site or folder goes after the highest `sortOrder` of both tables, and a site moved into a folder (or out to the root) goes last there. The root list is built by the pure `rootItems`; the drop decision (into a folder's middle band vs insert at an index) is the pure `dropDecision` in `feature/library`. No migration was needed |
| **Glossary & Pronouns** | Room (`GlossaryDao`) | Scoped by series; max 60 chars per term |
| **Series Context Notes** | Room (`SeriesNotesDao`) | Scoped by series; max 500 chars |
| **App Settings** | Jetpack DataStore | Keyed preferences, update flags, export choices |
| **API Keys** | `SecureKeyStore` | AES-GCM encrypted via hardware Android Keystore |
| **Patch Bitmaps** | `PatchCache` (Disk LRU) | Keyed by image hash, engine, font, and notes digest |
| **Translation Memo** | Room (`TranslationMemoDao`, table `translation_memo`, v7) | Source text → translation, so a bubble translated once is never sent to the engine again (the patch cache is keyed by a viewport's pixels and practically never hits while scrolling). Key: SHA-256 of `TextNorm.memoText` (width-folded, whitespace collapsed, punctuation kept), dialogue vs SFX, source and target language, engine, model, `SeriesResolver.digest` and `TranslationPipeline.MEMO_VERSION` (bump it when a prompt changes); continuity context is not part of it. At most 20 000 rows, least recently used (`usedAt`) evicted 1 000 past the cap at a time, `usedAt` refreshed on hits. `MIGRATION_6_7` only creates the table. Cleared and measured with the page cache in Settings › Storage; never in a backup |
| **Model Weights** | App-specific external storage | Pinned commit downloads verified via SHA-256 |

### Fast Reader Translation: Memo, Streaming and Markers
- **Memo first (`TranslationPipeline.translateGroups`, reader only):** before any engine call, every region with on-device source text (not `unread`, not unreadable, not an SFX — the SFX dictionary and cache answer those) is looked up in the memo in one query. Hits are rendered at once; only misses are sent, a group with nothing left makes no call (and takes no permit or watchdog), and engine results are written back on the pipeline's background scope, skipping a "translation" equal to the source (an engine that answered nothing). The memo lives in the pipeline rather than `BatchingTranslator` because its key needs the resolved config and series digest, and a hit must be rendered through the pipeline's render path before the single on-device translate permit is even requested. `bypassCache` (Re-translate) skips reads and overwrites. The Studio does not use it.
- **Per-bubble streaming (on-device LLMs only):** `LiteRtLmRunner` calls the engine's `done(soFar)` on the runtime's callback thread for every streamed piece. `LocalLlmEngine.translateChunk` re-reads the reply only when a new line was closed, asks the pure `LocalPrompt.finishedItems` which items are final (the lines a newline closed, read and filtered exactly as `LocalPrompt.parse` does: echo, stray script, unwanted number, first occurrence) and hands each new one to `TranslationEngine.translate(req, onItem)` once; the last line, and each per-item retry, are handed on when they return. `BatchingTranslator` maps the item to every region sharing it (de-duplication) and calls `TranslateJob.onItem`; the pipeline's callback only `trySend`s into an unbounded `Channel`, and the pipeline coroutine renders from it while the engine call runs in a child `async`. Each region renders once (a `done` flag per region); on a failure or cancellation the items already received are still rendered under `NonCancellable`. The final translations, context pairs, cache write and `PageResult` are those of the whole reply. Cloud engines and ML Kit use the default `translate(req, onItem)`, which ignores the callback.
- **"Translating" markers:** `translate(onRegions = …)` reports the text boxes about to be translated (after ROI and done filtering, before the engine). `ReaderViewModel` keeps them in `ScreenSession.pending` as `PendingBubble`s (CSS pixels with an `Anchor`, like patches, tagged with their capture's number), drops the ones a new patch covers by half or more (`resolvedBy`), and drops a capture's markers when it ends, however it ends; Stop, clear, page change and re-capture drop them all. `ScreenOverlayLayer` draws a ring outside the text box and a three-dot badge above its top-end corner, pulsing (static with the animator scale at 0). They are never captured: `ScreenSession.capturing` hides them around `captureViewport`, and the capture waits (≤150 ms) for a frame the overlay reports as drawn without them; the gesture `contentChanged` check masks them like patches.

### Reading Position & the Bridge
The reader remembers where each library site was being read through two read-only calls on the injected `__mt` helper: `__mt.readingSpot()` returns the image at the top of the viewport (its key, the offset into it and the scroll fraction) and `__mt.findAnchor(key)` returns that image's top in page CSS pixels, or null while it is not there yet. Both only read the DOM and layout; they change nothing on the page and download no image, so the principle that comic images are never fetched still holds. The page still gets no JavaScript interface (NFR-6).

### Backup & Restore Architecture (`AppBackup.kt`)
Panelglass includes zero automated cloud syncing. A backup also carries folders, each site's model and its reading progress. Instead, users can export and restore their data manually:
- **Export:** Saves saved sites, series glossaries, pronouns, and translation notes to a user-selected JSON file via `CreateDocument` (no storage permissions required).
- **Validation:** On import (`OpenDocument`), files are strictly verified for schema format, version compatibility, and size limits before parsing.
- **Safe Transactional Merge:** Restoring runs in a single Room transaction: a site with the same address, or a glossary term or series note with the same series and source, is updated; everything else is added; nothing is deleted. Addresses go through `WebUrl.https` and every text is capped as on save. API keys and other settings are never part of a backup.

---

## Concurrency, Watchdogs & Memory Budgets

### Pipeline Concurrency Throttling
To prevent CPU and GPU starvation, pipeline stages enforce isolated concurrency caps:
- **Bitmap Decode:** Max 2 concurrent tasks
- **Vision Detection:** Max 2 concurrent tasks
- **Cloud Translation:** Max 6 concurrent network requests
- **On-Device Translation:** Max 1 sequential task (strictly single-threaded)
- **Patch Rendering:** Max 2 concurrent tasks

### Stage Watchdogs
Every pipeline stage is monitored by a **50-second watchdog timer** in the reader (240 s in the Studio, where an on-device model can need minutes per group). If a stage hangs, only that specific image fails with a typed error; the rest of the application remains responsive.

### Memory Pruning & Budgets
- **Continuous Reading:** The page's patches are kept under a 96 MB budget (the farthest from the viewport are dropped first), so scrolling back shows them without translating again. A settled scroll never cancels a capture that is running: the next viewport is captured when it ends.
- **Whole-Page Scan:** Patches are retained under a **96 MB** decoded bitmap memory budget (`PAGE_PATCH_BUDGET_BYTES`). When exceeded, the most distant patches are dropped first.
- **Memory Pressure Handling (`onTrimMemory`):** From `TRIM_MEMORY_RUNNING_LOW`, idle manga-ocr, LaMa and on-device LLM sessions are released. Once the UI is hidden (`onHidden`) an idle LLM goes at once; one that is mid-translation goes 5 s after its last call (`releaseGraceMs`). All reload lazily on the next call.

---

## Security Model & Sandboxing

- **Network Security:** Cleartext HTTP is globally blocked in the network security config.
- **Android Keystore:** API keys reside in private encrypted storage; decrypted bytes exist in memory only during the active HTTP request.
- **Prompt Sanitization:** Untrusted web text is framed strictly as data in LLM prompts, never as instructions.
- **WebView Isolation:** No JavaScript interfaces are bound to the WebView. Local file access is disabled.
- **Update Verification:** Update APKs must originate from this GitHub repository and must match the published `.sha256` checksum before being passed to Android's installer.

---

## Verification & Test Suites

| Test Suite | Execution Command | Scope |
|---|---|---|
| **JVM Unit Tests** | `./gradlew testDebugUnitTest :core:model:test` | All 1059 JVM unit tests across all modules (MockWebServer, Robolectric). |
| **Coverage Report** | `./gradlew jacocoUnitTestReport` | Line and branch coverage via JaCoCo. |
| **Secure KeyStore Test** | `./gradlew :core:data:connectedDebugAndroidTest` | Real Android Keystore AES-GCM round-trip on hardware. |
| **Pipeline Device Test**| `./gradlew :core:pipeline:connectedDebugAndroidTest` | End-to-end screen capture, detection, and rendering on device. |
