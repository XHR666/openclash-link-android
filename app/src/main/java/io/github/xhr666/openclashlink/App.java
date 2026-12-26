package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class App extends Application {
    private static final String TAG = "OpenClashLink";
    private static volatile int resumed = 0;

    public static boolean isForeground() {
        return resumed > 0;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ThemeManager.apply(this);
        AppLog.init(this);
        AnrWatchdog.start();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) {
                if (!(a instanceof MainActivity)) {
                    a.getWindow().getDecorView().post(() -> ThemeManager.applySystemBars(a));
                }
            }
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) { resumed++; }
            @Override public void onActivityPaused(Activity a) { if (resumed > 0) resumed--; }
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                StringWriter sw = new StringWriter();
                throwable.printStackTrace(new PrintWriter(sw));
                AppLog.append(AppLog.CRASH, sw.toString());
            } catch (Exception ignored) {
            }
            Log.e(TAG, "uncaught", throwable);
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
    }
}
