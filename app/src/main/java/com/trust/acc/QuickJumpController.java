package com.trust.acc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-JVM testable cross-collection Quick-Jump query engine powering the Concept B Worship Hub.
 * Reuses BibleBooksActivity.matchesBookSearch(), EfikHymnsActivity.normalizeEfik(),
 * and HymnRepository.searchHymnsRanked() with zero duplicated ranking logic.
 */
public final class QuickJumpController {

    private static final Pattern SCRIPTURE_REF_PATTERN =
            Pattern.compile("^([1-3]?\\s*[a-zA-Z\\p{L}][a-zA-Z\\p{L}\\s.]*?)\\s+(\\d{1,3})(?::(\\d{1,3}))?$");
    private static final Pattern PURE_HYMN_NUMBER_PATTERN = Pattern.compile("^([0-9]+[a-zA-Z]?)$");

    private QuickJumpController() {}

    public static final class ScriptureRef {
        public final String bookQuery;
        public final int chapter;
        public final String verse;

        ScriptureRef(String bookQuery, int chapter, String verse) {
            this.bookQuery = bookQuery;
            this.chapter = chapter;
            this.verse = verse;
        }
    }

    public static final class QuickJumpResult {
        public static final String KIND_BIBLE_CHAPTER = "bible_chapter";
        public static final String KIND_BIBLE_BOOK = "bible_book";
        public static final String KIND_SOC = "soc";
        public static final String KIND_EFIK = "efik";
        public static final String KIND_NEW = "new";

        public final String kind;
        public final String badgeLabel;
        public final String title;
        public final String subtitle;
        public final HashMap<String, Object> item;
        public final int targetChapter;
        public final String targetVerse;

        public QuickJumpResult(String kind, String badgeLabel, String title, String subtitle,
                               HashMap<String, Object> item, int targetChapter, String targetVerse) {
            this.kind = kind;
            this.badgeLabel = badgeLabel;
            this.title = title;
            this.subtitle = subtitle;
            this.item = item;
            this.targetChapter = targetChapter;
            this.targetVerse = targetVerse;
        }
    }

    static ScriptureRef parseScriptureReference(String rawQuery) {
        if (rawQuery == null) return null;
        String trimmed = rawQuery.trim();
        if (trimmed.isEmpty()) return null;
        Matcher m = SCRIPTURE_REF_PATTERN.matcher(trimmed);
        if (!m.matches()) return null;
        String bookPart = m.group(1).trim();
        if (bookPart.isEmpty()) return null;
        int chapter;
        try {
            chapter = Integer.parseInt(m.group(2));
        } catch (NumberFormatException e) {
            return null;
        }
        if (chapter < 1 || chapter > 150) return null;
        String verse = m.group(3);
        return new ScriptureRef(bookPart, chapter, verse);
    }

