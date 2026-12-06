package io.github.xhr666.openclashlink;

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
                .append("?t=").append(URLEncoder.encode(token, "UTF-8"))
                .append("&action=").append(URLEncoder.encode(action, "UTF-8"));
        if (key != null) url.append("&key=").append(URLEncoder.encode(key, "UTF-8"));
        if (value != null) url.append("&value=").append(URLEncoder.encode(value, "UTF-8"));
        return request(url.toString(), action);
    }

    private JSONObject request(String url, String action) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Accept", "application/json");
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
        JSONObject obj = new JSONObject(sb.toString());
        if (!obj.optBoolean("ok", false)) {
            throw new IllegalStateException(obj.optString("error", "控制端返回错误"));
        }
        return obj;
    }

    public JSONObject lgGet() throws Exception {
        return get("lg_get");
    }

    public JSONObject lgSet(String allowIps, String blockIps) throws Exception {
        StringBuilder url = new StringBuilder(baseUrl)
                .append("?t=").append(URLEncoder.encode(token, "UTF-8"))
                .append("&action=lg_set")
                .append("&allow_ips=").append(URLEncoder.encode(allowIps, "UTF-8"))
                .append("&block_ips=").append(URLEncoder.encode(blockIps, "UTF-8"));
        return request(url.toString(), "lg_set");
    }

    public JSONObject aclGet() throws Exception {
        return get("acl_get");
    }

    public JSONObject aclSet(String mode, String blackIps, String blackMacs,
                             String whiteIps, String whiteMacs) throws Exception {
        StringBuilder url = new StringBuilder(baseUrl)
                .append("?t=").append(URLEncoder.encode(token, "UTF-8"))
                .append("&action=acl_set")
                .append("&mode=").append(URLEncoder.encode(mode, "UTF-8"))
                .append("&black_ips=").append(URLEncoder.encode(blackIps, "UTF-8"))
                .append("&black_macs=").append(URLEncoder.encode(blackMacs, "UTF-8"))
                .append("&white_ips=").append(URLEncoder.encode(whiteIps, "UTF-8"))
                .append("&white_macs=").append(URLEncoder.encode(whiteMacs, "UTF-8"));
        return request(url.toString(), "acl_set");
    }

    public JSONObject useConfig(String name) throws Exception {
        return get("config_use", "name", name);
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
        return get("run_mode", "value", mode);
    }

    public JSONObject action(String action) throws Exception {
        return get(action);
    }

    public JSONObject saveConfig(String name, String yaml) throws Exception {
        if (!isConfigured()) throw new IllegalStateException("LeakGuard 控制端未配置");
        if (yaml == null || yaml.length() < 16) throw new IllegalArgumentException("配置内容为空");
        String url = baseUrl + "?t=" + URLEncoder.encode(token, "UTF-8")
                + "&action=config_save&name=" + URLEncoder.encode(name, "UTF-8");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(45000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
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
