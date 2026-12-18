package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Base64;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native UI for user-supplied VPS nodes: protocol form or YAML import/edit.
 * Saves only to the router's VPS provider/VPS-Select; never embeds credentials.
 */
public class VpsConfigActivity extends Activity {
    private static final int REQ_IMPORT = 41;
    private static final int MAX_YAML = 262144;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private ControlClient control;
    private Profile profile;
    private boolean busy;

    private Spinner protocol;
    private RadioGroup modeGroup;
    private RadioButton modeForm;
    private RadioButton modeYaml;
    private View formPanel;
    private View yamlPanel;
    private View wgBox;
    private View awgBox;
    private View hy2Box;
    private View vlessBox;
    private View trojanBox;
    private TextView status;
    private TextView logView;
    private EditText yamlInput;
    private FeedbackBar feedbackBar;

    private final int[] actionIds = {
            R.id.vpsLoad, R.id.vpsValidate, R.id.vpsSave, R.id.vpsRollback,
            R.id.vpsRefresh, R.id.vpsImport, R.id.vpsBack
    };

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(ThemeManager.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_vps_config);
        Ui.applyInsets(this, findViewById(R.id.vpsRoot));
        ThemeManager.applyViewTheme(this, findViewById(R.id.vpsRoot));
        profile = ProfileStore.getActive(this);
        control = profile == null ? null : new ControlClient(profile.controlUrl, profile.controlToken);

