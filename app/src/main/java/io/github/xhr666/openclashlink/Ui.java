package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

public final class Ui {
    private Ui() {
    }

    @SuppressWarnings("deprecation")
    public static void applyInsets(Activity activity, View root) {
        Window window = activity.getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(ThemeManager.isDark(activity)
                ? Color.parseColor("#0B0F14") : Color.parseColor("#F4F6F9"));

        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }

        int baseBottom = root.getPaddingBottom();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(ThemeManager.isDark(activity) ? 0 : mask, mask);
            }
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                view.setPadding(view.getPaddingLeft(), bars.top,
                        view.getPaddingRight(), bars.bottom + baseBottom);
                return insets;
            });
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(view.getPaddingLeft(), insets.getSystemWindowInsetTop(),
                        view.getPaddingRight(), insets.getSystemWindowInsetBottom() + baseBottom);
                return insets;
            });
        }
        root.requestApplyInsets();
    }

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable card(Context context) {
        if (!ThemeManager.isDark(context)) return ThemeManager.lightCard(context);
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor("#141A22"));
        d.setCornerRadius(dp(context, 16));
        d.setStroke(dp(context, 1), Color.parseColor("#26313D"));
        return d;
    }

    public static void primary(Button button) {
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setTextSize(15);
        button.setBackgroundResource(R.drawable.bg_primary);
        button.setMinHeight(dp(button.getContext(), 52));
    }

    public static void secondary(TextView button) {
        if (button instanceof Button) ((Button) button).setAllCaps(false);
        button.setTextColor(ThemeManager.isDark(button.getContext())
                ? Color.parseColor("#E8EEF6") : Color.parseColor("#16202B"));
        button.setTextSize(14);
        if (ThemeManager.isDark(button.getContext())) {
            button.setBackgroundResource(R.drawable.bg_secondary);
        } else {
            button.setBackground(ThemeManager.lightSecondary(button.getContext()));
        }
        button.setMinHeight(dp(button.getContext(), 44));
    }
}
