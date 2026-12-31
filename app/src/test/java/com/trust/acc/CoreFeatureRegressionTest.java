package com.trust.acc;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure-JVM regression tests covering core search, Efik normalization, Bible translation
 * registry, and stable bookmark ID contracts. Runs via `./gradlew testDebugUnitTest`.
 */
public class CoreFeatureRegressionTest {

    private static HashMap<String, Object> hymn(String title, String lyrics, String num) {
        HashMap<String, Object> item = new HashMap<>();
        item.put("Title", title);
        item.put("Lyrics", lyrics);
        String normTitle = EfikHymnsActivity.normalizeEfik(title);
        String normAll = EfikHymnsActivity.normalizeEfik(title + "\n" + lyrics);
        item.put("_norm_title", normTitle);
        item.put("_norm_title_n", normTitle.replace("ng", "n"));
        item.put("_norm_search", normAll);
        item.put("_norm_search_n", normAll.replace("ng", "n"));
        item.put("_parsed_num", num);
        return item;
    }

    @Test
    public void normalizeEfik_stripsDiacriticsAndSpecialCharacters() {
        assertEquals("ngwed ikwo", EfikHymnsActivity.normalizeEfik("Ŋwed Ikwọ"));
        assertEquals("obong abasi", EfikHymnsActivity.normalizeEfik("Ọbọŋ Abasi"));
        assertEquals("obon abasi", EfikHymnsActivity.normalizeEfik("Ọbọñ Abasi"));
        assertEquals("edikan 'jesus'", EfikHymnsActivity.normalizeEfik("Ẹdikan ‘Jesus’"));
        assertEquals("", EfikHymnsActivity.normalizeEfik(null));
    }

    @Test
    public void matchesEfikOrEnglish_handlesNgAndNVariants() {
        String query = EfikHymnsActivity.normalizeEfik("nw");
        String queryWithN = query.replace("ng", "n");
        assertTrue(EfikHymnsActivity.matchesEfikOrEnglish("Ŋwed Abasi", query, queryWithN));
        assertFalse(EfikHymnsActivity.matchesEfikOrEnglish("Genesis", query, queryWithN));
    }

    @Test
    public void searchHymnsRanked_ordersExactNumberThenPrefixThenTitleThenLyrics() {
        List<HashMap<String, Object>> master = new ArrayList<>();
        master.add(hymn("99. Praise Him", "Sing number 12 today", "99"));
        master.add(hymn("50. Chapter 12 Song", "Other lyrics", "50"));
        master.add(hymn("120. Standing on the Promises", "Standing firm", "120"));
        master.add(hymn("12. Amazing Grace", "How sweet the sound", "12"));

        ArrayList<HashMap<String, Object>> ranked = HymnRepository.searchHymnsRanked(master, "12");
        assertEquals(4, ranked.size());
        assertEquals("12", ranked.get(0).get("_parsed_num"));  // exact number
        assertEquals("120", ranked.get(1).get("_parsed_num")); // number prefix
        assertEquals("50", ranked.get(2).get("_parsed_num"));  // title match
        assertEquals("99", ranked.get(3).get("_parsed_num"));  // lyrics match
    }

    @Test
    public void searchHymnsRanked_emptyQueryReturnsAllItems() {
        List<HashMap<String, Object>> master = new ArrayList<>();
        master.add(hymn("1. First Hymn", "Lyrics one", "1"));
        master.add(hymn("2. Second Hymn", "Lyrics two", "2"));

        ArrayList<HashMap<String, Object>> all = HymnRepository.searchHymnsRanked(master, "   ");
        assertEquals(2, all.size());
    }

    @Test
    public void bibleVersionRegistry_containsAllFiveVersionsAndResolvesAliases() {
        List<BibleVersion> versions = BibleVersion.getSupportedVersions();
        assertEquals(5, versions.size());
        assertEquals("efi", BibleVersion.getById("EFI").id);
        assertEquals("kjv", BibleVersion.getById("en").id);
        assertEquals("kjv", BibleVersion.getById("unknown").id);
        assertEquals("kjv", BibleVersion.getById(null).id);
    }

