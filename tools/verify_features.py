#!/usr/bin/env python3
"""
Lightweight, zero-dependency regression guard verifying that core user-facing features
documented in FEATURES.md remain wired up across Activities, layouts, and AndroidManifest.xml.

Run before opening a PR (and automatically in GitHub Actions CI):
    python3 tools/verify_features.py
"""

from __future__ import annotations

import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
JAVA_DIR = ROOT / "app" / "src" / "main" / "java" / "com" / "trust" / "acc"
RES_DIR = ROOT / "app" / "src" / "main" / "res"
MANIFEST = ROOT / "app" / "src" / "main" / "AndroidManifest.xml"
BUILD_GRADLE = ROOT / "app" / "build.gradle"

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


def read_text(path: pathlib.Path) -> str:
    if not path.is_file():
        raise FileNotFoundError(f"Missing required file: {path.relative_to(ROOT)}")
    return path.read_text(encoding="utf-8")


def check_manifest(errors: list[str]) -> list[str]:
    tree = ET.parse(MANIFEST)
    root = tree.getroot()
    app = root.find("application")
    if app is None:
        errors.append("AndroidManifest.xml: missing <application> element")
        return []

    launchers: list[str] = []
    activities: list[str] = []
    has_acc_view_intent = False
    has_acc_mime_intent = False

    for act in app.findall("activity"):
        name = act.attrib.get(f"{ANDROID_NS}name", "")
        short = name.rsplit(".", 1)[-1]
        if short:
            activities.append(short)
        for intent_filter in act.findall("intent-filter"):
            categories = [c.attrib.get(f"{ANDROID_NS}name", "") for c in intent_filter.findall("category")]
            actions = [a.attrib.get(f"{ANDROID_NS}name", "") for a in intent_filter.findall("action")]
            if "android.intent.category.LAUNCHER" in categories:
                launchers.append(short)
            if short == "NewHymnsActivity" and "android.intent.action.VIEW" in actions:
                patterns = [d.attrib.get(f"{ANDROID_NS}pathPattern", "") for d in intent_filter.findall("data")]
                mimes = [d.attrib.get(f"{ANDROID_NS}mimeType", "") for d in intent_filter.findall("data")]
                if any(".acc" in p for p in patterns):
                    has_acc_view_intent = True
                if "application/vnd.americandynamics.acc" in mimes and "application/x-zip-compressed" in [
                    d.attrib.get(f"{ANDROID_NS}mimeType", "")
                    for f in app.findall("activity")
                    for inf in f.findall("intent-filter")
                    for d in inf.findall("data")
                ]:
                    has_acc_mime_intent = True

    if launchers != ["MainActivity"]:
        errors.append(
            f"AndroidManifest.xml: expected MainActivity as sole LAUNCHER, found {launchers}"
        )
    if not has_acc_view_intent or not has_acc_mime_intent:
        errors.append(
            "AndroidManifest.xml: NewHymnsActivity must retain ACTION_VIEW filters for .acc, application/vnd.americandynamics.acc, and application/x-zip-compressed"
        )
    return activities


def check_gradle_version(errors: list[str]) -> None:
    text = read_text(BUILD_GRADLE)
    if not re.search(r'versionCode\s+\d+', text):
        errors.append("app/build.gradle: missing numeric versionCode")
    if not re.search(r'versionName\s+"[0-9]+\.[0-9]+\.[0-9]+"', text):
        errors.append('app/build.gradle: versionName must follow SemVer ("X.Y.Z")')
    if "junit:junit:" not in text:
        errors.append("app/build.gradle: missing JUnit testImplementation dependency")


