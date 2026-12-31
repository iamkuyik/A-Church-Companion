package com.trust.acc;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.trust.acc.databinding.EfikHymnRowBinding;
import com.trust.acc.databinding.EfikHymnsBinding;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EfikHymnsActivity extends AppCompatActivity {

	private static final String STATE_NUMBER_MODE = "state_number_mode";
	private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{M}");
	public static final Pattern HYMN_NUM_PATTERN = Pattern.compile("^([0-9]+[a-zA-Z]?)\\.\\s*(.*)$");

	private EfikHymnsBinding binding;

	private final ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> search_backup = new ArrayList<>();
	private Listview1Adapter adapter;

	private final Handler searchHandler = new Handler(Looper.getMainLooper());
	private Runnable pendingSearch;
	private long loadedCatalogVersion = -1L;
	private boolean hasLoadedOnce = false;
	private final AtomicInteger searchSeq = new AtomicInteger(0);

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		UiFlowUtil.applyActivityTransitions(this);
		super.onCreate(savedInstanceState);
		binding = EfikHymnsBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		SystemBarUtil.applyEdgeToEdgeSplit(this, binding.getRoot(), binding.topBar, binding.listview1, null);
		initialize();
		if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_NUMBER_MODE, false)) {
			binding.btnKeypadMode.setText("ABC");
			binding.etSearch.setInputType(InputType.TYPE_CLASS_NUMBER);
		}
		initializeLogic();
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		if (binding != null) {
			outState.putBoolean(STATE_NUMBER_MODE, "ABC".equals(binding.btnKeypadMode.getText().toString()));
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		SystemBarUtil.updateSystemBarAppearance(this);
		long currentVersion = HymnRepository.getInstance(getApplicationContext()).getCatalogVersion();
		if (!hasLoadedOnce || loadedCatalogVersion != currentVersion) {
			loadHymnsAsync();
		}
	}

	@Override
	protected void onDestroy() {
		searchSeq.incrementAndGet();
		if (pendingSearch != null) {
			searchHandler.removeCallbacks(pendingSearch);
		}
		super.onDestroy();
	}

	private void openHymn(HashMap<String, Object> selected) {
		UiFlowUtil.hideKeyboard(this, binding.etSearch);
		Intent intent = new Intent(this, LyricsActivity.class);
		intent.putExtra("Title", selected.get("Title") != null ? selected.get("Title").toString() : "");
		intent.putExtra("Lyrics", selected.get("Lyrics") != null ? selected.get("Lyrics").toString() : "");
		intent.putExtra("source_type", "efik");
		startActivity(intent);
	}

	private void initialize() {
		binding.btnBack.setOnClickListener(_v -> finish());

		binding.btnKeypadMode.setOnClickListener(v -> {
			boolean isNumberMode = "ABC".equals(binding.btnKeypadMode.getText().toString());
			if (isNumberMode) {
				binding.btnKeypadMode.setText("123");
				binding.etSearch.setInputType(InputType.TYPE_CLASS_TEXT);
			} else {
				binding.btnKeypadMode.setText("ABC");
				binding.etSearch.setInputType(InputType.TYPE_CLASS_NUMBER);
			}
			binding.etSearch.requestFocus();
			binding.etSearch.setSelection(binding.etSearch.getText().length());
			InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
			if (imm != null) {
				imm.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT);
			}
		});

		View.OnClickListener clearSearchListener = v -> {
			binding.etSearch.setText("");
			UiFlowUtil.hideKeyboard(this, binding.etSearch);
		};
		binding.btnClearSearch.setOnClickListener(clearSearchListener);
		binding.btnClearEmpty.setOnClickListener(clearSearchListener);

		binding.etSearch.setOnEditorActionListener((v, actionId, event) -> {
			boolean isSubmit = actionId == EditorInfo.IME_ACTION_SEARCH
					|| actionId == EditorInfo.IME_ACTION_DONE
					|| (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
					&& event.getAction() == KeyEvent.ACTION_DOWN);
			if (!isSubmit) return false;
			String query = binding.etSearch.getText() != null ? binding.etSearch.getText().toString() : "";
			HashMap<String, Object> exact = UiFlowUtil.resolveExactHymnJumpMatch(search_backup, query);
			if (exact != null) {
				openHymn(exact);
			} else {
				UiFlowUtil.hideKeyboard(this, binding.etSearch);
			}
			return true;
		});

		binding.etSearch.addTextChangedListener(new TextWatcher() {
			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				if (pendingSearch != null) {
					searchHandler.removeCallbacks(pendingSearch);
				}
				final String query = s != null ? s.toString() : "";
				binding.btnClearSearch.setVisibility(query.trim().isEmpty() ? View.GONE : View.VISIBLE);
				pendingSearch = () -> applyFilter(query);
				searchHandler.postDelayed(pendingSearch, 110);
			}

			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void afterTextChanged(Editable s) {}
		});

		binding.listview1.setOnItemClickListener((parent, view, position, id) -> {
			if (position < 0 || position >= listmap.size()) return;
			openHymn(listmap.get(position));
		});
		UiFlowUtil.hideKeyboardOnScroll(this, binding.listview1, binding.etSearch);
	}

	private void initializeLogic() {
		adapter = new Listview1Adapter(listmap);
		binding.listview1.setAdapter(adapter);
		binding.listview1.setFastScrollEnabled(true);
	}

	private void loadHymnsAsync() {
		AccApplication.ioExecutor().execute(() -> {
			HymnRepository repo = HymnRepository.getInstance(getApplicationContext());
			final long version = repo.getCatalogVersion();
			final ArrayList<HashMap<String, Object>> loaded = repo.getHymns(HymnRepository.CATEGORY_EFIK);
			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed()) return;
				search_backup = loaded;
				loadedCatalogVersion = version;
				hasLoadedOnce = true;
				String currentQuery = binding.etSearch.getText() != null ? binding.etSearch.getText().toString() : "";
				applyFilter(currentQuery);
			});
		});
	}

	private void applyFilter(String rawQuery) {
		final String safeQuery = rawQuery != null ? rawQuery : "";
		final boolean hasQuery = !safeQuery.trim().isEmpty();
		final int seq = searchSeq.incrementAndGet();
		if (!hasQuery) {
			updateFilteredResults(search_backup, false);
			return;
		}
		final ArrayList<HashMap<String, Object>> source = search_backup;
		AccApplication.ioExecutor().execute(() -> {
			final ArrayList<HashMap<String, Object>> filtered = HymnRepository.searchHymnsRanked(source, safeQuery);
			runOnUiThread(() -> {
				if (isFinishing() || isDestroyed() || seq != searchSeq.get()) return;
				updateFilteredResults(filtered, true);
			});
		});
	}

	private void updateFilteredResults(ArrayList<HashMap<String, Object>> filtered, boolean hasQuery) {
		listmap.clear();
		listmap.addAll(filtered);
		if (adapter != null) {
			adapter.notifyDataSetChanged();
		}
		binding.btnClearSearch.setVisibility(hasQuery ? View.VISIBLE : View.GONE);
		boolean isEmpty = listmap.isEmpty() && !search_backup.isEmpty();
		binding.layoutEmpty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
		binding.listview1.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
	}

	public class Listview1Adapter extends BaseAdapter {

		private final ArrayList<HashMap<String, Object>> _data;

		public Listview1Adapter(ArrayList<HashMap<String, Object>> arr) {
			_data = arr;
		}

		@Override
		public int getCount() {
			return _data.size();
		}

		@Override
		public HashMap<String, Object> getItem(int index) {
			return _data.get(index);
		}

		@Override
		public long getItemId(int index) {
			return index;
		}

		@Override
		public View getView(final int position, View convertView, ViewGroup container) {
			EfikHymnRowBinding rowBinding;
			if (convertView == null) {
				rowBinding = EfikHymnRowBinding.inflate(getLayoutInflater(), container, false);
				convertView = rowBinding.getRoot();
				convertView.setTag(rowBinding);
			} else {
				rowBinding = (EfikHymnRowBinding) convertView.getTag();
			}
			HashMap<String, Object> item = _data.get(position);
			bindHymnRowTitle(rowBinding, item);
			return convertView;
		}
	}

	/**
	 * Binds pre-parsed hymn number and title without compiling regexes during scroll.
	 */
	public static void bindHymnRowTitle(EfikHymnRowBinding rowBinding, HashMap<String, Object> item) {
		Object parsedNum = item.get("_parsed_num");
		Object parsedTitle = item.get("_parsed_clean_title");
		if (parsedNum != null && parsedTitle != null) {
			String numStr = parsedNum.toString();
			if (!numStr.isEmpty()) {
				rowBinding.tvNum.setVisibility(View.VISIBLE);
				rowBinding.tvNum.setText(numStr);
			} else {
				rowBinding.tvNum.setVisibility(View.GONE);
			}
			rowBinding.tvTitle.setText(parsedTitle.toString());
			return;
		}

		String fullTitle = item.get("Title") != null ? item.get("Title").toString() : "";
		Matcher m = HYMN_NUM_PATTERN.matcher(fullTitle);
		if (m.find()) {
			rowBinding.tvNum.setVisibility(View.VISIBLE);
			rowBinding.tvNum.setText(m.group(1));
			rowBinding.tvTitle.setText(m.group(2).trim());
		} else {
			rowBinding.tvNum.setVisibility(View.GONE);
			rowBinding.tvTitle.setText(fullTitle);
		}
	}

	public static String normalizeEfik(String input) {
		if (input == null || input.isEmpty()) return "";
		final int len = input.length();
		boolean allAscii = true;
		boolean needsAsciiChange = false;
		for (int i = 0; i < len; i++) {
			char c = input.charAt(i);
			if (c >= 0x80) {
				allAscii = false;
				break;
			}
			if ((c >= 'A' && c <= 'Z') || c == '`') {
				needsAsciiChange = true;
			}
		}
		if (allAscii) {
			if (!needsAsciiChange) {
				return input;
			}
			char[] out = new char[len];
			for (int i = 0; i < len; i++) {
				char c = input.charAt(i);
				if (c >= 'A' && c <= 'Z') {
					out[i] = (char) (c + ('a' - 'A'));
				} else if (c == '`') {
					out[i] = '\'';
				} else {
					out[i] = c;
				}
			}
			return new String(out);
		}
		String s = input.toLowerCase(Locale.ROOT)
				.replace("ɔ", "o")
				.replace("ŋ", "ng")
				.replace("n̄", "n")
				.replace("ñ", "n")
				.replace("ụ", "u")
				.replace("ẹ", "e")
				.replace("ọ", "o")
				.replace("ṇ", "n")
				.replace("ṅ", "n")
				.replace("’", "'")
				.replace("`", "'")
				.replace("‘", "'");
		s = Normalizer.normalize(s, Normalizer.Form.NFD);
		s = DIACRITICS_PATTERN.matcher(s).replaceAll("");
		return s;
	}

	public static boolean matchesPrecomputedHymn(HashMap<String, Object> item, String query, String queryWithN) {
		if (item == null) return false;
		Object normObj = item.get("_norm_search");
		if (normObj != null) {
			String norm = normObj.toString();
			if (norm.contains(query)) return true;
			Object normNObj = item.get("_norm_search_n");
			if (normNObj != null && normNObj.toString().contains(queryWithN)) return true;
			return false;
		}
		String title = item.get("Title") != null ? item.get("Title").toString() : "";
		String lyrics = item.get("Lyrics") != null ? item.get("Lyrics").toString() : "";
		return matchesEfikOrEnglish(title, query, queryWithN) || matchesEfikOrEnglish(lyrics, query, queryWithN);
	}

	public static boolean matchesEfikOrEnglish(String text, String query, String queryWithN) {
		if (text == null || text.isEmpty()) return false;
		String normText = normalizeEfik(text);
		if (normText.contains(query)) return true;
		String textWithN = normText.replace("ng", "n");
		return textWithN.contains(queryWithN);
	}
}