    public static List<QuickJumpResult> buildResults(
            String rawQuery,
            List<HashMap<String, Object>> bibleBooks,
            List<HashMap<String, Object>> socHymns,
            List<HashMap<String, Object>> efikHymns,
            List<HashMap<String, Object>> newHymns,
            int maxPerGroup) {
        List<QuickJumpResult> out = new ArrayList<>();
        if (rawQuery == null) return out;
        String trimmed = rawQuery.trim();
        if (trimmed.isEmpty()) return out;

        int limit = Math.max(1, maxPerGroup);
        boolean isNumeric = PURE_HYMN_NUMBER_PATTERN.matcher(trimmed).matches();

        if (!isNumeric && bibleBooks != null && !bibleBooks.isEmpty()) {
            ScriptureRef ref = parseScriptureReference(trimmed);
            if (ref != null) {
                String normBook = EfikHymnsActivity.normalizeEfik(ref.bookQuery);
                String normBookN = normBook.replace("ng", "n");
                int added = 0;
                for (HashMap<String, Object> book : bibleBooks) {
                    if (BibleBooksActivity.matchesBookSearch(book, normBook, normBookN)) {
                        int maxCh = extractChapterCount(book);
                        if (ref.chapter <= maxCh) {
                            String enName = getString(book, "name_en", "");
                            String efiName = getString(book, "name_efi", "");
                            String display = enName + " " + ref.chapter
                                    + (ref.verse != null && !ref.verse.isEmpty() ? ":" + ref.verse : "");
                            String sub = !efiName.isEmpty() ? (efiName + " • Open Passage") : "Open Scripture Passage";
                            out.add(new QuickJumpResult(
                                    QuickJumpResult.KIND_BIBLE_CHAPTER, "BIBLE", display, sub,
                                    book, ref.chapter, ref.verse
                            ));
                            if (++added >= limit) break;
                        }
                    }
                }
            } else {
                String normQ = EfikHymnsActivity.normalizeEfik(trimmed);
                String normQN = normQ.replace("ng", "n");
                int added = 0;
                for (HashMap<String, Object> book : bibleBooks) {
                    if (BibleBooksActivity.matchesBookSearch(book, normQ, normQN)) {
                        String enName = getString(book, "name_en", "");
                        String efiName = getString(book, "name_efi", "");
                        int chCount = extractChapterCount(book);
                        String sub = (!efiName.isEmpty() ? efiName + " • " : "") + chCount + " ch.";
                        out.add(new QuickJumpResult(
                                QuickJumpResult.KIND_BIBLE_BOOK, "BIBLE", enName, sub,
                                book, 0, null
                        ));
                        if (++added >= Math.min(4, limit)) break;
                    }
                }
            }
        }

        if (isNumeric) {
            String targetNum = trimmed.toLowerCase(Locale.ROOT);
            addExactNumberMatches(out, socHymns, QuickJumpResult.KIND_SOC, "SoC", "Songs of the Church", targetNum);
            addExactNumberMatches(out, efikHymns, QuickJumpResult.KIND_EFIK, "EFI", "Ŋwed Ikwọ (Efik)", targetNum);
            addExactNumberMatches(out, newHymns, QuickJumpResult.KIND_NEW, "NEW", "New Hymns & Scores", targetNum);
            addRankedHymnMatches(out, socHymns, QuickJumpResult.KIND_SOC, "SoC", "Songs of the Church", trimmed, 3, targetNum);
            addRankedHymnMatches(out, efikHymns, QuickJumpResult.KIND_EFIK, "EFI", "Ŋwed Ikwọ (Efik)", trimmed, 3, targetNum);
            addRankedHymnMatches(out, newHymns, QuickJumpResult.KIND_NEW, "NEW", "New Hymns & Scores", trimmed, 2, targetNum);
        } else {
            addRankedHymnMatches(out, socHymns, QuickJumpResult.KIND_SOC, "SoC", "Songs of the Church", trimmed, limit, null);
            addRankedHymnMatches(out, efikHymns, QuickJumpResult.KIND_EFIK, "EFI", "Ŋwed Ikwọ (Efik)", trimmed, limit, null);
            addRankedHymnMatches(out, newHymns, QuickJumpResult.KIND_NEW, "NEW", "New Hymns & Scores", trimmed, Math.min(5, limit), null);
        }

        return out;
    }

    private static void addExactNumberMatches(
            List<QuickJumpResult> out, List<HashMap<String, Object>> list,
            String kind, String badge, String subLabel, String targetNum) {
        if (list == null || list.isEmpty()) return;
        for (HashMap<String, Object> item : list) {
            if (item == null) continue;
            String title = getString(item, "Title", getString(item, "title", ""));
            String parsedNum = getString(item, "_parsed_num", "").toLowerCase(Locale.ROOT);
            if (parsedNum.isEmpty()) {
                parsedNum = HymnRepository.extractHymnNumberId(title);
            }
            if (targetNum.equals(parsedNum)) {
                out.add(new QuickJumpResult(kind, badge, title, subLabel, item, 0, null));
                return;
            }
        }
    }

    private static void addRankedHymnMatches(
            List<QuickJumpResult> out, List<HashMap<String, Object>> list,
            String kind, String badge, String subLabel, String query, int limit, String excludeExactNum) {
        if (list == null || list.isEmpty() || limit <= 0) return;
        ArrayList<HashMap<String, Object>> matches = HymnRepository.searchHymnsRanked(list, query);
        int added = 0;
        for (HashMap<String, Object> item : matches) {
            if (item == null) continue;
            String title = getString(item, "Title", getString(item, "title", ""));
            if (excludeExactNum != null) {
                String parsedNum = getString(item, "_parsed_num", "").toLowerCase(Locale.ROOT);
                if (parsedNum.isEmpty()) {
                    parsedNum = HymnRepository.extractHymnNumberId(title);
                }
                if (excludeExactNum.equals(parsedNum)) {
                    continue;
                }
            }
            out.add(new QuickJumpResult(kind, badge, title, subLabel, item, 0, null));
            if (++added >= limit) break;
        }
    }

    private static int extractChapterCount(HashMap<String, Object> book) {
        Object cObj = book.get("_chap_count");
        if (cObj instanceof Integer && (Integer) cObj > 0) {
            return (Integer) cObj;
        }
        try {
            int parsed = Integer.parseInt(getString(book, "chapters", "1"));
            return parsed > 0 ? parsed : 1;
        } catch (Exception ignored) {
            return 1;
        }
    }

    private static String getString(HashMap<String, Object> map, String key, String fallback) {
        Object val = map != null ? map.get(key) : null;
        return val != null ? val.toString().trim() : fallback;
    }
}
