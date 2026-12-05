package io.github.xhr666.openclashlink;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Non-blocking top notice with a green lifetime bar, matching the dashboard toast. */
public final class NoticeBar {
    private NoticeBar() {
    }

    public static void show(Activity activity, String text) {
        if (activity == null || activity.isFinishing()) return;
        Dialog dialog = new Dialog(activity);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(activity));
        int pad = Ui.dp(activity, 14);
        panel.setPadding(pad, pad, pad, Ui.dp(activity, 8));

        TextView message = new TextView(activity);
        message.setText(text);
        message.setTextSize(13);
        message.setTextColor(ThemeManager.text(activity));
        message.setMaxLines(2);
        panel.addView(message);

        ProgressBar progress = new ProgressBar(activity, null,
                android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgress(0);
        progress.setProgressDrawable(activity.getDrawable(R.drawable.progress_green));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 4));
        lp.topMargin = Ui.dp(activity, 8);
        panel.addView(progress, lp);

        dialog.setContentView(panel);
        dialog.setCancelable(false);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            window.setLayout(activity.getResources().getDisplayMetrics().widthPixels
                            - Ui.dp(activity, 32),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.y = Ui.dp(activity, 58);
            attrs.dimAmount = 0f;
            window.setAttributes(attrs);
        }
        dialog.show();
        ValueAnimator animator = ValueAnimator.ofInt(0, 100);
        animator.setDuration(1800);
        animator.addUpdateListener(a -> progress.setProgress((int) a.getAnimatedValue()));
        animator.start();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try { dialog.dismiss(); } catch (Exception ignored) {}
        }, 1900);
    }
}
