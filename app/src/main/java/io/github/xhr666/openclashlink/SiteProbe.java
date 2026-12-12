package io.github.xhr666.openclashlink;

import java.net.HttpURLConnection;
import java.net.URLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class SiteProbe {
    public static final class Result {
        public final String name;
        public final String url;
        public final int code;
        public final long ms;
        public final String error;

        Result(String name, String url, int code, long ms, String error) {
            this.name = name;
            this.url = url;
            this.code = code;
            this.ms = ms;
            this.error = error;
        }
    }

    private static final String[][] SITES = {
            {"GitHub", "https://github.com/"},
            {"Google", "https://www.gstatic.com/generate_204"},
            {"YouTube", "https://www.youtube.com/"},
            {"HuggingFace", "https://huggingface.co/"}
    };

    private SiteProbe() {
    }

    public static List<Result> run(ExecutorService executor) {
        List<Future<Result>> futures = new ArrayList<>();
        for (String[] site : SITES) {
            futures.add(executor.submit((Callable<Result>) () -> probe(site[0], site[1])));
        }
        List<Result> results = new ArrayList<>();
        long deadline = System.currentTimeMillis() + 8000;
        for (int i = 0; i < futures.size(); i++) {
            try {
                long remain = deadline - System.currentTimeMillis();
                if (remain <= 0) throw new java.util.concurrent.TimeoutException();
                results.add(futures.get(i).get(remain, TimeUnit.MILLISECONDS));
            } catch (Exception e) {
                futures.get(i).cancel(true);
                String reason = e instanceof java.util.concurrent.TimeoutException ? "超时"
                        : (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                results.add(new Result(SITES[i][0], SITES[i][1], -1, 0, reason));
            }
        }
        return results;
    }

    private static Result probe(String name, String u) {
        long start = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(u);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestMethod("HEAD");
            conn.setRequestProperty("User-Agent", "OpenClash-Link/1.4");
            int code = conn.getResponseCode();
            return new Result(name, u, code, System.currentTimeMillis() - start, null);
        } catch (Exception e) {
            return new Result(name, u, -1, System.currentTimeMillis() - start,
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
