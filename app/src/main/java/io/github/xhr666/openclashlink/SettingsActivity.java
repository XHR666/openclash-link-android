package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingsActivity extends Activity {
    private static final String REPO = "https://github.com/XHR666/openclash-link-android";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView updateStatus;
    private TextView logAnr;
    private TextView logRuntime;
    private TextView logCrash;
    private FeedbackBar feedbackBar;
    private String releaseUrl = REPO + "/releases";
    private String pendingExportType;
    private String pendingExportContent;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.applyInsets(this, findViewById(R.id.settingsRoot));
        ThemeManager.applyViewTheme(this, findViewById(R.id.settingsRoot));
        updateStatus = findViewById(R.id.updateStatus);
        feedbackBar = findViewById(R.id.feedbackBar);
        logAnr = findViewById(R.id.logAnr);
        logRuntime = findViewById(R.id.logRuntime);
        logCrash = findViewById(R.id.logCrash);
        String version = "1.3.0";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        ((TextView) findViewById(R.id.versionText)).setText("OpenClash Link  " + version);

        findViewById(R.id.settingsBack).setOnClickListener(v -> finish());
        findViewById(R.id.checkUpdateButton).setOnClickListener(v -> checkUpdate());
        findViewById(R.id.overlayButton).setOnClickListener(v -> {
            try {
                Toast.makeText(this, "正在打开系统悬浮窗权限设置…", Toast.LENGTH_SHORT).show();
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                String message = "无法打开系统悬浮窗设置：" + e.getMessage();
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                feedbackBar.showFailure(message);
            }
        });
        findViewById(R.id.githubButton).setOnClickListener(v -> open(releaseUrl));
        findViewById(R.id.aclButton).setOnClickListener(v ->
                startActivity(new android.content.Intent(this, AclActivity.class)));
        findViewById(R.id.guardButton).setOnClickListener(v ->
                startActivity(new android.content.Intent(this, GuardActivity.class)));
        findViewById(R.id.previewOverlayButton).setOnClickListener(v -> {
            Intent preview = new Intent(this, LinkService.class);
            preview.setAction(LinkService.ACTION_PREVIEW);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(preview);
            else startService(preview);
            moveTaskToBack(true);
            NoticeBar.show(this, "已发送悬浮提醒，切换到其他应用查看");
            feedbackBar.showInfo("已发送悬浮提醒，切换到其他应用查看");
        });
        findViewById(R.id.clearLogsButton).setOnClickListener(v -> {
            AppLog.clearAll();
            refreshLogSummaries();
            NoticeBar.show(this, "日志已清空");
            feedbackBar.showSuccess("日志已清空");
        });
        findViewById(R.id.clearCacheButton).setOnClickListener(v -> {
            deleteTree(getCacheDir());
            NoticeBar.show(this, "应用缓存已清理");
            feedbackBar.showSuccess("应用缓存已清理");
        });
        logAnr.setOnClickListener(v -> showLogSheet(AppLog.ANR));
        logRuntime.setOnClickListener(v -> showLogSheet(AppLog.RUNTIME));
        logCrash.setOnClickListener(v -> showLogSheet(AppLog.CRASH));
        findViewById(R.id.themeSystem).setOnClickListener(v -> selectTheme(ThemeManager.SYSTEM));
        findViewById(R.id.themeLight).setOnClickListener(v -> selectTheme(ThemeManager.LIGHT));
        findViewById(R.id.themeDark).setOnClickListener(v -> selectTheme(ThemeManager.DARK));
        refreshLogSummaries();
        refreshThemeSelection();
    }

    private void selectTheme(int mode) {
        String name = mode == ThemeManager.LIGHT ? "亮色"
                : mode == ThemeManager.DARK ? "暗色" : "跟随系统";
        Toast.makeText(getApplicationContext(), "主题已切换：" + name, Toast.LENGTH_SHORT).show();
        ThemeManager.setMode(this, mode);
    }

    @Override
    protected void onResume() {
        super.onResume();
        TextView overlay = findViewById(R.id.overlayStatus);
        overlay.setText(Settings.canDrawOverlays(this)
                ? "已允许在其他应用上显示"
                : "未允许悬浮提醒");
    }

    private void refreshLogSummaries() {
        logAnr.setText("ANR 日志\n" + sizeText(AppLog.ANR) + "  点击查看");
        logRuntime.setText("请求与运行日志\n" + sizeText(AppLog.RUNTIME) + "  点击查看");
        logCrash.setText("崩溃日志\n" + sizeText(AppLog.CRASH) + "  点击查看");
    }

    private String sizeText(String type) {
        long n = AppLog.size(type);
        if (n <= 0) return "暂无记录";
        if (n < 1024) return n + " B";
        return String.format(java.util.Locale.US, "%.1f KB", n / 1024.0);
    }

    private void refreshThemeSelection() {
        int mode = ThemeManager.getMode(this);
        styleTheme(findViewById(R.id.themeSystem), mode == ThemeManager.SYSTEM);
        styleTheme(findViewById(R.id.themeLight), mode == ThemeManager.LIGHT);
        styleTheme(findViewById(R.id.themeDark), mode == ThemeManager.DARK);
        TextView themeStatus = findViewById(R.id.themeStatus);
        themeStatus.setText("系统 " + (ThemeManager.systemIsDark() ? "暗色" : "亮色")
                + " · App " + (ThemeManager.isDark(this) ? "暗色" : "亮色")
                + " · 选择 " + ThemeManager.modeName(this));
    }

    private void styleTheme(TextView view, boolean selected) {
        if (selected) {
            view.setBackgroundResource(R.drawable.bg_segment_selected);
            view.setTextColor(Color.WHITE);
        } else if (ThemeManager.isDark(this)) {
            view.setBackgroundResource(R.drawable.bg_segment);
            view.setTextColor(ThemeManager.text(this));
        } else {
            view.setBackground(ThemeManager.lightSecondary(this));
            view.setTextColor(ThemeManager.text(this));
        }
    }

    private void showLogSheet(String type) {
        String content = AppLog.read(type);
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 12));

        TextView title = new TextView(this);
        title.setText(AppLog.title(type));
        title.setTextSize(18);
        title.setTextColor(getColor(R.color.text));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(title);

        ScrollView scroll = new ScrollView(this);
        LinearLayout logList = new LinearLayout(this);
        logList.setOrientation(LinearLayout.VERTICAL);
        String[] entries = content.split("\n-----\n");
        for (String entry : entries) {
            if (entry.trim().isEmpty()) continue;
            TextView block = new TextView(this);
            block.setText(entry.trim());
            block.setTextSize(12);
            block.setTextColor(ThemeManager.muted(this));
            block.setTypeface(android.graphics.Typeface.MONOSPACE);
            block.setTextIsSelectable(true);
            block.setPadding(Ui.dp(this, 10), Ui.dp(this, 10),
                    Ui.dp(this, 10), Ui.dp(this, 10));
            block.setBackground(ThemeManager.isDark(this)
                    ? Ui.card(this) : ThemeManager.lightSecondary(this));
            LinearLayout.LayoutParams blockLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blockLp.bottomMargin = Ui.dp(this, 6);
            logList.addView(block, blockLp);
        }
        if (logList.getChildCount() == 0) {
            TextView empty = new TextView(this);
            empty.setText("暂无日志");
            empty.setTextColor(ThemeManager.muted(this));
            logList.addView(empty);
        }
        scroll.addView(logList);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        TextView export = action("导出文件", v -> {
            dialog.dismiss();
            exportLog(type, content);
        });
        TextView copy = action("复制", v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(AppLog.title(type), content));
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
        });
        actions.addView(export);
        actions.addView(copy);
        panel.addView(actions);

        dialog.setContentView(panel);
        ThemeManager.applyViewTheme(this, panel);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.72f);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, height);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.55f;
            window.setAttributes(lp);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
    }

    private TextView action(String text, View.OnClickListener listener) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setTextColor(getColor(R.color.accent));
        tv.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        tv.setOnClickListener(listener);
        return tv;
    }

    private void exportLog(String type, String content) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, AppLog.fileName(type));
                cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                cv.put(MediaStore.Downloads.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/OpenClashLink");
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new IllegalStateException("无法创建文件");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new IllegalStateException("无法写入");
                    os.write(content.getBytes(StandardCharsets.UTF_8));
                }
                cv.clear();
                cv.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(uri, cv, null, null);
                Toast.makeText(this, "已导出到 Download/OpenClashLink", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        } else {
            pendingExportType = type;
            pendingExportContent = content;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE, AppLog.fileName(type));
            startActivityForResult(i, 7);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 7 && resultCode == RESULT_OK && data != null
                && data.getData() != null && pendingExportContent != null) {
            try (OutputStream os = getContentResolver().openOutputStream(data.getData())) {
                if (os != null) os.write(pendingExportContent.getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "已导出", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
        pendingExportType = null;
        pendingExportContent = null;
    }

    private void checkUpdate() {
        updateStatus.setText("正在检查…");
        feedbackBar.showRunning("正在检查更新…");
        findViewById(R.id.checkUpdateButton).setEnabled(false);
        executor.execute(() -> {
            String msg = "检查失败";
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://api.github.com/repos/XHR666/openclash-link-android/releases/latest").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(12000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "OpenClash-Link");
                int code = c.getResponseCode();
                if (code == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(
                            c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line);
                    }
                    JSONObject o = new JSONObject(sb.toString());
                    releaseUrl = o.optString("html_url", releaseUrl);
                    String tag = o.optString("tag_name", "");
                    String current = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                    if (tag != null && !tag.isEmpty() && !tag.replace("v", "").equals(current)) {
                        msg = "发现新版本 " + tag + "，点此打开";
                    } else {
                        msg = "已是最新版本";
                    }
                } else {
                    msg = "检查失败 HTTP " + code;
                }
            } catch (Exception e) {
                msg = "检查失败：" + e.getMessage();
            }
            final String finalMsg = msg;
            runOnUiThread(() -> {
                updateStatus.setText(finalMsg);
                findViewById(R.id.checkUpdateButton).setEnabled(true);
                if (finalMsg.startsWith("检查失败")) {
                    feedbackBar.showFailure(finalMsg);
                    Toast.makeText(this, finalMsg, Toast.LENGTH_LONG).show();
                } else {
                    feedbackBar.showSuccess(finalMsg);
                }
            });
        });
    }

    private void deleteTree(java.io.File file) {
        if (file == null || !file.exists()) return;
        java.io.File[] children = file.listFiles();
        if (children != null) for (java.io.File c : children) deleteTree(c);
        file.delete();
    }

    private void open(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            String message = "无法打开链接：" + e.getMessage();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            feedbackBar.showFailure(message);
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
