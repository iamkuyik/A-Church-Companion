package com.trust.acc;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.trust.acc.databinding.ItemQuickJumpRowBinding;
import com.trust.acc.databinding.MainBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends AppCompatActivity {

	private static final PathInterpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

	private MainBinding binding;
	private SharedPreferences theme_prefs;

	private final List<QuickJumpController.QuickJumpResult> quickJumpResults = new ArrayList<>();
	private QuickJumpAdapter quickJumpAdapter;
	private final Handler qjHandler = new Handler(Looper.getMainLooper());
	private Runnable pendingQjSearch;
	private final AtomicInteger qjSearchSeq = new AtomicInteger(0);
	private OnBackPressedCallback overlayBackCallback;
	private long loadedCatalogVersion = -1L;
	private boolean hasLoadedCounts = false;

	private ArrayList<HashMap<String, Object>> cachedBooks = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> cachedSoc = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> cachedEfik = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> cachedNew = new ArrayList<>();
	private LastReadPrefs.Entry lastReadEntry = null;

	@Override
	protected void onCreate(Bundle _savedInstanceState) {
		UiFlowUtil.applyActivityTransitions(this);
		theme_prefs = getSharedPreferences("theme_prefs", Activity.MODE_PRIVATE);
		super.onCreate(_savedInstanceState);
		binding = MainBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemBarUtil.applyEdgeToEdgeSplit(this, binding.rootHome, binding.homeHeader, binding.scrollHome, null);
		// Also apply status-bar + IME insets cleanly when Quick-Jump overlay is active
		applyOverlayInsets();

		HymnRepository.getInstance(this).preloadAllAsync();
		AssetUtil.preloadAsync(this);
		SavedManager.preloadAsync(this);
		initialize();
		loadLibraryCountsAsync();
	}

	private void applyOverlayInsets() {
		final int qjHeadTop = binding.qjHeader.getPaddingTop();
		final int qjHeadL = binding.qjHeader.getPaddingLeft();
		final int qjHeadR = binding.qjHeader.getPaddingRight();
		final int qjListB = binding.lvQuickJump.getPaddingBottom();
		androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.quickJumpOverlay, (v, insets) -> {
			androidx.core.graphics.Insets bars = insets.getInsets(
					androidx.core.view.WindowInsetsCompat.Type.systemBars()
							| androidx.core.view.WindowInsetsCompat.Type.displayCutout());
			androidx.core.graphics.Insets ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
			binding.qjHeader.setPadding(qjHeadL + bars.left, qjHeadTop + bars.top, qjHeadR + bars.right,
					binding.qjHeader.getPaddingBottom());
			binding.lvQuickJump.setPadding(
					binding.lvQuickJump.getPaddingLeft(),
					binding.lvQuickJump.getPaddingTop(),
					binding.lvQuickJump.getPaddingRight(),
					qjListB + Math.max(bars.bottom, ime.bottom));
			return insets;
		});
	}

	private boolean isCurrentlyNightMode() {
		String currentMode = theme_prefs.getString("mode", "system");
		if ("dark".equals(currentMode)) return true;
		if ("light".equals(currentMode)) return false;
		int flags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
		return flags == Configuration.UI_MODE_NIGHT_YES;
	}

	private void initialize() {
		overlayBackCallback = new OnBackPressedCallback(false) {
			@Override
			public void handleOnBackPressed() {
				closeQuickJump();
			}
		};
		getOnBackPressedDispatcher().addCallback(this, overlayBackCallback);

		View.OnClickListener openSaved = _view -> startActivity(new Intent(this, SavedActivity.class));
		binding.btnSaved.setOnClickListener(openSaved);
		binding.chipSaved.setOnClickListener(openSaved);

		binding.chipResume.setOnClickListener(v -> {
			if (lastReadEntry != null) {
				startActivity(lastReadEntry.buildIntent(this));
			}
		});

		updateThemeButtonIcon();

		binding.btnTheme.setOnClickListener(_view -> {
			_view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
			if (isCurrentlyNightMode()) {
				theme_prefs.edit().putString("mode", "light").apply();
				AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
			} else {
				theme_prefs.edit().putString("mode", "dark").apply();
				AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
			}
			updateThemeButtonIcon();
		});

		binding.btnTheme.setOnLongClickListener(_view -> {
			_view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
			theme_prefs.edit().putString("mode", "system").apply();
			AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
			updateThemeButtonIcon();
			Toast.makeText(getApplicationContext(), "Theme: System Default", Toast.LENGTH_SHORT).show();
			return true;
		});

		binding.button1.setOnClickListener(_view -> startActivity(new Intent(this, SocHymnsActivity.class)));
		binding.button2.setOnClickListener(_view -> startActivity(new Intent(this, EfikHymnsActivity.class)));
		binding.button3.setOnClickListener(_view -> startActivity(new Intent(this, NewHymnsActivity.class)));
		binding.button4.setOnClickListener(_view -> startActivity(new Intent(this, BibleBooksActivity.class)));

		UiFlowUtil.applyTactilePressFeedback(binding.button1);
		UiFlowUtil.applyTactilePressFeedback(binding.button2);
		UiFlowUtil.applyTactilePressFeedback(binding.button3);
		UiFlowUtil.applyTactilePressFeedback(binding.button4);
		UiFlowUtil.applyTactilePressFeedback(binding.chipResume);
		UiFlowUtil.applyTactilePressFeedback(binding.chipSaved);

		// Unified Offline Quick-Jump Omni-Search Bar & [123] Shortcut Pill
		binding.barOmniSearch.setOnClickListener(v -> openQuickJump(false));
		binding.btnQuickNumeric.setOnClickListener(v -> openQuickJump(true));

		binding.btnQjBack.setOnClickListener(v -> closeQuickJump());
		binding.btnQjClear.setOnClickListener(v -> binding.etQuickJump.setText(""));
		binding.btnQjMode.setOnClickListener(v -> {
			boolean currentlyNumeric = "ABC".equals(binding.btnQjMode.getText().toString());
			setQuickJumpNumericMode(!currentlyNumeric);
		});

		quickJumpAdapter = new QuickJumpAdapter();
		binding.lvQuickJump.setAdapter(quickJumpAdapter);
		UiFlowUtil.hideKeyboardOnScroll(this, binding.lvQuickJump, binding.etQuickJump);

		binding.lvQuickJump.setOnItemClickListener((parent, view, position, id) -> {
			if (position < 0 || position >= quickJumpResults.size()) return;
			openQuickJumpResult(quickJumpResults.get(position));
		});

		binding.etQuickJump.setOnEditorActionListener((v, actionId, event) -> {
			boolean isSubmit = actionId == EditorInfo.IME_ACTION_SEARCH
					|| actionId == EditorInfo.IME_ACTION_DONE
					|| (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
					&& event.getAction() == KeyEvent.ACTION_DOWN);
			if (!isSubmit) return false;
			if (!quickJumpResults.isEmpty()) {
				openQuickJumpResult(quickJumpResults.get(0));
			} else {
				UiFlowUtil.hideKeyboard(this, binding.etQuickJump);
			}
			return true;
		});

		binding.etQuickJump.addTextChangedListener(new TextWatcher() {
			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				if (pendingQjSearch != null) {
					qjHandler.removeCallbacks(pendingQjSearch);
				}
				final String query = s != null ? s.toString() : "";
				binding.btnQjClear.setVisibility(query.trim().isEmpty() ? View.GONE : View.VISIBLE);
				pendingQjSearch = () -> runQuickJumpSearch(query);
				qjHandler.postDelayed(pendingQjSearch, 90);
			}

			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void afterTextChanged(Editable s) {}
		});
	}

	private void setQuickJumpNumericMode(boolean numeric) {
		if (numeric) {
			binding.btnQjMode.setText("ABC");
			binding.etQuickJump.setInputType(InputType.TYPE_CLASS_NUMBER);
		} else {
			binding.btnQjMode.setText("123");
			binding.etQuickJump.setInputType(InputType.TYPE_CLASS_TEXT);
		}
		binding.etQuickJump.requestFocus();
		binding.etQuickJump.setSelection(binding.etQuickJump.getText() != null ? binding.etQuickJump.getText().length() : 0);
		InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null) {
			imm.showSoftInput(binding.etQuickJump, InputMethodManager.SHOW_IMPLICIT);
		}
	}

	private void openQuickJump(boolean numericMode) {
		if (overlayBackCallback != null) overlayBackCallback.setEnabled(true);
		binding.quickJumpOverlay.setVisibility(View.VISIBLE);
		androidx.core.view.ViewCompat.requestApplyInsets(binding.quickJumpOverlay);
		if (UiFlowUtil.areAnimationsEnabled(this)) {
			float dy = 18f * getResources().getDisplayMetrics().density;
			binding.quickJumpOverlay.animate().cancel();
			binding.quickJumpOverlay.setAlpha(0f);
			binding.quickJumpOverlay.setTranslationY(dy);
			binding.quickJumpOverlay.animate()
					.alpha(1f)
					.translationY(0f)
					.setDuration(240L)
					.setInterpolator(EMPHASIZED_DECEL)
					.start();
		}
		setQuickJumpNumericMode(numericMode);
		String current = binding.etQuickJump.getText() != null ? binding.etQuickJump.getText().toString() : "";
		runQuickJumpSearch(current);
	}

	private void closeQuickJump() {
		if (pendingQjSearch != null) {
			qjHandler.removeCallbacks(pendingQjSearch);
		}
		qjSearchSeq.incrementAndGet();
		UiFlowUtil.hideKeyboard(this, binding.etQuickJump);
		if (overlayBackCallback != null) overlayBackCallback.setEnabled(false);
		if (UiFlowUtil.areAnimationsEnabled(this)) {
			binding.quickJumpOverlay.animate().cancel();
			binding.quickJumpOverlay.animate()
					.alpha(0f)
					.translationY(14f * getResources().getDisplayMetrics().density)
					.setDuration(180L)
					.withEndAction(() -> {
						binding.quickJumpOverlay.setVisibility(View.GONE);
						binding.quickJumpOverlay.setAlpha(1f);
						binding.quickJumpOverlay.setTranslationY(0f);
					})
					.start();
		} else {
			binding.quickJumpOverlay.setVisibility(View.GONE);
		}
	}

	private void runQuickJumpSearch(final String rawQuery) {
		final String trimmed = rawQuery != null ? rawQuery.trim() : "";
		final int seq = qjSearchSeq.incrementAndGet();
		if (trimmed.isEmpty()) {
			quickJumpResults.clear();
			quickJumpAdapter.notifyDataSetChanged();
			binding.tvQjEmpty.setText("Type a hymn number (e.g. 409), lyric phrase, or Bible passage (e.g. John 3).");
			binding.tvQjEmpty.setVisibility(View.VISIBLE);
			binding.lvQuickJump.setVisibility(View.GONE);
			return;
		}
		final ArrayList<HashMap<String, Object>> booksSnap = cachedBooks;
		final ArrayList<HashMap<String, Object>> socSnap = cachedSoc;
		final ArrayList<HashMap<String, Object>> efikSnap = cachedEfik;
		final ArrayList<HashMap<String, Object>> newSnap = cachedNew;
		AccApplication.ioExecutor().execute(() -> {
			List<QuickJumpController.QuickJumpResult> computed =
					QuickJumpController.buildResults(trimmed, booksSnap, socSnap, efikSnap, newSnap, 6);
			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed() || seq != qjSearchSeq.get()) return;
				quickJumpResults.clear();
				quickJumpResults.addAll(computed);
				quickJumpAdapter.notifyDataSetChanged();
				if (computed.isEmpty()) {
					binding.tvQjEmpty.setText("No matches found for \"" + trimmed + "\".");
					binding.tvQjEmpty.setVisibility(View.VISIBLE);
					binding.lvQuickJump.setVisibility(View.GONE);
				} else {
					binding.tvQjEmpty.setVisibility(View.GONE);
					binding.lvQuickJump.setVisibility(View.VISIBLE);
				}
			});
		});
	}

	private void openQuickJumpResult(QuickJumpController.QuickJumpResult result) {
		if (result == null || result.item == null) return;
		UiFlowUtil.hideKeyboard(this, binding.etQuickJump);
		if (QuickJumpController.QuickJumpResult.KIND_BIBLE_CHAPTER.equals(result.kind)) {
			Intent i = new Intent(this, BibleReaderActivity.class);
			i.putExtra("book_id", result.item.get("id") != null ? result.item.get("id").toString() : "10");
			i.putExtra("book_name", result.item.get("name_en") != null ? result.item.get("name_en").toString() : "");
			if (result.item.get("name_efi") != null) {
				i.putExtra("name_efi", result.item.get("name_efi").toString());
			}
			i.putExtra("chapter_number", String.valueOf(Math.max(1, result.targetChapter)));
			i.putExtra("chapter_count", result.item.get("chapters") != null ? result.item.get("chapters").toString() : "");
			if (result.targetVerse != null && !result.targetVerse.isEmpty()) {
				i.putExtra("target_verse", result.targetVerse);
			}
			startActivity(i);
		} else if (QuickJumpController.QuickJumpResult.KIND_BIBLE_BOOK.equals(result.kind)) {
			Intent i = new Intent(this, BibleChaptersActivity.class);
			i.putExtra("book_id", result.item.get("id") != null ? result.item.get("id").toString() : "10");
			i.putExtra("book_name", result.item.get("name_en") != null ? result.item.get("name_en").toString() : "");
			if (result.item.get("name_efi") != null) {
				i.putExtra("name_efi", result.item.get("name_efi").toString());
			}
			i.putExtra("chapter_count", result.item.get("chapters") != null ? result.item.get("chapters").toString() : "1");
			startActivity(i);
		} else if (QuickJumpController.QuickJumpResult.KIND_NEW.equals(result.kind)) {
			Intent i = new Intent(this, NewLyricsActivity.class);
			i.putExtra("Title", result.item.get("Title") != null ? result.item.get("Title").toString() : "");
			i.putExtra("Lyrics", result.item.get("Lyrics") != null ? result.item.get("Lyrics").toString() : "");
			i.putExtra("pdf", result.item.get("PDF_File") != null ? result.item.get("PDF_File").toString() : "");
			startActivity(i);
		} else {
			Intent i = new Intent(this, LyricsActivity.class);
			i.putExtra("Title", result.item.get("Title") != null ? result.item.get("Title").toString() : "");
			i.putExtra("Lyrics", result.item.get("Lyrics") != null ? result.item.get("Lyrics").toString() : "");
			i.putExtra("source_type", result.kind);
			startActivity(i);
		}
	}

	private void loadLibraryCountsAsync() {
		AccApplication.ioExecutor().execute(() -> {
			HymnRepository repo = HymnRepository.getInstance(getApplicationContext());
			final long version = repo.getCatalogVersion();
			ArrayList<HashMap<String, Object>> books;
			try {
				books = AssetUtil.getCachedBibleBooks(getApplicationContext());
			} catch (Exception ignored) {
				books = new ArrayList<>();
			}
			final ArrayList<HashMap<String, Object>> fBooks = books;
			final ArrayList<HashMap<String, Object>> soc = repo.getHymns(HymnRepository.CATEGORY_SOC);
			final ArrayList<HashMap<String, Object>> efik = repo.getHymns(HymnRepository.CATEGORY_EFIK);
			final ArrayList<HashMap<String, Object>> newH = repo.getHymns(HymnRepository.CATEGORY_NEW);

			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed()) return;
				cachedBooks = fBooks;
				cachedSoc = soc;
				cachedEfik = efik;
				cachedNew = newH;
				loadedCatalogVersion = version;
				hasLoadedCounts = true;
				binding.tvCountBible.setText(String.valueOf(fBooks.size()));
				binding.tvCountSoc.setText(String.valueOf(soc.size()));
				binding.tvCountEfik.setText(String.valueOf(efik.size()));
				binding.tvCountNew.setText(String.valueOf(newH.size()));
				if (binding.quickJumpOverlay.getVisibility() == View.VISIBLE) {
					String q = binding.etQuickJump.getText() != null ? binding.etQuickJump.getText().toString() : "";
					if (!q.trim().isEmpty()) {
						runQuickJumpSearch(q);
					}
				}
			});
		});
	}

	private void refreshQuickChips() {
		AccApplication.ioExecutor().execute(() -> {
			final int savedCount = SavedManager.getSavedList(getApplicationContext()).size();
			final LastReadPrefs.Entry entry = LastReadPrefs.getLastRead(getApplicationContext());
			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed()) return;
				lastReadEntry = entry;
				if (entry != null) {
					binding.tvChipResume.setText(entry.chipLabel);
					binding.chipResume.setVisibility(View.VISIBLE);
				} else {
					binding.chipResume.setVisibility(View.GONE);
				}
				if (savedCount > 0) {
					binding.tvSavedBadge.setText(String.valueOf(Math.min(savedCount, 99)));
					binding.tvSavedBadge.setVisibility(View.VISIBLE);
					binding.tvChipSaved.setText("Saved (" + savedCount + ")");
				} else {
					binding.tvSavedBadge.setVisibility(View.GONE);
					binding.tvChipSaved.setText("Saved");
				}
			});
		});
	}

	private void updateThemeButtonIcon() {
		boolean night = isCurrentlyNightMode();
		binding.btnTheme.setImageResource(night ? R.drawable.ic_sun : R.drawable.ic_moon);
		binding.btnTheme.setContentDescription(night
				? "Switch to light theme (hold for system default)"
				: "Switch to dark theme (hold for system default)");
	}

	@Override
	protected void onResume() {
		super.onResume();
		SystemBarUtil.updateSystemBarAppearance(this);
		updateThemeButtonIcon();
		refreshQuickChips();
		long currentVersion = HymnRepository.getInstance(getApplicationContext()).getCatalogVersion();
		if (!hasLoadedCounts || loadedCatalogVersion != currentVersion) {
			loadLibraryCountsAsync();
		}
	}

	@Override
	protected void onDestroy() {
		qjSearchSeq.incrementAndGet();
		if (pendingQjSearch != null) {
			qjHandler.removeCallbacks(pendingQjSearch);
		}
		super.onDestroy();
	}

	@Override
	public void onTrimMemory(int level) {
		super.onTrimMemory(level);
		if (level >= TRIM_MEMORY_COMPLETE || level == TRIM_MEMORY_RUNNING_CRITICAL) {
			AssetUtil.clearBibleCache();
		}
	}

	@Override
	public void onLowMemory() {
		super.onLowMemory();
		AssetUtil.clearBibleCache();
	}

	private final class QuickJumpAdapter extends BaseAdapter {
		@Override
		public int getCount() {
			return quickJumpResults.size();
		}

		@Override
		public QuickJumpController.QuickJumpResult getItem(int position) {
			return quickJumpResults.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View convertView, ViewGroup parent) {
			ItemQuickJumpRowBinding row;
			if (convertView == null) {
				row = ItemQuickJumpRowBinding.inflate(getLayoutInflater(), parent, false);
				convertView = row.getRoot();
				convertView.setTag(row);
			} else {
				row = (ItemQuickJumpRowBinding) convertView.getTag();
			}
			QuickJumpController.QuickJumpResult item = getItem(position);
			row.tvQjTitle.setText(item.title);
			row.tvQjSubtitle.setText(item.subtitle);
			row.tvQjBadge.setText(item.badgeLabel);

			int bgColorRes;
			int iconTintRes;
			int iconRes;
			if (QuickJumpController.QuickJumpResult.KIND_BIBLE_CHAPTER.equals(item.kind)
					|| QuickJumpController.QuickJumpResult.KIND_BIBLE_BOOK.equals(item.kind)) {
				bgColorRes = R.color.colorMedallionGoldBg;
				iconTintRes = R.color.colorAntiqueGold;
				iconRes = R.drawable.ic_book_open;
			} else if (QuickJumpController.QuickJumpResult.KIND_SOC.equals(item.kind)) {
				bgColorRes = R.color.colorMedallionBurgundyBg;
				iconTintRes = R.color.colorSpineBurgundy;
				iconRes = R.drawable.ic_music_note;
			} else if (QuickJumpController.QuickJumpResult.KIND_EFIK.equals(item.kind)) {
				bgColorRes = R.color.colorMedallionEmeraldBg;
				iconTintRes = R.color.colorSpineEmerald;
				iconRes = R.drawable.ic_scroll_quill;
			} else {
				bgColorRes = R.color.colorMedallionNavyBg;
				iconTintRes = R.color.colorSpineNavy;
				iconRes = R.drawable.ic_sheet_music;
			}
			int bgTint = ContextCompat.getColor(MainActivity.this, bgColorRes);
			int fgTint = ContextCompat.getColor(MainActivity.this, iconTintRes);
			row.medallionBg.setBackgroundTintList(ColorStateList.valueOf(bgTint));
			row.ivRowIcon.setImageResource(iconRes);
			ImageViewCompat.setImageTintList(row.ivRowIcon, ColorStateList.valueOf(fgTint));
			row.tvQjBadge.setTextColor(fgTint);
			return convertView;
		}
	}
}
