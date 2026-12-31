package com.trust.acc;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * Lightweight SharedPreferences store recording the last opened Bible chapter or hymn
 * so the Home Worship Hub offers 1-tap contextual continuity with zero database overhead.
 */
public final class LastReadPrefs {

    private static final String PREFS_NAME = "last_read_prefs";
    private static final String KEY_TYPE = "type"; // "bible", "soc", "efik", "new"
    private static final String KEY_LABEL = "label";
    private static final String KEY_BOOK_ID = "book_id";
    private static final String KEY_BOOK_NAME = "book_name";
    private static final String KEY_CHAPTER = "chapter";
    private static final String KEY_NAME_EFI = "name_efi";
    private static final String KEY_CHAPTER_COUNT = "chapter_count";
    private static final String KEY_TITLE = "title";
    private static final String KEY_PDF = "pdf";

    private LastReadPrefs() {}

    public static final class Entry {
        public final String type;
        public final String chipLabel;
        public final String bookId;
        public final String bookName;
        public final int chapter;
        public final String nameEfi;
        public final int chapterCount;
        public final String title;
        public final String pdf;

        Entry(String type, String chipLabel, String bookId, String bookName, int chapter,
              String nameEfi, int chapterCount, String title, String pdf) {
            this.type = type;
            this.chipLabel = chipLabel;
            this.bookId = bookId;
            this.bookName = bookName;
            this.chapter = chapter;
            this.nameEfi = nameEfi;
            this.chapterCount = chapterCount;
            this.title = title;
            this.pdf = pdf;
        }

        public Intent buildIntent(Context context) {
            if ("bible".equals(type)) {
                Intent i = new Intent(context, BibleReaderActivity.class);
                i.putExtra("book_id", bookId);
                i.putExtra("book_name", bookName);
                i.putExtra("chapter_number", String.valueOf(Math.max(1, chapter)));
                if (nameEfi != null && !nameEfi.isEmpty()) {
                    i.putExtra("name_efi", nameEfi);
                }
                if (chapterCount > 0) {
                    i.putExtra("chapter_count", String.valueOf(chapterCount));
                }
                return i;
            } else if ("new".equals(type)) {
                Intent i = new Intent(context, NewLyricsActivity.class);
                i.putExtra("Title", title);
                i.putExtra("Lyrics", "");
                i.putExtra("pdf", pdf != null ? pdf : "");
                return i;
            } else {
                Intent i = new Intent(context, LyricsActivity.class);
                i.putExtra("Title", title);
                i.putExtra("Lyrics", "");
                i.putExtra("source_type", "efik".equals(type) ? "efik" : "soc");
                return i;
            }
        }
    }

    public static void recordBibleChapter(Context context, String bookId, String bookName,
                                          int chapter, String nameEfi, int chapterCount) {
        if (context == null || bookName == null || bookName.trim().isEmpty() || chapter < 1) return;
        String label = bookName.trim() + " " + chapter;
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        sp.edit()
                .putString(KEY_TYPE, "bible")
                .putString(KEY_LABEL, label)
                .putString(KEY_BOOK_ID, bookId != null ? bookId : "10")
                .putString(KEY_BOOK_NAME, bookName.trim())
                .putInt(KEY_CHAPTER, chapter)
                .putString(KEY_NAME_EFI, nameEfi != null ? nameEfi : "")
                .putInt(KEY_CHAPTER_COUNT, Math.max(0, chapterCount))
                .remove(KEY_TITLE)
                .remove(KEY_PDF)
                .apply();
    }

    public static void recordHymn(Context context, String sourceType, String title, String pdf) {
        if (context == null || title == null || title.trim().isEmpty()) return;
        String cleanType = ("efik".equals(sourceType) || "new".equals(sourceType)) ? sourceType : "soc";
        String trimmedTitle = title.trim();
        String prefix = "efik".equals(cleanType) ? "Efik" : ("new".equals(cleanType) ? "New" : "SoC");
        String numId = HymnRepository.extractHymnNumberId(trimmedTitle);
        String label;
        if (!numId.isEmpty()) {
            label = prefix + " " + numId.toUpperCase(Locale.ROOT);
        } else {
            label = trimmedTitle.length() > 18 ? (trimmedTitle.substring(0, 17).trim() + "…") : trimmedTitle;
        }
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        sp.edit()
                .putString(KEY_TYPE, cleanType)
                .putString(KEY_LABEL, label)
                .putString(KEY_TITLE, trimmedTitle)
                .putString(KEY_PDF, pdf != null ? pdf : "")
                .remove(KEY_BOOK_ID)
                .remove(KEY_BOOK_NAME)
                .remove(KEY_CHAPTER)
                .remove(KEY_NAME_EFI)
                .remove(KEY_CHAPTER_COUNT)
                .apply();
    }

    public static Entry getLastRead(Context context) {
        if (context == null) return null;
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String type = sp.getString(KEY_TYPE, "");
        String label = sp.getString(KEY_LABEL, "");
        if (type == null || type.isEmpty() || label == null || label.isEmpty()) {
            return null;
        }
        if ("bible".equals(type)) {
            String bookId = sp.getString(KEY_BOOK_ID, "");
            String bookName = sp.getString(KEY_BOOK_NAME, "");
            int chapter = sp.getInt(KEY_CHAPTER, 0);
            if (bookId == null || bookId.isEmpty() || bookName == null || bookName.isEmpty() || chapter < 1) {
                return null;
            }
            return new Entry(
                    type, label, bookId, bookName, chapter,
                    sp.getString(KEY_NAME_EFI, ""),
                    sp.getInt(KEY_CHAPTER_COUNT, 0),
                    "", ""
            );
        }
        String title = sp.getString(KEY_TITLE, "");
        if (title == null || title.isEmpty()) {
            return null;
        }
        return new Entry(type, label, "", "", 0, "", 0, title, sp.getString(KEY_PDF, ""));
    }
}