def check_required_patterns(errors: list[str], activities: list[str]) -> None:
    # 1. Every declared Activity must keep edge-to-edge system bar handling
    for activity in activities:
        java_path = JAVA_DIR / f"{activity}.java"
        if not java_path.is_file():
            errors.append(f"AndroidManifest.xml declares {activity} but {java_path.relative_to(ROOT)} is missing")
            continue
        src = read_text(java_path)
        for token in ("SystemBarUtil.applyEdgeToEdge", "SystemBarUtil.updateSystemBarAppearance"):
            if token not in src:
                errors.append(f"{activity}.java: missing {token} (edge-to-edge system bars)")

    # 2. Core shipped feature invariants (see FEATURES.md)
    invariants: list[tuple[pathlib.Path, list[tuple[str, str]]]] = [
        (
            JAVA_DIR / "MainActivity.java",
            [
                ("btnTheme.setOnClickListener", "instant Light/Dark theme toggle"),
                ("btnTheme.setOnLongClickListener", "long-press theme reset to system default"),
                ("SavedActivity.class", "Saved bookmarks navigation"),
                ("BibleBooksActivity.class", "Holy Bible navigation"),
                ("preloadAllAsync", "background hymnal cache preloading on startup"),
                ("AssetUtil.preloadAsync", "background Bible index preloading on startup"),
                ("QuickJumpController.buildResults", "Concept B unified offline Quick-Jump omni-search"),
                ("OnBackPressedCallback", "Predictive-Back safe Quick-Jump overlay dismissal"),
                ("LastReadPrefs.getLastRead", "contextual Continue Reading/Singing chip"),
                ("applyEdgeToEdgeSplit", "true split edge-to-edge insets"),
            ],
        ),
        (
            JAVA_DIR / "BibleBooksActivity.java",
            [
                ("tabOt.setOnClickListener", "Old Testament tab handler"),
                ("tabNt.setOnClickListener", "New Testament tab handler"),
                ("STATE_TESTAMENT", "saved testament instance state"),
                ("etSearch.addTextChangedListener", "cross-testament live book search"),
                ("btnClearSearch", "clear search button"),
                ("layoutEmpty", "empty search state view"),
                ("GestureDetector", "horizontal OT/NT swipe detector"),
                ("dispatchTouchEvent", "touch dispatch for OT/NT swipe"),
                ("resolveSwipeTestament", "OT/NT swipe direction and search guard"),
            ],
        ),
        (
            JAVA_DIR / "BibleReaderActivity.java",
            [
                ("FLAG_KEEP_SCREEN_ON", "keep screen awake while reading scripture"),
                ("GestureDetector", "horizontal chapter swipe detector"),
                ("dispatchTouchEvent", "touch dispatch for chapter swipe"),
                ("btnPrevChapter.setOnClickListener", "bottom bar previous chapter button"),
                ("btnNextChapter.setOnClickListener", "bottom bar next chapter button"),
                ("showChapterJumpDialog", "5-column chapter jump modal"),
                ("setOnItemLongClickListener", "long-press verse options menu"),
                ("btnBookmark.setOnLongClickListener", "long-press bookmark star -> View All Bookmarks"),
                ("btnVersionSelector.setOnClickListener", "translation & parallel mode picker"),
                ("showTranslationDropdownPopup", "compact parallel view dropdown selector"),
                ("SWAP 1ST & 2ND", "one-tap parallel view swap button"),
                ("bg_verse_highlighted", "unified high-contrast verse highlight styling"),
                ("btnAa.setOnClickListener", "typography & theme popover"),
                ("isParallelMode", "flexible parallel view mode"),
            ],
        ),
        (
            JAVA_DIR / "EfikHymnsActivity.java",
            [
                ("btnKeypadMode.setOnClickListener", "123/ABC numeric keypad toggle"),
                ("btnClearSearch", "clear search button"),
                ("layoutEmpty", "empty search state view"),
                ("searchHymnsRanked", "4-tier ranked hymn search"),
                ("resolveExactHymnJumpMatch", "exact hymn-number keyboard submit jump"),
                ("hideKeyboardOnScroll", "auto-dismiss keyboard when scrolling list"),
                ("normalizeEfik", "Efik diacritic normalization"),
            ],
        ),
        (
            JAVA_DIR / "SocHymnsActivity.java",
            [
                ("btnKeypadMode.setOnClickListener", "123/ABC numeric keypad toggle"),
                ("btnClearSearch", "clear search button"),
                ("layoutEmpty", "empty search state view"),
                ("searchHymnsRanked", "4-tier ranked hymn search"),
                ("resolveExactHymnJumpMatch", "exact hymn-number keyboard submit jump"),
                ("hideKeyboardOnScroll", "auto-dismiss keyboard when scrolling list"),
            ],
        ),
        (
            JAVA_DIR / "NewHymnsActivity.java",
            [
                ("btnImport.setOnClickListener", "add/import hymn entry point"),
                ("btnClearSearch", "clear search button"),
                ("layoutEmpty", "empty search state view"),
                ("handleImportUri", ".acc/.json pack import handler"),
                ("hideKeyboardOnScroll", "auto-dismiss keyboard when scrolling list"),
                ("searchHymnsRanked", "ranked hymn search"),
            ],
        ),
        (
            JAVA_DIR / "TypographyHelper.java",
            [
                ("BottomSheetDialog", "live-preview bottom sheet for Aa typography"),
            ],
        ),
        (
            JAVA_DIR / "LyricsActivity.java",
            [
                ("FLAG_KEEP_SCREEN_ON", "keep screen awake while singing hymns"),
                ("GestureDetector", "horizontal hymn swipe detector"),
                ("dispatchTouchEvent", "touch dispatch for hymn swipe"),
                ("btnShare.setOnClickListener", "share or copy hymn action"),
                ("formatHymnForShare", "clean plain-text hymn share formatting"),
                ("animatePageTurn", "reduced-motion-aware directional swipe transition"),
                ("btnBookmark.setOnLongClickListener", "long-press bookmark star -> SavedActivity"),
                ("btnAa.setOnClickListener", "typography popover"),
            ],
        ),
        (
            JAVA_DIR / "NewLyricsActivity.java",
            [
                ("FLAG_KEEP_SCREEN_ON", "keep screen awake while singing or viewing sheet music"),
                ("GestureDetector", "horizontal hymn swipe detector"),
                ("dispatchTouchEvent", "touch dispatch for hymn swipe"),
                ("btnShare.setOnClickListener", "share or copy hymn action"),
                ("formatHymnForShare", "clean plain-text hymn share formatting"),
                ("animatePageTurn", "reduced-motion-aware directional swipe transition"),
                ("pdfContainer.getVisibility() == View.VISIBLE", "disable swipe while viewing PDF score"),
                ("openPdfScoreView", "PDF musical score view toggle"),
                ("btnBookmark.setOnLongClickListener", "long-press bookmark star -> SavedActivity"),
            ],
        ),
        (
            JAVA_DIR / "PdfRendererHelper.java",
            [
                ("Bitmap.Config.ARGB_8888", "ARGB_8888 bitmap required by PdfRenderer.Page.render()"),
                ("OutOfMemoryError", "OOM fallback for high-res PDF pages"),
            ],
        ),
        (
            JAVA_DIR / "PdfPageAdapter.java",
            [
                ("setImageDrawable(null)", "safe drawable reset without blank 1:1 placeholder"),
                ("setMinimumHeight", "non-zero loading placeholder height"),
            ],
        ),
        (
            JAVA_DIR / "AssetUtil.java",
            [
                ("cleanVerseText", "live scripture footnote/marker sanitization"),
                ("ensureBibleDatabaseLocked(appContext)", "off-UI-thread Bible DB warmup in preloadAsync"),
            ],
        ),
        (
            JAVA_DIR / "ZoomableRecyclerView.java",
            [
                ("ZoomLinearLayoutManager", "1:1 zoomed vertical scroll scaling"),
                ("dy / scaleFactor", "zoomed vertical scroll delta normalization"),
            ],
        ),
        (
            RES_DIR / "layout" / "verse_row.xml",
            [
                ('includeFontPadding="false"', "calibrated first-line Crimson Pro spacing"),
            ],
        ),
        (
            RES_DIR / "layout" / "lyrics.xml",
            [
                ("@drawable/ic_share", "consistent custom vector share icon"),
            ],
        ),
        (
            RES_DIR / "layout" / "new_lyrics.xml",
            [
                ("com.trust.acc.ZoomableRecyclerView", "zoomable PDF score recycler view"),
                ('includeFontPadding="false"', "calibrated first-line Crimson Pro spacing"),
                ("@drawable/ic_share", "consistent custom vector share icon"),
            ],
        ),
        (
            RES_DIR / "mipmap-anydpi-v26" / "ic_launcher.xml",
            [
                ("@drawable/ic_launcher_monochrome", "Android 13+ monochrome themed launcher icon"),
            ],
        ),
    ]

    for file_path, checks in invariants:
        try:
            content = read_text(file_path)
        except FileNotFoundError as exc:
            errors.append(str(exc))
            continue
        rel = file_path.relative_to(ROOT)
        for token, description in checks:
            if token not in content:
                errors.append(f"{rel}: missing '{token}' ({description})")