        status = findViewById(R.id.vpsStatus);
        logView = findViewById(R.id.vpsLog);
        feedbackBar = findViewById(R.id.feedbackBar);
        protocol = findViewById(R.id.vpsProtocol);
        modeGroup = findViewById(R.id.vpsModeGroup);
        modeForm = findViewById(R.id.vpsModeForm);
        modeYaml = findViewById(R.id.vpsModeYaml);
        formPanel = findViewById(R.id.vpsFormPanel);
        yamlPanel = findViewById(R.id.vpsYamlPanel);
        yamlInput = findViewById(R.id.vpsYaml);
        wgBox = findViewById(R.id.vpsWgBox);
        awgBox = findViewById(R.id.vpsAwgBox);
        hy2Box = findViewById(R.id.vpsHy2Box);
        vlessBox = findViewById(R.id.vpsVlessBox);
        trojanBox = findViewById(R.id.vpsTrojanBox);

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, VpsYaml.PROTOCOLS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        protocol.setAdapter(adapter);
        protocol.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                applyProtocol(position);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            boolean yaml = checkedId == R.id.vpsModeYaml;
            formPanel.setVisibility(yaml ? View.GONE : View.VISIBLE);
            yamlPanel.setVisibility(yaml ? View.VISIBLE : View.GONE);
        });

        findViewById(R.id.vpsBack).setOnClickListener(v -> finish());
        findViewById(R.id.vpsLoad).setOnClickListener(v -> loadConfig());
        findViewById(R.id.vpsValidate).setOnClickListener(v -> validateConfig());
        findViewById(R.id.vpsSave).setOnClickListener(v -> confirmSave());
        findViewById(R.id.vpsRollback).setOnClickListener(v -> confirmRollback());
        findViewById(R.id.vpsRefresh).setOnClickListener(v -> refreshStatus());
        findViewById(R.id.vpsImport).setOnClickListener(v -> importFile());

        findViewById(R.id.vpsVlessFlow).setTag("xtls-rprx-vision");
        ((EditText) findViewById(R.id.vpsVlessFlow)).setText("xtls-rprx-vision");
        ((EditText) findViewById(R.id.vpsVlessFingerprint)).setText("chrome");

        applyProtocol(0);
        if (control == null || !control.isConfigured()) {
            appendLog("控制端未配置；请先在设置中配置路由器");
            status.setText("控制端未配置");
            setBusy(false);
        } else {
            loadConfig();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void applyProtocol(int index) {
        String p = VpsYaml.PROTOCOLS[index];
        boolean wg = VpsYaml.AMNEZIAWG.equals(p) || VpsYaml.WIREGUARD.equals(p);
        boolean awg = VpsYaml.AMNEZIAWG.equals(p);
        wgBox.setVisibility(wg ? View.VISIBLE : View.GONE);
        awgBox.setVisibility(awg ? View.VISIBLE : View.GONE);
        hy2Box.setVisibility(VpsYaml.HYSTERIA2.equals(p) ? View.VISIBLE : View.GONE);
        vlessBox.setVisibility(VpsYaml.VLESS_REALITY.equals(p) ? View.VISIBLE : View.GONE);
        trojanBox.setVisibility(VpsYaml.TROJAN.equals(p) ? View.VISIBLE : View.GONE);
    }

    private String text(int id) {
        return ((EditText) findViewById(id)).getText().toString().trim();
    }

    private String checked(int id) {
        return ((CheckBox) findViewById(id)).isChecked() ? "true" : "false";
    }

    private String buildFormYaml() {
        int idx = protocol.getSelectedItemPosition();
        if (idx < 0 || idx >= VpsYaml.PROTOCOLS.length) throw new IllegalArgumentException("请选择协议");
        String p = VpsYaml.PROTOCOLS[idx];
        Map<String, String> f = new HashMap<>();
        f.put("name", text(R.id.vpsName));
        f.put("server", text(R.id.vpsServer));
        f.put("port", text(R.id.vpsPort));
        if (VpsYaml.AMNEZIAWG.equals(p) || VpsYaml.WIREGUARD.equals(p)) {
            f.put("ip", text(R.id.vpsIp));
            f.put("private_key", text(R.id.vpsPrivateKey));
            f.put("public_key", text(R.id.vpsPublicKey));
            f.put("pre_shared_key", text(R.id.vpsPresharedKey));
            f.put("mtu", text(R.id.vpsMtu));
            if (VpsYaml.AMNEZIAWG.equals(p)) {
                f.put("jc", text(R.id.vpsJc));
                f.put("jmin", text(R.id.vpsJmin));
                f.put("jmax", text(R.id.vpsJmax));
                f.put("s1", text(R.id.vpsS1));
                f.put("s2", text(R.id.vpsS2));
                f.put("s3", text(R.id.vpsS3));
                f.put("s4", text(R.id.vpsS4));
                f.put("h1", text(R.id.vpsH1));
                f.put("h2", text(R.id.vpsH2));
                f.put("h3", text(R.id.vpsH3));
                f.put("h4", text(R.id.vpsH4));
                f.put("i1", text(R.id.vpsI1));
            }
        } else if (VpsYaml.HYSTERIA2.equals(p)) {
            f.put("password", text(R.id.vpsHy2Password));
            f.put("sni", text(R.id.vpsHy2Sni));
            f.put("skip_cert_verify", checked(R.id.vpsHy2Skip));
            f.put("udp", checked(R.id.vpsHy2Udp));
        } else if (VpsYaml.VLESS_REALITY.equals(p)) {
            f.put("uuid", text(R.id.vpsVlessUuid));
            f.put("flow", text(R.id.vpsVlessFlow));
            f.put("servername", text(R.id.vpsVlessServername));
            f.put("reality_public_key", text(R.id.vpsVlessPublicKey));
            f.put("short_id", text(R.id.vpsVlessShortId));
            f.put("fingerprint", text(R.id.vpsVlessFingerprint));
        } else if (VpsYaml.TROJAN.equals(p)) {
            f.put("password", text(R.id.vpsTrojanPassword));
            f.put("sni", text(R.id.vpsTrojanSni));
            f.put("skip_cert_verify", checked(R.id.vpsTrojanSkip));
            f.put("udp", checked(R.id.vpsTrojanUdp));
        }
        return VpsYaml.build(p, f);
    }

    private String currentYaml() {
        if (modeYaml.isChecked()) {
            String y = yamlInput.getText().toString();
            if (y.trim().isEmpty()) throw new IllegalArgumentException("YAML 为空");
            if (y.getBytes(StandardCharsets.UTF_8).length > MAX_YAML) throw new IllegalArgumentException("YAML 超过 256 KB");
            return y;
        }
        return buildFormYaml();
    }

    private void loadConfig() {
        if (busy || control == null) return;
        startBusy("正在读取 VPS 配置…");
        appendLog("读取当前 VPS provider 与 VPS-Select 状态…");
        executor.execute(() -> {
            try {
                JSONObject o = control.vpsGet();
                String yaml = decode(o.optString("yaml_b64", ""));
                runOnUiThread(() -> {
                    if (yaml != null && !yaml.isEmpty()) yamlInput.setText(yaml);
                    showState(o);
                    appendLog("已读取当前 VPS 配置与状态");
                    setBusy(false);
                    feedbackBar.showSuccess("已读取 VPS 配置");
                });
            } catch (Exception e) {
                failOnUi("读取失败", e, false);
            }
        });
    }

    private void refreshStatus() {
        refreshStatus(true);
    }

    private void refreshStatus(boolean announce) {
        if (busy || control == null) return;
        if (announce) startBusy("正在刷新 VPS 状态…");
        else setBusy(true);
        executor.execute(() -> {
            try {
                JSONObject o = control.vpsStatus();
                runOnUiThread(() -> {
                    showState(o);
                    appendLog("状态已刷新");
                    setBusy(false);
                    if (announce) feedbackBar.showSuccess("VPS 状态已刷新");
                });
            } catch (Exception e) {
                if (announce) failOnUi("刷新状态失败", e, false);
                else runOnUiThread(() -> {
                    String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                    appendLog("刷新状态失败: " + msg);
                    setBusy(false);
                });
            }
        });
    }

    private void validateConfig() {
        if (busy || control == null) return;
        final String yaml;
        try {
            yaml = currentYaml();
        } catch (Exception e) {
            appendLog("校验前检查失败: " + e.getMessage());
            toast(e.getMessage());
            feedbackBar.showFailure("校验前检查失败：" + e.getMessage());
            return;
        }
        startBusy("正在校验 YAML（不会修改路由器）…");
        appendLog("校验 YAML（不会修改路由器）…");
        executor.execute(() -> {
            try {
                JSONObject o = control.vpsValidate(yaml);
                runOnUiThread(() -> {
                    appendBackendLog(o);
                    appendLog("Mihomo 校验通过（尚未保存）");
                    toast("校验通过（尚未保存）");
                    setBusy(false);
                    feedbackBar.showSuccess("Mihomo 校验通过（尚未保存）");
                });
            } catch (Exception e) {
                failOnUi("校验失败", e, false);
            }
        });
    }

    private void confirmSave() {
        if (busy || control == null) return;
        final String yaml;
        try {
            yaml = currentYaml();
        } catch (Exception e) {
            appendLog("保存前检查失败: " + e.getMessage());
            toast(e.getMessage());
            feedbackBar.showFailure("保存前检查失败：" + e.getMessage());
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("保存 VPS 节点")
                .setMessage("将替换 VPS-Select 的全部节点，并重启 OpenClash。\n\n保存前会备份；Mihomo 校验失败不会改动；重启/API 校验失败会自动回滚。\n\n继续？")
                .setNegativeButton("取消", null)
                .setPositiveButton("保存并重启", (d, w) -> saveConfig(yaml))
                .show();
    }

    private void saveConfig(String yaml) {
        startBusy("正在保存 VPS 配置（备份 → 校验 → 重启 → 核对）…");
        appendLog("保存 YAML → 备份 → 校验 → 重启 → 核对 VPS-Select…");
        executor.execute(() -> {
            try {
                JSONObject o = control.vpsSave(yaml);
                runOnUiThread(() -> {
                    showState(o);
                    appendBackendLog(o);
                    appendLog("保存成功：VPS-Select 已由路由器 API 核对");
                    toast("已保存，VPS-Select 已生效");
                    setBusy(false);
                    feedbackBar.showSuccess("VPS 配置已保存，VPS-Select 已生效");
                });
            } catch (Exception e) {
                failOnUi("保存失败", e, true);
            }
        });
    }

    private void confirmRollback() {
        if (busy || control == null) return;
        new AlertDialog.Builder(this)
                .setTitle("回滚 VPS 配置")
                .setMessage("恢复上一个 provider 备份并重启 OpenClash。\n\n继续？")
                .setNegativeButton("取消", null)
                .setPositiveButton("回滚", (d, w) -> rollback())
                .show();
    }

    private void rollback() {
        startBusy("正在回滚到上一个 VPS 备份…");
        appendLog("回滚到上一个 VPS provider 备份…");
        executor.execute(() -> {
            try {
                JSONObject o = control.vpsRollback();
                runOnUiThread(() -> {
                    showState(o);
                    appendBackendLog(o);
                    appendLog("回滚成功，VPS-Select 已由 API 核对");
                    toast("已回滚");
                    setBusy(false);
                    feedbackBar.showSuccess("已回滚到上一个 VPS 备份");
                });
            } catch (Exception e) {
                failOnUi("回滚失败", e, true);
            }
        });
    }

    private void importFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/*");
        startActivityForResult(intent, REQ_IMPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalArgumentException("无法打开文件");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_YAML) throw new IllegalArgumentException("文件超过 256 KB");
            }
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            if (text.trim().isEmpty()) throw new IllegalArgumentException("文件为空");
            yamlInput.setText(text);
            modeYaml.setChecked(true);
            appendLog("已导入 YAML 文件（尚未保存）：" + uri.getLastPathSegment());
            toast("已导入，请校验后再保存");
            feedbackBar.showSuccess("已导入 YAML，请校验后再保存");
        } catch (Exception e) {
            appendLog("导入失败: " + e.getMessage());
            toast("导入失败: " + e.getMessage());
            feedbackBar.showFailure("导入失败：" + e.getMessage());
        }
    }

    private void showState(JSONObject o) {
        JSONArray all = o.optJSONArray("all");
        List<String> names = new ArrayList<>();
        if (all != null) {
            for (int i = 0; i < all.length(); i++) names.add(all.optString(i));
        }
        String now = decode(o.optString("now_b64", ""));
        boolean placeholder = o.optBoolean("placeholder", false);
        StringBuilder sb = new StringBuilder();
        sb.append("VPS-Select 当前: ").append(now.isEmpty() ? "—" : now);
        sb.append("\n节点 (").append(names.size()).append("): ");
        sb.append(names.isEmpty() ? "—" : TextUtils.join(", ", names));
        if (placeholder) sb.append("\n当前为占位节点，尚无用户 VPS");
        status.setText(sb.toString());
    }

    private void appendBackendLog(JSONObject o) {
        String log = decode(o.optString("log_b64", ""));
        if (log != null && !log.trim().isEmpty()) {
            String trimmed = log.trim();
            if (trimmed.length() > 4000) trimmed = trimmed.substring(trimmed.length() - 4000);
            appendLog("路由器日志:\n" + trimmed);
        }
    }

    private void failOnUi(String label, Exception e, boolean refreshAfter) {
        runOnUiThread(() -> {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            appendLog(label + ": " + msg);
            status.setText(label + "：" + (msg.length() > 200 ? msg.substring(0, 200) : msg));
            toast(label + "，详见日志");
            feedbackBar.showFailure(label + "：" + (msg.length() > 160 ? msg.substring(0, 160) : msg));
            setBusy(false);
            if (refreshAfter && control != null) refreshStatus(false);
        });
    }

    private void setBusy(boolean value) {
        busy = value;
        for (int id : actionIds) {
            View v = findViewById(id);
            if (v != null) {
                v.setEnabled(!value);
                v.setAlpha(value ? 0.5f : 1f);
            }
        }
        modeGroup.setEnabled(!value);
        protocol.setEnabled(!value);
        if (value) status.setText("处理中，请稍候…");
    }

    private void startBusy(String runningMessage) {
        setBusy(true);
        feedbackBar.showRunning(runningMessage);
    }

    private void appendLog(String message) {
        if (message == null || message.isEmpty()) return;
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        logView.append("[" + ts + "] " + message + "\n");
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static String decode(String b64) {
        if (b64 == null || b64.isEmpty()) return "";
        try {
            return new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    @SuppressWarnings("unused")
    private static String shortError(Exception e) {
        String m = e.getMessage();
        return m == null ? e.toString() : m;
    }
}