    @Test
    public void savedManager_generatesStableBookmarkIds() {
        assertEquals("bible_verse_10_1_1", SavedManager.getVerseBookmarkId("10", 1, "1"));
        assertEquals("soc_12. amazing grace", SavedManager.getHymnBookmarkId("soc", "  12. Amazing Grace "));
    }

    @Test
    public void bibleBooksSwipe_switchesBetweenOldAndNewTestament() {
        // Swipe left on OT -> switches to NT
        assertEquals("nt", BibleBooksActivity.resolveSwipeTestament("ot", false, -200f, 10f, -500f, 100f, 90f, 200f));
        // Swipe right on NT -> switches to OT
        assertEquals("ot", BibleBooksActivity.resolveSwipeTestament("nt", false, 200f, -10f, 500f, 100f, 90f, 200f));
        // Swiping past boundaries is a no-op
        assertNull(BibleBooksActivity.resolveSwipeTestament("ot", false, 200f, 0f, 500f, 100f, 90f, 200f));
        assertNull(BibleBooksActivity.resolveSwipeTestament("nt", false, -200f, 0f, -500f, 100f, 90f, 200f));
    }

    @Test
    public void bibleBooksSwipe_blockedDuringSearchOrVerticalScroll() {
        // Blocked while search query is active
        assertNull(BibleBooksActivity.resolveSwipeTestament("ot", true, -200f, 0f, -500f, 100f, 90f, 200f));
        // Blocked when vertical movement exceeds vertical lock
        assertNull(BibleBooksActivity.resolveSwipeTestament("ot", false, -200f, 100f, -500f, 100f, 90f, 200f));
        // Blocked when velocity is too slow
        assertNull(BibleBooksActivity.resolveSwipeTestament("ot", false, -200f, 0f, -100f, 100f, 90f, 200f));
    }

    @Test
    public void assetUtil_cleanVerseTextStripsFootnotesMarkersAndBackticks() {
        assertEquals("In the beginning, God created.", AssetUtil.cleanVerseText("In the beginning [1] , God created []."));
        assertEquals("And he said, 'Peace be with you.'", AssetUtil.cleanVerseText("\\1:2\\ And he said, `Peace be with you.'"));
        assertEquals("Give one another a holy kiss.", AssetUtil.cleanVerseText("Give one another a holy kiss.\\"));
        assertEquals("My cup overflows. Surely goodness shall follow me.",
                AssetUtil.cleanVerseText("My cup overflows. [ (Psalms 23:7) Surely goodness shall follow me. ]"));
        assertEquals("Single spaced verse.", AssetUtil.cleanVerseText("Single   spaced  verse."));
        assertEquals("Plain verse unchanged.", AssetUtil.cleanVerseText("Plain verse unchanged."));
        assertEquals("", AssetUtil.cleanVerseText(null));
    }

    @Test
    public void bibleBooksSearch_matchesCanonicalNamesAndLegacyAliasesWithoutBreakingBookmarks() {
        HashMap<String, Object> psalms = new HashMap<>();
        psalms.put("_norm_en", EfikHymnsActivity.normalizeEfik("Psalms"));
        psalms.put("_norm_en_n", EfikHymnsActivity.normalizeEfik("Psalms").replace("ng", "n"));
        psalms.put("_norm_efi", EfikHymnsActivity.normalizeEfik("ŊWED MME PSALM"));
        psalms.put("_norm_efi_n", EfikHymnsActivity.normalizeEfik("ŊWED MME PSALM").replace("ng", "n"));
        psalms.put("_norm_aliases", AssetUtil.getBookSearchAliases(230));

        assertTrue(BibleBooksActivity.matchesBookSearch(psalms, "psalms", "psalms"));
        assertTrue(BibleBooksActivity.matchesBookSearch(psalms, "psalm", "psalm"));

        HashMap<String, Object> songOfSolomon = new HashMap<>();
        songOfSolomon.put("_norm_en", EfikHymnsActivity.normalizeEfik("Song of Solomon"));
        songOfSolomon.put("_norm_en_n", EfikHymnsActivity.normalizeEfik("Song of Solomon").replace("ng", "n"));
        songOfSolomon.put("_norm_efi", EfikHymnsActivity.normalizeEfik("IKWƆ SOLOMON"));
        songOfSolomon.put("_norm_efi_n", EfikHymnsActivity.normalizeEfik("IKWƆ SOLOMON").replace("ng", "n"));
        songOfSolomon.put("_norm_aliases", AssetUtil.getBookSearchAliases(260));

        assertTrue(BibleBooksActivity.matchesBookSearch(songOfSolomon, "song of solomon", "song of solomon"));
        assertTrue(BibleBooksActivity.matchesBookSearch(songOfSolomon, "song of songs", "son of sons"));

        // Numeric book_id bookmark keys remain completely unaffected by canonical display name updates
        assertEquals("bible_verse_230_23_1", SavedManager.getVerseBookmarkId("230", 23, "1"));
        assertEquals("bible_verse_260_2_1", SavedManager.getVerseBookmarkId("260", 2, "1"));
    }