def check_assets_and_release_packs(errors: list[str]) -> None:
    import hashlib
    import json
    import sqlite3
    import zipfile

    assets_dir = ROOT / "app" / "src" / "main" / "assets"
    idx_path = assets_dir / "bible_index.json"
    if idx_path.is_file():
        books = {b["id"]: b for b in json.loads(read_text(idx_path)).get("books", [])}
        if books.get(230, {}).get("name_en") != "Psalms":
            errors.append("bible_index.json: book 230 canonical name_en must be 'Psalms'")
        if books.get(260, {}).get("name_en") != "Song of Solomon":
            errors.append("bible_index.json: book 260 canonical name_en must be 'Song of Solomon'")
        if books.get(610, {}).get("name_efi") != "1 ŊWED TIMOTHY":
            errors.append("bible_index.json: book 610 name_efi must be '1 ŊWED TIMOTHY'")

    # Guard 1: Zero subdot vowels (ọ/ẹ/ị/ụ) in bible_bilingual.db Efik verses
    db_asset = assets_dir / "bible_bilingual.db"
    if db_asset.is_file():
        con = sqlite3.connect(f"file:{db_asset}?mode=ro", uri=True)
        try:
            subdot_count = con.execute(
                "SELECT COUNT(*) FROM verses WHERE "
                "efi LIKE '%\u1ecd%' OR efi LIKE '%\u1ecc%' OR "
                "efi LIKE '%\u1eb9%' OR efi LIKE '%\u1eb8%' OR "
                "efi LIKE '%\u1ecb%' OR efi LIKE '%\u1eca%' OR "
                "efi LIKE '%\u1ee5%' OR efi LIKE '%\u1ee4%'"
            ).fetchone()[0]
            if subdot_count != 0:
                errors.append(
                    f"bible_bilingual.db: found {subdot_count} Efik verse(s) with non-Efik subdot vowels (ọ/ẹ/ị/ụ)"
                )
        finally:
            con.close()

    # Guard 2: No numbered stanza ends with a verbatim duplicate of its own [CHORUS]/[REFRAIN]
    def _norm_block(lines: list[str]) -> str:
        return re.sub(r"\s+", " ", re.sub(r"[^\w\s]", " ", " ".join(lines).lower())).strip()

    for hymn_file in ("soc_hymns.json", "efik_hymns.json", "new_hymns.json"):
        h_path = assets_dir / hymn_file
        if not h_path.is_file():
            continue
        for hymn in json.loads(read_text(h_path)):
            blocks = [b.strip() for b in re.split(r"\n\s*\n", str(hymn.get("Lyrics", "")).strip()) if b.strip()]
            choruses = []
            stanzas = []
            for b in blocks:
                lines = [ln.strip() for ln in b.splitlines() if ln.strip()]
                if not lines:
                    continue
                if re.match(r"^\[(CHORUS|REFRAIN)\]$", lines[0], re.I) and len(lines) > 1:
                    choruses.append(lines[1:])
                elif re.match(r"^\d+\.$", lines[0]) and len(lines) > 1:
                    stanzas.append((lines[0], lines[1:]))
            # Guard 3: No consecutive numbered stanzas with identical lyrics
            for idx in range(len(stanzas) - 1):
                lbl_a, lines_a = stanzas[idx]
                lbl_b, lines_b = stanzas[idx + 1]
                norm_a = _norm_block(lines_a)
                if len(norm_a) >= 20 and norm_a == _norm_block(lines_b):
                    errors.append(
                        f"{hymn_file}: '{hymn.get('Title')}' has consecutive duplicate stanzas ({lbl_a} and {lbl_b})"
                    )
            if not choruses:
                continue
            c_lines = choruses[0]
            c_norm = _norm_block(c_lines)
            if len(c_lines) < 2 or len(c_norm) < 20:
                continue
            for v_lbl, s_lines in stanzas:
                if len(s_lines) > len(c_lines) and _norm_block(s_lines[-len(c_lines):]) == c_norm:
                    errors.append(
                        f"{hymn_file}: '{hymn.get('Title')}' stanza {v_lbl} ends with a duplicate of its [CHORUS]/[REFRAIN]"
                    )

    hb_pack = ROOT / "releases" / "acc_hymns_and_bibles.acc"
    if hb_pack.is_file():
        db_asset = assets_dir / "bible_bilingual.db"
        soc_asset = json.loads(read_text(assets_dir / "soc_hymns.json"))
        new_asset = json.loads(read_text(assets_dir / "new_hymns.json"))
        with zipfile.ZipFile(hb_pack, "r") as zf:
            pack_db_sha = hashlib.sha256(zf.read("bible_bilingual.db")).hexdigest()
            asset_db_sha = hashlib.sha256(db_asset.read_bytes()).hexdigest()
            if pack_db_sha != asset_db_sha:
                errors.append(
                    "releases/acc_hymns_and_bibles.acc: embedded bible_bilingual.db is stale vs assets/bible_bilingual.db"
                )
            manifest = json.loads(zf.read("hymns.json").decode("utf-8"))
            pack_soc = [{k: v for k, v in h.items() if k != "category"} for h in manifest.get("soc", [])]
            pack_new = [{k: v for k, v in h.items() if k != "category"} for h in manifest.get("new", [])]
            if pack_soc != soc_asset:
                errors.append(
                    "releases/acc_hymns_and_bibles.acc: embedded soc hymns are stale vs assets/soc_hymns.json"
                )
            if pack_new != new_asset:
                errors.append(
                    "releases/acc_hymns_and_bibles.acc: embedded new hymns are stale vs assets/new_hymns.json"
                )

    scores_pack = ROOT / "releases" / "acc_musical_scores.acc"
    if scores_pack.is_file():
        new_with_pdf = [
            h for h in json.loads(read_text(assets_dir / "new_hymns.json")) if str(h.get("PDF_File", "")).strip()
        ]
        with zipfile.ZipFile(scores_pack, "r") as zf:
            manifest = json.loads(zf.read("hymns.json").decode("utf-8"))
            pack_new = [{k: v for k, v in h.items() if k != "category"} for h in manifest.get("new", [])]
            if pack_new != new_with_pdf:
                errors.append(
                    "releases/acc_musical_scores.acc: embedded new hymns are stale vs assets/new_hymns.json"
                )


def main() -> int:
    errors: list[str] = []
    for doc in ("AGENTS.md", "FEATURES.md"):
        if not (ROOT / doc).is_file():
            errors.append(f"Missing required project guardrail file: {doc}")

    activities = check_manifest(errors)
    check_gradle_version(errors)
    check_required_patterns(errors, activities)
    check_assets_and_release_packs(errors)

    if errors:
        print("FEATURE GUARD FAILED — potential regressions detected:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print(f"Feature guard passed ({len(activities)} activities + all core shipped invariants verified).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
