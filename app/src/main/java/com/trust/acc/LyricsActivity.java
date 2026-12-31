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
import android.text.Html;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.trust.acc.databinding.LyricsBinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.regex.Pattern;

public class LyricsActivity extends AppCompatActivity {

	private static final String STATE_HYMN_INDEX = "state_hymn_index";
	private static final String STATE_SCROLL_Y = "state_scroll_y";
	private static final String STATE_HYMN_TITLE = "state_hymn_title";
	private static final String STATE_HYMN_LYRICS = "state_hymn_lyrics";
	private static final Pattern STANZA_NUM_PATTERN = Pattern.compile("^\\d+\\.$");

	private LyricsBinding binding;
	private double size = 18;

	private SharedPreferences sp;
	private ArrayList<HashMap<String, Object>> masterHymns = new ArrayList<>();
	private int currentHymnIndex = -1;
	private String currentSourceType = "soc";
	private String currentRawTitle = "";
	private String currentRawLyrics = "";
	private GestureDetector gestureDetector;
	private Dialog activeDialog;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		UiFlowUtil.applyActivityTransitions(this);
		super.onCreate(savedInstanceState);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		binding = LyricsBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemBarUtil.applyEdgeToEdgeSplit(this, binding.getRoot(), binding.topBar, binding.vscroll1, null);
		initialize();
		initializeLogic(savedInstanceState);
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(STATE_HYMN_INDEX, currentHymnIndex);
		outState.putString(STATE_HYMN_TITLE, currentRawTitle);
		outState.putString(STATE_HYMN_LYRICS, currentRawLyrics);
		if (binding != null) {
			outState.putInt(STATE_SCROLL_Y, binding.vscroll1.getScrollY());
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		SystemBarUtil.updateSystemBarAppearance(this);
		applyTypographyPreferences();
		updateBookmarkIcon();
	}

	@Override
	protected void onDestroy() {
		dismissActiveDialog();
		super.onDestroy();
	}

