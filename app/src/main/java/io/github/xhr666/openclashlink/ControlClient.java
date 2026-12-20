package io.github.xhr666.openclashlink;

import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class ControlClient {
    private final String baseUrl;
    private final String token;

    public ControlClient(String baseUrl, String token) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        this.baseUrl = base;
        this.token = token == null ? "" : token.trim();
    }

    public boolean isConfigured() {
        return !baseUrl.isEmpty() && !token.isEmpty();
    }

    public static String deriveFromController(String controllerUrl) {
        try {
            URL url = new URL(controllerUrl);
            return url.getProtocol() + "://" + url.getHost() + ":8081/cgi-bin/oc";
        } catch (Exception e) {
            return "";
        }
    }

    private JSONObject get(String action) throws Exception {
        return get(action, null, null);
    }

    private JSONObject get(String action, String key, String value) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        StringBuilder url = new StringBuilder(baseUrl)
                .append("?action=").append(URLEncoder.encode(action, "UTF-8"));
        if (key != null) url.append("&key=").append(URLEncoder.encode(key, "UTF-8"));
        if (value != null) url.append("&value=").append(URLEncoder.encode(value, "UTF-8"));
        return request(url.toString(), action);
    }

    private JSONObject request(String url, String action) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            int code = conn.getResponseCode();
            InputStream input = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (input != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line).append('\n');
                }
            }
            AppLog.log("control", action + " -> " + code);
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + ": " + sb);
            return parse(action, sb.toString());
        } finally {
            conn.disconnect();
        }
    }

    private static JSONObject parse(String action, String body) throws Exception {
        JSONObject obj = new JSONObject(body);
        if (!obj.optBoolean("ok", false)) {
            String error = obj.optString("error", "控制端返回错误");
            String log = "";
            String b64 = obj.optString("log_b64", "");
            if (!b64.isEmpty()) {
                try {
                    log = new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
            throw new IllegalStateException(log.isEmpty() ? error : error + "\n" + log);
        }
        return obj;
    }

    private JSONObject post(String action, String body, int readTimeoutMs) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        if (body == null) body = "";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 262144) throw new IllegalArgumentException("YAML 太大（上限 256 KB）");
        String url = baseUrl + "?action=" + URLEncoder.encode(action, "UTF-8");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(readTimeoutMs);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("Content-Type", "text/yaml; charset=utf-8");
        conn.setFixedLengthStreamingMode(bytes.length);
        try (java.io.OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        int code = conn.getResponseCode();
        InputStream input = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (input != null) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            }
        }
        AppLog.log("control", action + " -> " + code);
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + ": " + sb);
        return parse(action, sb.toString());
    }

    /** Read the current user VPS provider YAML plus VPS-Select API state. */
    public JSONObject vpsGet() throws Exception {
        return get("vps_get");
    }

    /** Read VPS-Select API state without the YAML body. */
    public JSONObject vpsStatus() throws Exception {
        return get("vps_status");
    }

    /** Validate YAML with Mihomo; does not modify the router. */
    public JSONObject vpsValidate(String yaml) throws Exception {
        return post("vps_validate", yaml, 45000);
    }

    /** Save provider YAML, restart OpenClash, verify API; backend rolls back on failure. */
    public JSONObject vpsSave(String yaml) throws Exception {
        return post("vps_save", yaml, 110000);
    }

    /** Restore the previous provider backup and restart OpenClash. */
    public JSONObject vpsRollback() throws Exception {
        return post("vps_rollback", "", 110000);
    }

    public JSONObject lgGet() throws Exception {
        return get("lg_get");
    }

    public JSONObject lgSet(String allowIps, String blockIps) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        StringBuilder url = new StringBuilder(baseUrl)
                .append("?action=lg_set")
                .append("&allow_ips=").append(URLEncoder.encode(allowIps, "UTF-8"))
                .append("&block_ips=").append(URLEncoder.encode(blockIps, "UTF-8"));
        return request(url.toString(), "lg_set");
    }

    public JSONObject aclGet() throws Exception {
        return get("acl_get");
    }

    public JSONObject aclSet(String mode, String blackIps, String blackMacs,
                             String whiteIps, String whiteMacs) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        StringBuilder url = new StringBuilder(baseUrl)
                .append("?action=acl_set")
                .append("&mode=").append(URLEncoder.encode(mode, "UTF-8"))
                .append("&black_ips=").append(URLEncoder.encode(blackIps, "UTF-8"))
                .append("&black_macs=").append(URLEncoder.encode(blackMacs, "UTF-8"))
                .append("&white_ips=").append(URLEncoder.encode(whiteIps, "UTF-8"))
                .append("&white_macs=").append(URLEncoder.encode(whiteMacs, "UTF-8"));
        return request(url.toString(), "acl_set");
    }

    public JSONObject useConfig(String name) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        String url = baseUrl + "?action=config_use&name=" + URLEncoder.encode(name, "UTF-8");
        return request(url, "config_use");
    }

    public JSONObject configList() throws Exception {
        return get("config_list");
    }

    public JSONObject status() throws Exception {
        return get("status");
    }

    public JSONObject check() throws Exception {
        return get("check");
    }

    public JSONObject set(String key, String value) throws Exception {
        return get("set", key, value);
    }

    public JSONObject runMode(String mode) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        String url = baseUrl + "?action=run_mode&value=" + URLEncoder.encode(mode, "UTF-8");
        return request(url, "run_mode");
    }

    public JSONObject action(String action) throws Exception {
        return get(action);
    }

    public JSONObject saveConfig(String name, String yaml) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        if (yaml == null || yaml.length() < 16) throw new IllegalArgumentException("配置内容为空");
        String url = baseUrl + "?action=config_save&name=" + URLEncoder.encode(name, "UTF-8");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(45000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("Content-Type", "text/yaml; charset=utf-8");
        byte[] body = yaml.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(body.length);
        try (java.io.OutputStream os = conn.getOutputStream()) {
            os.write(body);
        }
        int code = conn.getResponseCode();
        InputStream input = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (input != null) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            }
        }
        AppLog.log("control", "config_save " + name + " -> " + code);
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + ": " + sb);
        JSONObject obj = new JSONObject(sb.toString());
        if (!obj.optBoolean("ok", false)) throw new IllegalStateException(obj.optString("error", "保存失败"));
        return obj;
    }
}
