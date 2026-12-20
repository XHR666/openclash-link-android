package io.github.xhr666.openclashlink;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class NodeScanner {
    public interface Callback {
        void onFinished(Map<String, Integer> latencies);
        void onError(Exception e);
    }

    private static final String[] GROUP_TYPES = {
            "Selector", "URLTest", "Fallback", "LoadBalance", "Relay"
    };

    private static final String INFO_PATTERN =
            "剩余流量|距离下次|套餐到期|到期|流量|套餐|官网|订阅|重置|Expire|Traffic";

    public static boolean isRealNode(String name) {
        return NodeFilter.isRealNode(name);
    }

    public static Set<String> collectNodes(JSONObject proxiesRoot) {
        Set<String> names = new LinkedHashSet<>();
        JSONObject proxies = proxiesRoot.optJSONObject("proxies");
        if (proxies == null) return names;
        JSONArray keys = proxies.names();
        if (keys == null) return names;
        for (int i = 0; i < keys.length(); i++) {
            JSONObject p = proxies.optJSONObject(keys.optString(i));
            if (p == null) continue;
            String type = p.optString("type", "");
            boolean isGroup = false;
            for (String t : GROUP_TYPES) {
                if (t.equals(type)) {
                    isGroup = true;
                    break;
                }
            }
            if (!isGroup) continue;
            JSONArray all = p.optJSONArray("all");
            if (all == null) continue;
            for (int j = 0; j < all.length(); j++) {
                String name = all.optString(j, "");
                if (isRealNode(name)) names.add(name);
            }
        }
        return names;
    }

    public static void scan(final ClashClient client, final Callback callback) {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            JSONObject proxies = client.proxies();
            Set<String> names = collectNodes(proxies);
            List<String> list = new ArrayList<>(names);
            if (list.size() > 300) list = list.subList(0, 300);
            final Map<String, Integer> results = new ConcurrentHashMap<>();
            final AtomicInteger remaining = new AtomicInteger(list.size());
            final java.util.concurrent.atomic.AtomicBoolean completed = new java.util.concurrent.atomic.AtomicBoolean(false);
            final List<String> finalList = list;
            if (finalList.isEmpty()) {
                callback.onFinished(results);
                return;
            }
            for (final String name : finalList) {
                pool.submit(() -> {
                    int delay = -1;
                    try {
                        delay = client.delay(name);
                    } catch (Exception ignored) {
                    }
                    results.put(name, delay);
                    if (remaining.decrementAndGet() == 0 && completed.compareAndSet(false, true)) {
                        callback.onFinished(results);
                    }
                });
            }
            pool.shutdown();
            if (!pool.awaitTermination(90, TimeUnit.SECONDS)) {
                pool.shutdownNow();
                if (completed.compareAndSet(false, true)) {
                    callback.onFinished(results);
                }
            }
        } catch (Exception e) {
            callback.onError(e);
            pool.shutdownNow();
        }
    }
}
