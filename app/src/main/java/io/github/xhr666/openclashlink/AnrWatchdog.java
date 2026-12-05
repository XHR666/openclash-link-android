package io.github.xhr666.openclashlink;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;

/** Writes a main-thread stack when the looper is unresponsive for 5 seconds. */
public final class AnrWatchdog {
    private static volatile boolean started = false;

    private AnrWatchdog() {
    }

    public static synchronized void start() {
        if (started) return;
        started = true;
        final Handler main = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            long lastAck = SystemClock.uptimeMillis();
            while (true) {
                final long[] ack = new long[1];
                main.post(() -> ack[0] = SystemClock.uptimeMillis());
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                if (ack[0] != 0) lastAck = ack[0];
                if (now - lastAck > 5000) {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("Main thread unresponsive " + (now - lastAck) + " ms");
                    Thread mainThread = Looper.getMainLooper().getThread();
                    for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                        if (e.getKey() == mainThread) {
                            pw.println("Thread: " + e.getKey().getName());
                            for (StackTraceElement s : e.getValue()) pw.println("  at " + s);
                        }
                    }
                    AppLog.append(AppLog.ANR, sw.toString());
                    lastAck = now;
                }
            }
        }, "OpenClashLink-AnrWatchdog");
        t.setDaemon(true);
        t.start();
    }
}
