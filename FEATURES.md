# Shipped Feature Contract

This file is the source of truth for user-facing behaviors in A Church Companion (ACC).
**Rule:** Do not remove or regress any feature listed under **Shipped on `main`** unless explicitly requested. Update this file whenever a feature is added, restored, or intentionally changed.

---

## Shipped on `main` (v1.7.0)

### App Shell & System Chrome
- **`AccApplication`**: Applies saved light/dark/system theme (`theme_prefs`) on every cold start (including deep-link file opens) and provides a sized low-priority daemon `ioExecutor()` (3–4 threads).
- **`MainActivity` *(Concept B — Instant-Access Worship Hub, sole `LAUNCHER` in `AndroidManifest.xml`)*:**
  - Calm masthead pairing `Church of Christ` + `A Church Companion` with tonal `48dp` vector controls: `btnSaved` (with live bookmark count badge) and `btnTheme` (1-tap Light/Dark vector toggle; long-press resets to System Default).
  - Unified offline **Omni-Search Bar** (`barOmniSearch`) + Antique Gold `[123]` quick-numeric shortcut (`btnQuickNumeric`) launching an inline **Quick-Jump Overlay** (`QuickJumpController`) searching all 66 Bible books/scripture references (e.g., `John 3:16`) and all 3 hymnals simultaneously with `OnBackPressedCallback` Predictive-Back dismissal.
  - Contextual **Continue Reading/Singing** chip (`chipResume` via `LastReadPrefs`) + `Saved` quick-access chip (`chipSaved`).
  - Four thumb-reachable `MaterialCardView` medallion destinations (`button4` Holy Bible, `button1` Songs of the Church, `button2` Ŋwed Ikwọ, `button3` New Hymns & Scores) displaying dynamic counts loaded asynchronously from `AssetUtil` and `HymnRepository`, plus a whisper-quiet Ephesians 5:19 footer colophon.
  - Triggers one-shot asynchronous background preloading of all 3 hymnals + PDF score index (`HymnRepository.preloadAllAsync()`), Bible index + SQLite DB (`AssetUtil.preloadAsync()`), and bookmarks (`SavedManager.preloadAsync()`).
- **True Split Edge-to-Edge & System Gesture Guards (`SystemBarUtil`)**: Every Activity uses `SystemBarUtil.applyEdgeToEdgeSplit(...)` (`topBar` absorbs status bar, scrolling lists set `clipToPadding="false"` behind nav bar, `BibleReaderActivity` bottom bar fills edge-to-edge) and `updateSystemBarAppearance(...)` in `onResume` (with subtle API 26 Light nav-bar scrim). Horizontal swipe detectors ignore outer system back-gesture zones (`isOutsideSystemGestureEdge`).
- **Sacred Editorial Motion, Predictive Back & Accessibility (`UiFlowUtil`, `ActionSheetUtil`, Concept B Palette)**: M3 `emphasized-decelerate` `220ms` page turns, `0.985x` tactile press feedback, API 34+ `overrideActivityTransition()` preserving Predictive Back (with `windowAnimationStyle` fallback for API 26–33), themed `BottomSheetDialog` action menus (`ActionSheetUtil`), WCAG-verified Light/Dark contrast tokens (`colorControlBorder` >= 3.0:1, reading prose >= 10:1), `12sp` minimum text size, `48dp` minimum touch targets, and `sw600dp` tablet padding across list screens.
- **Keep-Screen-On (`FLAG_KEEP_SCREEN_ON`)**: Enabled in `BibleReaderActivity`, `LyricsActivity`, and `NewLyricsActivity` so the screen stays awake during worship and reading.

### Holy Bible
- **`BibleBooksActivity`**:
  - Sticky Old Testament (`tabOt`, `id < 470`) and New Testament (`tabNt`, `id >= 470`) pill tabs with TalkBack `setSelected` state, saved instance state (`STATE_TESTAMENT`), and preserved per-testament scroll positions.
  - Horizontal swipe (`GestureDetector` + `dispatchTouchEvent` with `ACTION_CANCEL`) to switch between Old Testament (swipe left → NT) and New Testament (swipe right → OT) when search is empty (ignores touches starting inside `etSearch`).
  - Live search (`etSearch`) across **both** Old and New Testaments (English + Efik with diacritic and `ng`/`n` normalization, plus aliases for `Psalms`/`Psalm` and `Song of Solomon`/`Song of Songs`), with 1-tap `48dp` Clear Search (`✕`), auto-hide keyboard on list scroll, and empty-search state (`layoutEmpty` + `btnClearEmpty`).
  - Fast scroll enabled on book list; tapping a book opens `BibleChaptersActivity`.
