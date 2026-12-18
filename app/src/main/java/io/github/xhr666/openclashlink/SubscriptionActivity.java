package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SubscriptionActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Profile profile;
    private SubscriptionFetcher.Data pending;
    private EditText urlInput;
    private EditText nameInput;
    private TextView status;
    private TextView fetchButton;
    private TextView saveButton;
    private TextView usageName;
    private TextView website;
    private TextView used;
    private TextView expire;
    private TextView updated;
    private ProgressBar progress;
    private TextView configsStatus;
    private LinearLayout configsContainer;
    private LinearLayout form;
    private ScrollView scroll;
    private FeedbackBar feedbackBar;
    private boolean busy = false;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_subscription);
        Ui.applyInsets(this, findViewById(R.id.subscriptionRoot));
        ThemeManager.applyViewTheme(this, findViewById(R.id.subscriptionRoot));
        profile = ProfileStore.getActive(this);
        if (profile == null) {
            finish();
            return;
        }
        urlInput = findViewById(R.id.subscriptionUrl);
        nameInput = findViewById(R.id.subscriptionName);
        status = findViewById(R.id.subscriptionStatus);
        fetchButton = findViewById(R.id.subscriptionFetchButton);
        saveButton = findViewById(R.id.subscriptionSaveButton);
        usageName = findViewById(R.id.subscriptionUsageName);
        website = findViewById(R.id.subscriptionWebsite);
        used = findViewById(R.id.subscriptionUsed);
        expire = findViewById(R.id.subscriptionExpire);
        updated = findViewById(R.id.subscriptionUpdated);
        progress = findViewById(R.id.subscriptionProgress);
        configsStatus = findViewById(R.id.subscriptionConfigsStatus);
        configsContainer = findViewById(R.id.subscriptionConfigsContainer);
        form = findViewById(R.id.subscriptionForm);
        scroll = findViewById(R.id.subscriptionScroll);
        feedbackBar = findViewById(R.id.feedbackBar);
        if (form != null && profile.subscriptionUrl != null && !profile.subscriptionUrl.isEmpty()) {
            form.setVisibility(android.view.View.GONE);
        }
        findViewById(R.id.addSubscriptionButton).setOnClickListener(v -> {
            if (busy) {
                busyNotice();
                return;
            }
            if (form != null) form.setVisibility(android.view.View.VISIBLE);
            if (scroll != null) scroll.smoothScrollTo(0, 0);
            urlInput.requestFocus();
            urlInput.setSelection(urlInput.getText().length());
            urlInput.setText("");
            nameInput.setText("");
            pending = null;
            saveButton.setEnabled(false);
            fetchButton.setText("读取并校验");
            status.setText("添加新订阅：填写地址并读取校验");
            feedbackBar.showInfo("添加新订阅：填写地址后点击读取并校验");
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(urlInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });

        urlInput.setText(profile.subscriptionUrl);
        nameInput.setText(profile.subscriptionName);
        if (!profile.subscriptionUserinfo.isEmpty()) {
            showUsage(profile.subscriptionName, profile.subscriptionWebsite,
                    profile.subscriptionUserinfo, profile.subscriptionUpdated);
        }
        findViewById(R.id.subscriptionBack).setOnClickListener(v -> finish());
        fetchButton.setText(profile.subscriptionUrl == null || profile.subscriptionUrl.isEmpty()
                ? "读取并校验" : "更新订阅");
        fetchButton.setOnClickListener(v -> fetch());
        saveButton.setOnClickListener(v -> confirmSave());

        ThemeManager.applyViewTheme(this, findViewById(R.id.subscriptionRoot));
        loadConfigs(true);
    }

    private void loadConfigs(boolean announce) {
        if (configsContainer == null) return;
        if (!busy && announce) feedbackBar.showRunning("正在读取路由器配置列表…");
        executor.execute(() -> {
            try {
                JSONObject data = new ControlClient(profile.controlUrl, profile.controlToken).configList();
                JSONArray list = data.optJSONArray("configs");
                runOnUiThread(() -> {
                    renderConfigs(list, data.optString("active", ""));
                    if (!busy && announce) feedbackBar.showSuccess("配置列表已读取");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (configsStatus != null) configsStatus.setText("读取配置失败：" + friendly(e));
                    if (!busy && announce) feedbackBar.showFailure("读取配置失败：" + friendly(e));
                });
            }
        });
    }

    private void renderConfigs(JSONArray list, String active) {
        if (configsContainer == null) return;
        configsContainer.removeAllViews();
        int count = list == null ? 0 : list.length();
        if (count == 0) {
            configsStatus.setText("路由器暂无已保存配置");
            return;
        }
        configsStatus.setText("共 " + count + " 个配置，当前 " + (active.isEmpty() ? "—" : active));
        for (int i = 0; i < count; i++) {
            JSONObject c = list.optJSONObject(i);
            if (c == null) continue;
            String name = c.optString("name", "config");
            boolean isActive = c.optBoolean("active", false);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.card(this));
            card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                    Ui.dp(this, 14), Ui.dp(this, 12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = Ui.dp(this, 8);
            TextView row = new TextView(this);
            row.setTextSize(14);
            row.setTypeface(null, android.graphics.Typeface.BOLD);
            row.setTextColor(isActive ? ThemeManager.accent(this) : ThemeManager.text(this));
            row.setText(name + (isActive ? "   · 当前使用" : "   · 点击切换"));
            card.addView(row);
            TextView meta = new TextView(this);
            meta.setTextSize(12);
            meta.setTextColor(ThemeManager.muted(this));
            meta.setPadding(0, Ui.dp(this, 4), 0, 0);
            meta.setText(isActive
                    ? (used.getText().toString() + "\n" + expire.getText().toString())
                    : ("大小 " + (c.optLong("size", 0) / 1024) + " KB · " + c.optString("mtime", "")));
            card.addView(meta);
            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(android.view.Gravity.END);
            TextView act = new TextView(this);
            act.setText(isActive ? "更新" : "切换");
            act.setTextSize(13);
            act.setTextColor(ThemeManager.accent(this));
            act.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 4), Ui.dp(this, 2));
            act.setOnClickListener(v -> {
                if (isActive) fetch();
                else confirmUse(name);
            });
            actions.addView(act);
            card.addView(actions);
            if (!isActive) card.setOnClickListener(v -> confirmUse(name));
            configsContainer.addView(card, clp);
        }
    }

    private void confirmUse(String name) {
        if (busy) {
            busyNotice();
            return;
        }
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 10));
        TextView title = new TextView(this);
        title.setText("切换当前配置？");
        title.setTextSize(18);
        title.setTextColor(ThemeManager.text(this));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("将切换到 " + name + ".yaml；OpenClash 若正在运行会重启内核。");
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10));
        panel.addView(body);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.END);
        buttons.addView(action("取消", v -> dialog.dismiss(), ThemeManager.muted(this)));
        buttons.addView(action("切换", v -> {
            dialog.dismiss();
            useConfig(name);
        }, ThemeManager.accent(this)));
        panel.addView(buttons);
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.6f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private void useConfig(String name) {
        if (busy) {
            busyNotice();
            return;
        }
        configsStatus.setText("正在切换 " + name + "…");
        setBusy(true, "正在切换配置：" + name + "…");
        executor.execute(() -> {
            try {
                new ControlClient(profile.controlUrl, profile.controlToken).useConfig(name);
                runOnUiThread(() -> {
                    setBusy(false, "已切换配置：" + name);
                    feedbackBar.showSuccess("已切换配置：" + name);
                    NoticeBar.show(SubscriptionActivity.this, "已切换配置：" + name);
                    loadConfigs(false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, "切换失败：" + friendly(e));
                    configsStatus.setText("切换失败：" + friendly(e));
                    feedbackBar.showFailure("切换失败：" + friendly(e));
                });
            }
        });
    }

    private void fetch() {
        if (busy) {
            busyNotice();
            return;
        }
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) url = profile.subscriptionUrl == null ? "" : profile.subscriptionUrl.trim();
        if (url.isEmpty()) {
            status.setText("请填写订阅地址");
            feedbackBar.showFailure("请填写订阅地址");
            Toast.makeText(this, "请填写订阅地址", Toast.LENGTH_SHORT).show();
            return;
        }
        final String requestUrl = url;
        setBusy(true, "正在读取订阅…");
        executor.execute(() -> {
            try {
                SubscriptionFetcher.Data data = SubscriptionFetcher.fetch(requestUrl);
                runOnUiThread(() -> {
                    pending = data;
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) name = hostOf(requestUrl);
                    nameInput.setText(name);
                    showUsage(name, data.website, data.userinfo, System.currentTimeMillis());
                    status.setText("订阅读取成功：" + data.body.length() / 1024 + " KB"
                            + (data.userinfo.isEmpty() ? "；未提供用量头" : ""));
                    profile.subscriptionUrl = requestUrl;
                    profile.subscriptionName = name;
                    profile.subscriptionUserinfo = data.userinfo;
                    profile.subscriptionWebsite = data.website;
                    profile.subscriptionUpdated = System.currentTimeMillis();
                    ProfileStore.upsert(SubscriptionActivity.this, profile);
                    fetchButton.setText("更新订阅");
                    NoticeBar.show(SubscriptionActivity.this, "订阅读取成功");
                    saveButton.setEnabled(true);
                    setBusy(false, status.getText().toString());
                    feedbackBar.showSuccess("订阅读取成功：" + data.body.length() / 1024 + " KB");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, "读取失败：" + friendly(e));
                    feedbackBar.showFailure("读取失败：" + friendly(e));
                });
            }
        });
    }

    private void confirmSave() {
        if (busy) {
            busyNotice();
            return;
        }
        if (pending == null) {
            status.setText("请先读取并校验订阅");
            feedbackBar.showFailure("请先读取并校验订阅");
            Toast.makeText(this, "请先读取并校验订阅", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) name = hostOf(urlInput.getText().toString());
        final String configName = name;
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 10));
        TextView title = new TextView(this);
        title.setText("写入当前路由器？");
        title.setTextSize(18);
        title.setTextColor(ThemeManager.text(this));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);
        TextView body = new TextView(this);
        body.setText("会保存为 " + configName + ".yaml，切换当前 OpenClash 配置并重启内核。\n旧配置会保留回滚备份。");
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10));
        panel.addView(body);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.END);
        buttons.addView(action("取消", v -> dialog.dismiss(), ThemeManager.muted(this)));
        buttons.addView(action("写入", v -> {
            dialog.dismiss();
            save(configName);
        }, ThemeManager.accent(this)));
        panel.addView(buttons);
        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.6f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private void save(String name) {
        if (busy) {
            busyNotice();
            return;
        }
        setBusy(true, "正在写入路由器…");
        feedbackBar.showRunning("正在写入路由器：" + name + "…");
        executor.execute(() -> {
            try {
                ControlClient control = new ControlClient(profile.controlUrl, profile.controlToken);
                control.saveConfig(name, pending.body);
                profile.subscriptionUrl = urlInput.getText().toString().trim();
                profile.subscriptionName = name;
                profile.subscriptionUserinfo = pending.userinfo;
                profile.subscriptionWebsite = pending.website;
                profile.subscriptionUpdated = System.currentTimeMillis();
                ProfileStore.upsert(this, profile);
                runOnUiThread(() -> {
                    saveButton.setEnabled(false);
                    setBusy(false, "已写入 " + name + ".yaml，OpenClash 正在重启");
                    feedbackBar.showSuccess("已写入 " + name + ".yaml，OpenClash 正在重启");
                    NoticeBar.show(SubscriptionActivity.this, "配置已写入，正在重启 OpenClash");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false, "写入失败：" + friendly(e));
                    feedbackBar.showFailure("写入失败：" + friendly(e));
                });
            }
        });
    }

    private void busyNotice() {
        String running = status.getText().toString();
        String message = running.startsWith("正在") || running.contains("处理中")
                ? "正在处理：" + running : "正在处理中，请稍候";
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        feedbackBar.showRunning(message);
    }

    private void showUsage(String name, String site, String userinfo, long updatedAt) {
        usageName.setText(name == null || name.isEmpty() ? "订阅" : name);
        website.setText(site == null ? "" : site);
        long upload = parseLong(SubscriptionFetcher.value(userinfo, "upload"));
        long download = parseLong(SubscriptionFetcher.value(userinfo, "download"));
        long total = parseLong(SubscriptionFetcher.value(userinfo, "total"));
        long expireTs = parseLong(SubscriptionFetcher.value(userinfo, "expire"));
        long usedBytes = Math.max(0, upload) + Math.max(0, download);
        if (total > 0) {
            used.setText("已用 " + bytes(usedBytes) + " / " + bytes(total));
            progress.setVisibility(android.view.View.VISIBLE);
            progress.setProgress((int) Math.min(100, usedBytes * 100 / total));
        } else if (userinfo == null || userinfo.isEmpty()) {
            used.setText("订阅未提供用量头");
            progress.setVisibility(android.view.View.GONE);
        } else {
            used.setText("已用 " + bytes(usedBytes) + " / 不限量");
            progress.setVisibility(android.view.View.GONE);
        }
        if (expireTs > 0) {
            expire.setText("到期  " + new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(new Date(expireTs * 1000)));
        } else {
            expire.setText("到期  —");
        }
        updated.setText("更新  " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                .format(new Date(updatedAt)));
    }

    private void setBusy(boolean busy, String text) {
        this.busy = busy;
        fetchButton.setEnabled(!busy);
        saveButton.setEnabled(!busy && pending != null);
        urlInput.setEnabled(!busy);
        nameInput.setEnabled(!busy);
        status.setText(text);
    }

    private TextView action(String text, View.OnClickListener click, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setTextColor(color);
        tv.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        tv.setOnClickListener(click);
        return tv;
    }

    private String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "subscription" : host.replaceAll("[^A-Za-z0-9._-]", "_");
        } catch (Exception e) {
            return "subscription";
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static String bytes(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024L * 1024) return String.format(Locale.US, "%.1f KB", n / 1024.0);
        if (n < 1024L * 1024 * 1024) return String.format(Locale.US, "%.2f MB", n / 1024.0 / 1024);
        return String.format(Locale.US, "%.2f GB", n / 1024.0 / 1024 / 1024);
    }

    private static String friendly(Exception e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m;
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
