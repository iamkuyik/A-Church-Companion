package com.trust.acc;

import android.app.Activity;
import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.ListView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared tactile flow helpers for Pass 3 polish:
 *   - Keyboard dismissal on list scroll
 *   - Exact hymn-number quick jump (pure-JVM testable)
 *   - Reduced-motion-aware directional page-turn transitions
 */
public final class UiFlowUtil {

    private static final Pattern EXACT_HYMN_NUMBER_PATTERN = Pattern.compile("^([0-9]+[a-zA-Z]?)$");
    private static final DecelerateInterpolator PAGE_TURN_INTERPOLATOR = new DecelerateInterpolator(1.6f);
    private static final long PAGE_TURN_DURATION_MS = 140L;
    private static final float PAGE_TURN_OFFSET_DP = 18f;

    private UiFlowUtil() {}

    /**
     * Dismisses the soft keyboard cleanly and clears focus from the search input.
     */
    public static void hideKeyboard(Activity activity, View anchor) {
        if (activity == null) return;
        View target = anchor != null ? anchor : activity.getCurrentFocus();
        if (target == null) return;
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && target.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(target.getWindowToken(), 0);
        }
        if (anchor != null) {
            anchor.clearFocus();
        }
    }

    /**
     * Automatically hides the soft keyboard when the user starts scrolling a list,
     * freeing reading/browsing viewport immediately.
     */
    public static void hideKeyboardOnScroll(final Activity activity, ListView listView, final View inputView) {
        if (activity == null || listView == null) return;
        listView.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) {
                    if (inputView == null || inputView.hasFocus()) {
                        hideKeyboard(activity, inputView);
                    }
                }
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {}
        });
    }

    /**
     * Returns true unless the user disabled system animations (reduced motion).
     */
    public static boolean areAnimationsEnabled(Context context) {
        if (context == null) return false;
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f
            );
            return scale > 0f;
        } catch (Exception ignored) {
            return true;
        }
    }

    /**
     * Runs a subtle directional slide+fade transition when switching hymns or Bible chapters.
     * direction > 0 slides in from the right (Next); direction < 0 slides in from the left (Prev).
     * Automatically no-ops when OS animations are disabled.
     */
    public static void animatePageTurn(View contentView, int direction) {
        if (contentView == null || direction == 0) return;
        if (!areAnimationsEnabled(contentView.getContext())) return;

        float density = contentView.getResources().getDisplayMetrics().density;
        float offsetPx = (direction > 0 ? PAGE_TURN_OFFSET_DP : -PAGE_TURN_OFFSET_DP) * density;

        contentView.animate().cancel();
        contentView.setAlpha(0.42f);
        contentView.setTranslationX(offsetPx);
        contentView.animate()
                .alpha(1.0f)
                .translationX(0f)
                .setDuration(PAGE_TURN_DURATION_MS)
                .setInterpolator(PAGE_TURN_INTERPOLATOR)
                .start();
    }

    /**
     * Resolves an immediate-open target when the user submits Search/Done on a hymnal query:
     *   1. Exact hymn number match (e.g., "409" or "1a") opens immediately even if prefix matches exist.
     *   2. Otherwise, opens only when ranked search yields a single unambiguous result.
     */
    public static HashMap<String, Object> resolveExactHymnJumpMatch(
            List<HashMap<String, Object>> masterHymns,
            String rawQuery) {
        if (masterHymns == null || masterHymns.isEmpty() || rawQuery == null) {
            return null;
        }
        String query = rawQuery.trim();
        if (query.isEmpty()) {
            return null;
        }

        Matcher numMatcher = EXACT_HYMN_NUMBER_PATTERN.matcher(query);
        if (numMatcher.matches()) {
            String targetNum = numMatcher.group(1).toLowerCase(Locale.ROOT);
            for (HashMap<String, Object> item : masterHymns) {
                if (item == null) continue;
                Object parsedObj = item.get("_parsed_num");
                String parsedNum = parsedObj != null ? parsedObj.toString().trim().toLowerCase(Locale.ROOT) : "";
                if (parsedNum.isEmpty()) {
                    Object titleObj = item.get("Title");
                    if (titleObj != null) {
                        Matcher tm = EfikHymnsActivity.HYMN_NUM_PATTERN.matcher(titleObj.toString().trim());
                        if (tm.find()) {
                            parsedNum = tm.group(1).toLowerCase(Locale.ROOT);
                        }
                    }
                }
                if (targetNum.equals(parsedNum)) {
                    return item;
                }
            }
            return null;
        }

        ArrayList<HashMap<String, Object>> ranked = HymnRepository.searchHymnsRanked(masterHymns, query);
        return ranked.size() == 1 ? ranked.get(0) : null;
    }
}
