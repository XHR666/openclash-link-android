package io.github.xhr666.openclashlink;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class AppLog {
    public static final String ANR = "anr";
    public static final String RUNTIME = "runtime";
    public static final String CRASH = "crash";
    private static final long MAX_BYTES = 256 * 1024;
    private static File dir;

    private AppLog() {
    }

    public static synchronized void init(Context context) {
        if (dir == null) dir = context.getFilesDir();
    }

    private static File file(String type) {
        String name = ANR.equals(type) ? "anr.log"
                : CRASH.equals(type) ? "crash.log" : "runtime.log";
        return new File(dir, name);
    }

    public static synchronized void log(String tag, String message) {
        if (dir == null) return;
        File f = file(RUNTIME);
        try {
            if (f.exists() && f.length() > MAX_BYTES) {
                File old = new File(dir, "runtime.log.1");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            try (FileWriter fw = new FileWriter(f, true); PrintWriter pw = new PrintWriter(fw)) {
                pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                        + "  " + tag + "  " + message);
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized void append(String type, String text) {
        if (dir == null) return;
        try (FileWriter fw = new FileWriter(file(type), true); PrintWriter pw = new PrintWriter(fw)) {
            pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            pw.println(text);
            pw.println("-----");
        } catch (Exception ignored) {
        }
    }

    public static synchronized String read(String type) {
        if (dir == null) return "日志尚未初始化";
        File f = file(type);
        if (!f.exists() || f.length() == 0) return "暂无日志";
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            String s = sb.toString();
            if (ANR.equals(type) || CRASH.equals(type)) {
                String sorted = sortBlocksNewestFirst(s);
                return sorted.length() > 20000 ? sorted.substring(0, 20000) : sorted;
            }
            return s.length() > 20000 ? s.substring(s.length() - 20000) : s;
        } catch (Exception e) {
            return "读取失败：" + e.getMessage();
        }
    }

    /**
     * Sorts "-----"-delimited log blocks newest-first by leading "yyyy-MM-dd HH:mm:ss" timestamp.
     * Ties keep later entries ahead of earlier entries.
     */
    public static String sortBlocksNewestFirst(String raw) {
        if (raw == null || raw.trim().isEmpty()) return raw == null ? "" : raw;
        String[] parts = raw.split("(?m)^-----\\s*$");
        java.util.List<IndexedBlock> blocks = new java.util.ArrayList<>();
        for (int i = 0; i < parts.length; i++) {
            String trimmed = parts[i].trim();
            if (trimmed.isEmpty()) continue;
            int nl = trimmed.indexOf('\n');
            String header = (nl >= 0 ? trimmed.substring(0, nl) : trimmed).trim();
            blocks.add(new IndexedBlock(header, trimmed, i));
        }
        if (blocks.isEmpty()) return "";
        blocks.sort((a, b) -> {
            boolean aTs = a.header.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}.*");
            boolean bTs = b.header.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}.*");
            if (aTs && bTs) {
                int cmp = b.header.compareTo(a.header);
                if (cmp != 0) return cmp;
            }
            return Integer.compare(b.index, a.index);
        });
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            if (i > 0) out.append("\n\n-----\n\n");
            out.append(blocks.get(i).body);
        }
        out.append("\n-----");
        return out.toString();
    }

    private static final class IndexedBlock {
        final String header;
        final String body;
        final int index;

        IndexedBlock(String header, String body, int index) {
            this.header = header;
            this.body = body;
            this.index = index;
        }
    }

    public static synchronized long size(String type) {
        return dir == null ? 0 : file(type).length();
    }

    public static synchronized void clearAll() {
        if (dir == null) return;
        for (String f : new String[]{"anr.log", "runtime.log", "runtime.log.1", "crash.log"}) {
            try { new File(dir, f).delete(); } catch (Exception ignored) {}
        }
    }

    public static String title(String type) {
        if (ANR.equals(type)) return "ANR 日志";
        if (CRASH.equals(type)) return "崩溃日志";
        return "请求与运行日志";
    }

    public static String fileName(String type) {
        if (ANR.equals(type)) return "openclash-link-anr.log";
        if (CRASH.equals(type)) return "openclash-link-crash.log";
        return "openclash-link-runtime.log";
    }
}
