package com.trust.acc;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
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
 * Shared tactile flow helpers implementing Material 3 Sacred Editorial motion:
 *   - Keyboard dismissal on list scroll
 *   - Exact hymn-number quick jump (pure-JVM testable)
 *   - Emphasized-decelerate directional page-turn transitions (220ms)
 *   - Subtle 0.985x tactile card/pill press feedback (100ms)
 *   - API 34+ overrideActivityTransition preserving Predictive Back
 */
public final class UiFlowUtil {

    private static final Pattern EXACT_HYMN_NUMBER_PATTERN = Pattern.compile("^([0-9]+[a-zA-Z]?)$");
    private static final PathInterpolator EMPHASIZED_DECEL = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    private static final PathInterpolator STANDARD_INTERPOLATOR = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final long PAGE_TURN_DURATION_MS = 220L;
    private static final float PAGE_TURN_OFFSET_DP = 20f;
    private static final long PRESS_DURATION_MS = 100L;
    private static final float PRESS_SCALE = 0.985f;

    private UiFlowUtil() {}

    /**
     * Configures API 34+ Activity open/close transitions preserving Android 14+ Predictive Back.
     * Older API levels use windowAnimationStyle in styles.xml.
     */
    public static void applyActivityTransitions(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < 34) return;
        if (!areAnimationsEnabled(activity)) return;
        activity.overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_OPEN, R.anim.acc_open_enter, R.anim.acc_open_exit);
        activity.overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.acc_close_enter, R.anim.acc_close_exit);
    }

    /**
     * Adds calm 0.985x micro-press scale feedback without swallowing click or long-click events.
     */
    @SuppressLint("ClickableViewAccessibility")
    public static void applyTactilePressFeedback(final View view) {
        if (view == null) return;
        view.setOnTouchListener((v, event) -> {
            if (!areAnimationsEnabled(v.getContext())) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                        .setDuration(PRESS_DURATION_MS)
                        .setInterpolator(STANDARD_INTERPOLATOR)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate().scaleX(1.0f).scaleY(1.0f)
                        .setDuration(PRESS_DURATION_MS)
                        .setInterpolator(STANDARD_INTERPOLATOR)
                        .start();
            }
            return false;
        });
    }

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
     * Runs a calm Material 3 emphasized-decelerate directional slide+fade transition when switching
     * hymns or Bible chapters. Automatically no-ops when OS animations are disabled.
     */
    public static void animatePageTurn(View contentView, int direction) {
        if (contentView == null || direction == 0) return;
        if (!areAnimationsEnabled(contentView.getContext())) return;

        float density = contentView.getResources().getDisplayMetrics().density;
        float offsetPx = (direction > 0 ? PAGE_TURN_OFFSET_DP : -PAGE_TURN_OFFSET_DP) * density;

        contentView.animate().cancel();
        contentView.setAlpha(0.35f);
        contentView.setTranslationX(offsetPx);
        contentView.animate()
                .alpha(1.0f)
                .translationX(0f)
                .setDuration(PAGE_TURN_DURATION_MS)
                .setInterpolator(EMPHASIZED_DECEL)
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
