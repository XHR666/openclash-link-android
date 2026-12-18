package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AclActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private LinearLayout root;
    private LinearLayout deviceList;
    private TextView modeBlack;
    private TextView modeWhite;
    private TextView status;
    private Profile profile;
    private String mode = "black";
    private JSONObject data;
    private final Set<String> selected = new LinkedHashSet<>();
    private final List<String> allIps = new ArrayList<>();
    private FeedbackBar feedbackBar;
    private Button saveButton;
    private boolean busy = false;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        profile = ProfileStore.getActive(this);
        if (profile == null) {
            finish();
            return;
        }
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_app);
        root.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 16));
        Ui.applyInsets(this, root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(ThemeManager.text(this));
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        TextView title = new TextView(this);
        title.setText("设备分流");
        title.setTextSize(20);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ThemeManager.text(this));
        title.setPadding(Ui.dp(this, 4), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(header);

        feedbackBar = new FeedbackBar(this);
        root.addView(feedbackBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView intro = new TextView(this);
        intro.setText("选择哪些设备绕过代理（黑名单），或只让名单设备走代理（白名单）。");
        intro.setTextSize(13);
        intro.setTextColor(ThemeManager.muted(this));
        intro.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        root.addView(intro);

        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modeBlack = modeButton("黑名单：这些设备直连");
        modeWhite = modeButton("白名单：仅这些设备走代理");
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0,
                Ui.dp(this, 48), 1);
        mp.rightMargin = Ui.dp(this, 4);
        modes.addView(modeBlack, mp);
        LinearLayout.LayoutParams mp2 = new LinearLayout.LayoutParams(0,
                Ui.dp(this, 48), 1);
        mp2.leftMargin = Ui.dp(this, 4);
        modes.addView(modeWhite, mp2);
        root.addView(modes);

        status = new TextView(this);
        status.setText("读取设备…");
        status.setTextSize(12);
        status.setTextColor(ThemeManager.muted(this));
        status.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        deviceList = new LinearLayout(this);
        deviceList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(deviceList);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        root.addView(scroll, slp);

        saveButton = new Button(this);
        saveButton.setText("保存并重启 OpenClash");
        saveButton.setAllCaps(false);
        saveButton.setStateListAnimator(null);
        saveButton.setElevation(0);
        saveButton.setTextColor(Color.WHITE);
        saveButton.setTextSize(15);
        saveButton.setBackgroundResource(R.drawable.bg_primary);
        saveButton.setOnClickListener(v -> save());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        blp.topMargin = Ui.dp(this, 10);
        blp.bottomMargin = Ui.dp(this, 48);
        root.addView(saveButton, blp);

        setContentView(root);
        Ui.applyInsets(this, root);
        ThemeManager.applyViewTheme(this, root);
        modeBlack.setOnClickListener(v -> switchMode("black"));
        modeWhite.setOnClickListener(v -> switchMode("white"));
        load();
    }

    private TextView modeButton(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setTextColor(ThemeManager.text(this));
        tv.setBackground(ThemeManager.isDark(this)
                ? getDrawable(R.drawable.bg_segment) : ThemeManager.lightSecondary(this));
        return tv;
    }

    private void load() {
        feedbackBar.showRunning("正在读取设备列表…");
        executor.execute(() -> {
            try {
                JSONObject d = new ControlClient(profile.controlUrl, profile.controlToken).aclGet();
                runOnUiThread(() -> {
                    data = d;
                    mode = "white".equals(d.optString("mode", "black")) ? "white" : "black";
                    allIps.clear();
                    selected.clear();
                    JSONArray leases = d.optJSONArray("leases");
                    if (leases != null) for (int i = 0; i < leases.length(); i++) {
                        JSONObject o = leases.optJSONObject(i);
                        if (o != null) allIps.add(o.optString("ip", ""));
                    }
                    for (String ip : array(d.optJSONArray(mode.equals("black") ? "black_ips" : "white_ips"))) {
                        selected.add(ip);
                    }
                    render();
                    feedbackBar.showSuccess("设备列表已读取");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    String message = "读取失败：" + friendly(e);
                    status.setText(message);
                    feedbackBar.showFailure(message);
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private List<String> array(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i, ""));
        return out;
    }

    private void switchMode(String m) {
        if (busy) {
            Toast.makeText(this, "正在保存中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        if (m.equals(mode)) return;
        mode = m;
        selected.clear();
        if (data != null) {
            for (String ip : array(data.optJSONArray(mode.equals("black") ? "black_ips" : "white_ips"))) {
                selected.add(ip);
            }
        }
        render();
        feedbackBar.showInfo("模式：" + ("black".equals(mode) ? "黑名单（这些设备直连）" : "白名单（仅这些设备走代理）"));
    }

    private void render() {
        if (modeBlack == null) return;
        boolean black = "black".equals(mode);
        modeBlack.setBackground(segment(black));
        modeWhite.setBackground(segment(!black));
        modeBlack.setTextColor(black ? Color.WHITE : ThemeManager.text(this));
        modeWhite.setTextColor(black ? ThemeManager.text(this) : Color.WHITE);
        deviceList.removeAllViews();
        JSONArray leases = data == null ? null : data.optJSONArray("leases");
        if (leases == null || leases.length() == 0) {
            status.setText("路由器没有 DHCP 租约");
            return;
        }
        status.setText(black
                ? "勾选后这些设备不走代理；已选 " + selected.size()
                : "勾选后只有这些设备走代理；已选 " + selected.size());
        for (int i = 0; i < leases.length(); i++) {
            JSONObject o = leases.optJSONObject(i);
            if (o == null) continue;
            String ip = o.optString("ip", "");
            String mac = o.optString("mac", "");
            String host = o.optString("host", "");
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            TextView text = new TextView(this);
            text.setTextColor(selected.contains(ip) ? ThemeManager.accent(this) : ThemeManager.text(this));
            text.setText((selected.contains(ip) ? "✓  " : "○  ") + ip
                    + (host.isEmpty() ? "" : "  " + host) + "\n" + mac);
            text.setTextSize(13);
            text.setClickable(true);
            text.setOnClickListener(v -> {
                if (busy) {
                    Toast.makeText(this, "正在保存中，请稍候", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (selected.contains(ip)) selected.remove(ip);
                else selected.add(ip);
                render();
            });
            row.addView(text, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            deviceList.addView(row);
        }
    }

    private android.graphics.drawable.Drawable segment(boolean selected) {
        if (selected) return getDrawable(R.drawable.bg_segment_selected);
        if (ThemeManager.isDark(this)) return getDrawable(R.drawable.bg_segment);
        return ThemeManager.lightSecondary(this);
    }

    private void save() {
        if (busy) {
            Toast.makeText(this, "正在保存中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        if (data == null) {
            status.setText("设备列表还没加载完");
            feedbackBar.showFailure("设备列表还没加载完，请等待读取完成或重试");
            return;
        }
        String csv = TextUtils.join(",", selected);
        String blackIps = "black".equals(mode) ? csv : join(data.optJSONArray("black_ips"));
        String whiteIps = "white".equals(mode) ? csv : join(data.optJSONArray("white_ips"));
        status.setText("正在保存…");
        busy = true;
        saveButton.setEnabled(false);
        saveButton.setAlpha(0.5f);
        saveButton.setText("保存中…");
        feedbackBar.showRunning("正在保存设备分流并重启 OpenClash…");
        executor.execute(() -> {
            try {
                new ControlClient(profile.controlUrl, profile.controlToken)
                        .aclSet(mode, blackIps, join(data.optJSONArray("black_macs")),
                                whiteIps, join(data.optJSONArray("white_macs")));
                runOnUiThread(() -> {
                    busy = false;
                    saveButton.setEnabled(true);
                    saveButton.setAlpha(1f);
                    saveButton.setText("保存并重启 OpenClash");
                    status.setText("已保存；OpenClash 正在重启");
                    NoticeBar.show(this, "设备分流已保存");
                    feedbackBar.showSuccess("设备分流已保存；OpenClash 正在重启");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false;
                    saveButton.setEnabled(true);
                    saveButton.setAlpha(1f);
                    saveButton.setText("保存并重启 OpenClash");
                    String message = "保存失败：" + friendly(e);
                    status.setText(message);
                    feedbackBar.showFailure(message);
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private String join(JSONArray a) {
        return TextUtils.join(",", array(a));
    }

    private static String friendly(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
