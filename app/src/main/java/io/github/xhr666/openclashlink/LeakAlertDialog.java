package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class LeakAlertDialog {
    private LeakAlertDialog() {
    }

    public static Dialog show(Activity activity, String titleText, String bodyText,
                              View.OnClickListener allow, View.OnClickListener block) {
        Dialog dialog = new Dialog(activity);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(activity));
        panel.setPadding(Ui.dp(activity, 20), Ui.dp(activity, 18),
                Ui.dp(activity, 20), Ui.dp(activity, 12));

        TextView title = new TextView(activity);
        title.setText(titleText);
        title.setTextColor(activity.getColor(R.color.red));
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);

        TextView body = new TextView(activity);
        body.setText(bodyText);
        body.setTextColor(activity.getColor(R.color.muted));
        body.setTextSize(14);
        body.setLineSpacing(Ui.dp(activity, 3), 1f);
        body.setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 10));
        panel.addView(body);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        buttons.addView(action(activity, "继续使用", v -> {
            dialog.dismiss();
            if (allow != null) allow.onClick(v);
        }, activity.getColor(R.color.muted)));
        buttons.addView(action(activity, "立即断网", v -> {
            dialog.dismiss();
            if (block != null) block.onClick(v);
        }, activity.getColor(R.color.red)));
        buttons.addView(action(activity, "关闭", v -> dialog.dismiss(),
                activity.getColor(R.color.muted)));
        panel.addView(buttons);

        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(activity, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.6f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
        return dialog;
    }

    private static TextView action(Activity a, String text, View.OnClickListener click, int color) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(14);
        tv.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        tv.setOnClickListener(click);
        return tv;
    }
}
