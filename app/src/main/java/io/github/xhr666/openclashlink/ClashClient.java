package io.github.xhr666.openclashlink;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class ClashClient {
    private final String baseUrl;
    private final String secret;

    public ClashClient(String baseUrl, String secret) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        this.baseUrl = base;
        this.secret = secret == null ? "" : secret.trim();
    }

    public boolean isConfigured() {
        return !baseUrl.isEmpty();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return value;
        }
    }

    private String request(String method, String path, String body) throws Exception {
        try {
            return requestOnce(method, path, body);
        } catch (java.io.IOException first) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {
            }
            return requestOnce(method, path, body);
        }
    }

    private String requestOnce(String method, String path, String body) throws Exception {
        if (baseUrl.isEmpty()) throw new IllegalStateException("控制器地址未配置");
        HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl + path).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/json");
        if (!secret.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + secret);
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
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
        AppLog.log("clash", method + " " + path + " -> " + code);
        if (code == 401) throw new IllegalStateException("API 密钥错误");
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + ": " + sb);
        return sb.toString();
    }

    public JSONObject configs() throws Exception {
        return new JSONObject(request("GET", "/configs", null));
    }

    public JSONObject proxies() throws Exception {
        return new JSONObject(request("GET", "/proxies", null));
    }

    public JSONObject connections() throws Exception {
        return new JSONObject(request("GET", "/connections", null));
    }

    public void selectProxy(String group, String name) throws Exception {
        JSONObject body = new JSONObject();
        body.put("name", name);
        request("PUT", "/proxies/" + encode(group), body.toString());
    }

    public String proxyNow(String group) throws Exception {
        JSONObject obj = new JSONObject(request("GET", "/proxies/" + encode(group), null));
        return obj.optString("now", "");
    }

    public int delay(String name) throws Exception {
        String path = "/proxies/" + encode(name) + "/delay?timeout=3000&url="
                + encode("http://www.gstatic.com/generate_204");
        JSONObject obj = new JSONObject(request("GET", path, null));
        return obj.optInt("delay", -1);
    }
}
