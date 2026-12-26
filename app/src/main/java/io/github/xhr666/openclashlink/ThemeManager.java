package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class ThemeManager {
    public static final int SYSTEM = 0;
    public static final int LIGHT = 1;
    public static final int DARK = 2;
    private static final String PREFS = "openclash_link";
    private static final String KEY = "theme_mode";

    private ThemeManager() {
    }

    public static int getMode(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, SYSTEM);
    }

    public static void apply(Context context) {
        // Theme is applied deterministically in attachBaseContext. Do not use
        // UiModeManager here: several OEM Android builds invert or delay it.
    }

    public static Context wrap(Context base) {
        int stored = getMode(base);
        boolean dark;
        if (stored == LIGHT) dark = false;
        else if (stored == DARK) dark = true;
        else dark = (Resources.getSystem().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        Configuration c = new Configuration(base.getResources().getConfiguration());
        c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return base.createConfigurationContext(c);
    }

    public static void setMode(Activity activity, int mode) {
        SharedPreferences p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putInt(KEY, mode).apply();
        apply(activity);
        activity.recreate();
    }

    public static void applySystemBars(Activity a) {
        if (a == null || a.getWindow() == null) return;
        boolean dark = isDark(a);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        if (!dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        a.getWindow().getDecorView().setSystemUiVisibility(flags);
        a.getWindow().setStatusBarColor(Color.TRANSPARENT);
        a.getWindow().setNavigationBarColor(dark
                ? Color.parseColor("#0B1017") : Color.parseColor("#F4F6F9"));
    }

    public static boolean systemIsDark() {
        return (Resources.getSystem().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    public static String modeName(Context context) {
        int m = getMode(context);
        return m == LIGHT ? "亮色" : m == DARK ? "暗色" : "跟随系统";
    }

    public static boolean isDark(Context context) {
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static int text(Context c) { return isDark(c) ? Color.parseColor("#E8EEF6") : Color.parseColor("#16202B"); }
    public static int muted(Context c) { return isDark(c) ? Color.parseColor("#93A1B3") : Color.parseColor("#5F6F80"); }
    public static int faint(Context c) { return isDark(c) ? Color.parseColor("#5B6B7D") : Color.parseColor("#8996A5"); }
    public static int surface(Context c) { return isDark(c) ? Color.parseColor("#141A22") : Color.parseColor("#FFFFFF"); }
    public static int line(Context c) { return isDark(c) ? Color.parseColor("#26313D") : Color.parseColor("#DCE3EB"); }
    public static int input(Context c) { return isDark(c) ? Color.parseColor("#0F151D") : Color.parseColor("#FFFFFF"); }
    public static int accent(Context c) { return isDark(c) ? Color.parseColor("#4F8CFF") : Color.parseColor("#2F6BFF"); }

    public static GradientDrawable lightCard(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(surface(c));
        d.setCornerRadius(Ui.dp(c, 16));
        d.setStroke(Ui.dp(c, 1), line(c));
        return d;
    }

    public static GradientDrawable lightSecondary(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor("#EEF3F8"));
        d.setCornerRadius(Ui.dp(c, 12));
        d.setStroke(Ui.dp(c, 1), line(c));
        return d;
    }

    public static GradientDrawable lightInput(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(input(c));
        d.setCornerRadius(Ui.dp(c, 12));
        d.setStroke(Ui.dp(c, 1), line(c));
        return d;
    }

    public static void applyViewTheme(android.app.Activity activity, View root) {
        if (root == null || isDark(activity)) return;
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#F4F6F9"), Color.parseColor("#E8F0FA")});
        root.setBackground(bg);
        applyRecursive(activity, root);
    }

    private static void applyRecursive(android.app.Activity a, View v) {
        // FeedbackBar styles itself for the active theme (running/success/
        // failure colors) and manages its own visibility.
        if (v instanceof FeedbackBar) return;
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            int originalText = tv.getCurrentTextColor();
            tv.setTextColor(mapColor(originalText));
            if (v instanceof EditText) {
                tv.setHintTextColor(faint(a));
                v.setBackground(lightInput(a));
            }
            if (v.getId() == R.id.statusChip) {
                v.setBackground(lightSecondary(a));
                tv.setTextColor(mapColor(originalText));
            } else if (v instanceof Button) {
                boolean selected = originalText == Color.WHITE;
                boolean primary = v.getId() == R.id.addProfileButton
                        || v.getId() == R.id.testSaveButton;
                if (primary || selected) {
                    v.setBackgroundResource(R.drawable.bg_primary);
                    tv.setTextColor(Color.WHITE);
                } else {
                    v.setBackground(lightSecondary(a));
                    tv.setTextColor(text(a));
                }
            } else if (isActionButton(v.getId())) {
                v.setBackground(lightSecondary(a));
                tv.setTextColor(v.getId() == R.id.blockButton
                        || v.getId() == R.id.subscriptionSaveButton
                        ? Color.parseColor("#C62828") : text(a));
            } else if (v.getId() == R.id.subscriptionSaveButton) {
                v.setBackgroundResource(R.drawable.bg_primary);
                tv.setTextColor(Color.WHITE);
            } else if (v.getId() == R.id.themeSystem || v.getId() == R.id.themeLight
                    || v.getId() == R.id.themeDark || v.getId() == R.id.chinaSpinner
                    || v.getId() == R.id.enModeSpinner || v.getId() == R.id.dnsSpinner) {
                if (originalText == Color.WHITE) {
                    v.setBackgroundResource(R.drawable.bg_segment_selected);
                    tv.setTextColor(Color.WHITE);
                } else {
                    v.setBackground(lightSecondary(a));
                    tv.setTextColor(text(a));
                }
            }
        } else if (v instanceof android.widget.ImageView) {
            ((android.widget.ImageView) v).setColorFilter(text(a));
        } else if (v instanceof LinearLayout && v.getBackground() != null
                && v.getId() != R.id.profilesRoot && v.getId() != R.id.controlRoot
                && v.getId() != R.id.editRoot && v.getId() != R.id.settingsRoot) {
            v.setBackground(lightCard(a));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) applyRecursive(a, g.getChildAt(i));
        }
    }

    private static boolean isActionButton(int id) {
        return id == R.id.checkButton || id == R.id.allowButton || id == R.id.blockButton
                || id == R.id.subscriptionButton || id == R.id.appSettingsButton
                || id == R.id.subscriptionFetchButton || id == R.id.directExitButton
                || id == R.id.directDiagButton || id == R.id.addSubscriptionButton
                || id == R.id.siteTestButton;
    }

    public static int tone(Context c, int color) {
        return isDark(c) ? color : mapColor(color);
    }

    public static int mapColor(int c) {
        if (c == Color.parseColor("#E8EEF6")) return Color.parseColor("#16202B");
        if (c == Color.parseColor("#93A1B3")) return Color.parseColor("#5F6F80");
        if (c == Color.parseColor("#5B6B7D")) return Color.parseColor("#8996A5");
        if (c == Color.parseColor("#35D07F")) return Color.parseColor("#0B8457");
        if (c == Color.parseColor("#FF5D5D") || c == Color.parseColor("#FF6B6B")
                || c == Color.parseColor("#FF7A7A")) return Color.parseColor("#C62828");
        if (c == Color.parseColor("#F2B84B")) return Color.parseColor("#A15C00");
        if (c == Color.parseColor("#BCD2FF")) return Color.parseColor("#1E4FCC");
        return c;
    }
}
