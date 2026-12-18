package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keyless ipleak.net diagnostics: current egress / specific IP or domain and
 * DNS resolver detection with a persistent 40-character session and a fresh
 * label per DNS request. All network IO is off the main thread.
 */
public class IpLeakActivity extends Activity {
    private static final String PREFS = "openclash_link";
    private static final String KEY_SESSION = "ipleak_session";
    private static final String OP_QUERY = "ipleak_query";
    private static final String OP_DNS = "ipleak_dns";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ActionFeedback feedback = new ActionFeedback();

    private SharedPreferences prefs;
    private FeedbackBar feedbackBar;
    private EditText queryInput;
    private TextView queryStatus;
    private TextView queryResult;
    private TextView dnsStatus;
    private TextView dnsResult;
    private TextView sessionView;
    private TextView queryButton;
    private TextView dnsButton;
    private TextView copySessionButton;
    private TextView resetSessionButton;
    private TextView copyResultButton;
    private TextView familyAuto;
    private TextView familyV4;
    private TextView familyV6;
    private TextView familyHint;
    private String family = "auto";
    private boolean busy = false;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ip_leak);
        Ui.applyInsets(this, findViewById(R.id.ipLeakRoot));
        ThemeManager.applyViewTheme(this, findViewById(R.id.ipLeakRoot));
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        feedbackBar = findViewById(R.id.feedbackBar);
        queryInput = findViewById(R.id.ipLeakQuery);
        queryStatus = findViewById(R.id.ipLeakQueryStatus);
        queryResult = findViewById(R.id.ipLeakQueryResult);
        dnsStatus = findViewById(R.id.ipLeakDnsStatus);
        dnsResult = findViewById(R.id.ipLeakDnsResult);
        sessionView = findViewById(R.id.ipLeakSession);
        queryButton = findViewById(R.id.ipLeakQueryButton);
        dnsButton = findViewById(R.id.ipLeakDnsButton);
        copySessionButton = findViewById(R.id.ipLeakCopySession);
        resetSessionButton = findViewById(R.id.ipLeakResetSession);
        copyResultButton = findViewById(R.id.ipLeakCopyResult);
        familyAuto = findViewById(R.id.ipLeakFamilyAuto);
        familyV4 = findViewById(R.id.ipLeakFamilyV4);
        familyV6 = findViewById(R.id.ipLeakFamilyV6);
        familyHint = findViewById(R.id.ipLeakFamilyHint);

        Ui.secondary(queryButton);
        queryButton.setBackgroundResource(R.drawable.bg_primary);
        queryButton.setTextColor(Color.WHITE);
        queryButton.setTypeface(null, android.graphics.Typeface.BOLD);
        Ui.secondary(dnsButton);
        Ui.secondary(copySessionButton);
        Ui.secondary(resetSessionButton);
        Ui.secondary(copyResultButton);

        ensureSession();
        updateFamilyUi();
        renderFeedback();

        findViewById(R.id.ipLeakBack).setOnClickListener(v -> finish());
        familyAuto.setOnClickListener(v -> selectFamily("auto", "自动（ipleak.net）"));
        familyV4.setOnClickListener(v -> selectFamily("ipv4", "IPv4（ipv4.ipleak.net）"));
        familyV6.setOnClickListener(v -> selectFamily("ipv6", "IPv6（ipv6.ipleak.net）"));
        queryButton.setOnClickListener(v -> runQuery());
        dnsButton.setOnClickListener(v -> runDns());
        copySessionButton.setOnClickListener(v -> copyToClipboard("ipleak session", currentSession()));
        resetSessionButton.setOnClickListener(v -> resetSession());
        copyResultButton.setOnClickListener(v -> copyResults());
    }

    private String currentSession() {
        return prefs.getString(KEY_SESSION, "");
    }

    private void ensureSession() {
        String session = currentSession();
        if (!IpLeakClient.isValidSession(session)) {
            session = IpLeakClient.newSession();
            prefs.edit().putString(KEY_SESSION, session).apply();
        }
        sessionView.setText("Session：" + session + "\n每次 DNS 检测会使用新的 label（同一 Session 累计记录）");
    }

    private void selectFamily(String value, String label) {
        if (busyNotice()) return;
        family = value;
        updateFamilyUi();
        feedbackBar.showInfo("地址族：" + label);
    }

    private void updateFamilyUi() {
        styleFamily(familyAuto, "auto".equals(family));
        styleFamily(familyV4, "ipv4".equals(family));
        styleFamily(familyV6, "ipv6".equals(family));
        String host;
        try {
            host = IpLeakClient.hostForFamily(family);
        } catch (IllegalArgumentException e) {
            host = IpLeakClient.HOST_AUTO;
        }
        familyHint.setText("地址族：" + ("auto".equals(family) ? "自动"
                : "ipv4".equals(family) ? "IPv4（强制）" : "IPv6（强制）")
                + " · " + host);
    }

    private void styleFamily(TextView view, boolean selected) {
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

    private boolean busyNotice() {
        if (!busy && !feedback.isAnyRunning()) return false;
        String message = feedback.snapshot().message;
        Toast.makeText(this, message.isEmpty() ? "正在处理中，请稍候" : "正在处理：" + message,
                Toast.LENGTH_SHORT).show();
        if (!message.isEmpty()) feedbackBar.showRunning(message);
        return true;
    }

    private void runQuery() {
        if (busyNotice()) return;
        final String host = IpLeakClient.hostForFamily(family);
        final String queryText = queryInput.getText().toString().trim();
        final String target = queryText.isEmpty() ? "当前出口" : queryText;
        final String url;
        try {
            url = IpLeakClient.buildJsonUrl(host, queryText);
        } catch (IllegalArgumentException e) {
            queryResult.setText("输入无效：" + e.getMessage());
            localFailure("查询失败：" + e.getMessage(), queryStatus);
            return;
        }
        if (!feedback.begin(OP_QUERY, "正在查询 " + target + "…")) {
            busyNotice();
            return;
        }
        busy = true;
        updateBusyUi();
        renderFeedback();
        queryStatus.setText("正在查询 " + target + "…");
        queryStatus.setTextColor(ThemeManager.accent(this));
        queryResult.setText("请求：" + url);

        executor.execute(() -> {
            try {
                IpLeakClient.Summary summary = IpLeakClient.query(host, queryText, 8000, 12000);
                String text = IpLeakClient.formatSummary(summary);
                String firstIp = summary.addresses.isEmpty() ? "" : summary.addresses.get(0).ip;
                String message = "ipleak 查询完成：" + (firstIp.isEmpty() ? "已获取响应" : firstIp);
                main.post(() -> {
                    queryResult.setText(text);
                    finishAction(OP_QUERY, true, message, queryStatus);
                });
            } catch (Exception e) {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> {
                    queryResult.setText("查询失败：" + reason + "\n请求：" + url);
                    finishAction(OP_QUERY, false, "ipleak 查询失败：" + reason, queryStatus);
                });
            }
        });
    }

    private void runDns() {
        if (busyNotice()) return;
        final String session = currentSession();
        if (!IpLeakClient.isValidSession(session)) {
            localFailure("DNS 检测失败：Session 无效", dnsStatus);
            return;
        }
        final String label = IpLeakClient.newLabel();
        final String url;
        try {
            url = IpLeakClient.buildDnsUrl(session, label);
        } catch (IllegalArgumentException e) {
            localFailure("DNS 检测失败：" + e.getMessage(), dnsStatus);
            return;
        }
        if (!feedback.begin(OP_DNS, "正在 DNS 检测（新标签 " + label + "）…")) {
            busyNotice();
            return;
        }
        busy = true;
        updateBusyUi();
        renderFeedback();
        dnsStatus.setText("正在 DNS 检测（新标签 " + label + "）…");
        dnsStatus.setTextColor(ThemeManager.accent(this));
        dnsResult.setText("请求：" + url);

        executor.execute(() -> {
            try {
                IpLeakClient.DnsResult result = IpLeakClient.detectDns(session, label, 8000, 12000);
                if (!result.session.isEmpty() && !result.session.equalsIgnoreCase(session)) {
                    throw new IpLeakClient.IpLeakException(
                            "响应 session 与当前 Session 不一致（" + result.session + "）");
                }
                String text = "标签：" + label + "\n" + IpLeakClient.formatDns(result);
                String message = result.resolvers.isEmpty()
                        ? "DNS 检测完成：暂无解析器记录（可稍后重试）"
                        : "DNS 检测完成：" + result.resolvers.size() + " 个解析器";
                main.post(() -> {
                    dnsResult.setText(text);
                    finishAction(OP_DNS, true, message, dnsStatus);
                });
            } catch (Exception e) {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> {
                    dnsResult.setText("DNS 检测失败：" + reason + "\n标签：" + label + "\n请求：" + url);
                    finishAction(OP_DNS, false, "DNS 检测失败：" + reason, dnsStatus);
                });
            }
        });
    }

    private void finishAction(String operationId, boolean success, String message, TextView inline) {
        // Stale callbacks are ignored so an old task cannot fake a success.
        if (!feedback.finish(operationId, success, message)) return;
        busy = false;
        updateBusyUi();
        renderFeedback();
        inline.setText(message);
        inline.setTextColor(success
                ? ThemeManager.tone(this, Color.parseColor("#35D07F"))
                : ThemeManager.tone(this, Color.parseColor("#FF5D5D")));
        Toast.makeText(this, message, success ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
    }

    private void renderFeedback() {
        feedbackBar.show(feedback.snapshot());
    }

    private void localFailure(String message, TextView inline) {
        inline.setText(message);
        inline.setTextColor(ThemeManager.tone(this, Color.parseColor("#FF5D5D")));
        feedbackBar.showFailure(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void updateBusyUi() {
        boolean enabled = !busy;
        setEnabled(queryButton, enabled);
        setEnabled(dnsButton, enabled);
        setEnabled(familyAuto, enabled);
        setEnabled(familyV4, enabled);
        setEnabled(familyV6, enabled);
        setEnabled(resetSessionButton, enabled);
        queryInput.setEnabled(enabled);
        queryButton.setText(busy && feedback.isRunning(OP_QUERY) ? "查询中…" : "查询出口 / IP / 域名");
        dnsButton.setText(busy && feedback.isRunning(OP_DNS) ? "DNS 检测中…" : "DNS 检测（使用新标签）");
    }

    private void setEnabled(View view, boolean enabled) {
        if (view == null) return;
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.5f);
    }

    private void resetSession() {
        if (busyNotice()) return;
        String session = IpLeakClient.newSession();
        prefs.edit().putString(KEY_SESSION, session).apply();
        sessionView.setText("Session：" + session + "\n每次 DNS 检测会使用新的 label（同一 Session 累计记录）");
        dnsResult.setText("Session 已重置；历史 DNS 记录不会出现在新 Session 中。");
        dnsStatus.setText("尚未检测（新 Session）");
        dnsStatus.setTextColor(ThemeManager.muted(this));
        if (!feedback.isAnyRunning()) {
            feedbackBar.showInfo("已重置 Session：" + session);
        }
        Toast.makeText(this, "已重置 Session", Toast.LENGTH_SHORT).show();
    }

    private void copyResults() {
        String query = queryResult.getText().toString();
        String dns = dnsResult.getText().toString();
        String combined = "Session：" + currentSession() + "\n\n"
                + (query.isEmpty() ? "" : query + "\n\n")
                + (dns.isEmpty() ? "" : dns);
        copyToClipboard("ipleak result", combined.trim());
    }

    private void copyToClipboard(String label, String text) {
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "没有可复制的内容", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        Toast.makeText(this, label.equals("ipleak session") ? "Session 已复制" : "结果已复制",
                Toast.LENGTH_SHORT).show();
        if (!feedback.isAnyRunning()) {
            feedbackBar.showInfo(label.equals("ipleak session") ? "Session 已复制" : "全部结果已复制");
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
