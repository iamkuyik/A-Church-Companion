# A Church Companion (ACC) ☩

[![Release](https://img.shields.io/badge/Release-v1.6.0-8B2635.svg?style=flat-square)](https://github.com/iamkuyik/A-Church-Companion/releases)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-2D5D4B.svg?style=flat-square)](https://developer.android.com)
[![License: MIT](https://img.shields.io/badge/License-MIT-D4AF37.svg?style=flat-square)](LICENSE)

> *"Speaking to one another in psalms and hymns and spiritual songs, singing and making melody in your heart to the Lord."*  
> — **Ephesians 5:19**

**A Church Companion (ACC)** is an open-source, offline-first worship companion created for the Church of Christ (`com.trust.acc.open`). Designed for clarity, focus, and speed during worship services, Bible classes, and private devotion, ACC pairs an offline public-domain bilingual Holy Bible with classic public-domain hymnals, extensible `.acc` hymn & sheet-music packs, and a distraction-free *Sacred Editorial* design system.

---

## ✦ Core Features

### 📖 Public-Domain Bilingual Holy Bible (Edisana Ŋwed Abasi & English)
* **Zero-Latency Offline SQLite Engine:** Compact (`13.0 MB`, warmed asynchronously off the UI thread), primary-key-ordered (`WITHOUT ROWID`) offline SQLite database covering all 66 books (31,102 verses) across three public-domain texts (expandable up to 5 translations via `.acc` packs):
  * **Ŋwed Abasi (EFI)** — Classic traditional Efik Bible
  * **King James Version (KJV)**
  * **Bible in Basic English (BBE)**
* **Flexible Single & Parallel Reading:** Pair any two translations side-by-side (with compact dropdown selectors and 1-tap `⇅ SWAP 1ST & 2ND`) or read any single translation full-width.
* **Verse Actions:** Long-press any verse to compare all installed translations, bookmark & highlight, copy, or share a formatted citation.
* **Smart Navigation:** Cross-testament book search (with `Psalms`/`Psalm` and `Song of Solomon`/`Song of Songs` aliases) and horizontal OT/NT swipe, quick chapter grid, bottom `‹ PREV CH.` / `CHAPTER X OF Y ▾` / `NEXT CH. ›` bar, 5-column Chapter Jump modal, and horizontal chapter swiping.

### 🎶 Public-Domain Hymnals & Extensible `.acc` Packs
1. **Classic Hymns (Songs of the Church Starter — 115 Hymns):**
   * Pre-1925 public-domain Christian hymns with fixed hymn-number primary IDs, styled `[CHORUS]` and `[REFRAIN]` headers, and ranked number/title/lyrics search.
2. **Ŋwed Ikwọ (Traditional Efik Hymnal — 512 Hymns):**
   * Traditional Efik hymnal texts with accented diacritics (`ŋ`, `ɔ`, `ẹ`, `ọ`, `ụ`) and diacritic-tolerant search.
3. **Spiritual Songs & Custom Packs (12 Starter Hymns + Unlimited Imports):**
   * Manual hymn creation, custom hymnal editing, and single-file `.acc` / `.hymn` / `.json` import & export via the `+` button in **New Hymns** so congregations can load their own licensed hymnals, Bibles, and sheet music privately offline.

### 🎼 On-Demand Zoomable Sheet Music Viewer
* **Single Lightweight APK (`~6.9 MB` release):** No bundled PDF bloat—musical scores are loaded on demand when a user imports an `.acc` score pack.
* **Crisp Score Reader:** Lazy-loaded background rendering via Android `PdfRenderer` (`ARGB_8888` on warm parchment) with smooth pinch-to-zoom, double-tap zoom, and 1:1 2D panning in `ZoomableRecyclerView`.
* **Zero Network Permissions:** ACC never requests `INTERNET` permission; `.acc` packs are imported locally via Android's document picker or opened directly from Files / Downloads / messaging apps.

### 🕯️ Sacred Editorial Liturgical UI
* **Sanctuary-Tuned Themes:** Hymnal Parchment (Light), Midnight Sanctuary (Dark), and System Auto (applied consistently even on cold-start file opens), plus keep-screen-on and scroll-position preservation during reading and singing.
* **Typography Controls:** Subsets of *Crimson Pro* & *JetBrains Mono* (SIL OFL-1.1) with instant font-family, size, and theme switching via the `Aa` popover.

---

## 🛠️ Tech Stack & Architecture

* **Language:** Java (JDK 17)
* **Build System:** Gradle 8.13 with Android Gradle Plugin (AGP) 8.12.0
* **Minimum / Target SDK:** Android 8.0 (API 26) → Android 14 (API 34)
* **Optimization:** R8 code minification + resource shrinking, glyph-subsetted TTF fonts, WebP Adaptive Icons, `WITHOUT ROWID` SQLite Bible engine, streaming Zip-Safe `.acc` importer, shared background I/O executor

---

## 🚀 Building & Packaging

### Prerequisites
* Android Studio (or command-line Android SDK)
* JDK 17
* Android SDK Platform 34 & Build Tools 34.0.0

### Build Commands

```bash
# Run feature guard & unit tests
python3 tools/verify_features.py
./gradlew testDebugUnitTest --no-daemon

# Build Release APK (R8 minified & resource-shrunk)
./gradlew assembleRelease

# Build Debug APK
./gradlew assembleDebug

# Optional: Build split congregation .acc packs (hymns+bibles and/or PDF scores)
python3 tools/build_scores_pack.py --mode both --pdf-source /path/to/pdfs --out-dir releases

# Clean build artifacts
./gradlew clean
```

---

## 📜 Documentation & Licensing
* **[FEATURES.md](FEATURES.md)** — Shipped feature contract & behavior checklist
* **[CHANGELOG.md](CHANGELOG.md)** — Version history (`v1.0.0` → `v1.6.0`)
* **[LICENSE](LICENSE)** — Application source code licensed under the **MIT License**
* **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)** — Font licenses (SIL OFL-1.1), third-party library attributions, and public-domain content details
* **[SECURITY.md](SECURITY.md)** — Security practices and vulnerability reporting

---

*“To God be the glory, great things He hath done.”*
