package io.github.xhr666.openclashlink;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public final class SubscriptionFetcher {
    public static final class Data {
        public String body;
        public String userinfo;
        public String website;
        public String filename;
        public String contentType;
        public int status;
    }

    private SubscriptionFetcher() {
    }

    public static Data fetch(String rawUrl) throws Exception {
        String urlText = rawUrl == null ? "" : rawUrl.trim();
        if (!urlText.startsWith("http://") && !urlText.startsWith("https://")) {
            throw new IllegalArgumentException("订阅地址必须是 http/https");
        }
        URL url = new URL(urlText);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(25000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "clash-verge/v2.4.5");
        conn.setRequestProperty("Accept", "*/*");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
        Map<String, List<String>> headers = conn.getHeaderFields();
        Data d = new Data();
        d.status = code;
        d.userinfo = header(headers, "subscription-userinfo");
        d.website = header(headers, "profile-web-page-url");
        d.filename = header(headers, "content-disposition");
        d.contentType = header(headers, "content-type");
        InputStream in = conn.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > 2 * 1024 * 1024) throw new IllegalStateException("订阅文件超过 2MB");
            out.write(buf, 0, n);
        }
        d.body = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (d.body.length() < 32) throw new IllegalStateException("订阅内容为空");
        String lower = d.body.toLowerCase();
        if (lower.contains("<html") || lower.contains("<!doctype")) {
            throw new IllegalStateException("服务器返回 HTML，不是 Clash 配置");
        }
        if (!d.body.contains("proxies:") && !d.body.contains("\"proxies\"")) {
            throw new IllegalStateException("订阅内容缺少 proxies 字段");
        }
        return d;
    }

    private static String header(Map<String, List<String>> headers, String key) {
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)
                    && e.getValue() != null && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return "";
    }

    public static String value(String userinfo, String key) {
        if (userinfo == null) return "";
        for (String part : userinfo.split(";")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2 && kv[0].trim().equalsIgnoreCase(key)) return kv[1].trim();
        }
        return "";
    }
}
