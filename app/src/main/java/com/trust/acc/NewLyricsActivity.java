package com.trust.acc;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.trust.acc.databinding.NewLyricsBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class NewLyricsActivity extends AppCompatActivity {

	private static final String STATE_HYMN_INDEX = "state_hymn_index";
	private static final String STATE_SHOWING_PDF = "state_showing_pdf";
	private static final String STATE_SCROLL_Y = "state_scroll_y";
	private static final String STATE_HYMN_TITLE = "state_hymn_title";
	private static final String STATE_HYMN_LYRICS = "state_hymn_lyrics";
	private static final String STATE_HYMN_PDF = "state_hymn_pdf";

	private NewLyricsBinding binding;
	private double size = 18;
	private String hymnTitle = "";
	private String hymnLyrics = "";
	private String hymnPDF = "";
	private PdfPageAdapter currentPdfAdapter;
	private Dialog activeDialog;
	private boolean isShowingPdf = false;
	private boolean pdfAvailableLocally = false;

	private SharedPreferences sp;

	private ArrayList<HashMap<String, Object>> masterHymns = new ArrayList<>();
	private int currentHymnIndex = -1;
	private GestureDetector gestureDetector;
	private final AtomicInteger pdfLoadSeq = new AtomicInteger(0);

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		UiFlowUtil.applyActivityTransitions(this);
		super.onCreate(savedInstanceState);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		binding = NewLyricsBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemBarUtil.applyEdgeToEdgeSplit(this, binding.getRoot(), binding.topBar, binding.scrollLyrics, null);
		initialize();
		initializeLogic(savedInstanceState);
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(STATE_HYMN_INDEX, currentHymnIndex);
		outState.putBoolean(STATE_SHOWING_PDF, isShowingPdf);
		outState.putString(STATE_HYMN_TITLE, hymnTitle);
		outState.putString(STATE_HYMN_LYRICS, hymnLyrics);
		outState.putString(STATE_HYMN_PDF, hymnPDF);
		if (binding != null) {
			outState.putInt(STATE_SCROLL_Y, binding.scrollLyrics.getScrollY());
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		SystemBarUtil.updateSystemBarAppearance(this);
		applyTypographyPreferences();
		updateBookmarkIcon();
		updateScoreButtonState();
	}

	private void initialize() {
		sp = getSharedPreferences("settings", Activity.MODE_PRIVATE);

		binding.btnBack.setOnClickListener(_view -> finish());

		binding.btnBookmark.setOnClickListener(v -> toggleBookmark());

		// Long-press bookmark star opens Saved Manager
		binding.btnBookmark.setOnLongClickListener(v -> {
			v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
			startActivity(new Intent(this, SavedActivity.class));
			return true;
		});

		binding.btnAa.setOnClickListener(v -> showTypographyPopover());

		binding.btnShare.setOnClickListener(v -> showShareOptionsDialog());

		binding.btnToggle.setOnClickListener(_view -> {
			if (!pdfAvailableLocally) {
				showScorePackPrompt();
				return;
			}
			if (!isShowingPdf) {
				openPdfScoreView();
			} else {
				showLyricsView();
			}
		});

		// Density-scaled horizontal swipe detector for Previous / Next Hymn
		final float density = getResources().getDisplayMetrics().density;
		final float swipeThresholdPx = 56f * density;
		final float velocityThresholdPx = 150f * density;

		gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
			@Override
			public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
				// Don't intercept swipe if currently viewing PDF (so user can pan/zoom sheet music)
				if (binding.pdfContainer.getVisibility() == View.VISIBLE) return false;
				if (e1 == null || e2 == null) return false;
				if (!SystemBarUtil.isOutsideSystemGestureEdge(binding.getRoot(), e1.getRawX())) return false;
				float diffX = e2.getX() - e1.getX();
				float diffY = e2.getY() - e1.getY();
				if (Math.abs(diffX) > Math.abs(diffY) * 1.3f
						&& Math.abs(diffX) > swipeThresholdPx
						&& Math.abs(velocityX) > velocityThresholdPx) {
					if (diffX > 0) {
						if (currentHymnIndex > 0) {
							binding.scrollLyrics.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
							displayHymn(currentHymnIndex - 1, -1);
							return true;
						}
					} else {
						if (currentHymnIndex != -1 && currentHymnIndex < masterHymns.size() - 1) {
							binding.scrollLyrics.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
							displayHymn(currentHymnIndex + 1, 1);
							return true;
						}
					}
				}
				return false;
			}
		});
	}

	private void dismissActiveDialog() {
		if (activeDialog != null && activeDialog.isShowing()) {
			try { activeDialog.dismiss(); } catch (Exception ignored) {}
		}
		activeDialog = null;
	}

	private void showShareOptionsDialog() {
		String title = hymnTitle != null ? hymnTitle.trim() : "";
		String lyrics = hymnLyrics != null ? hymnLyrics.trim() : "";
		if (title.isEmpty() && lyrics.isEmpty()) return;
		final String formatted = LyricsActivity.formatHymnForShare(title, lyrics);
		String[] options = new String[]{"Share Hymn", "Copy Lyrics"};
		dismissActiveDialog();
		activeDialog = ActionSheetUtil.showActionSheet(this, "HYMN ACTIONS", title.isEmpty() ? "Hymn" : title, options, which -> {
			if (which == 0) {
				Intent shareIntent = new Intent(Intent.ACTION_SEND);
				shareIntent.setType("text/plain");
				shareIntent.putExtra(Intent.EXTRA_SUBJECT, title);
				shareIntent.putExtra(Intent.EXTRA_TEXT, formatted);
				startActivity(Intent.createChooser(shareIntent, "Share Hymn"));
			} else {
				ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
				if (cm != null) {
					cm.setPrimaryClip(ClipData.newPlainText("Hymn Lyrics", formatted));
					Toast.makeText(getApplicationContext(), "Lyrics copied to clipboard", Toast.LENGTH_SHORT).show();
				}
			}
		});
	}

	private void showScorePackPrompt() {
		dismissActiveDialog();
		activeDialog = new AlertDialog.Builder(this)
				.setTitle("Musical Score Not Installed")
				.setMessage("Musical score PDFs can be imported offline via .acc packs.\n\nUse the + button on the New Hymns screen to import a hymn or musical score pack.")
				.setPositiveButton("OK", null)
				.show();
	}

	private void showLyricsView() {
		isShowingPdf = false;
		binding.pdfContainer.setVisibility(View.GONE);
		binding.scrollLyrics.setVisibility(View.VISIBLE);
		binding.btnToggle.setText("VIEW MUSICAL SCORE");
		binding.btnAa.setVisibility(View.VISIBLE);
	}

	private void openPdfScoreView() {
		isShowingPdf = true;
		binding.scrollLyrics.setVisibility(View.GONE);
		binding.pdfContainer.setVisibility(View.VISIBLE);
		binding.recyclerPdfPages.resetZoom();
		binding.btnToggle.setText("VIEW LYRICS");
		binding.btnAa.setVisibility(View.GONE);

		if (currentPdfAdapter == null) {
			loadPdfAsync(hymnPDF);
		}
	}

	private void showTypographyPopover() {
		dismissActiveDialog();
		activeDialog = TypographyHelper.showTypographyDialog(this, (int) size, new TypographyHelper.OnTypographyChangeListener() {
			@Override
			public void onFontSizeChanged(int newSizeSp) {
				size = newSizeSp;
				binding.txtLyrics.setTextSize((int) size);
				binding.tvBodyTitle.setTextSize((int) size + 4);
			}

			@Override
			public void onFontFamilyChanged(Typeface newTypeface, String familyKey) {
				if (newTypeface != null) {
					binding.txtLyrics.setTypeface(newTypeface, Typeface.NORMAL);
					binding.tvBodyTitle.setTypeface(newTypeface, Typeface.BOLD);
				}
			}
		});
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent ev) {
		if (gestureDetector != null && gestureDetector.onTouchEvent(ev)) {
			MotionEvent cancel = MotionEvent.obtain(ev);
			cancel.setAction(MotionEvent.ACTION_CANCEL);
			super.dispatchTouchEvent(cancel);
			cancel.recycle();
			return true;
		}
		return super.dispatchTouchEvent(ev);
	}

	@Override
	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		View lyricsContent = binding.scrollLyrics.getChildAt(0);
		if (lyricsContent != null) {
			int padH = getResources().getDimensionPixelSize(R.dimen.lyrics_horizontal_padding);
			lyricsContent.setPadding(padH, lyricsContent.getPaddingTop(), padH, lyricsContent.getPaddingBottom());
		}
		if (currentPdfAdapter != null) {
			int newWidth = getResources().getDisplayMetrics().widthPixels;
			currentPdfAdapter.updateScreenWidth(newWidth);
			binding.recyclerPdfPages.resetZoom();
		}
	}

	private void applyTypographyPreferences() {
		if (sp.contains("font_size")) {
			try {
				size = Double.parseDouble(sp.getString("font_size", "18"));
			} catch (Exception ignored) {
				size = 18;
			}
		}
		size = Math.max(14, Math.min(34, size));
		binding.txtLyrics.setTextSize((int) size);
		binding.tvBodyTitle.setTextSize((int) size + 4);
		Typeface readingFace = TypographyHelper.getReadingTypeface(this);
		if (readingFace != null) {
			binding.txtLyrics.setTypeface(readingFace, Typeface.NORMAL);
			binding.tvBodyTitle.setTypeface(readingFace, Typeface.BOLD);
		}
	}

	private void initializeLogic(Bundle savedInstanceState) {
		final String passedTitle = getIntent().getStringExtra("Title");
		final String passedLyrics = getIntent().getStringExtra("Lyrics");
		final String passedPdf = getIntent().getStringExtra("pdf");
		final int restoredIndex = savedInstanceState != null ? savedInstanceState.getInt(STATE_HYMN_INDEX, -1) : -1;
		final boolean restorePdf = savedInstanceState != null && savedInstanceState.getBoolean(STATE_SHOWING_PDF, false);
		final int restoredScrollY = savedInstanceState != null ? savedInstanceState.getInt(STATE_SCROLL_Y, 0) : 0;
		final String restoredTitle = savedInstanceState != null ? savedInstanceState.getString(STATE_HYMN_TITLE, "") : "";
		final String restoredLyrics = savedInstanceState != null ? savedInstanceState.getString(STATE_HYMN_LYRICS, "") : "";
		final String restoredPdf = savedInstanceState != null ? savedInstanceState.getString(STATE_HYMN_PDF, "") : "";

		applyTypographyPreferences();

		// Always render immediately (from saved state or intent fallback) so theme switches never flash blank/dummy text
		if (savedInstanceState != null && !restoredTitle.isEmpty()) {
			hymnTitle = restoredTitle;
			hymnLyrics = restoredLyrics;
			hymnPDF = restoredPdf;
		} else {
			hymnTitle = passedTitle != null ? passedTitle : "New Hymn";
			hymnLyrics = passedLyrics != null ? passedLyrics : "";
			hymnPDF = passedPdf != null ? passedPdf : "";
		}
		binding.txtTitle.setText(hymnTitle);
		binding.tvBodyTitle.setText(hymnTitle);
		binding.txtLyrics.setText(LyricsActivity.formatHymnLyrics(this, hymnLyrics));
		LastReadPrefs.recordHymn(this, "new", hymnTitle, hymnPDF);
		updateScoreButtonState();
		updateBookmarkIcon();
		if (restorePdf && pdfAvailableLocally) {
			openPdfScoreView();
		} else if (restoredScrollY > 0) {
			binding.scrollLyrics.post(() -> binding.scrollLyrics.scrollTo(0, restoredScrollY));
		}

		AccApplication.ioExecutor().execute(() -> {
			ArrayList<HashMap<String, Object>> loaded =
					HymnRepository.getInstance(getApplicationContext()).getHymns(HymnRepository.CATEGORY_NEW);
			int resolvedIdx = restoredIndex;
			if (resolvedIdx < 0 || resolvedIdx >= loaded.size()) {
				resolvedIdx = -1;
				if (passedTitle != null) {
					String target = passedTitle.trim();
					for (int idx = 0; idx < loaded.size(); idx++) {
						Object t = loaded.get(idx).get("Title");
						if (t != null && target.equalsIgnoreCase(t.toString().trim())) {
							resolvedIdx = idx;
							break;
						}
					}
				}
			}
			final int finalIdx = resolvedIdx;
			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed()) return;
				masterHymns = loaded;
				if (finalIdx != -1) {
					currentHymnIndex = finalIdx;
					if (restoredIndex != -1 && restoredTitle.isEmpty()) {
						displayHymn(finalIdx);
						if (restorePdf && pdfAvailableLocally) {
							openPdfScoreView();
						} else if (restoredScrollY > 0) {
							binding.scrollLyrics.post(() -> binding.scrollLyrics.scrollTo(0, restoredScrollY));
						}
					} else {
						// Refresh lyrics and PDF_File from repository in case a saved bookmark held a pre-import snapshot
						HashMap<String, Object> latest = loaded.get(finalIdx);
						String latestTitle = latest.get("Title") != null ? latest.get("Title").toString() : hymnTitle;
						String latestLyrics = latest.get("Lyrics") != null ? latest.get("Lyrics").toString() : hymnLyrics;
						String latestPdf = latest.get("PDF_File") != null ? latest.get("PDF_File").toString() : "";
						if (!latestTitle.equals(hymnTitle) || !latestLyrics.equals(hymnLyrics) || !latestPdf.equals(hymnPDF)) {
							hymnTitle = latestTitle;
							hymnLyrics = latestLyrics;
							hymnPDF = latestPdf;
							binding.txtTitle.setText(hymnTitle);
							binding.tvBodyTitle.setText(hymnTitle);
							binding.txtLyrics.setText(LyricsActivity.formatHymnLyrics(this, hymnLyrics));
						}
						updateScoreButtonState();
						updateBookmarkIcon();
					}
				}
			});
		});
	}

	private void displayHymn(int index) {
		displayHymn(index, 0);
	}

	private void displayHymn(int index, int slideDirection) {
		if (index < 0 || index >= masterHymns.size()) return;
		currentHymnIndex = index;
		HashMap<String, Object> item = masterHymns.get(index);
		hymnTitle = item.get("Title") != null ? item.get("Title").toString() : "";
		hymnLyrics = item.get("Lyrics") != null ? item.get("Lyrics").toString() : "";
		Object pdfObj = item.get("PDF_File");
		hymnPDF = pdfObj != null ? pdfObj.toString() : "";

		binding.txtTitle.setText(hymnTitle);
		binding.tvBodyTitle.setText(hymnTitle);
		binding.txtLyrics.setText(LyricsActivity.formatHymnLyrics(this, hymnLyrics));
		binding.scrollLyrics.scrollTo(0, 0);

		releasePdfAdapter();
		showLyricsView();
		updateScoreButtonState();
		LastReadPrefs.recordHymn(this, "new", hymnTitle, hymnPDF);
		updateBookmarkIcon();
		UiFlowUtil.animatePageTurn(binding.scrollLyrics, slideDirection);
	}

	private void updateScoreButtonState() {
		if (BuildConfig.ENABLE_SHEET_MUSIC && hymnPDF != null && !hymnPDF.trim().isEmpty()) {
			pdfAvailableLocally = HymnRepository.getInstance(this).hasPdfAvailable(hymnPDF);
		} else {
			pdfAvailableLocally = false;
		}
		if (pdfAvailableLocally) {
			binding.barToggleScore.setVisibility(View.VISIBLE);
			binding.btnToggle.setVisibility(View.VISIBLE);
			if (!isShowingPdf) {
				binding.btnToggle.setText("VIEW MUSICAL SCORE");
			}
		} else {
			isShowingPdf = false;
			binding.barToggleScore.setVisibility(View.GONE);
			binding.btnToggle.setVisibility(View.GONE);
			binding.pdfContainer.setVisibility(View.GONE);
			binding.scrollLyrics.setVisibility(View.VISIBLE);
			binding.btnAa.setVisibility(View.VISIBLE);
		}
	}

	private void releasePdfAdapter() {
		pdfLoadSeq.incrementAndGet();
		if (currentPdfAdapter != null) {
			currentPdfAdapter.close();
			currentPdfAdapter = null;
		}
		binding.recyclerPdfPages.setAdapter(null);
	}

	/**
	 * Opens PdfRenderer lazily on a background thread only when the user taps "VIEW MUSICAL SCORE".
	 */
	private void loadPdfAsync(final String pdfFile) {
		releasePdfAdapter();
		if (!BuildConfig.ENABLE_SHEET_MUSIC || pdfFile == null || pdfFile.trim().isEmpty()) return;

		final int seq = pdfLoadSeq.incrementAndGet();
		final int screenWidth = getResources().getDisplayMetrics().widthPixels;

		AccApplication.ioExecutor().execute(() -> {
			try {
				String resolvedPath = HymnRepository.getInstance(getApplicationContext()).resolvePdfPath(pdfFile);
				PdfRendererHelper helper = new PdfRendererHelper(getApplicationContext(), resolvedPath);
				runOnUiThread(() -> {
					if (isFinishing() || isDestroyed() || seq != pdfLoadSeq.get()) {
						AccApplication.ioExecutor().execute(helper::close);
						return;
					}
					currentPdfAdapter = new PdfPageAdapter(helper, screenWidth);
					binding.recyclerPdfPages.setItemViewCacheSize(1);
					binding.recyclerPdfPages.getRecycledViewPool().setMaxRecycledViews(0, 2);
					binding.recyclerPdfPages.setItemAnimator(null);
					binding.recyclerPdfPages.setLayoutManager(new LinearLayoutManager(this));
					binding.recyclerPdfPages.setAdapter(currentPdfAdapter);
				});
			} catch (Exception e) {
				runOnUiThread(() -> {
					if (isFinishing() || isDestroyed() || seq != pdfLoadSeq.get()) return;
					showLyricsView();
					Toast.makeText(this, "Could not open musical score: " + e.getMessage(), Toast.LENGTH_SHORT).show();
				});
			}
		});
	}

	private String getCurrentHymnId() {
		return SavedManager.getHymnBookmarkId("new", hymnTitle);
	}

	private String getLegacyHymnId() {
		return currentHymnIndex != -1 ? ("new_" + currentHymnIndex) : null;
	}

	private void updateBookmarkIcon() {
		boolean saved = SavedManager.isHymnSaved(this, "new", hymnTitle, currentHymnIndex);
		binding.btnBookmark.setImageResource(saved ? R.drawable.ic_bookmark_filled : R.drawable.ic_bookmark_border);
	}

	private void toggleBookmark() {
		String id = getCurrentHymnId();
		SavedManager.Item item = new SavedManager.Item(id, "new", hymnTitle, "New Hymns & Scores", hymnLyrics, hymnPDF, "", "");
		boolean nowSaved = SavedManager.toggleSave(this, item, getLegacyHymnId());
		updateBookmarkIcon();
		Toast.makeText(this, nowSaved ? "Saved" : "Removed from Saved", Toast.LENGTH_SHORT).show();
	}

	@Override
	public void onTrimMemory(int level) {
		super.onTrimMemory(level);
		if (level >= TRIM_MEMORY_RUNNING_LOW) {
			if (!isShowingPdf) {
				releasePdfAdapter();
			} else if (currentPdfAdapter != null) {
				currentPdfAdapter.evictCache();
			}
		}
	}

	@Override
	public void onLowMemory() {
		super.onLowMemory();
		if (!isShowingPdf) {
			releasePdfAdapter();
		} else if (currentPdfAdapter != null) {
			currentPdfAdapter.evictCache();
		}
	}

	@Override
	protected void onDestroy() {
		dismissActiveDialog();
		releasePdfAdapter();
		super.onDestroy();
	}
}
