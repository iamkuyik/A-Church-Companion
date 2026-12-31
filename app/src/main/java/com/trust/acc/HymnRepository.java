package com.trust.acc;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Central repository managing built-in hymnals and dynamic, streaming hymn, score & Bible packs.
 */
public class HymnRepository {

    private static final String TAG = "HymnRepository";
    public static final String CATEGORY_NEW = "new";
    public static final String CATEGORY_SOC = "soc";
    public static final String CATEGORY_EFIK = "efik";

    private static final Set<String> VALID_CATEGORIES = new HashSet<>(
            Arrays.asList(CATEGORY_NEW, CATEGORY_SOC, CATEGORY_EFIK)
    );

    private static final String CUSTOM_HYMNS_FILE = "custom_hymns.json";
    private static final String SCORES_DIR = "scores_imported";

    // Safety caps against Zip Bombs and unbounded memory allocation
    private static final int MAX_ZIP_ENTRIES = 600;
    private static final long MAX_TOTAL_UNCOMPRESSED_BYTES = 220L * 1024L * 1024L; // 220 MB (supports full Bible DB + PDFs)
    private static final long MAX_JSON_MANIFEST_BYTES = 16L * 1024L * 1024L;       // 16 MB

    private static volatile HymnRepository sInstance;
    private final Context mContext;
    private final Gson mGson = new Gson();

    private final Object mPdfCacheLock = new Object();
    private final AtomicBoolean mPreloadStarted = new AtomicBoolean(false);
    private final AtomicLong mCatalogVersion = new AtomicLong(0L);
    private HashMap<String, ArrayList<HashMap<String, Object>>> mCustomHymnsCache = null;
    private final Map<String, ArrayList<HashMap<String, Object>>> mMergedCache = new HashMap<>();
    private volatile Set<String> mImportedPdfCache = null;
    private volatile Set<String> mAssetPdfCache = null;

    public static HymnRepository getInstance(Context context) {
        if (sInstance == null) {
            synchronized (HymnRepository.class) {
                if (sInstance == null) {
                    sInstance = new HymnRepository(context.getApplicationContext());
                }
            }
        }
        return sInstance;
    }

    private HymnRepository(Context context) {
        this.mContext = context;
        ensureDirectories();
    }

    public long getCatalogVersion() {
        return mCatalogVersion.get();
    }

    /**
     * Warms all three hymnal caches and PDF score index in the background on startup so first open is instant.
     */
    public void preloadAllAsync() {
        if (!mPreloadStarted.compareAndSet(false, true)) return;
        AccApplication.ioExecutor().execute(() -> {
            try {
                sweepStaleStagingDirectories();
                getImportedPdfSet();
                getAssetPdfSet();
                getHymns(CATEGORY_SOC);
                getHymns(CATEGORY_EFIK);
                getHymns(CATEGORY_NEW);
            } catch (Exception ignored) {
                mPreloadStarted.set(false);
            }
        });
    }

    private void sweepStaleStagingDirectories() {
        File cacheDir = mContext.getCacheDir();
        if (cacheDir == null || !cacheDir.exists()) return;
        File[] stale = cacheDir.listFiles((dir, name) -> name != null && name.startsWith("import_staging_"));
        if (stale != null) {
            long cutoff = System.currentTimeMillis() - 30L * 60L * 1000L; // >30 min old
            for (File f : stale) {
                if (f.lastModified() < cutoff) {
                    deleteRecursive(f);
                }
            }
        }
        File exportsDir = new File(cacheDir, "exports");
        if (exportsDir.isDirectory()) {
            File[] staleExports = exportsDir.listFiles();
            if (staleExports != null) {
                long exportCutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L; // >24h old
                for (File f : staleExports) {
                    if (f.isFile() && f.lastModified() < exportCutoff) {
                        f.delete();
                    }
                }
            }
        }
    }

    private void ensureDirectories() {
        File scoresDir = new File(mContext.getFilesDir(), SCORES_DIR);
        if (!scoresDir.exists()) {
            scoresDir.mkdirs();
        }
    }

    public static class HymnPreviewItem {
        public String title;
        public String category;
        public boolean isUpdate;
        public boolean hasScore;
        public String lyricsSnippet;

        public HymnPreviewItem(String title, String category, boolean isUpdate, boolean hasScore, String lyricsSnippet) {
            this.title = title;
            this.category = category;
            this.isUpdate = isUpdate;
            this.hasScore = hasScore;
            this.lyricsSnippet = lyricsSnippet;
        }
    }

    public static class HymnPackagePreview {
        public boolean isValid;
        public String errorMessage;
        public String fileName = "";
        public long fileSize = 0;
        public int totalHymns = 0;
        public int newHymnsCount = 0;
        public int updatedHymnsCount = 0;
        public int scoresCount = 0;
        public boolean hasBibleDatabase = false;
        public int bibleTranslationCount = 0;
        public String bibleTranslationsSummary = "";
        public String targetCategory = CATEGORY_NEW;
        public List<HymnPreviewItem> items = new ArrayList<>();

        List<HashMap<String, Object>> incomingHymns = new ArrayList<>();
        File stagingDir = null;
        Map<String, File> stagedScoreFiles = new HashMap<>();
        File stagedBibleDbFile = null;

        public static HymnPackagePreview failure(String error) {
            HymnPackagePreview p = new HymnPackagePreview();
            p.isValid = false;
            p.errorMessage = error;
            return p;
        }
    }

    public static class ImportResult {
        public boolean success;
        public int importedCount;
        public int updatedCount;
        public int scoresCount;
        public boolean bibleUpdated;
        public String message;
        public List<String> hymnTitles = new ArrayList<>();

        public ImportResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    private static String sanitizeFileName(String rawName) {
        if (rawName == null) return "";
        String normalized = rawName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String base = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        base = base.trim();
        if (base.isEmpty() || ".".equals(base) || "..".equals(base) || base.contains("..")) {
            return "";
        }
        return base;
    }

    private static String sanitizeCategory(String rawCategory, String fallback) {
        if (rawCategory != null) {
            String clean = rawCategory.toLowerCase(Locale.ROOT).trim();
            if (VALID_CATEGORIES.contains(clean)) {
                return clean;
            }
        }
        return VALID_CATEGORIES.contains(fallback) ? fallback : CATEGORY_NEW;
    }

    /**
     * Strips any leading hymn number prefix (e.g. "43. Blessed Assurance" -> "blessed assurance")
     * so renumbered starter lists and full 738-hymn packs match cleanly without duplicate titles.
     */
    private static String normalizeCleanTitleKey(String fullTitle) {
        if (fullTitle == null) return "";
        String t = fullTitle.trim();
        java.util.regex.Matcher m = EfikHymnsActivity.HYMN_NUM_PATTERN.matcher(t);
        if (m.find()) {
            t = m.group(2).trim();
        }
        t = t.replace('’', '\'').replace('‘', '\'');
        return t.toLowerCase(Locale.ROOT);
    }

    public String resolvePdfPath(String pdfName) {
        if (pdfName == null || pdfName.trim().isEmpty()) {
            return "";
        }
        File directFile = new File(pdfName);
        if (directFile.isAbsolute() && directFile.exists()) {
            return directFile.getAbsolutePath();
        }

        String safeName = sanitizeFileName(pdfName);
        if (!safeName.isEmpty()) {
            File importedFile = new File(new File(mContext.getFilesDir(), SCORES_DIR), safeName);
            if (importedFile.exists() && importedFile.length() > 0) {
                return importedFile.getAbsolutePath();
            }
        }

        return pdfName;
    }

