package com.trust.acc;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * Utility for true split edge-to-edge drawing, status bar tinting, display cutout handling,
 * system back-gesture zone checks, and IME-aware window inset padding.
 */
public final class SystemBarUtil {

    private SystemBarUtil() {}

    public static void applyEdgeToEdge(Activity activity, View rootView) {
        applyEdgeToEdgeSplit(activity, rootView, rootView, null, rootView);
    }

    /**
     * Applies true split edge-to-edge insets:
     *   - topBar absorbs status bar + cutout top/sides (surface draws behind status bar)
     *   - scrollView absorbs bottom/IME inset with clipToPadding=false (content scrolls behind nav bar)
     *   - bottomBar (if present) absorbs nav bar bottom inset (surface fills behind gesture/3-button bar)
     */
    public static void applyEdgeToEdgeSplit(
            Activity activity,
            View insetHost,
            View topBar,
            View scrollView,
            View bottomBar) {
        if (activity == null || activity.getWindow() == null) return;

        Window window = activity.getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams layoutParams = window.getAttributes();
            layoutParams.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(layoutParams);
        }

        updateSystemBarAppearance(activity);

        if (insetHost == null) return;

        // Legacy single-view mode (same view passed for top and bottom)
        if (topBar == bottomBar && scrollView == topBar) {
            final int initL = insetHost.getPaddingLeft();
            final int initT = insetHost.getPaddingTop();
            final int initR = insetHost.getPaddingRight();
            final int initB = insetHost.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(insetHost, (v, windowInsets) -> {
                Insets bars = windowInsets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
                v.setPadding(initL + bars.left, initT + bars.top, initR + bars.right,
                        initB + Math.max(bars.bottom, ime.bottom));
                return windowInsets;
            });
            ViewCompat.requestApplyInsets(insetHost);
            return;
        }

        final int topL = topBar != null ? topBar.getPaddingLeft() : 0;
        final int topT = topBar != null ? topBar.getPaddingTop() : 0;
        final int topR = topBar != null ? topBar.getPaddingRight() : 0;
        final int topB = topBar != null ? topBar.getPaddingBottom() : 0;

        final int scrL = scrollView != null ? scrollView.getPaddingLeft() : 0;
        final int scrT = scrollView != null ? scrollView.getPaddingTop() : 0;
        final int scrR = scrollView != null ? scrollView.getPaddingRight() : 0;
        final int scrB = scrollView != null ? scrollView.getPaddingBottom() : 0;

        final int botL = bottomBar != null ? bottomBar.getPaddingLeft() : 0;
        final int botT = bottomBar != null ? bottomBar.getPaddingTop() : 0;
        final int botR = bottomBar != null ? bottomBar.getPaddingRight() : 0;
        final int botB = bottomBar != null ? bottomBar.getPaddingBottom() : 0;

        ViewCompat.setOnApplyWindowInsetsListener(insetHost, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());

            if (topBar != null) {
                topBar.setPadding(topL + bars.left, topT + bars.top, topR + bars.right, topB);
            }
            if (bottomBar != null) {
                bottomBar.setPadding(botL + bars.left, botT, botR + bars.right, botB + bars.bottom);
            }
            if (scrollView != null) {
                int extraBottom = bottomBar != null
                        ? Math.max(0, ime.bottom - bars.bottom)
                        : Math.max(bars.bottom, ime.bottom);
                scrollView.setPadding(scrL + bars.left, scrT, scrR + bars.right, scrB + extraBottom);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(insetHost);
    }

    /**
     * Returns true when a gesture start X coordinate is clear of the system left/right back-swipe zones.
     */
    public static boolean isOutsideSystemGestureEdge(View view, float rawX) {
        if (view == null) return true;
        int width = view.getWidth();
        if (width <= 0) return true;
        float fallbackPx = 24f * view.getResources().getDisplayMetrics().density;
        float leftEdge = fallbackPx;
        float rightEdge = fallbackPx;
        WindowInsetsCompat rootInsets = ViewCompat.getRootWindowInsets(view);
        if (rootInsets != null) {
            Insets gestures = rootInsets.getInsets(WindowInsetsCompat.Type.systemGestures());
            leftEdge = Math.max(fallbackPx, gestures.left);
            rightEdge = Math.max(fallbackPx, gestures.right);
        }
        return rawX >= leftEdge && rawX <= (width - rightEdge);
    }

    public static void updateSystemBarAppearance(Activity activity) {
        if (activity == null || activity.getWindow() == null) return;

        Window window = activity.getWindow();
        View decorView = window.getDecorView();
        WindowInsetsControllerCompat insetsController = WindowCompat.getInsetsController(window, decorView);

        if (insetsController != null) {
            boolean isNight = isNightMode(activity);
            insetsController.setAppearanceLightStatusBars(!isNight);
            insetsController.setAppearanceLightNavigationBars(!isNight);
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1 && !isNight) {
                window.setNavigationBarColor(0x66000000);
            } else {
                window.setNavigationBarColor(Color.TRANSPARENT);
            }
        }
    }

    public static boolean isNightMode(Context context) {
        int nightModeFlags = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightModeFlags == Configuration.UI_MODE_NIGHT_YES;
    }
}