- **`BibleChaptersActivity`**:
  - Full-width chapter grid for the selected book; tapping a chapter opens `BibleReaderActivity`.
- **`BibleReaderActivity`**:
  - Offline SQLite Bible reader (`AssetUtil` + `BibleVersion`) supporting dynamic detection of installed translations (`efi`, `kjv`, `rsv`, `bbe`, `niv`) off the UI thread with live read-time text sanitization (`AssetUtil.cleanVerseText` stripping `[N]`/`[]` footnotes, BBE `\ch:v\` tags, and RSV backticks).
  - Single-translation view and compact **Parallel View** picker (1st & 2nd translation dropdown popup selectors + one-tap `⇅ SWAP 1ST & 2ND` button) via `btnVersionSelector`; secondary parallel text renders upright with a subtle left border for calm legibility.
  - Bottom chapter navigation bar (`‹ PREV CH.` / `CHAPTER X OF Y ▾` / `NEXT CH. ›`, font-scale resilient), 5-column **Chapter Jump** modal (also accessible by tapping the focusable book/chapter header title), and horizontal swipe (`GestureDetector` + `dispatchTouchEvent` with `ACTION_CANCEL`) bounded by `AssetUtil.getBookChapterCount`, with subtle reduced-motion-aware directional page-turn transitions (`UiFlowUtil.animatePageTurn`) and light tick haptics. *(Top-right `☰` menu removed intentionally since every action has a dedicated control.)*
  - Chapter bookmark toggle on tap (`btnBookmark`); **long-press** on bookmark star opens `SavedActivity` ("View All Bookmarks").
  - Live-preview **Typography & Theme bottom sheet** (`btnAa` via `TypographyHelper`, low-scrim `BottomSheetDialog` with drag handle and selection haptics), calibrated `crimson_pro_regular.ttf` metrics, WCAG AA contrast palettes, responsive tablet reading margins (`values-sw600dp/dimens.xml`), and `includeFontPadding="false"` across scripture and hymn text views.
  - Verse actions on **long-press** (`setOnItemLongClickListener`): Compare Translations dialog, unified **Bookmark & Highlight Verse** (high-contrast `bg_verse_highlighted` card + 5dp accent spine + `★ BOOKMARKED` badge), Copy Verse, Share Verse.
  - Preserves chapter and scroll position across configuration/theme changes (`STATE_CHAPTER`, `STATE_SCROLL_INDEX`, `STATE_SCROLL_TOP`) and scrolls to `target_verse` when opened from a verse bookmark.

### Hymnals & Sheet Music
- **`EfikHymnsActivity` & `SocHymnsActivity`**:
  - Async hymn loading via `HymnRepository` + debounced 4-tier ranked search (`HymnRepository.searchHymnsRanked`: exact number → number prefix → title → lyrics) with Efik diacritic & `ng`/`n` normalization (`EfikHymnsActivity.normalizeEfik`), exact-number / single-match keyboard submit jump (`UiFlowUtil.resolveExactHymnJumpMatch`), auto-hide keyboard on list scroll, `48dp` Clear Search (`✕`), and empty-search state.
  - `123` / `ABC` numeric keypad mode toggle (`btnKeypadMode`) and fast scroll.
- **`NewHymnsActivity`**:
  - Async hymn loading, alphabetical sorting, ranked search with auto-hide keyboard on scroll, `48dp` Clear Search (`✕`), and empty-search state.
  - Create custom hymn modal (`btnImport` / `+`) and offline export/import of `.acc`, `.hymn`, and `.json` packs (`*/*` document picker, fixed hymn-number primary IDs for numbered hymnals, `PDF_File` preservation on lyric-only updates, and preview dialog).
  - Deep-link `ACTION_VIEW` intent filters in `AndroidManifest.xml` for `application/vnd.americandynamics.acc`, `application/x-zip-compressed`, `.acc`, `.hymn`, and `.json` files (rejects `.apk` safely).
- **`LyricsActivity`**:
  - Horizontal swipe (`GestureDetector` + `dispatchTouchEvent`) for Previous / Next Hymn with subtle reduced-motion-aware directional page-turn transitions (`UiFlowUtil.animatePageTurn`) and light tick haptics.
  - Editorial lyrics formatting (`formatHymnLyrics`: Antique Gold `[CHORUS]`, `[REFRAIN]`, and stanza numbers, muted italic parenthetical echoes), clean plain-text Share / Copy Hymn (`btnShare` via `formatHymnForShare` & custom `ic_share` vector), live-preview typography bottom sheet (`btnAa`), hymn bookmark toggle (`btnBookmark`) with haptic long-press to open `SavedActivity`.
- **`NewLyricsActivity` + `PdfRendererHelper` + `PdfPageAdapter` + `ZoomableRecyclerView`**:
  - Lyrics view with horizontal swipe for Previous / Next Hymn (disabled while viewing PDF score so pan/zoom works cleanly) with subtle directional page-turn transitions and clean Share / Copy Hymn button (`btnShare` via `formatHymnForShare`).
  - Toggle between Lyrics and zoomable PDF Musical Score (`ZoomableRecyclerView` with pinch-to-zoom, double-tap zoom, and 1:1 zoomed vertical scrolling/panning) whenever the hymn's PDF score is installed locally (score bar hidden cleanly when not installed; all imports go through `+` in `NewHymnsActivity`).
  - `PdfRendererHelper` renders strictly with `Bitmap.Config.ARGB_8888` on warm parchment background (capped at 1800px wide with OOM fallback).
  - `PdfPageAdapter` clears recycled images with `setImageDrawable(null)` and keeps a non-zero loading placeholder height.

### Saved Bookmarks
- **`SavedActivity` & `SavedManager`**:
  - Unified list of saved Bible chapters (`bible`), Bible verses (`bible_verse`), and hymns (`soc`, `efik`, `new`) using stable title/reference IDs.
  - Tap opens the exact hymn, chapter, or target verse; long-press prompts to remove bookmark.

---

## Pending Restoration from Unmerged `v1.3.2` (`ACC` PR #1: `feat/sacred-editorial-optimizations`)

All selected features from `v1.3.2` (`24b1705`) have been restored via focused PRs (with non-selected items documented below so future contributors know the deliberate UX decisions):

- [x] **OT / NT horizontal swipe** in `BibleBooksActivity` (swipe left/right between Old Testament and New Testament when search is empty).
- [x] **Clear-search (`✕`) button & empty search state** across `BibleBooks`, `EfikHymns`, `SocHymns`, and `NewHymns` (+ **Share / Copy Hymn** button in `LyricsActivity` & `NewLyricsActivity`).
- [ ] **In-app `# 123` Hymn Quick-Dial modal** *(skipped intentionally — existing `123`/`ABC` keyboard toggle covers numeric lookup)*.
- [x] **Keep-Screen-On (`FLAG_KEEP_SCREEN_ON`)** in `BibleReaderActivity`, `LyricsActivity`, and `NewLyricsActivity` (+ **Startup background preloading** in `MainActivity`).
- [x] **Bible Reader bottom `‹ PREV CH.` / `CHAPTER X OF Y ▾` / `NEXT CH. ›` bar & 5-column Chapter Jump modal** (+ top-right `☰` menu removed; hymn reader bottom bar skipped intentionally to preserve reading space).
- [x] **Parallel View compact dropdown selectors (`SELECT ▾`) & one-tap `⇅ SWAP 1ST & 2ND` button** in the Bible translation picker dialog.
- [x] **Unified high-contrast verse bookmark + highlight styling** (`bg_verse_highlighted.xml` + `bg_verse_pill.xml` + inline `★ BOOKMARKED` badge).
- [x] **Crimson Pro `head.yMax` font metrics fix (`includeFontPadding="false"`) & Bible/Hymn text cleanup** (`AssetUtil.cleanVerseText` + 12 SoC OCR lyric fixes).