    private Set<String> scanImportedPdfSet() {
        Set<String> found = new HashSet<>();
        File scoresDir = new File(mContext.getFilesDir(), SCORES_DIR);
        File[] files = scoresDir.listFiles();
        if (files != null) {
            for (File f : files) {
                String name = f.getName();
                if (f.isFile() && f.length() > 0 && name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                    found.add(name);
                }
            }
        }
        return Collections.unmodifiableSet(found);
    }

    private void rebuildImportedPdfCache() {
        synchronized (mPdfCacheLock) {
            mImportedPdfCache = scanImportedPdfSet();
        }
    }

    private Set<String> getImportedPdfSet() {
        Set<String> cached = mImportedPdfCache;
        if (cached != null) {
            return cached;
        }
        synchronized (mPdfCacheLock) {
            if (mImportedPdfCache != null) {
                return mImportedPdfCache;
            }
            mImportedPdfCache = scanImportedPdfSet();
            return mImportedPdfCache;
        }
    }

    private Set<String> getAssetPdfSet() {
        Set<String> cached = mAssetPdfCache;
        if (cached != null) {
            return cached;
        }
        synchronized (mPdfCacheLock) {
            if (mAssetPdfCache != null) {
                return mAssetPdfCache;
            }
            Set<String> found = new HashSet<>();
            try {
                String[] assets = mContext.getAssets().list("");
                if (assets != null) {
                    for (String a : assets) {
                        if (a.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                            found.add(a);
                        }
                    }
                }
            } catch (IOException ignored) {}
            mAssetPdfCache = Collections.unmodifiableSet(found);
            return mAssetPdfCache;
        }
    }

    public boolean hasPdfAvailable(String pdfName) {
        if (pdfName == null || pdfName.trim().isEmpty()) return false;
        if (pdfName.indexOf('/') >= 0 || pdfName.indexOf(File.separatorChar) >= 0) {
            File directFile = new File(pdfName);
            if (directFile.isAbsolute() && directFile.exists() && directFile.length() > 0) {
                return true;
            }
        }
        String safeName = sanitizeFileName(pdfName);
        if (safeName.isEmpty()) return false;
        return getImportedPdfSet().contains(safeName) || getAssetPdfSet().contains(safeName);
    }

    public int getImportedScoresCount() {
        return getImportedPdfSet().size();
    }

    static boolean isNumberedHymnal(String category) {
        return CATEGORY_SOC.equalsIgnoreCase(category) || CATEGORY_EFIK.equalsIgnoreCase(category);
    }

    static String extractHymnNumberId(String fullTitle) {
        if (fullTitle == null) return "";
        java.util.regex.Matcher m = EfikHymnsActivity.HYMN_NUM_PATTERN.matcher(fullTitle.trim());
        if (m.find()) {
            return m.group(1).trim().toLowerCase(Locale.ROOT);
        }
        return "";
    }

    /**
     * Computes the deduplication/merge key for a hymn.
     * In numbered hymnals (SoC and Efik), hymn numbers are fixed, unique primary IDs ("num:44", "num:47")
     * and are never collapsed by title; cleanKey is used only when a hymn entry has no number.
     */
    static String getHymnPrimaryIdKey(String category, String fullTitle) {
        if (fullTitle == null) return "";
        String trimmed = fullTitle.trim();
        if (trimmed.isEmpty()) return "";
        if (isNumberedHymnal(category)) {
            String numId = extractHymnNumberId(trimmed);
            if (!numId.isEmpty()) {
                return "num:" + numId;
            }
        }
        String clean = normalizeCleanTitleKey(trimmed);
        if (!clean.isEmpty()) {
            return "clean:" + clean;
        }
        return "exact:" + trimmed.toLowerCase(Locale.ROOT);
    }

    static void preserveExistingPdfIfBlank(HashMap<String, Object> existing, HashMap<String, Object> incoming) {
        if (existing == null || incoming == null) return;
        Object incPdf = incoming.get("PDF_File");
        boolean incBlank = incPdf == null || incPdf.toString().trim().isEmpty();
        if (incBlank) {
            Object exPdf = existing.get("PDF_File");
            if (exPdf != null && !exPdf.toString().trim().isEmpty()) {
                incoming.put("PDF_File", exPdf.toString().trim());
            }
        }
    }

    static boolean applyIncomingHymn(
            String category,
            List<HashMap<String, Object>> targetList,
            Map<String, Integer> customIdxMap,
            Map<String, HashMap<String, Object>> baseByKey,
            HashMap<String, Object> hymn) {
        String title = extractTitleStatic(hymn);
        String primaryKey = getHymnPrimaryIdKey(category, title);
        String exactKey = title.isEmpty() ? "" : ("exact:" + title.toLowerCase(Locale.ROOT));

        Integer matchIndex = !primaryKey.isEmpty() ? customIdxMap.get(primaryKey) : null;
        if (matchIndex == null && !exactKey.isEmpty()) {
            matchIndex = customIdxMap.get(exactKey);
        }

        HashMap<String, Object> matchedBase = null;
        if (baseByKey != null) {
            if (!primaryKey.isEmpty()) matchedBase = baseByKey.get(primaryKey);
            if (matchedBase == null && !exactKey.isEmpty()) matchedBase = baseByKey.get(exactKey);
        }

        boolean isUpdate = (matchIndex != null) || (matchedBase != null);

        if (matchIndex != null) {
            HashMap<String, Object> existing = targetList.get(matchIndex);
            preserveExistingPdfIfBlank(existing, hymn);
            if (matchedBase != null) {
                preserveExistingPdfIfBlank(matchedBase, hymn);
            }
            targetList.set(matchIndex, hymn);
        } else {
            if (matchedBase != null) {
                preserveExistingPdfIfBlank(matchedBase, hymn);
            }
            int newIdx = targetList.size();
            targetList.add(hymn);
            if (!primaryKey.isEmpty()) customIdxMap.put(primaryKey, newIdx);
            if (!exactKey.isEmpty()) customIdxMap.put(exactKey, newIdx);
        }
        return isUpdate;
    }

    private static String extractTitleStatic(HashMap<String, Object> item) {
        if (item == null) return "";
        Object t = item.get("Title");
        if (t == null) t = item.get("title");
        return t != null ? t.toString().trim() : "";
    }