    @Test
    public void hymnRepository_numberedHymnalsPreserveDuplicateTitlePairsAndOrder() {
        HashMap<String, Object> soc44 = new HashMap<>();
        soc44.put("Title", "44. Beyond the Sunset");
        soc44.put("Lyrics", "Tune one stanza");

        HashMap<String, Object> soc47 = new HashMap<>();
        soc47.put("Title", "47. Beyond the Sunset");
        soc47.put("Lyrics", "Tune two stanza");

        HashMap<String, Object> efik36 = new HashMap<>();
        efik36.put("Title", "36. O! YAK NNYIN IKƆM ƆBƆŊ");
        efik36.put("Lyrics", "First arrangement");

        HashMap<String, Object> efik113 = new HashMap<>();
        efik113.put("Title", "113. O! YAK NNYIN IKƆM ƆBƆŊ");
        efik113.put("Lyrics", "Second arrangement");

        // Primary IDs must key on unique hymn numbers, never collapsing distinct hymns sharing a title
        assertEquals("num:44", HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_SOC, "44. Beyond the Sunset"));
        assertEquals("num:47", HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_SOC, "47. Beyond the Sunset"));
        assertEquals("num:1a", HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_SOC, "1a. Tell Them of Jesus"));
        assertEquals("num:36", HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_EFIK, "36. O! YAK NNYIN IKƆM ƆBƆŊ"));
        assertEquals("num:113", HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_EFIK, "113. O! YAK NNYIN IKƆM ƆBƆŊ"));

        ArrayList<HashMap<String, Object>> targetSoc = new ArrayList<>();
        HashMap<String, Integer> customIdxMap = new HashMap<>();
        HashMap<String, HashMap<String, Object>> emptyBase = new HashMap<>();

        assertFalse(HymnRepository.applyIncomingHymn(HymnRepository.CATEGORY_SOC, targetSoc, customIdxMap, emptyBase, soc44));
        assertFalse(HymnRepository.applyIncomingHymn(HymnRepository.CATEGORY_SOC, targetSoc, customIdxMap, emptyBase, soc47));
        assertEquals(2, targetSoc.size());
        assertEquals("44. Beyond the Sunset", targetSoc.get(0).get("Title"));
        assertEquals("47. Beyond the Sunset", targetSoc.get(1).get("Title"));

        // Updating #44 updates only #44 in-place without touching #47
        HashMap<String, Object> soc44Update = new HashMap<>();
        soc44Update.put("Title", "44. Beyond the Sunset");
        soc44Update.put("Lyrics", "Updated tune one stanza");
        assertTrue(HymnRepository.applyIncomingHymn(HymnRepository.CATEGORY_SOC, targetSoc, customIdxMap, emptyBase, soc44Update));
        assertEquals(2, targetSoc.size());
        assertEquals("Updated tune one stanza", targetSoc.get(0).get("Lyrics"));
        assertEquals("Tune two stanza", targetSoc.get(1).get("Lyrics"));

        // Merging Efik custom updates preserves both #36 and #113
        ArrayList<HashMap<String, Object>> efikBase = new ArrayList<>();
        efikBase.add(efik36);
        efikBase.add(efik113);
        ArrayList<HashMap<String, Object>> efikMerged =
                HymnRepository.mergeCategoryHymns(HymnRepository.CATEGORY_EFIK, efikBase, new ArrayList<>());
        assertEquals(2, efikMerged.size());
    }

    @Test
    public void hymnRepository_unnumberedFallbackAndPdfPreservationOnLyricUpdate() {
        // Unnumbered hymns fall back to cleanKey
        assertEquals("clean:in christ alone",
                HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_NEW, "In Christ Alone"));
        assertEquals("clean:custom worship song",
                HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_SOC, "Custom Worship Song"));

        // Existing non-empty PDF_File must be preserved during lyric-only updates
        HashMap<String, Object> baseHymn = new HashMap<>();
        baseHymn.put("Title", "All Hail the Power");
        baseHymn.put("Lyrics", "Original lyrics");
        baseHymn.put("PDF_File", "ALL HAIL THE POWER.pdf");

        HashMap<String, HashMap<String, Object>> baseByKey = new HashMap<>();
        baseByKey.put(HymnRepository.getHymnPrimaryIdKey(HymnRepository.CATEGORY_NEW, "All Hail the Power"), baseHymn);

        ArrayList<HashMap<String, Object>> targetNew = new ArrayList<>();
        HashMap<String, Integer> idxMap = new HashMap<>();

        HashMap<String, Object> lyricOnlyUpdate = new HashMap<>();
        lyricOnlyUpdate.put("Title", "All Hail the Power");
        lyricOnlyUpdate.put("Lyrics", "Refined stanza lyrics");
        lyricOnlyUpdate.put("PDF_File", "");

        assertTrue(HymnRepository.applyIncomingHymn(HymnRepository.CATEGORY_NEW, targetNew, idxMap, baseByKey, lyricOnlyUpdate));
        assertEquals(1, targetNew.size());
        assertEquals("ALL HAIL THE POWER.pdf", targetNew.get(0).get("PDF_File"));

        // Subsequent lyric-only update against custom list also preserves PDF_File
        HashMap<String, Object> secondLyricUpdate = new HashMap<>();
        secondLyricUpdate.put("Title", "All Hail the Power");
        secondLyricUpdate.put("Lyrics", "Third stanza revision");
        secondLyricUpdate.put("PDF_File", "   ");

        assertTrue(HymnRepository.applyIncomingHymn(HymnRepository.CATEGORY_NEW, targetNew, idxMap, baseByKey, secondLyricUpdate));
        assertEquals(1, targetNew.size());
        assertEquals("Third stanza revision", targetNew.get(0).get("Lyrics"));
        assertEquals("ALL HAIL THE POWER.pdf", targetNew.get(0).get("PDF_File"));
    }

    @Test
    public void formatHymnLineHtml_keepsLeadVocalsUndimmedBetweenParentheticalEchoes() {
        String mixedLine = "(You will) Find a little talk with Jesus makes it right (it makes it right)";
        String html = LyricsActivity.formatHymnLineHtml(mixedLine, "#9A722C", "#787167");
        assertTrue(html.contains("<i><font color='#787167'>(You will)</font></i> Find a little talk with Jesus makes it right <i><font color='#787167'>(it makes it right)</font></i><br>"));

        String pureEcho = "(Echo harmony)";
        assertEquals("<i><font color='#787167'>(Echo harmony)</font></i><br>",
                LyricsActivity.formatHymnLineHtml(pureEcho, "#9A722C", "#787167"));
    }

    @Test
    public void formatHymnLineHtml_tracksMultiLineParenthesesAndResetsAtSectionHeaders() {
        int[] depth = new int[]{0};
        // Mirrors soc_hymns.json "264. Inside the Gate" wrapped harmony echo
        assertEquals("Just inside the gate <i><font color='#6A6359'>(pearly</font></i><br>",
                LyricsActivity.formatHymnLineHtml("Just inside the gate (pearly", "#7C5818", "#6A6359", depth));
        assertEquals(1, depth[0]);
        assertEquals("<i><font color='#6A6359'>gate)</font></i>;<br>",
                LyricsActivity.formatHymnLineHtml("gate);", "#7C5818", "#6A6359", depth));
        assertEquals(0, depth[0]);

        // Nested parentheses stay styled until outermost ')' closes
        assertEquals("<i><font color='#6A6359'>(outer (inner) tail</font></i><br>",
                LyricsActivity.formatHymnLineHtml("(outer (inner) tail", "#7C5818", "#6A6359", depth));
        assertEquals(1, depth[0]);
        assertEquals("<i><font color='#6A6359'>end)</font></i>!<br>",
                LyricsActivity.formatHymnLineHtml("end)!", "#7C5818", "#6A6359", depth));
        assertEquals(0, depth[0]);

        // Unclosed paren resets cleanly at [CHORUS] / blank line so subsequent stanzas stay undimmed
        LyricsActivity.formatHymnLineHtml("Dangling (open", "#7C5818", "#6A6359", depth);
        assertEquals(1, depth[0]);
        assertEquals("<br>", LyricsActivity.formatHymnLineHtml("", "#7C5818", "#6A6359", depth));
        assertEquals(0, depth[0]);
        LyricsActivity.formatHymnLineHtml("Dangling (open", "#7C5818", "#6A6359", depth);
        assertEquals("<br><font color='#7C5818'><b>— CHORUS —</b></font><br>",
                LyricsActivity.formatHymnLineHtml("[CHORUS]", "#7C5818", "#6A6359", depth));
        assertEquals(0, depth[0]);
    }

    @Test
    public void formatHymnLineHtml_stylesStandaloneStanzaNumbersAndHeadersInGold() {
        assertEquals("<font color='#7C5818'><b>1.</b></font><br>",
                LyricsActivity.formatHymnLineHtml("1.", "#7C5818", "#6A6359"));
        assertEquals("<font color='#D4AF37'><b>12.</b></font><br>",
                LyricsActivity.formatHymnLineHtml("  12.  ", "#D4AF37", "#94A3B8"));
        assertEquals("<br><font color='#7C5818'><b>— CHORUS —</b></font><br>",
                LyricsActivity.formatHymnLineHtml("[CHORUS]", "#7C5818", "#6A6359"));
        assertEquals("<br><font color='#7C5818'><b>— REFRAIN —</b></font><br>",
                LyricsActivity.formatHymnLineHtml("[REFRAIN]", "#7C5818", "#6A6359"));
        // Normal lyrics starting with digits or prose must not be misclassified as stanza numbers
        assertEquals("10,000 reasons to sing<br>",
                LyricsActivity.formatHymnLineHtml("10,000 reasons to sing", "#7C5818", "#6A6359"));
    }

    @Test
    public void formatHymnForShare_replacesRawBracketTagsWithEditorialHeaders() {
        String raw = "1.\nFaith of our fathers!\n\n[CHORUS]\nFaith of our fathers, holy faith!\n\n[REFRAIN]\nWe will be true.";
        String expected = "512. Faith of Our Fathers\n\n1.\nFaith of our fathers!\n\n— CHORUS —\nFaith of our fathers, holy faith!\n\n— REFRAIN —\nWe will be true.";
        assertEquals(expected, LyricsActivity.formatHymnForShare("512. Faith of Our Fathers", raw));
        assertEquals("512. Faith of Our Fathers", LyricsActivity.formatHymnForShare("512. Faith of Our Fathers", "   "));
    }

    @Test
    public void uiFlowUtil_resolveExactHymnJumpMatchPrefersExactNumberAndUniqueText() {
        List<HashMap<String, Object>> master = new ArrayList<>();
        master.add(hymn("1a. Tell Them of Jesus", "Tell them today", "1a"));
        master.add(hymn("12. Amazing Grace", "How sweet the sound", "12"));
        master.add(hymn("120. Standing on the Promises", "Standing firm", "120"));
        master.add(hymn("409. O Think of the Home over There", "Over there", "409"));
        master.add(hymn("500. Grace Greater", "Grace and mercy", "500"));

        // Exact numeric match opens immediately even when prefix matches exist (12 vs 120)
        assertEquals("12. Amazing Grace", UiFlowUtil.resolveExactHymnJumpMatch(master, "12").get("Title"));
        // Alphanumeric hymn number is matched case-insensitively
        assertEquals("1a. Tell Them of Jesus", UiFlowUtil.resolveExactHymnJumpMatch(master, " 1A ").get("Title"));
        // Single unambiguous text query opens immediately
        assertEquals("409. O Think of the Home over There",
                UiFlowUtil.resolveExactHymnJumpMatch(master, "home over there").get("Title"));
        // Ambiguous multi-match query returns null (leaves list visible for manual tap)
        assertNull(UiFlowUtil.resolveExactHymnJumpMatch(master, "grace"));
        // Non-existent number or empty query returns null
        assertNull(UiFlowUtil.resolveExactHymnJumpMatch(master, "999"));
        assertNull(UiFlowUtil.resolveExactHymnJumpMatch(master, "   "));
    }

    @Test
    public void normalizeEfik_asciiFastPathAndDiacriticsProduceExactOutput() {
        String lowerAscii = "44. beyond the sunset";
        // Pure lowercase ASCII without backticks returns identical string instance with 0 extra allocation
        assertEquals(lowerAscii, EfikHymnsActivity.normalizeEfik(lowerAscii));
        assertEquals("44. 'tis so sweet to trust in jesus!",
                EfikHymnsActivity.normalizeEfik("44. `Tis So Sweet To Trust In Jesus!"));
        assertEquals("edisana ngwed abasi nnyin o u e o n",
                EfikHymnsActivity.normalizeEfik("Edisana Ŋwed Abasi N̄nyịn Ɔ Ụ Ẹ Ọ Ñ"));
    }

    @Test
    public void hymnRepository_exportManifestRoundTripsCategoryForSocAndEfik() throws Exception {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        ArrayList<HashMap<String, Object>> socItems = new ArrayList<>();
        HashMap<String, Object> soc = new HashMap<>();
        soc.put("Title", "44. Beyond the Sunset");
        soc.put("Lyrics", "Beyond the sunset");
        soc.put("_parsed_num", "44");
        socItems.add(soc);

        String socJson = gson.toJson(HymnRepository.buildExportManifest(HymnRepository.CATEGORY_SOC, socItems));
        List<HashMap<String, Object>> parsedSoc = HymnRepository.parseHymnsJsonStatic(socJson);
        assertEquals(1, parsedSoc.size());
        assertEquals(HymnRepository.CATEGORY_SOC, parsedSoc.get(0).get("category"));
        assertEquals("44. Beyond the Sunset", parsedSoc.get(0).get("Title"));
        assertFalse(parsedSoc.get(0).containsKey("_parsed_num"));

        ArrayList<HashMap<String, Object>> efikItems = new ArrayList<>();
        HashMap<String, Object> efik = new HashMap<>();
        efik.put("Title", "1. Edisana");
        efik.put("Lyrics", "Efik lyrics");
        efikItems.add(efik);

        String efikJson = gson.toJson(HymnRepository.buildExportManifest(HymnRepository.CATEGORY_EFIK, efikItems));
        List<HashMap<String, Object>> parsedEfik = HymnRepository.parseHymnsJsonStatic(efikJson);
        assertEquals(1, parsedEfik.size());
        assertEquals(HymnRepository.CATEGORY_EFIK, parsedEfik.get(0).get("category"));
        assertEquals("1. Edisana", parsedEfik.get(0).get("Title"));
    }

    @Test
    public void hymnRepository_parseHymnsJsonRejectsBlankTitlesAndNonObjectEntries() throws Exception {
        List<HashMap<String, Object>> generic =
                HymnRepository.parseHymnsJsonStatic("[{\"id\": 1, \"name\": \"config\"}, \"bad\", {\"Title\": \"   \", \"Lyrics\": \"x\"}]");
        assertTrue(generic.isEmpty());

        List<HashMap<String, Object>> mixed =
                HymnRepository.parseHymnsJsonStatic("{\"hymns\": [{\"Title\": \"Valid Hymn\", \"Lyrics\": \"Line\"}, {\"id\": 2}]}");
        assertEquals(1, mixed.size());
        assertEquals("Valid Hymn", mixed.get(0).get("Title"));
        assertEquals(HymnRepository.CATEGORY_NEW, mixed.get(0).get("category"));
    }

    @Test
    public void hymnRepository_skipsMacOsMetadataAndValidatesPdfHeader() throws Exception {
        assertTrue(HymnRepository.isIgnoredZipMetadataEntry("__MACOSX/._bible_bilingual.db"));
        assertTrue(HymnRepository.isIgnoredZipMetadataEntry("folder/__MACOSX/score.pdf"));
        assertTrue(HymnRepository.isIgnoredZipMetadataEntry("./._hymns.json"));
        assertTrue(HymnRepository.isIgnoredZipMetadataEntry("._SCORE.pdf"));
        assertFalse(HymnRepository.isIgnoredZipMetadataEntry("bible_bilingual.db"));
        assertFalse(HymnRepository.isIgnoredZipMetadataEntry("scores/ALL HAIL.pdf"));

        java.io.File validPdf = java.io.File.createTempFile("acc_valid_", ".pdf");
        java.io.File fakePdf = java.io.File.createTempFile("acc_fake_", ".pdf");
        try {
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(validPdf)) {
                fos.write("%PDF-1.7\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(fakePdf)) {
                fos.write("NOTAPDF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            assertTrue(HymnRepository.hasPdfHeader(validPdf));
            assertFalse(HymnRepository.hasPdfHeader(fakePdf));
            assertFalse(HymnRepository.hasPdfHeader(null));
        } finally {
            validPdf.delete();
            fakePdf.delete();
        }
    }

    @Test
    public void assetUtil_hasRequiredVerseColumnsValidatesCompleteSchema() {
        java.util.Set<String> valid = new java.util.HashSet<>(
                java.util.Arrays.asList("book", "chapter", "verse", "efi", "kjv", "bbe", "rsv", "niv"));
        assertTrue(AssetUtil.hasRequiredVerseColumns(valid));
        assertEquals(5, AssetUtil.countSupportedTranslations(valid));
        assertEquals("Efik, KJV, RSV, BBE, NIV", AssetUtil.formatTranslationsSummary(valid));

        java.util.Set<String> missingBbe = new java.util.HashSet<>(
                java.util.Arrays.asList("book", "chapter", "verse", "efi", "kjv"));
        assertFalse(AssetUtil.hasRequiredVerseColumns(missingBbe));

        java.util.Set<String> missingBook = new java.util.HashSet<>(
                java.util.Arrays.asList("chapter", "verse", "efi", "kjv", "bbe"));
        assertFalse(AssetUtil.hasRequiredVerseColumns(missingBook));
        assertFalse(AssetUtil.hasRequiredVerseColumns(new java.util.HashSet<>()));
    }

    @Test
    public void pdfRendererHelper_capsTallPagesAt4096pxAndNormalPagesAt1800px() {
        int[] normal = PdfRendererHelper.computeRenderDimensions(612, 792, 1080, false);
        assertEquals(1458, normal[0]);
        assertTrue(normal[1] <= PdfRendererHelper.MAX_TEXTURE_HEIGHT);

        int[] wide = PdfRendererHelper.computeRenderDimensions(612, 792, 2000, false);
        assertEquals(1800, wide[0]);
        assertTrue(wide[1] <= PdfRendererHelper.MAX_TEXTURE_HEIGHT);

        int[] tall = PdfRendererHelper.computeRenderDimensions(100, 1000, 1080, false);
        assertEquals(PdfRendererHelper.MAX_TEXTURE_HEIGHT, tall[1]);
        assertEquals(410, tall[0]);

        int[] fallback = PdfRendererHelper.computeRenderDimensions(612, 792, 2000, true);
        assertEquals(900, fallback[0]);
    }

    @Test
    public void zoomableRecyclerView_resetsAnchorAfterPinchAndGuardsNaN() {
        // Simulates finger 0 moving from x=400 to x=150 during pinch: first move after pinch must NOT jump by -249px
        float[] afterPinch = ZoomableRecyclerView.computePanStep(-100f, 151f, 400f, true, 1080, 2.0f);
        assertEquals(-100f, afterPinch[0], 0.001f);
        assertEquals(151f, afterPinch[1], 0.001f);

        // Next normal pan moves smoothly from 151 -> 171 (+20px)
        float[] normalPan = ZoomableRecyclerView.computePanStep(afterPinch[0], 171f, afterPinch[1], false, 1080, 2.0f);
        assertEquals(-80f, normalPan[0], 0.001f);
        assertEquals(171f, normalPan[1], 0.001f);

        // Clamps bounds and rejects NaN
        assertEquals(0f, ZoomableRecyclerView.computeClampedTranslation(Float.NaN, 1080, 2.0f), 0.001f);
        assertEquals(-1080f, ZoomableRecyclerView.computeClampedTranslation(-5000f, 1080, 2.0f), 0.001f);
        assertEquals(0f, ZoomableRecyclerView.computeClampedTranslation(200f, 1080, 2.0f), 0.001f);
        assertEquals(0f, ZoomableRecyclerView.computeClampedTranslation(-50f, 1080, 1.0f), 0.001f);
    }

    @Test
    public void quickJumpController_parsesScriptureRefsAndRanksCrossCollectionMatches() {
        QuickJumpController.ScriptureRef john3 = QuickJumpController.parseScriptureReference("John 3");
        org.junit.Assert.assertNotNull(john3);
        assertEquals("John", john3.bookQuery);
        assertEquals(3, john3.chapter);
        assertNull(john3.verse);

        QuickJumpController.ScriptureRef cor = QuickJumpController.parseScriptureReference("1 Cor 13:4");
        org.junit.Assert.assertNotNull(cor);
        assertEquals("1 Cor", cor.bookQuery);
        assertEquals(13, cor.chapter);
        assertEquals("4", cor.verse);

        assertNull(QuickJumpController.parseScriptureReference("Rom"));
        assertNull(QuickJumpController.parseScriptureReference("Psalm 999"));

        java.util.List<HashMap<String, Object>> books = new java.util.ArrayList<>();
        HashMap<String, Object> john = new HashMap<>();
        john.put("id", "500");
        john.put("name_en", "John");
        john.put("name_efi", "JOHN");
        john.put("chapters", "21");
        john.put("_chap_count", 21);
        john.put("_norm_en", "john");
        john.put("_norm_en_n", "john");
        john.put("_norm_efi", "john");
        john.put("_norm_efi_n", "john");
        john.put("_norm_aliases", "");
        books.add(john);

        java.util.List<HashMap<String, Object>> soc = new java.util.ArrayList<>();
        HashMap<String, Object> soc409 = new HashMap<>();
        soc409.put("Title", "409. Amazing Grace");
        soc409.put("Lyrics", "Amazing grace how sweet the sound");
        soc.add(soc409);
        HashMap<String, Object> soc4091 = new HashMap<>();
        soc4091.put("Title", "40. Praise Him");
        soc4091.put("Lyrics", "Praise Him");
        soc.add(soc4091);

        java.util.List<HashMap<String, Object>> efik = new java.util.ArrayList<>();
        HashMap<String, Object> efik409 = new HashMap<>();
        efik409.put("Title", "409. Enyiŋ Jesus");
        efik409.put("Lyrics", "Enyiŋ Jesus Christ enem");
        efik.add(efik409);

        java.util.List<QuickJumpController.QuickJumpResult> numHits =
                QuickJumpController.buildResults("409", books, soc, efik, new java.util.ArrayList<>(), 5);
        assertEquals(2, numHits.size());
        assertEquals("SoC", numHits.get(0).badgeLabel);
        assertEquals("EFI", numHits.get(1).badgeLabel);

        java.util.List<QuickJumpController.QuickJumpResult> refHits =
                QuickJumpController.buildResults("John 3:16", books, soc, efik, new java.util.ArrayList<>(), 5);
        assertEquals(1, refHits.size());
        assertEquals(QuickJumpController.QuickJumpResult.KIND_BIBLE_CHAPTER, refHits.get(0).kind);
        assertEquals(3, refHits.get(0).targetChapter);
        assertEquals("16", refHits.get(0).targetVerse);

        java.util.List<QuickJumpController.QuickJumpResult> diacriticHits =
                QuickJumpController.buildResults("enying", books, soc, efik, new java.util.ArrayList<>(), 5);
        assertEquals(1, diacriticHits.size());
        assertEquals("EFI", diacriticHits.get(0).badgeLabel);
    }
}
