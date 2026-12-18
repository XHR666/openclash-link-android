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

public class GuardActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Profile profile;
    private JSONObject data;
    private String mode = "allow";
    private final Set<String> selected = new LinkedHashSet<>();
    private LinearLayout deviceList;
    private TextView modeAllow;
    private TextView modeBlock;
    private TextView status;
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
        if (profile == null) { finish(); return; }
        LinearLayout root = new LinearLayout(this);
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
        title.setText("LeakGuard 名单");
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
        intro.setText("允许名单：永不被 LeakGuard 自动断网。\n阻断名单：始终禁止访问 WAN，且优先于允许名单。");
        intro.setTextSize(13);
        intro.setTextColor(ThemeManager.muted(this));
        intro.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        root.addView(intro);

        LinearLayout modes = new LinearLayout(this);
        modeAllow = modeButton("允许名单");
        modeBlock = modeButton("阻断名单");
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1);
        mp.rightMargin = Ui.dp(this, 4);
        modes.addView(modeAllow, mp);
        LinearLayout.LayoutParams mp2 = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1);
        mp2.leftMargin = Ui.dp(this, 4);
        modes.addView(modeBlock, mp2);
        root.addView(modes);

        status = new TextView(this);
        status.setText("读取设备…");
        status.setTextSize(12);
        status.setTextColor(ThemeManager.muted(this));
        status.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        deviceList = new LinearLayout(this);
        deviceList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(deviceList);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        saveButton = new Button(this);
        saveButton.setText("保存 LeakGuard 名单");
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
        modeAllow.setOnClickListener(v -> switchMode("allow"));
        modeBlock.setOnClickListener(v -> switchMode("block"));
        load();
    }

    private TextView modeButton(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setTextColor(ThemeManager.text(this));
        return tv;
    }

    private void load() {
        feedbackBar.showRunning("正在读取 LeakGuard 名单…");
        executor.execute(() -> {
            try {
                JSONObject d = new ControlClient(profile.controlUrl, profile.controlToken).lgGet();
                runOnUiThread(() -> {
                    data = d;
                    fillSelected();
                    render();
                    feedbackBar.showSuccess("LeakGuard 名单已读取");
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

    private void fillSelected() {
        selected.clear();
        if (data == null) return;
        for (String ip : array(data.optJSONArray(mode.equals("allow") ? "allow_ips" : "block_ips"))) {
            selected.add(ip);
        }
    }

    private void switchMode(String m) {
        if (busy) {
            Toast.makeText(this, "正在保存中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        mode = m;
        fillSelected();
        render();
        feedbackBar.showInfo("名单：" + ("allow".equals(mode) ? "允许名单（不会被自动断网）" : "阻断名单（始终禁止访问 WAN）"));
    }

    private void render() {
        if (modeAllow == null) return;
        boolean allow = "allow".equals(mode);
        modeAllow.setBackground(segment(allow));
        modeBlock.setBackground(segment(!allow));
        modeAllow.setTextColor(allow ? Color.WHITE : ThemeManager.text(this));
        modeBlock.setTextColor(allow ? ThemeManager.text(this) : Color.WHITE);
        deviceList.removeAllViews();
        JSONArray leases = data == null ? null : data.optJSONArray("leases");
        if (leases == null || leases.length() == 0) {
            status.setText("路由器没有 DHCP 租约");
            return;
        }
        status.setText("已选 " + selected.size() + " 台；" + (allow
                ? "这些设备不会被自动断网" : "这些设备始终禁止访问 WAN"));
        for (int i = 0; i < leases.length(); i++) {
            JSONObject o = leases.optJSONObject(i);
            if (o == null) continue;
            String ip = o.optString("ip", "");
            String mac = o.optString("mac", "");
            String host = o.optString("host", "");
            TextView text = new TextView(this);
            text.setText((selected.contains(ip) ? "✓  " : "○  ") + ip
                    + (host.isEmpty() ? "" : "  " + host) + "\n" + mac);
            text.setTextSize(13);
            text.setTextColor(selected.contains(ip) ? ThemeManager.accent(this) : ThemeManager.text(this));
            text.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            text.setOnClickListener(v -> {
                if (busy) {
                    Toast.makeText(this, "正在保存中，请稍候", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (selected.contains(ip)) selected.remove(ip);
                else selected.add(ip);
                render();
            });
            deviceList.addView(text);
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
            status.setText("列表还没加载完");
            feedbackBar.showFailure("列表还没加载完，请等待读取完成或重试");
            return;
        }
        String selectedCsv = TextUtils.join(",", selected);
        String allow = "allow".equals(mode) ? selectedCsv : join(data.optJSONArray("allow_ips"));
        String block = "block".equals(mode) ? selectedCsv : join(data.optJSONArray("block_ips"));
        busy = true;
        saveButton.setEnabled(false);
        saveButton.setAlpha(0.5f);
        saveButton.setText("保存中…");
        status.setText("正在保存…");
        feedbackBar.showRunning("正在保存 LeakGuard 名单…");
        executor.execute(() -> {
            try {
                new ControlClient(profile.controlUrl, profile.controlToken).lgSet(allow, block);
                runOnUiThread(() -> {
                    busy = false;
                    saveButton.setEnabled(true);
                    saveButton.setAlpha(1f);
                    saveButton.setText("保存 LeakGuard 名单");
                    status.setText("已保存；阻断名单优先");
                    NoticeBar.show(this, "LeakGuard 名单已保存");
                    feedbackBar.showSuccess("LeakGuard 名单已保存；阻断名单优先");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    busy = false;
                    saveButton.setEnabled(true);
                    saveButton.setAlpha(1f);
                    saveButton.setText("保存 LeakGuard 名单");
                    String message = "保存失败：" + friendly(e);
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

    private String join(JSONArray a) { return TextUtils.join(",", array(a)); }
    private static String friendly(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
