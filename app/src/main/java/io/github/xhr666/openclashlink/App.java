package io.github.xhr666.openclashlink;

import android.app.Application;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class App extends Application {
    private static final String TAG = "OpenClashLink";

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                File f = new File(getFilesDir(), "crash.log");
                try (FileWriter fw = new FileWriter(f, true);
                     PrintWriter pw = new PrintWriter(fw)) {
                    pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
                    throwable.printStackTrace(pw);
                    pw.println("-----");
                }
            } catch (Exception ignored) {
            }
            Log.e(TAG, "uncaught", throwable);
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
    }
}