    static ArrayList<HashMap<String, Object>> mergeCategoryHymns(
            String category,
            List<HashMap<String, Object>> baseList,
            List<HashMap<String, Object>> customList) {
        ArrayList<HashMap<String, Object>> merged;

        if (customList.size() >= baseList.size() && customList.size() >= 45) {
            // Full hymnal pack imported (e.g., 738 SoC or 55 New): keep every customList item intact in order
            Map<String, HashMap<String, Object>> baseByPrimary = new HashMap<>(baseList.size() * 2);
            for (HashMap<String, Object> baseItem : baseList) {
                String pk = getHymnPrimaryIdKey(category, extractTitleStatic(baseItem));
                if (!pk.isEmpty() && !baseByPrimary.containsKey(pk)) {
                    baseByPrimary.put(pk, baseItem);
                }
            }

            merged = new ArrayList<>(customList.size() + 16);
            Set<String> coveredPrimary = new HashSet<>(customList.size() * 2);
            Set<String> coveredCleanTitles = new HashSet<>(customList.size() * 2);
            for (HashMap<String, Object> item : customList) {
                String title = extractTitleStatic(item);
                String pk = getHymnPrimaryIdKey(category, title);
                String cleanKey = normalizeCleanTitleKey(title);
                if (!pk.isEmpty()) {
                    preserveExistingPdfIfBlank(baseByPrimary.get(pk), item);
                    coveredPrimary.add(pk);
                }
                if (!cleanKey.isEmpty()) coveredCleanTitles.add(cleanKey);
                merged.add(item);
            }
            // Append any built-in hymns not already covered by the full pack
            for (HashMap<String, Object> baseItem : baseList) {
                String baseTitle = extractTitleStatic(baseItem);
                String pk = getHymnPrimaryIdKey(category, baseTitle);
                String cleanKey = normalizeCleanTitleKey(baseTitle);
                if (!coveredPrimary.contains(pk) && !coveredCleanTitles.contains(cleanKey)) {
                    merged.add(baseItem);
                }
            }
        } else {
            merged = new ArrayList<>(baseList.size() + customList.size());
            Map<String, Integer> primaryIndexMap = new HashMap<>(baseList.size() * 2);
            Map<String, Integer> exactIndexMap = new HashMap<>(baseList.size() * 2);

            for (HashMap<String, Object> baseItem : baseList) {
                String baseTitle = extractTitleStatic(baseItem);
                String pk = getHymnPrimaryIdKey(category, baseTitle);
                String exactKey = baseTitle.toLowerCase(Locale.ROOT);
                int idx = merged.size();
                if (!pk.isEmpty() && !primaryIndexMap.containsKey(pk)) {
                    primaryIndexMap.put(pk, idx);
                }
                if (!exactKey.isEmpty() && !exactIndexMap.containsKey(exactKey)) {
                    exactIndexMap.put(exactKey, idx);
                }
                merged.add(baseItem);
            }

            for (HashMap<String, Object> customItem : customList) {
                String customTitle = extractTitleStatic(customItem);
                String pk = getHymnPrimaryIdKey(category, customTitle);
                String exactKey = customTitle.toLowerCase(Locale.ROOT);
                Integer matchIndex = !pk.isEmpty() ? primaryIndexMap.get(pk) : null;
                if (matchIndex == null && !exactKey.isEmpty()) {
                    matchIndex = exactIndexMap.get(exactKey);
                }
                if (matchIndex != null) {
                    HashMap<String, Object> existing = merged.get(matchIndex);
                    preserveExistingPdfIfBlank(existing, customItem);
                    merged.set(matchIndex, customItem);
                } else {
                    int idx = merged.size();
                    if (!pk.isEmpty()) primaryIndexMap.put(pk, idx);
                    if (!exactKey.isEmpty()) exactIndexMap.put(exactKey, idx);
                    merged.add(customItem);
                }
            }
        }
        return merged;
    }

    /**
     * Retrieves the merged hymnal list for a given category (built-in + imported).
     * When a full congregation pack is imported (e.g., 700+ SoC hymns or 50+ New hymns),
     * the full pack becomes the authoritative ordered list so hymn numbers match 0..733 cleanly.
     */
    public synchronized ArrayList<HashMap<String, Object>> getHymns(String category) {
        category = sanitizeCategory(category, CATEGORY_NEW);
        if (mMergedCache.containsKey(category)) {
            return new ArrayList<>(mMergedCache.get(category));
        }

        ArrayList<HashMap<String, Object>> baseList = loadBaseHymns(category);
        ArrayList<HashMap<String, Object>> customList = loadCustomHymns(category);
        ArrayList<HashMap<String, Object>> merged = mergeCategoryHymns(category, baseList, customList);

        if (CATEGORY_NEW.equals(category)) {
            merged.sort((a, b) -> getTitle(a).compareToIgnoreCase(getTitle(b)));
        }

        for (HashMap<String, Object> item : merged) {
            enrichHymnMetadata(item);
        }

        mMergedCache.put(category, merged);
        return new ArrayList<>(merged);
    }

    /**
     * Ranked search helper: exact hymn number match -> number prefix -> title match -> lyrics match.
     */
    public static ArrayList<HashMap<String, Object>> searchHymnsRanked(
            List<HashMap<String, Object>> masterList, String rawQuery) {
        ArrayList<HashMap<String, Object>> results = new ArrayList<>();
        if (masterList == null) return results;

        String trimmed = rawQuery != null ? rawQuery.trim() : "";
        if (trimmed.isEmpty()) {
            results.addAll(masterList);
            return results;
        }

        String q = EfikHymnsActivity.normalizeEfik(trimmed);
        String qN = q.replace("ng", "n");

        ArrayList<HashMap<String, Object>> exactNum = new ArrayList<>();
        ArrayList<HashMap<String, Object>> prefixNum = new ArrayList<>();
        ArrayList<HashMap<String, Object>> titleMatch = new ArrayList<>();
        ArrayList<HashMap<String, Object>> lyricsMatch = new ArrayList<>();

        for (HashMap<String, Object> item : masterList) {
            if (!EfikHymnsActivity.matchesPrecomputedHymn(item, q, qN)) continue;

            String num = item.get("_parsed_num") != null
                    ? item.get("_parsed_num").toString().toLowerCase(Locale.ROOT)
                    : "";
            String normTitle = item.get("_norm_title") != null ? item.get("_norm_title").toString() : "";
            String normTitleN = item.get("_norm_title_n") != null ? item.get("_norm_title_n").toString() : "";

            if (!num.isEmpty() && num.equals(q)) {
                exactNum.add(item);
            } else if (!num.isEmpty() && num.startsWith(q)) {
                prefixNum.add(item);
            } else if (normTitle.contains(q) || normTitleN.contains(qN)) {
                titleMatch.add(item);
            } else {
                lyricsMatch.add(item);
            }
        }

        results.addAll(exactNum);
        results.addAll(prefixNum);
        results.addAll(titleMatch);
        results.addAll(lyricsMatch);
        return results;
    }

    private void enrichHymnMetadata(HashMap<String, Object> item) {
        if (item == null || item.containsKey("_norm_search")) return;
        String fullTitle = getTitle(item);
        Object lObj = item.get("Lyrics");
        if (lObj == null) lObj = item.get("lyrics");
        String lyrics = lObj != null ? lObj.toString() : "";

        String normTitle = EfikHymnsActivity.normalizeEfik(fullTitle);
        String normAll = EfikHymnsActivity.normalizeEfik(fullTitle + "\n" + lyrics);
        item.put("_norm_title", normTitle);
        item.put("_norm_title_n", normTitle.replace("ng", "n"));
        item.put("_norm_search", normAll);
        item.put("_norm_search_n", normAll.replace("ng", "n"));

        java.util.regex.Matcher m = EfikHymnsActivity.HYMN_NUM_PATTERN.matcher(fullTitle);
        if (m.find()) {
            item.put("_parsed_num", m.group(1));
            item.put("_parsed_clean_title", m.group(2).trim());
        } else {
            item.put("_parsed_num", "");
            item.put("_parsed_clean_title", fullTitle);
        }
    }

    private String getTitle(HashMap<String, Object> item) {
        if (item == null) return "";
        Object t = item.get("Title");
        if (t == null) t = item.get("title");
        return t != null ? t.toString().trim() : "";
    }

