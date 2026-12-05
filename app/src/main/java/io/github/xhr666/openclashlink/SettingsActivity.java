package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingsActivity extends Activity {
    private static final String REPO = "https://github.com/XHR666/openclash-link-android";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView updateStatus;
    private TextView logText;
    private String releaseUrl = REPO + "/releases";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Ui.applyInsets(this, findViewById(R.id.settingsScroll));
        updateStatus = findViewById(R.id.updateStatus);
        logText = findViewById(R.id.logText);
        String version = "1.3.0";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        ((TextView) findViewById(R.id.versionText)).setText("OpenClash Link  " + version);
        findViewById(R.id.settingsBack).setOnClickListener(v -> finish());
        findViewById(R.id.checkUpdateButton).setOnClickListener(v -> checkUpdate());
        findViewById(R.id.refreshLogButton).setOnClickListener(v -> loadLog());
        findViewById(R.id.githubButton).setOnClickListener(v -> open(releaseUrl));
        loadLog();
    }

    private void checkUpdate() {
        updateStatus.setText("正在检查…");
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
                updateStatus.setOnClickListener(v -> open(releaseUrl));
            });
        });
    }

    private void loadLog() {
        File f = new File(getFilesDir(), "crash.log");
        if (!f.exists() || f.length() == 0) {
            logText.setText("暂无崩溃日志\n\n控制器/路由器运行日志请在 LeakGuard 状态中查看。");
            return;
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        } catch (Exception e) {
            sb.append("读取失败：").append(e.getMessage());
        }
        String text = sb.toString();
        if (text.length() > 12000) text = text.substring(text.length() - 12000);
        logText.setText(text);
    }

    private void open(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
