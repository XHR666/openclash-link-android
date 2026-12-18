package io.github.xhr666.openclashlink;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Visible, in-layout feedback banner. Shows a spinner while an operation is
 * running, then a clear success/failure state. Success/info auto-hide;
 * failures stay long enough to read. Running states never auto-hide.
 */
public final class FeedbackBar extends LinearLayout {
    private static final int RUNNING = 1;
    private static final int SUCCESS = 2;
    private static final int FAILURE = 3;
    private static final int INFO = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ProgressBar progress;
    private final TextView indicator;
    private final TextView message;
    private final Runnable hideRunnable = new Runnable() {
        @Override
        public void run() {
            setVisibility(GONE);
        }
    };

    public FeedbackBar(Context context) {
        this(context, null);
    }

    public FeedbackBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int padH = Ui.dp(context, 10);
        int padV = Ui.dp(context, 9);
        setPadding(padH, padV, padH, padV);
        setClickable(false);
        setFocusable(false);

        progress = new ProgressBar(context);
        progress.setIndeterminate(true);
        LayoutParams progressLp = new LayoutParams(Ui.dp(context, 18), Ui.dp(context, 18));
        progressLp.rightMargin = Ui.dp(context, 8);
        addView(progress, progressLp);

        indicator = new TextView(context);
        indicator.setTextSize(15);
        indicator.setTypeface(null, android.graphics.Typeface.BOLD);
        indicator.setGravity(Gravity.CENTER);
        LayoutParams indicatorLp = new LayoutParams(Ui.dp(context, 18),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        indicatorLp.rightMargin = Ui.dp(context, 8);
        addView(indicator, indicatorLp);

        message = new TextView(context);
        message.setTextSize(13);
        message.setTextColor(ThemeManager.text(context));
        message.setMaxLines(3);
        message.setLineSpacing(Ui.dp(context, 1), 1f);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(message, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        setVisibility(GONE);
    }

    public void show(ActionFeedback.Snapshot snapshot) {
        if (snapshot == null) {
            clear();
            return;
        }
        switch (snapshot.phase) {
            case RUNNING:
                showRunning(snapshot.message);
                break;
            case SUCCESS:
                showSuccess(snapshot.message);
                break;
            case FAILURE:
                showFailure(snapshot.message);
                break;
            case IDLE:
            default:
                clear();
                break;
        }
    }

    public void showRunning(String text) {
        show(RUNNING, text, 0);
    }

    public void showSuccess(String text) {
        show(SUCCESS, text, 4500);
    }

    public void showFailure(String text) {
        show(FAILURE, text, 9000);
    }

    public void showInfo(String text) {
        show(INFO, text, 3800);
    }

    public void clear() {
        handler.removeCallbacks(hideRunnable);
        setVisibility(GONE);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(hideRunnable);
        super.onDetachedFromWindow();
    }

    private void show(int state, String text, long autoHideMs) {
        handler.removeCallbacks(hideRunnable);
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            setVisibility(GONE);
            return;
        }
        boolean dark = ThemeManager.isDark(getContext());
        int background;
        int stroke;
        int tone;
        if (state == RUNNING) {
            background = dark ? Color.parseColor("#14233B") : Color.parseColor("#E8F0FF");
            stroke = dark ? Color.parseColor("#2E63C8") : Color.parseColor("#2F6BFF");
            tone = ThemeManager.accent(getContext());
        } else if (state == SUCCESS) {
            background = dark ? Color.parseColor("#10281F") : Color.parseColor("#E6F7EE");
            stroke = dark ? Color.parseColor("#1F7A53") : Color.parseColor("#1F9D66");
            tone = ThemeManager.tone(getContext(), Color.parseColor("#35D07F"));
        } else if (state == FAILURE) {
            background = dark ? Color.parseColor("#2B1618") : Color.parseColor("#FDECEC");
            stroke = dark ? Color.parseColor("#8A2E33") : Color.parseColor("#D14343");
            tone = ThemeManager.tone(getContext(), Color.parseColor("#FF5D5D"));
        } else {
            background = dark ? Color.parseColor("#141A22") : Color.parseColor("#EEF3F8");
            stroke = ThemeManager.line(getContext());
            tone = ThemeManager.accent(getContext());
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(background);
        bg.setCornerRadius(Ui.dp(getContext(), 12));
        bg.setStroke(Ui.dp(getContext(), 1), stroke);
        setBackground(bg);

        if (state == RUNNING) {
            progress.setVisibility(VISIBLE);
            indicator.setVisibility(GONE);
        } else {
            progress.setVisibility(GONE);
            indicator.setVisibility(VISIBLE);
            indicator.setText(state == SUCCESS ? "✓" : state == FAILURE ? "!" : "i");
            indicator.setTextColor(tone);
        }
        message.setText(value);
        message.setTextColor(ThemeManager.text(getContext()));
        setVisibility(VISIBLE);
        if (autoHideMs > 0) {
            handler.postDelayed(hideRunnable, autoHideMs);
        }
    }
}