    private int findMatchingHymnIndex(String category, List<HashMap<String, Object>> list, String title) {
        if (title == null || title.isEmpty()) return -1;
        String targetPk = getHymnPrimaryIdKey(category, title);
        String cleanExact = title.toLowerCase(Locale.ROOT).trim();
        for (int i = 0; i < list.size(); i++) {
            String itemTitle = getTitle(list.get(i));
            if (!targetPk.isEmpty() && targetPk.equals(getHymnPrimaryIdKey(category, itemTitle))) {
                return i;
            }
            if (itemTitle.toLowerCase(Locale.ROOT).trim().equals(cleanExact)) {
                return i;
            }
        }
        return -1;
    }

    private ArrayList<HashMap<String, Object>> loadBaseHymns(String category) {
        String assetName;
        if (CATEGORY_SOC.equalsIgnoreCase(category)) {
            assetName = "soc_hymns.json";
        } else if (CATEGORY_EFIK.equalsIgnoreCase(category)) {
            assetName = "efik_hymns.json";
        } else {
            assetName = "new_hymns.json";
        }

        try (InputStreamReader reader = new InputStreamReader(
                mContext.getAssets().open(assetName), StandardCharsets.UTF_8)) {
            Type listType = new TypeToken<ArrayList<HashMap<String, Object>>>() {}.getType();
            ArrayList<HashMap<String, Object>> list = mGson.fromJson(reader, listType);
            return list != null ? list : new ArrayList<>();
        } catch (Exception e) {
            Log.e(TAG, "Error loading base hymns for " + category, e);
            return new ArrayList<>();
        }
    }

    private HashMap<String, ArrayList<HashMap<String, Object>>> readAllCustomHymnsFromDisk() throws IOException {
        File file = new File(mContext.getFilesDir(), CUSTOM_HYMNS_FILE);
        if (!file.exists()) {
            return new HashMap<>();
        }
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            Type mapType = new TypeToken<HashMap<String, ArrayList<HashMap<String, Object>>>>() {}.getType();
            HashMap<String, ArrayList<HashMap<String, Object>>> store = mGson.fromJson(reader, mapType);
            return store != null ? store : new HashMap<>();
        } catch (RuntimeException e) {
            throw new IOException("Corrupt custom hymns store", e);
        }
    }

    private HashMap<String, ArrayList<HashMap<String, Object>>> readAllCustomHymns() throws IOException {
        if (mCustomHymnsCache != null) {
            return mCustomHymnsCache;
        }
        HashMap<String, ArrayList<HashMap<String, Object>>> loaded = readAllCustomHymnsFromDisk();
        mCustomHymnsCache = loaded;
        return loaded;
    }

    public synchronized ArrayList<HashMap<String, Object>> loadCustomHymns(String category) {
        category = sanitizeCategory(category, CATEGORY_NEW);
        try {
            HashMap<String, ArrayList<HashMap<String, Object>>> store = readAllCustomHymns();
            ArrayList<HashMap<String, Object>> list = store.get(category);
            if (list == null) return new ArrayList<>();
            ArrayList<HashMap<String, Object>> copy = new ArrayList<>(list.size());
            for (HashMap<String, Object> item : list) {
                copy.add(item != null ? new HashMap<>(item) : new HashMap<>());
            }
            return copy;
        } catch (Exception e) {
            Log.e(TAG, "Error loading custom hymns", e);
            return new ArrayList<>();
        }
    }

    private synchronized boolean saveCustomHymns(String category, ArrayList<HashMap<String, Object>> items) {
        return saveCustomHymnsBatch(Collections.singletonMap(sanitizeCategory(category, CATEGORY_NEW), items));
    }

