package com.trust.acc;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Unified Sacred Editorial BottomSheetDialog for quick action menus across readers & lists,
 * replacing unstyled stock AlertDialog list popups.
 */
public final class ActionSheetUtil {

    public interface OnActionSelectedListener {
        void onActionSelected(int index);
    }

    private ActionSheetUtil() {}

    public static BottomSheetDialog showActionSheet(
            final Activity activity,
            final String kicker,
            final String title,
            final String[] actions,
            final OnActionSelectedListener listener) {

        final BottomSheetDialog dialog = new BottomSheetDialog(activity);
        final Typeface serifFace = ResourcesCompat.getFont(activity, R.font.crimson_pro);
        final Typeface monoFace = ResourcesCompat.getFont(activity, R.font.jetbrains_mono);
        final int goldColor = ContextCompat.getColor(activity, R.color.colorAntiqueGold);
        final int primaryColor = ContextCompat.getColor(activity, R.color.colorTextPrimary);
        final int secondaryColor = ContextCompat.getColor(activity, R.color.colorTextSecondary);
        final int dividerColor = ContextCompat.getColor(activity, R.color.colorDivider);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_bottom_sheet);
        int padH = dp(activity, 20);
        root.setPadding(padH, dp(activity, 12), padH, dp(activity, 22));

        // Drag handle
        View handle = new View(activity);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(activity, 16);
        handle.setLayoutParams(handleLp);
        handle.setBackgroundColor(dividerColor);
        root.addView(handle);

        if (kicker != null && !kicker.isEmpty()) {
            TextView tvKicker = new TextView(activity);
            tvKicker.setText(kicker);
            tvKicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tvKicker.setLetterSpacing(0.10f);
            tvKicker.setTextColor(goldColor);
            if (monoFace != null) tvKicker.setTypeface(monoFace, Typeface.BOLD);
            root.addView(tvKicker);
        }

        if (title != null && !title.isEmpty()) {
            TextView tvTitle = new TextView(activity);
            tvTitle.setText(title);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            tvTitle.setIncludeFontPadding(false);
            tvTitle.setTextColor(primaryColor);
            if (serifFace != null) tvTitle.setTypeface(serifFace, Typeface.BOLD);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleLp.topMargin = dp(activity, 4);
            titleLp.bottomMargin = dp(activity, 14);
            tvTitle.setLayoutParams(titleLp);
            root.addView(tvTitle);
        }

        TypedValue rippleOut = new TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, rippleOut, true);

        if (actions != null) {
            for (int i = 0; i < actions.length; i++) {
                final int idx = i;
                TextView row = new TextView(activity);
                row.setText(actions[i]);
                row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
                row.setTextColor(primaryColor);
                if (serifFace != null) row.setTypeface(serifFace, Typeface.NORMAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinHeight(dp(activity, 52));
                row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
                row.setBackgroundResource(rippleOut.resourceId);
                row.setClickable(true);
                row.setFocusable(true);
                row.setOnClickListener(v -> {
                    dialog.dismiss();
                    if (listener != null) {
                        listener.onActionSelected(idx);
                    }
                });
                root.addView(row);

                if (i < actions.length - 1) {
                    View divider = new View(activity);
                    LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, 1);
                    divLp.setMarginStart(dp(activity, 12));
                    divLp.setMarginEnd(dp(activity, 12));
                    divider.setLayoutParams(divLp);
                    divider.setBackgroundColor(dividerColor);
                    root.addView(divider);
                }
            }
        }

        TextView btnCancel = new TextView(activity);
        btnCancel.setText("CANCEL");
        btnCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btnCancel.setLetterSpacing(0.08f);
        btnCancel.setTextColor(secondaryColor);
        if (monoFace != null) btnCancel.setTypeface(monoFace, Typeface.BOLD);
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setMinHeight(dp(activity, 48));
        btnCancel.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 8));
        btnCancel.setBackgroundResource(rippleOut.resourceId);
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelLp.gravity = Gravity.END;
        cancelLp.topMargin = dp(activity, 8);
        btnCancel.setLayoutParams(cancelLp);
        root.addView(btnCancel);

        dialog.setContentView(root);
        dialog.setCancelable(true);
        dialog.setOnShowListener(d -> {
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior.from(sheet).setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        });
        if (dialog.getWindow() != null) {
            dialog.getWindow().setDimAmount(0.28f);
        }
        dialog.show();
        return dialog;
    }

    private static int dp(Activity activity, int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics());
    }
}