	private void dismissActiveDialog() {
		if (activeDialog != null && activeDialog.isShowing()) {
			try { activeDialog.dismiss(); } catch (Exception ignored) {}
		}
		activeDialog = null;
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

		// Density-scaled horizontal swipe detector for Previous / Next Hymn
		final float density = getResources().getDisplayMetrics().density;
		final float swipeThresholdPx = 56f * density;
		final float velocityThresholdPx = 150f * density;

		gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
			@Override
			public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
				if (e1 == null || e2 == null) return false;
				if (!SystemBarUtil.isOutsideSystemGestureEdge(binding.getRoot(), e1.getRawX())) return false;
				float diffX = e2.getX() - e1.getX();
				float diffY = e2.getY() - e1.getY();
				if (Math.abs(diffX) > Math.abs(diffY) * 1.3f
						&& Math.abs(diffX) > swipeThresholdPx
						&& Math.abs(velocityX) > velocityThresholdPx) {
					if (diffX > 0) {
						if (currentHymnIndex > 0) {
							binding.vscroll1.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
							displayHymn(currentHymnIndex - 1, -1);
							return true;
						}
					} else {
						if (currentHymnIndex != -1 && currentHymnIndex < masterHymns.size() - 1) {
							binding.vscroll1.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
							displayHymn(currentHymnIndex + 1, 1);
							return true;
						}
					}
				}
				return false;
			}
		});
	}

	private void showTypographyPopover() {
		dismissActiveDialog();
		activeDialog = TypographyHelper.showTypographyDialog(this, (int) size, new TypographyHelper.OnTypographyChangeListener() {
			@Override
			public void onFontSizeChanged(int newSizeSp) {
				size = newSizeSp;
				binding.tvLyrics.setTextSize((int) size);
				binding.tvTitle.setTextSize((int) size + 4);
			}

			@Override
			public void onFontFamilyChanged(Typeface newTypeface, String familyKey) {
				if (newTypeface != null) {
					binding.tvLyrics.setTypeface(newTypeface, Typeface.NORMAL);
					binding.tvTitle.setTypeface(newTypeface, Typeface.BOLD);
				}
			}
		});
	}

	private void showShareOptionsDialog() {
		String title = currentRawTitle != null ? currentRawTitle.trim() : "";
		String lyrics = currentRawLyrics != null ? currentRawLyrics.trim() : "";
		if (title.isEmpty() && lyrics.isEmpty()) return;
		final String formatted = formatHymnForShare(title, lyrics);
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

	private void applyTypographyPreferences() {
		if (sp.contains("font_size")) {
			try {
				size = Double.parseDouble(sp.getString("font_size", "18"));
			} catch (Exception ignored) {
				size = 18;
			}
		}
		size = Math.max(14, Math.min(34, size));
		binding.tvLyrics.setTextSize((int) size);
		binding.tvTitle.setTextSize((int) size + 4);
		Typeface readingFace = TypographyHelper.getReadingTypeface(this);
		if (readingFace != null) {
			binding.tvLyrics.setTypeface(readingFace, Typeface.NORMAL);
			binding.tvTitle.setTypeface(readingFace, Typeface.BOLD);
		}
	}

	private void initializeLogic(Bundle savedInstanceState) {
		final String passedTitle = getIntent().getStringExtra("Title");
		final String passedLyrics = getIntent().getStringExtra("Lyrics");
		String passedType = getIntent().getStringExtra("source_type");
		if (passedType != null && !passedType.isEmpty()) {
			currentSourceType = passedType;
		}
		final int restoredIndex = savedInstanceState != null ? savedInstanceState.getInt(STATE_HYMN_INDEX, -1) : -1;
		final int restoredScrollY = savedInstanceState != null ? savedInstanceState.getInt(STATE_SCROLL_Y, 0) : 0;
		final String restoredTitle = savedInstanceState != null ? savedInstanceState.getString(STATE_HYMN_TITLE, "") : "";
		final String restoredLyrics = savedInstanceState != null ? savedInstanceState.getString(STATE_HYMN_LYRICS, "") : "";

		applyTypographyPreferences();

		// Always render immediately (from saved state or intent fallback) so theme switches never flash blank/dummy text
		if (savedInstanceState != null && !restoredTitle.isEmpty()) {
			currentRawTitle = restoredTitle;
			currentRawLyrics = restoredLyrics;
		} else {
			currentRawTitle = passedTitle != null ? passedTitle : "Hymn";
			currentRawLyrics = passedLyrics != null ? passedLyrics : "";
		}
		binding.tvTitle.setText(currentRawTitle);
		binding.headerTitle.setText(currentRawTitle);
		binding.tvLyrics.setText(formatHymnLyrics(this, currentRawLyrics));
		LastReadPrefs.recordHymn(this, currentSourceType, currentRawTitle, "");
		updateBookmarkIcon();
		if (restoredScrollY > 0) {
			binding.vscroll1.post(() -> binding.vscroll1.scrollTo(0, restoredScrollY));
		}

		// Load full hymnal asynchronously for horizontal swipe navigation & state restoration
		final String category = "efik".equals(currentSourceType) ? HymnRepository.CATEGORY_EFIK : HymnRepository.CATEGORY_SOC;
		AccApplication.ioExecutor().execute(() -> {
			ArrayList<HashMap<String, Object>> loaded =
					HymnRepository.getInstance(getApplicationContext()).getHymns(category);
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
						if (restoredScrollY > 0) {
							binding.vscroll1.post(() -> binding.vscroll1.scrollTo(0, restoredScrollY));
						}
					} else {
						// Refresh lyrics from repository in case a saved bookmark held an outdated snapshot
						HashMap<String, Object> latest = loaded.get(finalIdx);
						String latestTitle = latest.get("Title") != null ? latest.get("Title").toString() : currentRawTitle;
						String latestLyrics = latest.get("Lyrics") != null ? latest.get("Lyrics").toString() : currentRawLyrics;
						if (!latestTitle.equals(currentRawTitle) || !latestLyrics.equals(currentRawLyrics)) {
							currentRawTitle = latestTitle;
							currentRawLyrics = latestLyrics;
							binding.tvTitle.setText(currentRawTitle);
							binding.headerTitle.setText(currentRawTitle);
							binding.tvLyrics.setText(formatHymnLyrics(this, currentRawLyrics));
						}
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
		currentRawTitle = item.get("Title") != null ? item.get("Title").toString() : "";
		currentRawLyrics = item.get("Lyrics") != null ? item.get("Lyrics").toString() : "";

		binding.tvTitle.setText(currentRawTitle);
		binding.headerTitle.setText(currentRawTitle);
		binding.tvLyrics.setText(formatHymnLyrics(this, currentRawLyrics));
		binding.vscroll1.scrollTo(0, 0);

		LastReadPrefs.recordHymn(this, currentSourceType, currentRawTitle, "");
		updateBookmarkIcon();
		UiFlowUtil.animatePageTurn(binding.vscroll1, slideDirection);
	}

	static String formatHymnLineHtml(String rawLine, String goldHex, String echoHex) {
		return formatHymnLineHtml(rawLine, goldHex, echoHex, new int[]{0});
	}

	static String formatHymnLineHtml(String rawLine, String goldHex, String echoHex, int[] parenDepth) {
		String line = rawLine != null ? rawLine.trim() : "";
		if (line.equalsIgnoreCase("[CHORUS]") || line.equalsIgnoreCase("CHORUS:")) {
			parenDepth[0] = 0;
			return "<br><font color='" + goldHex + "'><b>— CHORUS —</b></font><br>";
		}
		if (line.equalsIgnoreCase("[REFRAIN]") || line.equalsIgnoreCase("REFRAIN:")) {
			parenDepth[0] = 0;
			return "<br><font color='" + goldHex + "'><b>— REFRAIN —</b></font><br>";
		}
		if (STANZA_NUM_PATTERN.matcher(line).matches()) {
			parenDepth[0] = 0;
			return "<font color='" + goldHex + "'><b>" + line + "</b></font><br>";
		}
		if (line.isEmpty()) {
			parenDepth[0] = 0;
			return "<br>";
		}
		StringBuilder out = new StringBuilder(line.length() + 32);
		boolean inEchoTag = false;
		if (parenDepth[0] > 0) {
			out.append("<i><font color='").append(echoHex).append("'>");
			inEchoTag = true;
		}
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c == '(') {
				if (parenDepth[0] == 0 && !inEchoTag) {
					out.append("<i><font color='").append(echoHex).append("'>");
					inEchoTag = true;
				}
				parenDepth[0]++;
				out.append('(');
			} else if (c == ')') {
				out.append(')');
				if (parenDepth[0] > 0) {
					parenDepth[0]--;
					if (parenDepth[0] == 0 && inEchoTag) {
						out.append("</font></i>");
						inEchoTag = false;
					}
				}
			} else {
				switch (c) {
					case '&': out.append("&amp;"); break;
					case '<': out.append("&lt;"); break;
					case '>': out.append("&gt;"); break;
					case '"': out.append("&quot;"); break;
					case '\'': out.append("&#39;"); break;
					default: out.append(c); break;
				}
			}
		}
		if (inEchoTag) {
			out.append("</font></i>");
		}
		return out.append("<br>").toString();
	}

	/**
	 * Formats hymn title and lyrics into clean plain text for sharing or copying,
	 * converting raw [CHORUS] / [REFRAIN] markers into readable editorial headers.
	 */
	public static String formatHymnForShare(String title, String rawLyrics) {
		String cleanTitle = title != null ? title.trim() : "";
		String cleanRaw = rawLyrics != null ? rawLyrics.replace("\r\n", "\n").trim() : "";
		if (cleanRaw.isEmpty()) return cleanTitle;

		String[] lines = cleanRaw.split("\n", -1);
		StringBuilder body = new StringBuilder(cleanRaw.length() + 32);
		for (int i = 0; i < lines.length; i++) {
			if (i > 0) body.append('\n');
			String trimmed = lines[i].trim();
			if (trimmed.equalsIgnoreCase("[CHORUS]") || trimmed.equalsIgnoreCase("CHORUS:")) {
				body.append("— CHORUS —");
			} else if (trimmed.equalsIgnoreCase("[REFRAIN]") || trimmed.equalsIgnoreCase("REFRAIN:")) {
				body.append("— REFRAIN —");
			} else {
				body.append(lines[i]);
			}
		}
		if (cleanTitle.isEmpty()) return body.toString();
		return cleanTitle + "\n\n" + body;
	}

	/**
	 * Formats hymn lyrics into Sacred Editorial HTML, styling [CHORUS], [REFRAIN], and stanza
	 * number headers in theme-aware gold and parenthetical harmony/echo phrases in muted italics.
	 */
	public static CharSequence formatHymnLyrics(Context context, String raw) {
		if (raw == null || raw.isEmpty()) return "";
		int currentNightMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
		boolean isNight = currentNightMode == Configuration.UI_MODE_NIGHT_YES;
		String goldHex = isNight ? "#D4AF37" : "#7C5818";
		String echoHex = isNight ? "#94A3B8" : "#6A6359";

		String[] lines = raw.replace("\r\n", "\n").split("\n");
		StringBuilder sb = new StringBuilder(raw.length() + 128);
		int[] parenDepth = new int[]{0};

		for (int i = 0; i < lines.length; i++) {
			sb.append(formatHymnLineHtml(lines[i], goldHex, echoHex, parenDepth));
		}

		return Html.fromHtml(sb.toString(), Html.FROM_HTML_MODE_COMPACT);
	}

	private String getCurrentHymnId() {
		return SavedManager.getHymnBookmarkId(currentSourceType, currentRawTitle);
	}

	private String getLegacyHymnId() {
		return currentHymnIndex != -1 ? (currentSourceType + "_" + currentHymnIndex) : null;
	}

	private void updateBookmarkIcon() {
		boolean saved = SavedManager.isHymnSaved(this, currentSourceType, currentRawTitle, currentHymnIndex);
		binding.btnBookmark.setImageResource(saved ? R.drawable.ic_bookmark_filled : R.drawable.ic_bookmark_border);
	}

	private void toggleBookmark() {
		String id = getCurrentHymnId();
		String subtitle = "efik".equals(currentSourceType) ? "Ŋwed Ikwọ" : "Songs of the Church";

		SavedManager.Item item = new SavedManager.Item(id, currentSourceType, currentRawTitle, subtitle, currentRawLyrics, "", "", "");
		boolean nowSaved = SavedManager.toggleSave(this, item, getLegacyHymnId());
		updateBookmarkIcon();
		Toast.makeText(this, nowSaved ? "Saved" : "Removed from Saved", Toast.LENGTH_SHORT).show();
	}
}