    private synchronized boolean saveCustomHymnsBatch(Map<String, ArrayList<HashMap<String, Object>>> updates) {
        if (updates == null || updates.isEmpty()) return true;
        File file = new File(mContext.getFilesDir(), CUSTOM_HYMNS_FILE);
        HashMap<String, ArrayList<HashMap<String, Object>>> store;

        if (mCustomHymnsCache != null) {
            store = new HashMap<>(mCustomHymnsCache);
        } else if (file.exists()) {
            try {
                store = readAllCustomHymnsFromDisk();
            } catch (IOException e) {
                Log.e(TAG, "Refusing to silently overwrite unreadable custom_hymns.json; backing up first", e);
                File backup = new File(mContext.getFilesDir(), CUSTOM_HYMNS_FILE + ".corrupt.bak");
                file.renameTo(backup);
                store = new HashMap<>();
            }
        } else {
            store = new HashMap<>();
        }

        List<String> touchedCategories = new ArrayList<>(updates.size());
        for (Map.Entry<String, ArrayList<HashMap<String, Object>>> update : updates.entrySet()) {
            String category = sanitizeCategory(update.getKey(), CATEGORY_NEW);
            ArrayList<HashMap<String, Object>> items = update.getValue() != null ? update.getValue() : new ArrayList<>();
            ArrayList<HashMap<String, Object>> cleanItems = new ArrayList<>(items.size());
            for (HashMap<String, Object> item : items) {
                if (item == null) continue;
                HashMap<String, Object> copy = new HashMap<>();
                for (Map.Entry<String, Object> e : item.entrySet()) {
                    if (e.getKey() != null && !e.getKey().startsWith("_")) {
                        copy.put(e.getKey(), e.getValue());
                    }
                }
                copy.put("category", category);
                cleanItems.add(copy);
            }
            store.put(category, cleanItems);
            touchedCategories.add(category);
        }

        File tempFile = new File(mContext.getFilesDir(), CUSTOM_HYMNS_FILE + ".tmp");
        File backupFile = new File(mContext.getFilesDir(), CUSTOM_HYMNS_FILE + ".bak");
        boolean replaced = false;
        try {
            if (backupFile.exists()) backupFile.delete();
            try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(tempFile), StandardCharsets.UTF_8)) {
                mGson.toJson(store, writer);
                writer.flush();
            }
            replaced = tempFile.renameTo(file);
            if (!replaced) {
                boolean backedUp = !file.exists() || file.renameTo(backupFile);
                if (backedUp) {
                    replaced = tempFile.renameTo(file);
                    if (!replaced && backupFile.exists()) {
                        backupFile.renameTo(file);
                    }
                }
            }
            if (replaced) {
                if (backupFile.exists()) backupFile.delete();
                mCustomHymnsCache = store;
                for (String cat : touchedCategories) {
                    mMergedCache.remove(cat);
                }
                mCatalogVersion.incrementAndGet();
            }
            return replaced;
        } catch (IOException e) {
            Log.e(TAG, "Error saving custom hymns", e);
            return false;
        } finally {
            if (!replaced && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    String findExistingHymnTitle(String category, String title) {
        if (title == null || title.trim().isEmpty()) return null;
        String sanitized = sanitizeCategory(category, CATEGORY_NEW);
        ArrayList<HashMap<String, Object>> merged = getHymns(sanitized);
        int idx = findMatchingHymnIndex(sanitized, merged, title.trim());
        return idx >= 0 ? getTitle(merged.get(idx)) : null;
    }

    public synchronized boolean addOrUpdateHymn(String category, String title, String lyrics, String pdfFileName) {
        if (title == null || title.trim().isEmpty()) return false;
        category = sanitizeCategory(category, CATEGORY_NEW);

        String trimmedTitle = title.trim();
        String resolvedPdf = pdfFileName != null ? pdfFileName.trim() : "";

        if (resolvedPdf.isEmpty()) {
            ArrayList<HashMap<String, Object>> merged = getHymns(category);
            int mergedIdx = findMatchingHymnIndex(category, merged, trimmedTitle);
            if (mergedIdx >= 0) {
                Object existingPdf = merged.get(mergedIdx).get("PDF_File");
                if (existingPdf != null && !existingPdf.toString().trim().isEmpty()) {
                    resolvedPdf = existingPdf.toString().trim();
                }
            }
        }

        ArrayList<HashMap<String, Object>> customList = loadCustomHymns(category);
        HashMap<String, Object> newItem = new HashMap<>();
        newItem.put("Title", trimmedTitle);
        newItem.put("Lyrics", lyrics != null ? lyrics : "");
        newItem.put("PDF_File", resolvedPdf);
        newItem.put("category", category);

        int index = findMatchingHymnIndex(category, customList, trimmedTitle);
        if (index >= 0) {
            customList.set(index, newItem);
        } else {
            customList.add(newItem);
        }

        return saveCustomHymns(category, customList);
    }

    public HymnPackagePreview inspectPackage(Uri uri) {
        String fileName = "hymn_package";
        long fileSize = 0;

        if (uri == null) {
            return HymnPackagePreview.failure("No file selected.");
        }

        if ("content".equalsIgnoreCase(uri.getScheme())) {
            try (Cursor cursor = mContext.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (nameIdx != -1) {
                        String n = cursor.getString(nameIdx);
                        if (n != null && !n.trim().isEmpty()) fileName = n;
                    }
                    int sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (sizeIdx != -1) fileSize = cursor.getLong(sizeIdx);
                }
            } catch (Exception ignored) {}
        } else if (uri.getPath() != null) {
            File f = new File(uri.getPath());
            fileName = f.getName();
            fileSize = f.length();
        }

        if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
            return HymnPackagePreview.failure("Cannot import Android application packages (.apk). Please choose a valid hymn package (.acc, .hymn, or .json).");
        }

        try (InputStream raw = mContext.getContentResolver().openInputStream(uri)) {
            if (raw == null) {
                return HymnPackagePreview.failure("Unable to open the selected file.");
            }
            return inspectStream(raw, fileName, fileSize);
        } catch (Exception e) {
            Log.e(TAG, "Failed reading file data", e);
            return HymnPackagePreview.failure("Error reading file: " + e.getMessage());
        }
    }

    public HymnPackagePreview inspectStream(InputStream rawStream, String fileName, long fileSize) {
        HymnPackagePreview preview = new HymnPackagePreview();
        preview.fileName = (fileName != null && !fileName.trim().isEmpty()) ? fileName : "hymn_package";
        preview.fileSize = fileSize;

        BufferedInputStream bis = new BufferedInputStream(rawStream, 16384);
        bis.mark(8);
        byte[] header = new byte[4];
        int headerRead;
        try {
            headerRead = bis.read(header);
            bis.reset();
        } catch (IOException e) {
            return HymnPackagePreview.failure("Error reading file header: " + e.getMessage());
        }

        if (headerRead <= 0) {
            return HymnPackagePreview.failure("The selected file is empty.");
        }

        boolean isZip = (headerRead == 4
                && header[0] == 0x50 && header[1] == 0x4B
                && header[2] == 0x03 && header[3] == 0x04);

        List<HashMap<String, Object>> incomingHymns = new ArrayList<>();

        if (isZip) {
            boolean isApk = false;
            String preferredJsonManifest = null;
            String fallbackJsonManifest = null;
            int entryCount = 0;
            long totalExtracted = 0;

            File stagingDir = new File(mContext.getCacheDir(), "import_staging_" + UUID.randomUUID().toString());
            stagingDir.mkdirs();
            preview.stagingDir = stagingDir;

            try (ZipInputStream zis = new ZipInputStream(bis)) {
                String canonicalStaging = stagingDir.getCanonicalPath() + File.separator;
                ZipEntry entry;
                byte[] buf = new byte[16384];

                while ((entry = zis.getNextEntry()) != null) {
                    if (++entryCount > MAX_ZIP_ENTRIES) {
                        cleanupStaging(preview);
                        return HymnPackagePreview.failure("Package exceeds maximum allowed file count (" + MAX_ZIP_ENTRIES + ").");
                    }
                    if (entry.isDirectory() || isIgnoredZipMetadataEntry(entry.getName())) {
                        zis.closeEntry();
                        continue;
                    }

                    String safeName = sanitizeFileName(entry.getName());
                    String lowerName = safeName.toLowerCase(Locale.ROOT);
                    if (lowerName.equals("androidmanifest.xml") || lowerName.endsWith(".dex") || lowerName.equals("resources.arsc")) {
                        isApk = true;
                        break;
                    }

                    if (lowerName.endsWith(".json")) {
                        if (preferredJsonManifest != null
                                || (!"hymns.json".equals(lowerName) && fallbackJsonManifest != null)) {
                            zis.closeEntry();
                            continue;
                        }
                        ByteArrayOutputStream jsonBuf = new ByteArrayOutputStream();
                        int len;
                        long jsonBytes = 0;
                        while ((len = zis.read(buf)) != -1) {
                            jsonBytes += len;
                            totalExtracted += len;
                            if (jsonBytes > MAX_JSON_MANIFEST_BYTES || totalExtracted > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                cleanupStaging(preview);
                                return HymnPackagePreview.failure("Package manifest exceeds safety size limits.");
                            }
                            jsonBuf.write(buf, 0, len);
                        }
                        String content = jsonBuf.toString(StandardCharsets.UTF_8.name());
                        if ("hymns.json".equals(lowerName)) {
                            preferredJsonManifest = content;
                        } else if (fallbackJsonManifest == null) {
                            fallbackJsonManifest = content;
                        }
                    } else if (lowerName.endsWith(".pdf") && !safeName.isEmpty()) {
                        File outFile = new File(stagingDir, safeName);
                        if (!outFile.getCanonicalPath().startsWith(canonicalStaging)) {
                            cleanupStaging(preview);
                            return HymnPackagePreview.failure("Invalid file path detected in package.");
                        }
                        try (FileOutputStream fos = new FileOutputStream(outFile)) {
                            int len;
                            while ((len = zis.read(buf)) != -1) {
                                totalExtracted += len;
                                if (totalExtracted > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                    cleanupStaging(preview);
                                    return HymnPackagePreview.failure("Package exceeds maximum uncompressed size limit.");
                                }
                                fos.write(buf, 0, len);
                            }
                        }
                        if (!hasPdfHeader(outFile)) {
                            outFile.delete();
                            zis.closeEntry();
                            continue;
                        }
                        preview.stagedScoreFiles.put(safeName, outFile);
                    } else if (lowerName.equals("bible_bilingual.db") || lowerName.endsWith(".db")) {
                        if (preview.stagedBibleDbFile != null && !"bible_bilingual.db".equals(lowerName)) {
                            zis.closeEntry();
                            continue;
                        }
                        File outFile = new File(stagingDir, "bible_bilingual.db");
                        if (!outFile.getCanonicalPath().startsWith(canonicalStaging)) {
                            cleanupStaging(preview);
                            return HymnPackagePreview.failure("Invalid database path in package.");
                        }
                        try (FileOutputStream fos = new FileOutputStream(outFile)) {
                            int len;
                            while ((len = zis.read(buf)) != -1) {
                                totalExtracted += len;
                                if (totalExtracted > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                    cleanupStaging(preview);
                                    return HymnPackagePreview.failure("Package exceeds maximum uncompressed size limit.");
                                }
                                fos.write(buf, 0, len);
                            }
                        }
                        preview.stagedBibleDbFile = outFile;
                        preview.hasBibleDatabase = true;
                    }
                    zis.closeEntry();
                }
            } catch (Exception e) {
                cleanupStaging(preview);
                return HymnPackagePreview.failure("Error reading compressed package: " + e.getMessage());
            }

            if (isApk) {
                cleanupStaging(preview);
                return HymnPackagePreview.failure("The selected file is an Android application package (.apk), not a hymn bundle.");
            }

            if (preview.hasBibleDatabase) {
                Set<String> cols = AssetUtil.validateImportedBibleDatabase(preview.stagedBibleDbFile);
                if (cols == null) {
                    cleanupStaging(preview);
                    return HymnPackagePreview.failure("The Bible database in this package is invalid or missing required verses tables/columns.");
                }
                preview.bibleTranslationCount = AssetUtil.countSupportedTranslations(cols);
                preview.bibleTranslationsSummary = AssetUtil.formatTranslationsSummary(cols);
            }

            String jsonManifest = preferredJsonManifest != null ? preferredJsonManifest : fallbackJsonManifest;
            if ((jsonManifest == null || jsonManifest.trim().isEmpty())
                    && !preview.hasBibleDatabase
                    && preview.stagedScoreFiles.isEmpty()) {
                cleanupStaging(preview);
                return HymnPackagePreview.failure("Package does not contain hymn, musical score, or Bible data.");
            }

            if (preview.fileSize <= 0) {
                preview.fileSize = totalExtracted;
            }

            if (jsonManifest != null && !jsonManifest.trim().isEmpty()) {
                try {
                    incomingHymns = parseHymnsJson(jsonManifest);
                } catch (Exception e) {
                    cleanupStaging(preview);
                    return HymnPackagePreview.failure("Failed parsing package manifest: " + e.getMessage());
                }
            }
        } else {
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int len;
                long total = 0;
                while ((len = bis.read(buf)) != -1) {
                    total += len;
                    if (total > MAX_JSON_MANIFEST_BYTES) {
                        return HymnPackagePreview.failure("JSON file exceeds maximum supported size (16 MB).");
                    }
                    baos.write(buf, 0, len);
                }
                if (preview.fileSize <= 0) preview.fileSize = total;
                String jsonStr = baos.toString(StandardCharsets.UTF_8.name()).trim();
                if (!jsonStr.startsWith("{") && !jsonStr.startsWith("[")) {
                    return HymnPackagePreview.failure("Unsupported file format: expected a valid .acc hymn package or JSON hymn file.");
                }
                incomingHymns = parseHymnsJson(jsonStr);
            } catch (Exception e) {
                return HymnPackagePreview.failure("Invalid file format: " + e.getMessage());
            }
        }

        if ((incomingHymns == null || incomingHymns.isEmpty())
                && !preview.hasBibleDatabase
                && preview.stagedScoreFiles.isEmpty()) {
            cleanupStaging(preview);
            return HymnPackagePreview.failure("No valid hymns, musical scores, or Bible database found in the selected file.");
        }

        if (preview.hasBibleDatabase) {
            String summary = preview.bibleTranslationsSummary;
            String title = preview.bibleTranslationCount > 0 && !summary.isEmpty()
                    ? ("Holy Bible Database (" + preview.bibleTranslationCount + " Translations: " + summary + ")")
                    : "Holy Bible Database";
            String desc = preview.bibleTranslationCount > 0
                    ? ("Upgrades offline Bible database with " + preview.bibleTranslationCount + " translation(s)")
                    : "Upgrades offline Bible database";
            preview.items.add(new HymnPreviewItem(title, "bible", true, false, desc));
        }

        Map<String, ArrayList<HashMap<String, Object>>> previewByCat = new HashMap<>();
        Map<String, Map<String, Integer>> customTitleIndexByCat = new HashMap<>();
        Map<String, Map<String, HashMap<String, Object>>> baseItemsByCat = new HashMap<>();

        for (HashMap<String, Object> hymn : incomingHymns) {
            Object catObj = hymn.containsKey("category") ? hymn.get("category") : hymn.get("Category");
            String cat = sanitizeCategory(catObj != null ? catObj.toString() : null, CATEGORY_NEW);
            hymn.put("category", cat);

            if (!previewByCat.containsKey(cat)) {
                ArrayList<HashMap<String, Object>> existingCustom = loadCustomHymns(cat);
                previewByCat.put(cat, existingCustom);
                customTitleIndexByCat.put(cat, buildCustomIndexMap(cat, existingCustom));
            }
            if (!baseItemsByCat.containsKey(cat)) {
                baseItemsByCat.put(cat, buildBaseItemMap(cat));
            }

            ArrayList<HashMap<String, Object>> targetList = previewByCat.get(cat);
            Map<String, Integer> customIdxMap = customTitleIndexByCat.get(cat);
            Map<String, HashMap<String, Object>> baseMap = baseItemsByCat.get(cat);

            HashMap<String, Object> simCopy = new HashMap<>(hymn);
            String title = getTitle(simCopy);
            boolean isUpdate = applyIncomingHymn(cat, targetList, customIdxMap, baseMap, simCopy);
            if (isUpdate) {
                preview.updatedHymnsCount++;
            } else {
                preview.newHymnsCount++;
            }

            String lyrics = hymn.containsKey("Lyrics") && hymn.get("Lyrics") != null ? hymn.get("Lyrics").toString().trim() : "";
            String snippet = "";
            if (!lyrics.isEmpty()) {
                String[] lines = lyrics.split("\n");
                StringBuilder snipBuf = new StringBuilder();
                int lineCount = 0;
                for (String l : lines) {
                    String clean = l.trim();
                    if (!clean.isEmpty()) {
                        if (lineCount > 0) snipBuf.append(" / ");
                        snipBuf.append(clean);
                        lineCount++;
                        if (lineCount >= 2 || snipBuf.length() > 90) break;
                    }
                }
                snippet = snipBuf.toString();
                if (snippet.length() > 95) {
                    snippet = snippet.substring(0, 92) + "...";
                }
            }

            Object pdfObj = hymn.get("PDF_File");
            String pdfStr = pdfObj != null ? sanitizeFileName(pdfObj.toString()) : "";
            boolean hasScore = !pdfStr.isEmpty()
                    && (preview.stagedScoreFiles.containsKey(pdfStr) || hasPdfAvailable(pdfStr));

            preview.items.add(new HymnPreviewItem(title, cat, isUpdate, hasScore, snippet));
        }

        preview.incomingHymns = new ArrayList<>(incomingHymns);
        preview.totalHymns = incomingHymns.size();
        preview.scoresCount = preview.stagedScoreFiles.size();
        preview.isValid = true;
        return preview;
    }

    static boolean isIgnoredZipMetadataEntry(String rawEntryName) {
        if (rawEntryName == null || rawEntryName.isEmpty()) return true;
        String normalized = rawEntryName.replace('\\', '/');
        while (normalized.startsWith("./") || normalized.startsWith("/")) {
            normalized = normalized.startsWith("./") ? normalized.substring(2) : normalized.substring(1);
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (lower.startsWith("__macosx/") || lower.contains("/__macosx/")) {
            return true;
        }
        String base = sanitizeFileName(normalized);
        return base.isEmpty() || base.startsWith("._");
    }

    static boolean hasPdfHeader(File file) {
        if (file == null || !file.isFile() || file.length() < 5) return false;
        byte[] sig = new byte[5];
        try (FileInputStream fis = new FileInputStream(file)) {
            int read = fis.read(sig);
            return read == 5
                    && sig[0] == '%'
                    && sig[1] == 'P'
                    && sig[2] == 'D'
                    && sig[3] == 'F'
                    && sig[4] == '-';
        } catch (IOException e) {
            return false;
        }
    }

    private Map<String, Integer> buildCustomIndexMap(String cat, List<HashMap<String, Object>> existingCustom) {
        Map<String, Integer> idxMap = new HashMap<>(existingCustom.size() * 2 + 16);
        for (int i = 0; i < existingCustom.size(); i++) {
            String t = getTitle(existingCustom.get(i));
            String pk = getHymnPrimaryIdKey(cat, t);
            String exact = t.isEmpty() ? "" : ("exact:" + t.toLowerCase(Locale.ROOT));
            if (!pk.isEmpty() && !idxMap.containsKey(pk)) idxMap.put(pk, i);
            if (!exact.isEmpty() && !idxMap.containsKey(exact)) idxMap.put(exact, i);
        }
        return idxMap;
    }

    private Map<String, HashMap<String, Object>> buildBaseItemMap(String cat) {
        Map<String, HashMap<String, Object>> baseMap = new HashMap<>();
        for (HashMap<String, Object> baseItem : loadBaseHymns(cat)) {
            String bt = getTitle(baseItem);
            String pk = getHymnPrimaryIdKey(cat, bt);
            String exact = bt.isEmpty() ? "" : ("exact:" + bt.toLowerCase(Locale.ROOT));
            if (!pk.isEmpty() && !baseMap.containsKey(pk)) baseMap.put(pk, baseItem);
            if (!exact.isEmpty() && !baseMap.containsKey(exact)) baseMap.put(exact, baseItem);
        }
        return baseMap;
    }

    public void cleanupStaging(HymnPackagePreview preview) {
        if (preview == null || preview.stagingDir == null) return;
        deleteRecursive(preview.stagingDir);
        preview.stagingDir = null;
        preview.stagedScoreFiles.clear();
        preview.stagedBibleDbFile = null;
    }

    private static void deleteRecursive(File target) {
        if (target == null || !target.exists()) return;
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }
        target.delete();
    }

    public synchronized ImportResult commitImport(HymnPackagePreview preview) {
        if (preview == null || !preview.isValid) {
            return new ImportResult(false, preview != null ? preview.errorMessage : "Invalid import preview");
        }

        int savedScores = 0;
        int attemptedScores = 0;
        int appliedNew = 0;
        int appliedUpdated = 0;
        boolean bibleInstalled = false;
        try {
            if (preview.hasBibleDatabase && preview.stagedBibleDbFile != null && preview.stagedBibleDbFile.exists()) {
                bibleInstalled = AssetUtil.installImportedBibleDatabase(mContext, preview.stagedBibleDbFile);
                if (!bibleInstalled) {
                    return new ImportResult(false, "Failed installing the Bible database. Existing data was preserved.");
                }
            }

            if (!preview.stagedScoreFiles.isEmpty()) {
                File scoresDir = new File(mContext.getFilesDir(), SCORES_DIR);
                scoresDir.mkdirs();
                String canonicalScores = scoresDir.getCanonicalPath() + File.separator;

                for (Map.Entry<String, File> entry : preview.stagedScoreFiles.entrySet()) {
                    String safeName = sanitizeFileName(entry.getKey());
                    File stagedFile = entry.getValue();
                    if (safeName.isEmpty() || stagedFile == null || !stagedFile.exists()) continue;

                    File outFile = new File(scoresDir, safeName);
                    if (!outFile.getCanonicalPath().startsWith(canonicalScores)) continue;

                    attemptedScores++;
                    if (moveOrCopyFile(stagedFile, outFile)) {
                        savedScores++;
                    }
                }
                rebuildImportedPdfCache();
                if (savedScores > 0) {
                    mCatalogVersion.incrementAndGet();
                }
                if (savedScores < attemptedScores) {
                    return new ImportResult(false, "Failed saving one or more musical score files. Please check available storage and try again.");
                }
            }

            if (!preview.incomingHymns.isEmpty()) {
                Map<String, ArrayList<HashMap<String, Object>>> toSave = new HashMap<>();
                Map<String, Map<String, Integer>> customIdxByCat = new HashMap<>();
                Map<String, Map<String, HashMap<String, Object>>> baseByCat = new HashMap<>();

                for (HashMap<String, Object> incoming : preview.incomingHymns) {
                    if (incoming == null) continue;
                    HashMap<String, Object> copy = new HashMap<>(incoming);
                    Object catObj = copy.containsKey("category") ? copy.get("category") : copy.get("Category");
                    String cat = sanitizeCategory(catObj != null ? catObj.toString() : null, CATEGORY_NEW);
                    copy.put("category", cat);

                    if (!toSave.containsKey(cat)) {
                        ArrayList<HashMap<String, Object>> currentCustom = loadCustomHymns(cat);
                        toSave.put(cat, currentCustom);
                        customIdxByCat.put(cat, buildCustomIndexMap(cat, currentCustom));
                        baseByCat.put(cat, buildBaseItemMap(cat));
                    }

                    boolean isUpdate = applyIncomingHymn(cat, toSave.get(cat), customIdxByCat.get(cat), baseByCat.get(cat), copy);
                    if (isUpdate) {
                        appliedUpdated++;
                    } else {
                        appliedNew++;
                    }
                }

                if (!saveCustomHymnsBatch(toSave)) {
                    return new ImportResult(false, "Failed saving imported hymns. Please check available storage and try again.");
                }
            }

            int totalApplied = appliedNew + appliedUpdated;
            StringBuilder msg = new StringBuilder();
            msg.append(String.format(Locale.getDefault(),
                    "Successfully imported %d hymn(s) (%d new, %d updated)",
                    totalApplied, appliedNew, appliedUpdated));
            if (savedScores > 0) {
                msg.append(", ").append(savedScores).append(" musical score(s)");
            }
            if (bibleInstalled) {
                String summary = preview.bibleTranslationsSummary;
                if (preview.bibleTranslationCount > 0 && !summary.isEmpty()) {
                    msg.append(", and the ").append(preview.bibleTranslationCount)
                            .append("-translation Holy Bible database (").append(summary).append(")");
                } else {
                    msg.append(", and the Holy Bible database");
                }
            }
            msg.append(".");

            ImportResult result = new ImportResult(true, msg.toString());
            result.importedCount = appliedNew;
            result.updatedCount = appliedUpdated;
            result.scoresCount = savedScores;
            result.bibleUpdated = bibleInstalled;
            for (HymnPreviewItem item : preview.items) {
                result.hymnTitles.add(item.title);
            }
            return result;
        } catch (IOException e) {
            Log.e(TAG, "Error committing import", e);
            return new ImportResult(false, "Failed saving package: " + e.getMessage());
        } finally {
            cleanupStaging(preview);
        }
    }

    private static boolean moveOrCopyFile(File src, File dst) {
        if (dst.exists()) {
            dst.delete();
        }
        if (src.renameTo(dst)) {
            return true;
        }
        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int len;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            out.flush();
            return true;
        } catch (IOException e) {
            Log.e(TAG, "Failed copying score file " + dst.getName(), e);
            return false;
        }
    }

    public List<HashMap<String, Object>> parseHymnsJson(String jsonStr) throws Exception {
        return parseHymnsJsonStatic(jsonStr);
    }

    static List<HashMap<String, Object>> parseHymnsJsonStatic(String jsonStr) throws Exception {
        List<HashMap<String, Object>> list = new ArrayList<>();
        if (jsonStr == null || jsonStr.trim().isEmpty()) return list;

        JsonElement parsed = JsonParser.parseString(jsonStr.trim());
        if (parsed.isJsonArray()) {
            JsonArray arr = parsed.getAsJsonArray();
            for (int i = 0; i < arr.size(); i++) {
                JsonElement el = arr.get(i);
                if (el != null && el.isJsonObject()) {
                    HashMap<String, Object> map = jsonObjectToMap(el.getAsJsonObject(), null);
                    if (map != null) list.add(map);
                }
            }
        } else if (parsed.isJsonObject()) {
            JsonObject root = parsed.getAsJsonObject();
            if (root.has("hymns") && root.get("hymns").isJsonArray()) {
                JsonArray arr = root.getAsJsonArray("hymns");
                for (int i = 0; i < arr.size(); i++) {
                    JsonElement el = arr.get(i);
                    if (el != null && el.isJsonObject()) {
                        HashMap<String, Object> map = jsonObjectToMap(el.getAsJsonObject(), null);
                        if (map != null) list.add(map);
                    }
                }
            } else if (root.has("Title") || root.has("title")) {
                HashMap<String, Object> map = jsonObjectToMap(root, null);
                if (map != null) list.add(map);
            } else {
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    String catKey = entry.getKey() != null ? entry.getKey().toLowerCase(Locale.ROOT).trim() : "";
                    if (!VALID_CATEGORIES.contains(catKey)) continue;
                    JsonElement val = entry.getValue();
                    if (val != null && val.isJsonArray()) {
                        JsonArray arr = val.getAsJsonArray();
                        for (int i = 0; i < arr.size(); i++) {
                            JsonElement el = arr.get(i);
                            if (el != null && el.isJsonObject()) {
                                HashMap<String, Object> map = jsonObjectToMap(el.getAsJsonObject(), catKey);
                                if (map != null) list.add(map);
                            }
                        }
                    }
                }
            }
        }
        return list;
    }

    private static String optJsonString(JsonObject obj, String fallback, String... keys) {
        for (String key : keys) {
            if (obj.has(key)) {
                JsonElement el = obj.get(key);
                if (el != null && el.isJsonPrimitive()) {
                    return el.getAsString();
                }
            }
        }
        return fallback;
    }

    private static HashMap<String, Object> jsonObjectToMap(JsonObject obj, String categoryOverride) {
        String title = optJsonString(obj, "", "Title", "title");
        if (title == null || title.trim().isEmpty()) {
            return null;
        }
        String lyrics = optJsonString(obj, "", "Lyrics", "lyrics");
        String pdf = sanitizeFileName(optJsonString(obj, "", "PDF_File", "pdf", "pdf_file"));
        String rawCat = categoryOverride != null
                ? categoryOverride
                : optJsonString(obj, CATEGORY_NEW, "category", "Category");
        String category = sanitizeCategory(rawCat, CATEGORY_NEW);

        HashMap<String, Object> map = new HashMap<>();
        map.put("Title", title);
        map.put("Lyrics", lyrics);
        map.put("PDF_File", pdf);
        map.put("category", category);
        return map;
    }

    static Map<String, ArrayList<HashMap<String, Object>>> buildExportManifest(
            String category, List<HashMap<String, Object>> items) {
        String sanitizedCat = sanitizeCategory(category, CATEGORY_NEW);
        ArrayList<HashMap<String, Object>> clean = new ArrayList<>(items != null ? items.size() : 0);
        if (items != null) {
            for (HashMap<String, Object> item : items) {
                if (item == null) continue;
                HashMap<String, Object> copy = new HashMap<>();
                for (Map.Entry<String, Object> e : item.entrySet()) {
                    if (e.getKey() != null && !e.getKey().startsWith("_")) {
                        copy.put(e.getKey(), e.getValue());
                    }
                }
                copy.put("category", sanitizedCat);
                clean.add(copy);
            }
        }
        return Collections.singletonMap(sanitizedCat, clean);
    }

    public File exportHymnsPackage(String category) throws IOException {
        category = sanitizeCategory(category, CATEGORY_NEW);
        ArrayList<HashMap<String, Object>> customHymns = loadCustomHymns(category);
        if (customHymns.isEmpty()) {
            customHymns = loadBaseHymns(category);
        }

        File cacheDir = new File(mContext.getCacheDir(), "exports");
        cacheDir.mkdirs();
        File exportFile = new File(cacheDir, "church_hymns_" + category + ".acc");
        File tempFile = new File(cacheDir, "church_hymns_" + category + ".acc.tmp");
        boolean replaced = false;

        try {
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tempFile))) {
                zos.putNextEntry(new ZipEntry("hymns.json"));
                String json = mGson.toJson(buildExportManifest(category, customHymns));
                zos.write(json.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();

                File scoresDir = new File(mContext.getFilesDir(), SCORES_DIR);
                Set<String> includedPdfs = new HashSet<>();
                for (HashMap<String, Object> item : customHymns) {
                    Object pdfObj = item.get("PDF_File");
                    if (pdfObj != null && !pdfObj.toString().trim().isEmpty()) {
                        String pdfName = sanitizeFileName(pdfObj.toString());
                        if (!pdfName.isEmpty() && !includedPdfs.contains(pdfName)) {
                            File pdfFile = new File(scoresDir, pdfName);
                            if (pdfFile.exists()) {
                                zos.putNextEntry(new ZipEntry(pdfName));
                                try (FileInputStream fis = new FileInputStream(pdfFile)) {
                                    byte[] buf = new byte[16384];
                                    int len;
                                    while ((len = fis.read(buf)) != -1) {
                                        zos.write(buf, 0, len);
                                    }
                                }
                                zos.closeEntry();
                                includedPdfs.add(pdfName);
                            }
                        }
                    }
                }
            }
            replaced = tempFile.renameTo(exportFile);
            if (!replaced) {
                if (exportFile.exists()) exportFile.delete();
                replaced = tempFile.renameTo(exportFile);
            }
            if (!replaced) {
                throw new IOException("Failed finalizing exported package file.");
            }
            return exportFile;
        } finally {
            if (!replaced && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    public synchronized void resetCategory(String category) {
        category = sanitizeCategory(category, CATEGORY_NEW);
        saveCustomHymns(category, new ArrayList<>());
        mMergedCache.remove(category);
        pruneOrphanedScores();
    }

    public synchronized void resetAllCategories() {
        for (String cat : VALID_CATEGORIES) {
            saveCustomHymns(cat, new ArrayList<>());
            mMergedCache.remove(cat);
        }
        File scoresDir = new File(mContext.getFilesDir(), SCORES_DIR);
        File[] files = scoresDir.listFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
        rebuildImportedPdfCache();
        mCatalogVersion.incrementAndGet();
        AssetUtil.resetImportedBibleDatabase(mContext);
    }

    private void pruneOrphanedScores() {
        Set<String> referenced = new HashSet<>();
        for (String cat : VALID_CATEGORIES) {
            for (HashMap<String, Object> item : loadCustomHymns(cat)) {
                Object pdfObj = item.get("PDF_File");
                if (pdfObj != null) {
                    String name = sanitizeFileName(pdfObj.toString());
                    if (!name.isEmpty()) referenced.add(name);
                }
            }
        }
        File scoresDir = new File(mContext.getFilesDir(), SCORES_DIR);
        File[] files = scoresDir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!referenced.contains(f.getName())) {
                    f.delete();
                }
            }
        }
        rebuildImportedPdfCache();
    }
}
