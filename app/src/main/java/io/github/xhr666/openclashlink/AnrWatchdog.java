package io.github.xhr666.openclashlink;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Writes a main-thread stack only when the looper is genuinely unresponsive while
 * the app stays continuously in the foreground for >5 seconds (prevents false
 * positives when the phone sleeps or backgrounds in MessageQueue.nativePollOnce).
 */
public final class AnrWatchdog {
    private static volatile boolean started = false;
    private static volatile boolean wasForeground = false;

    private AnrWatchdog() {
    }

    public static synchronized void start() {
        if (started) return;
        started = true;
        final Handler main = new Handler(Looper.getMainLooper());
        Thread t = new Thread(() -> {
            long lastAck = SystemClock.uptimeMillis();
            boolean awaiting = false;
            while (true) {
                if (!App.isForeground()) {
                    wasForeground = false;
                    awaiting = false;
                    lastAck = SystemClock.uptimeMillis();
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
                if (!wasForeground) {
                    wasForeground = true;
                    awaiting = false;
                    lastAck = SystemClock.uptimeMillis();
                }

                final AtomicLong ack = new AtomicLong(0L);
                main.post(() -> ack.set(SystemClock.uptimeMillis()));
                awaiting = true;
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    return;
                }
                if (!App.isForeground()) {
                    wasForeground = false;
                    awaiting = false;
                    lastAck = SystemClock.uptimeMillis();
                    continue;
                }
                long now = SystemClock.uptimeMillis();
                long ackTs = ack.get();
                if (ackTs != 0L) {
                    lastAck = ackTs;
                    awaiting = false;
                    continue;
                }
                long blockedMs = now - lastAck;
                if (awaiting && blockedMs > 5000) {
                    Thread mainThread = Looper.getMainLooper().getThread();
                    StackTraceElement[] trace = mainThread.getStackTrace();
                    // Guard against idle main looper wakeup races (background freeze / doze)
                    if (trace != null && trace.length > 0 && isIdleNativePoll(trace[0])) {
                        lastAck = now;
                        continue;
                    }
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("Main thread unresponsive " + blockedMs + " ms");
                    pw.println("Thread: " + mainThread.getName());
                    if (trace != null) {
                        for (StackTraceElement s : trace) pw.println("  at " + s);
                    }
                    AppLog.append(AppLog.ANR, sw.toString());
                    lastAck = now;
                }
            }
        }, "OpenClashLink-AnrWatchdog");
        t.setDaemon(true);
        t.start();
    }

    static boolean isIdleNativePoll(StackTraceElement top) {
        return "android.os.MessageQueue".equals(top.getClassName())
                && "nativePollOnce".equals(top.getMethodName());
    }
}
