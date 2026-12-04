package io.github.xhr666.openclashlink;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String[] GROUP_TYPES = {
            "Selector", "URLTest", "Fallback", "LoadBalance", "Relay"
    };

    private SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private ClashClient clash;
    private ControlClient control;
    private boolean suppressSettings = false;
    private boolean scanStarted = false;

    private TextView statusText;
    private TextView latencyText;
    private EditText controllerUrl;
    private EditText controllerSecret;
    private EditText leakUrl;
    private EditText leakToken;
    private Spinner enModeSpinner;
    private Spinner chinaSpinner;
    private Spinner dnsSpinner;
    private CheckBox snifferCheck;
    private CheckBox streamCheck;
    private CheckBox notifySwitch;
    private TextView leakStatus;
    private TextView ipText;
    private TextView dnsText;
    private LinearLayout groupsContainer;

    private final Map<String, Integer> latencies = new HashMap<>();
    private final Map<String, TextView> latencyViews = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("openclash_link", MODE_PRIVATE);

        statusText = findViewById(R.id.statusText);
        latencyText = findViewById(R.id.latencyText);
        controllerUrl = findViewById(R.id.controllerUrl);
        controllerSecret = findViewById(R.id.controllerSecret);
        leakUrl = findViewById(R.id.leakUrl);
        leakToken = findViewById(R.id.leakToken);
        enModeSpinner = findViewById(R.id.enModeSpinner);
        chinaSpinner = findViewById(R.id.chinaSpinner);
        dnsSpinner = findViewById(R.id.dnsSpinner);
        snifferCheck = findViewById(R.id.snifferCheck);
        streamCheck = findViewById(R.id.streamCheck);
        notifySwitch = findViewById(R.id.notifySwitch);
        leakStatus = findViewById(R.id.leakStatus);
        ipText = findViewById(R.id.ipText);
        dnsText = findViewById(R.id.dnsText);
        groupsContainer = findViewById(R.id.groupsContainer);

        setupSpinners();
        loadPrefs();
        bindActions();

        // On launch, restore the saved controller and start the one-shot latency scan.
        if (!controllerUrl.getText().toString().trim().isEmpty()) {
            connect();
        }
        if (notifySwitch.isChecked()) {
            requestNotificationPermission();
            startForegroundService(new Intent(this, LinkService.class));
        }
    }

    private void setupSpinners() {
        setSpinner(enModeSpinner, R.array.en_mode_labels);
        setSpinner(chinaSpinner, R.array.china_labels);
        setSpinner(dnsSpinner, R.array.dns_labels);
    }

    private void setSpinner(Spinner spinner, int arrayRes) {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(
                this, arrayRes, android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private void loadPrefs() {
        controllerUrl.setText(prefs.getString("controller_url", "http://192.168.100.1:9090"));
        controllerSecret.setText(prefs.getString("controller_secret", ""));
        leakUrl.setText(prefs.getString("leak_url", ""));
        leakToken.setText(prefs.getString("leak_token", ""));
        notifySwitch.setChecked(prefs.getBoolean("notify", false));
    }

    private void bindActions() {
        findViewById(R.id.saveButton).setOnClickListener(v -> savePrefs());
        findViewById(R.id.connectButton).setOnClickListener(v -> connect());
        findViewById(R.id.scanButton).setOnClickListener(v -> startScan());
        findViewById(R.id.refreshButton).setOnClickListener(v -> connect());
        findViewById(R.id.modeRule).setOnClickListener(v -> applyMode("rule"));
        findViewById(R.id.modeGlobal).setOnClickListener(v -> applyMode("global"));
        findViewById(R.id.modeDirect).setOnClickListener(v -> applyMode("direct"));

        findViewById(R.id.checkButton).setOnClickListener(v -> checkLeak());
        findViewById(R.id.allowButton).setOnClickListener(v -> controlAction("allow", "已允许继续使用"));
        findViewById(R.id.blockButton).setOnClickListener(v -> controlAction("block", "已请求断网"));

        enModeSpinner.setOnItemSelectedListener(new SimpleItemSelected(position -> {
            if (!suppressSettings && control != null && control.isConfigured()) applyControl("en_mode", getSpinnerValue(enModeSpinner, R.array.en_mode_values), "运行模式");
        }));
        chinaSpinner.setOnItemSelectedListener(new SimpleItemSelected(position -> {
            if (!suppressSettings && control != null && control.isConfigured()) applyControl("china_ip_route", getSpinnerValue(chinaSpinner, R.array.china_values), "区域绕过");
        }));
        dnsSpinner.setOnItemSelectedListener(new SimpleItemSelected(position -> {
            if (!suppressSettings && control != null && control.isConfigured()) applyControl("dns_proxy", getSpinnerValue(dnsSpinner, R.array.dns_values), "DNS 代理");
        }));
        snifferCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!suppressSettings && control != null && control.isConfigured()) applyControl("sniffer", isChecked ? "1" : "0", "域名嗅探");
        });
        streamCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!suppressSettings && control != null && control.isConfigured()) applyControl("stream", isChecked ? "1" : "0", "流媒体解锁");
        });
        notifySwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean("notify", isChecked).apply();
            if (isChecked) {
                requestNotificationPermission();
                startForegroundService(new Intent(this, LinkService.class));
            } else {
                stopService(new Intent(this, LinkService.class));
            }
        });
    }

    private String getSpinnerValue(Spinner spinner, int arrayRes) {
        String[] values = getResources().getStringArray(arrayRes);
        int index = spinner.getSelectedItemPosition();
        return index >= 0 && index < values.length ? values[index] : values[0];
    }

    private void setSpinnerValue(Spinner spinner, int arrayRes, String value) {
        String[] values = getResources().getStringArray(arrayRes);
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                spinner.setSelection(i);
                return;
            }
        }
    }

    private void savePrefs() {
        prefs.edit()
                .putString("controller_url", controllerUrl.getText().toString().trim())
                .putString("controller_secret", controllerSecret.getText().toString().trim())
                .putString("leak_url", leakUrl.getText().toString().trim())
                .putString("leak_token", leakToken.getText().toString().trim())
                .putBoolean("notify", notifySwitch.isChecked())
                .apply();
        statusText.setText("已保存");
    }

    private void connect() {
        savePrefs();
        String cUrl = controllerUrl.getText().toString().trim();
        String cSecret = controllerSecret.getText().toString().trim();
        String lUrl = leakUrl.getText().toString().trim();
        if (lUrl.isEmpty()) {
            lUrl = ControlClient.deriveFromController(cUrl);
            leakUrl.setText(lUrl);
            prefs.edit().putString("leak_url", lUrl).apply();
        }
        clash = new ClashClient(cUrl, cSecret);
        control = new ControlClient(lUrl, leakToken.getText().toString().trim());
        setBusy(true, "连接中…");

        final String controlUrl = lUrl;
        executor.execute(() -> {
            try {
                JSONObject configs = clash.configs();
                JSONObject proxies = clash.proxies();
                String mode = configs.optString("mode", "rule");
                main.post(() -> {
                    setBusy(false, "已连接 · 模式 " + mode);
                    renderGroups(proxies);
                    if (!scanStarted) {
                        scanStarted = true;
                        startScan();
                    }
                });
                if (control.isConfigured()) {
                    try {
                        JSONObject status = control.status();
                        main.post(() -> applyStatusToUi(status));
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception e) {
                main.post(() -> setBusy(false, "连接失败：" + e.getMessage()));
            }
        });
    }

    private void setBusy(boolean busy, String text) {
        statusText.setText(text);
        findViewById(R.id.connectButton).setEnabled(!busy);
        findViewById(R.id.refreshButton).setEnabled(!busy);
    }

    private void renderGroups(JSONObject root) {
        groupsContainer.removeAllViews();
        latencyViews.clear();
        JSONObject proxies = root.optJSONObject("proxies");
        if (proxies == null) {
            groupsContainer.addView(emptyText("没有节点数据"));
            return;
        }
        JSONArray keys = proxies.names();
        if (keys == null) return;
        for (int i = 0; i < keys.length(); i++) {
            JSONObject group = proxies.optJSONObject(keys.optString(i));
            if (group == null) continue;
            String type = group.optString("type", "");
            if (!isGroupType(type)) continue;
            String name = group.optString("name", "");
            JSONArray all = group.optJSONArray("all");
            if (all == null || !hasRealNode(all)) continue;
            groupsContainer.addView(buildGroupView(group, all));
        }
    }

    private boolean isGroupType(String type) {
        for (String t : GROUP_TYPES) if (t.equals(type)) return true;
        return false;
    }

    private boolean hasRealNode(JSONArray all) {
        for (int i = 0; i < all.length(); i++) {
            if (NodeScanner.isRealNode(all.optString(i, ""))) return true;
        }
        return false;
    }

    private View buildGroupView(JSONObject group, JSONArray all) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(Color.parseColor("#141A22")));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.topMargin = dp(12);
        card.setLayoutParams(cardParams);

        String groupName = group.optString("name", "");
        String now = group.optString("now", "");
        TextView header = new TextView(this);
        header.setText(groupName + "\n当前：" + (NodeScanner.isRealNode(now) ? now : "未选择"));
        header.setTextColor(Color.parseColor("#E8EEF6"));
        header.setTextSize(14);
        header.setPadding(dp(12), dp(10), dp(12), dp(10));
        card.addView(header);

        LinearLayout nodes = new LinearLayout(this);
        nodes.setOrientation(LinearLayout.VERTICAL);
        nodes.setVisibility(View.GONE);
        header.setOnClickListener(v -> nodes.setVisibility(
                nodes.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

        for (int i = 0; i < all.length(); i++) {
            String nodeName = all.optString(i, "");
            if (!NodeScanner.isRealNode(nodeName)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(4), dp(12), dp(4));

            Button node = new Button(this);
            node.setText(nodeName);
            node.setAllCaps(false);
            node.setTextSize(12);
            node.setSingleLine(true);
            node.setTextColor(nodeName.equals(now) ? Color.parseColor("#BCD2FF") : Color.parseColor("#E8EEF6"));
            node.setOnClickListener(v -> switchNode(groupName, nodeName));
            LinearLayout.LayoutParams nodeParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            node.setLayoutParams(nodeParams);

            TextView latency = new TextView(this);
            Integer d = latencies.get(nodeName);
            latency.setText(d == null ? "--" : (d > 0 ? d + "ms" : "×"));
            latency.setTextColor(Color.parseColor("#93A1B3"));
            latency.setTextSize(11);
            latency.setGravity(Gravity.END);
            latency.setMinWidth(dp(54));
            latencyViews.put(nodeName, latency);

            row.addView(node);
            row.addView(latency);
            nodes.addView(row);
        }
        card.addView(nodes);
        return card;
    }

    private void startScan() {
        if (clash == null || !clash.isConfigured()) {
            statusText.setText("请先连接控制器");
            return;
        }
        latencyText.setText("测速中…（不会自动切换节点）");
        executor.execute(() -> NodeScanner.scan(clash, new NodeScanner.Callback() {
            @Override
            public void onFinished(Map<String, Integer> result) {
                main.post(() -> {
                    latencies.clear();
                    latencies.putAll(result);
                    for (Map.Entry<String, TextView> e : latencyViews.entrySet()) {
                        Integer d = result.get(e.getKey());
                        e.getValue().setText(d == null ? "--" : (d > 0 ? d + "ms" : "×"));
                    }
                    latencyText.setText("测速完成：" + result.size() + " 个节点（仅显示，未切换）");
                });
            }

            @Override
            public void onError(Exception e) {
                main.post(() -> latencyText.setText("测速失败：" + e.getMessage()));
            }
        }));
    }

    private void switchNode(String group, String name) {
        setBusy(true, "切换节点中…");
        executor.execute(() -> {
            try {
                clash.selectProxy(group, name);
                String now = clash.proxyNow(group);
                if (!name.equals(now)) throw new IllegalStateException("确认失败，当前=" + now);
                main.post(() -> {
                    setBusy(false, "已切换到 " + name);
                    Toast.makeText(this, "已切换：" + name, Toast.LENGTH_SHORT).show();
                    connect();
                });
            } catch (Exception e) {
                main.post(() -> setBusy(false, "切换失败：" + e.getMessage()));
            }
        });
    }

    private void applyMode(String mode) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        setBusy(true, "切换模式…");
        executor.execute(() -> {
            try {
                control.set("proxy_mode", mode);
                boolean ok = false;
                for (int i = 0; i < 25; i++) {
                    try {
                        JSONObject s = control.status();
                        if (mode.equals(s.optString("proxy_mode")) && mode.equals(s.optString("core_mode"))) {
                            ok = true;
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                    Thread.sleep(1000);
                }
                final boolean confirmed = ok;
                main.post(() -> {
                    setBusy(false, confirmed ? "模式已确认：" + mode : "模式切换超时");
                    if (confirmed) connect();
                });
            } catch (Exception e) {
                main.post(() -> setBusy(false, "模式切换失败：" + e.getMessage()));
            }
        });
    }

    private void applyControl(String key, String value, String label) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        setBusy(true, label + " 应用中…");
        executor.execute(() -> {
            try {
                control.set(key, value);
                boolean ok = false;
                for (int i = 0; i < 30; i++) {
                    try {
                        JSONObject s = control.status();
                        if (value.equals(s.optString(key))) {
                            ok = true;
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                    Thread.sleep(1000);
                }
                final boolean confirmed = ok;
                main.post(() -> {
                    setBusy(false, confirmed ? label + " 已确认" : label + " 应用超时");
                    if (confirmed) loadControlStatus();
                });
            } catch (Exception e) {
                main.post(() -> setBusy(false, label + " 失败：" + e.getMessage()));
            }
        });
    }

    private void loadControlStatus() {
        if (control == null || !control.isConfigured()) return;
        executor.execute(() -> {
            try {
                JSONObject s = control.status();
                main.post(() -> applyStatusToUi(s));
            } catch (Exception ignored) {
            }
        });
    }

    private void applyStatusToUi(JSONObject s) {
        suppressSettings = true;
        String en = s.optString("en_mode", "");
        String china = s.optString("china_ip_route", "0");
        String dns = s.optString("dns_proxy", "0");
        String sniffer = s.optString("sniffer", "0");
        String stream = s.optString("stream", "0");
        if (!en.isEmpty()) setSpinnerValue(enModeSpinner, R.array.en_mode_values, en);
        if (!china.isEmpty()) setSpinnerValue(chinaSpinner, R.array.china_values, china);
        if (!dns.isEmpty()) setSpinnerValue(dnsSpinner, R.array.dns_values, dns);
        snifferCheck.setChecked("1".equals(sniffer));
        streamCheck.setChecked("1".equals(stream));
        suppressSettings = false;

        String state = s.optString("leak_state", "未配置");
        leakStatus.setText("状态：" + state);
        ipText.setText("IP: " + s.optString("egress_ip", "—") + "  " + s.optString("egress_loc", ""));
        dnsText.setText("DNS: " + s.optString("dns_geo", "—") + "  " + s.optString("dns_ip", ""));
    }

    private void checkLeak() {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        statusText.setText("检测中…");
        executor.execute(() -> {
            try {
                JSONObject j = control.check();
                main.post(() -> {
                    statusText.setText("检测完成");
                    ipText.setText("IP: " + j.optString("ip", "—") + "  " + j.optString("loc", ""));
                    dnsText.setText("DNS: " + j.optString("dns_txt", "—") + "  " + j.optString("dns_google", ""));
                });
            } catch (Exception e) {
                main.post(() -> statusText.setText("检测失败：" + e.getMessage()));
            }
        });
    }

    private void controlAction(String action, String label) {
        if (control == null || !control.isConfigured()) {
            statusText.setText("请先配置 LeakGuard 控制端（8081）");
            return;
        }
        statusText.setText(label);
        executor.execute(() -> {
            try {
                control.action(action);
                main.post(() -> {
                    statusText.setText(label + " 已请求");
                    loadControlStatus();
                });
            } catch (Exception e) {
                main.post(() -> statusText.setText(label + " 失败：" + e.getMessage()));
            }
        });
    }

    private TextView emptyText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#93A1B3"));
        tv.setPadding(dp(8), dp(12), dp(8), dp(12));
        return tv;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(12));
        return d;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
        }
    }

    private static class SimpleItemSelected implements android.widget.AdapterView.OnItemSelectedListener {
        interface OnSelected { void onSelected(int position); }
        private final OnSelected selected;
        SimpleItemSelected(OnSelected selected) { this.selected = selected; }
        @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
            selected.onSelected(position);
        }
        @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
