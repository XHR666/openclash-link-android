package io.github.xhr666.openclashlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.graphics.PixelFormat;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class LinkService extends Service {
    public static final String ACTION_CHECK = "io.github.xhr666.openclashlink.CHECK";
    public static final String ACTION_PREVIEW = "io.github.xhr666.openclashlink.PREVIEW";
    public static final String ACTION_ALERT = "io.github.xhr666.openclashlink.LEAK_ALERT";
    private static final String CHANNEL_ID = "openclash_link_status_v2";
    private static final int NOTIFICATION_ID = 1001;
    private static final int LEGACY_ALERT_ID = 1002;
    private ScheduledExecutorService scheduler;

    private double lastDown = -1;
    private double lastUp = -1;
    private long lastTime = 0;
    private String lastAlertState = "";

    private final OkHttpClient wsClient = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();
    private WebSocket trafficSocket;
    private String trafficKey = "";
    private WindowManager overlayWindow;
    private View overlayView;
    private volatile boolean overlayPreview = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile double wsDown = -1;
    private volatile double wsUp = -1;
    private volatile long wsAt = 0;
    private volatile boolean checkingUi = false;

    private String lastTitle = "OpenClash Link";
    private String lastIpLine = "IP  —";
    private String lastDnsLine = "DNS  —";
    private String lastSpeedLine = "下行 --   上行 --";
    private boolean lastActions = false;
    private final java.util.concurrent.atomic.AtomicBoolean checking =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private String lastGoodIp = "";
    private String lastGoodLoc = "";
    private String lastGoodDns = "";

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(LEGACY_ALERT_ID);
        startForegroundCompat(buildNotification("OpenClash Link", "正在获取状态…", "正在获取状态…\nIP  —\nDNS  —", false, false));
        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(this::safeTick, 0, 2, TimeUnit.SECONDS);
    }

    private void safeTick() {
        try {
            tick();
        } catch (Throwable t) {
            android.util.Log.e("OpenClashLink", "tick failed", t);
            AppLog.log("service", "tick failed: " + t);
        } finally {
            checking.set(false);
        }
    }

    private void tick() {
        if (!checking.compareAndSet(false, true)) return;
        try {
            tickLocked();
        } finally {
            checking.set(false);
        }
    }

    private void tickLocked() {
        Profile profile = ProfileStore.getActive(this);
        String title = "OpenClash Link  未添加设备";
        String text = "打开 App 添加路由器";
        boolean hasAction = false;
        boolean alert = false;

        if (profile == null) {
            closeTraffic();
            notifyOne(title, "下行 --   上行 --",
                    "下行 --   上行 --\nIP  —\nDNS  —", false, false);
            return;
        }

        ensureTraffic(profile);
        ClashClient clash = new ClashClient(profile.controllerUrl, profile.controllerSecret);
        ControlClient control = new ControlClient(profile.controlUrl, profile.controlToken);

        JSONObject status = null;
        if (control.isConfigured()) {
            try {
                status = control.status();
            } catch (Exception ignored) {
            }
        }

        double downRate = -1;
        double upRate = -1;
        long trafficNow = SystemClock.elapsedRealtime();
        if (wsAt > 0 && trafficNow - wsAt < 5000) {
            downRate = Math.max(0, wsDown);
            upRate = Math.max(0, wsUp);
        } else if (clash.isConfigured()) {
            try {
                JSONObject conn = clash.connections();
                double down = conn.optDouble("downloadTotal", -1);
                double up = conn.optDouble("uploadTotal", -1);
                if (lastTime > 0 && down >= 0 && up >= 0) {
                    double seconds = Math.max(1, (trafficNow - lastTime) / 1000.0);
                    downRate = Math.max(0, (down - lastDown) / seconds);
                    upRate = Math.max(0, (up - lastUp) / seconds);
                }
                lastDown = down;
                lastUp = up;
                lastTime = trafficNow;
            } catch (Exception ignored) {
            }
        }

        String state = "";
        boolean dryRun = false;
        boolean direct = false;
        String ip = "";
        String loc = "";
        String dns = "";
        if (status != null) {
            state = status.optString("leak_state", "OK");
            direct = "direct".equals(status.optString("proxy_mode", ""))
                    || status.optBoolean("direct", false);
            boolean blocked = status.optBoolean("blocked", false);
            dryRun = status.optBoolean("dry_run", false);
            ip = status.optString("egress_ip", "—");
            loc = status.optString("egress_loc", "—");
            dns = status.optString("dns_geo", "—");
            if (!ip.isEmpty() && !"—".equals(ip)) { lastGoodIp = ip; lastGoodLoc = loc; }
            if (!dns.isEmpty() && !"—".equals(dns)) lastGoodDns = dns;
            if ((ip.isEmpty() || "—".equals(ip)) && !lastGoodIp.isEmpty()) {
                ip = lastGoodIp; loc = lastGoodLoc;
            }
            if ((dns.isEmpty() || "—".equals(dns)) && !lastGoodDns.isEmpty()) {
                dns = lastGoodDns;
            }
            double routerRx = status.optDouble("rx_bps", -1);
            double routerTx = status.optDouble("tx_bps", -1);
            // Router counters update only every CHECK_INTERVAL; prefer the
            // controller's live connection totals and use router values only
            // as a fallback.
            if (downRate < 0 && routerRx >= 0 && routerTx >= 0) {
                downRate = routerRx;
                upRate = routerTx;
            }
            boolean hasEvidence = !"".equals(ip) && !"—".equals(ip)
                    && !"".equals(dns) && !"—".equals(dns);
            if (direct) {
                title = "OpenClash Link  直连模式";
                text = "未使用代理，便于配置路由器";
                hasAction = false;
            } else if (!hasEvidence && !blocked) {
                title = "OpenClash Link  状态获取中";
                text = "LeakGuard 尚未完成首次检测";
            } else if (blocked || "BLOCKED".equalsIgnoreCase(state)) {
                boolean recoverable = status.optBoolean("recoverable", false);
                title = recoverable ? "OpenClash Link  已恢复一致" : "OpenClash Link  已断开";
                text = recoverable ? "网络仍断开；点继续使用恢复" : "正在重新检测  IP " + ip + "  DNS " + dns;
                hasAction = true;
                alert = true;
            } else if ("LEAK".equalsIgnoreCase(state) || "MISMATCH".equalsIgnoreCase(state)
                    || "SUSPECT".equalsIgnoreCase(state) || "NO_PROXY".equalsIgnoreCase(state)
                    || status.optBoolean("mismatch", false)) {
                title = "OpenClash Link  检测到不一致";
                text = "IP " + ip + " (" + loc + ")  DNS " + dns + (dryRun ? "  DRY-RUN" : "");
                hasAction = true;
                alert = true;
            } else if (!"OK".equalsIgnoreCase(state) && !"ALLOWED".equalsIgnoreCase(state)) {
                title = "OpenClash Link  " + state;
                text = "IP " + ip + " (" + loc + ")  DNS " + dns;
            } else {
                title = "OpenClash Link  正常";
                text = "IP " + ip + " (" + loc + ")  DNS " + dns;
            }
        } else if (clash.isConfigured()) {
            ip = lastGoodIp;
            loc = lastGoodLoc;
            dns = lastGoodDns;
            title = (ip.isEmpty() && dns.isEmpty())
                    ? "OpenClash Link  控制器已连接"
                    : "OpenClash Link  显示上次结果";
            text = (ip.isEmpty() && dns.isEmpty())
                    ? "LeakGuard 控制端不可用"
                    : "LeakGuard 暂不可用，保留上次 IP/DNS";
        }

        if (downRate >= 0) {
            text = "↓ " + formatRate(downRate) + "  ↑ " + formatRate(upRate) + "  " + text;
        }

        android.util.Log.i("OpenClashLink", "tick state=" + state + " alert=" + alert
                + " direct=" + direct + " blocked=" + (status != null && status.optBoolean("blocked")));
        boolean newAlert = alert && !state.equals(lastAlertState);
        lastAlertState = alert ? state : "";
        if (newAlert) {
            if (Settings.canDrawOverlays(this)) {
                showAlertOverlay(title, text);
            } else {
                AppLog.log("overlay", "permission denied");
            }
            if (App.isForeground()) {
                Intent broadcast = new Intent(ACTION_ALERT).setPackage(getPackageName());
                broadcast.putExtra("title", title);
                broadcast.putExtra("text", text);
                sendBroadcast(broadcast);
            }
            AppLog.log("service", "alert " + title);
        }
        if (!alert && !overlayPreview) hideAlertOverlay();
        String speedLine = downRate >= 0
                ? "下行 " + formatRate(downRate) + "   上行 " + formatRate(upRate)
                : "下行 --   上行 --";
        String ipLine = direct
                ? "IP  直连（未代理）"
                : "IP  " + (ip.isEmpty() ? "—" : ip + (loc.isEmpty() ? "" : "  " + loc));
        String dnsLine = direct
                ? "DNS  直连（未代理）"
                : "DNS  " + (dns.isEmpty() ? "—" : dns);
        lastTitle = title;
        lastSpeedLine = speedLine;
        lastIpLine = ipLine;
        lastDnsLine = dnsLine;
        lastActions = hasAction;
        notifyOne(title, speedLine, speedLine + "\n" + ipLine + "\n" + dnsLine, hasAction, newAlert);
    }

    private void notifyOne(String title, String summary, String bigText, boolean actions, boolean alert) {
        Notification notification = buildNotification(title, summary, bigText, actions, alert);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void showAlertOverlay(String title, String text) {
        showAlertOverlay(title, text, false);
    }

    private void showAlertOverlay(String title, String text, boolean preview) {
        mainHandler.post(() -> showAlertOverlayOnMain(title, text, preview));
    }

    private void showAlertOverlayOnMain(String title, String text, boolean preview) {
        hideAlertOverlayNow();
        overlayPreview = preview;
        android.util.Log.i("OpenClashLink", "overlay permission=" + Settings.canDrawOverlays(this));
        if (!Settings.canDrawOverlays(this)) {
            AppLog.log("overlay", "permission false");
            return;
        }
        overlayWindow = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (overlayWindow == null) return;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.card(this));
        panel.setPadding(dp(18), dp(14), dp(18), dp(10));

        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextSize(17);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setTextColor(ThemeManager.isDark(this)
                ? android.graphics.Color.parseColor("#FF5D5D")
                : android.graphics.Color.parseColor("#C62828"));
        panel.addView(heading);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(13);
        body.setTextColor(ThemeManager.muted(this));
        body.setPadding(0, dp(6), 0, dp(6));
        panel.addView(body);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        if (!preview) {
            Button allow = new Button(this);
            allow.setText("继续使用");
            allow.setAllCaps(false);
            Ui.secondary(allow);
            allow.setOnClickListener(v -> overlayAction("allow"));
            Button block = new Button(this);
            block.setText("立即断网");
            block.setAllCaps(false);
            Ui.secondary(block);
            block.setTextColor(ThemeManager.isDark(this)
                    ? android.graphics.Color.parseColor("#FF7A7A")
                    : android.graphics.Color.parseColor("#C62828"));
            block.setOnClickListener(v -> overlayAction("block"));
            actions.addView(allow);
            actions.addView(block);
        }
        TextView close = new TextView(this);
        close.setText("关闭");
        close.setTextSize(13);
        close.setTextColor(ThemeManager.muted(this));
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setOnClickListener(v -> hideAlertOverlay());
        actions.addView(close);
        panel.addView(actions);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                getResources().getDisplayMetrics().widthPixels - dp(32),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(72);
        try {
            overlayWindow.addView(panel, lp);
            overlayView = panel;
            android.util.Log.i("OpenClashLink", "overlay shown " + title);
            AppLog.log("overlay", "shown " + title);
        } catch (Exception e) {
            android.util.Log.e("OpenClashLink", "overlay add failed", e);
            AppLog.log("overlay", "addView failed: " + e);
            overlayWindow = null;
            overlayView = null;
        }
    }

    private void overlayAction(String action) {
        Profile p = ProfileStore.getActive(this);
        hideAlertOverlay();
        if (p == null) {
            mainHandler.post(() -> Toast.makeText(this, "操作未发送：未找到设备配置",
                    Toast.LENGTH_LONG).show());
            return;
        }
        final String label = "allow".equals(action) ? "允许继续使用" : "立即断网";
        mainHandler.post(() -> Toast.makeText(this, "正在发送：" + label + "…",
                Toast.LENGTH_SHORT).show());
        new Thread(() -> {
            try {
                new ControlClient(p.controlUrl, p.controlToken).action(action);
                AppLog.log("overlay", "action " + action + " sent");
                mainHandler.post(() -> Toast.makeText(this, label + " 已发送",
                        Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                AppLog.log("overlay", "action " + action + " failed: " + reason);
                mainHandler.post(() -> Toast.makeText(this, label + " 失败：" + reason,
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void hideAlertOverlay() {
        mainHandler.post(this::hideAlertOverlayNow);
    }

    private void hideAlertOverlayNow() {
        if (overlayWindow != null && overlayView != null) {
            try {
                overlayWindow.removeView(overlayView);
            } catch (Exception ignored) {
            }
        }
        overlayWindow = null;
        overlayView = null;
        overlayPreview = false;
        AppLog.log("overlay", "hidden");
    }

    private void ensureTraffic(Profile profile) {
        String key = profile.id + "|" + profile.controllerUrl + "|" + profile.controllerSecret;
        if (key.equals(trafficKey) && trafficSocket != null) return;
        closeTraffic();
        String base = profile.controllerUrl == null ? "" : profile.controllerUrl.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String ws;
        if (base.startsWith("https://")) ws = "wss://" + base.substring("https://".length());
        else if (base.startsWith("http://")) ws = "ws://" + base.substring("http://".length());
        else return;
        trafficKey = key;
        Request request = new Request.Builder()
                .url(ws + "/traffic")
                .header("Authorization", "Bearer " + profile.controllerSecret)
                .build();
        trafficSocket = wsClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onMessage(WebSocket webSocket, String text) {
                try {
                    JSONObject o = new JSONObject(text);
                    wsDown = o.optDouble("down", 0);
                    wsUp = o.optDouble("up", 0);
                    wsAt = SystemClock.elapsedRealtime();
                    publishLiveSpeed();
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                trafficSocket = null;
                trafficKey = "";
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, okhttp3.Response response) {
                trafficSocket = null;
                trafficKey = "";
            }
        });
    }

    private void publishLiveSpeed() {
        if (wsAt == 0) return;
        String speed = "下行 " + formatRate(Math.max(0, wsDown))
                + "   上行 " + formatRate(Math.max(0, wsUp));
        lastSpeedLine = speed;
        notifyOne(lastTitle, speed,
                speed + "\n" + lastIpLine + "\n" + lastDnsLine, lastActions, false);
    }

    private void closeTraffic() {
        if (trafficSocket != null) {
            trafficSocket.close(1000, "service stop");
            trafficSocket = null;
        }
        trafficKey = "";
    }

    private static String formatRate(double bytesPerSecond) {
        if (bytesPerSecond < 1024) return String.format(Locale.US, "%.0f B/s", bytesPerSecond);
        if (bytesPerSecond < 1024 * 1024) return String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024);
        return String.format(Locale.US, "%.2f MB/s", bytesPerSecond / 1024 / 1024);
    }

    private Notification buildNotification(String title, String summary, String bigText,
                                           boolean actions, boolean alert) {
        Intent open = new Intent(this, ControlActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(new Notification.BigTextStyle().bigText(bigText))
                .setSmallIcon(R.drawable.ic_stat_link)
                .setContentIntent(PendingIntent.getActivity(this, 0, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (alert) {
            builder.setPriority(Notification.PRIORITY_HIGH)
                    .setCategory(Notification.CATEGORY_ERROR)
                    .setVibrate(new long[]{0, 250, 150, 250})
                    .setSound(android.media.RingtoneManager.getDefaultUri(
                            android.media.RingtoneManager.TYPE_NOTIFICATION));
        } else if (!alert) {
            builder.setSound(null).setVibrate(null);
        }
        if (actions) {
            builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_link), "继续使用",
                    actionPendingIntent("ALLOW", 1)).build());
            builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_link), "立即断网",
                    actionPendingIntent("BLOCK", 2)).build());
        } else {
            builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_link),
                    checkingUi ? "检测中" : "重新检测",
                    actionPendingIntent("CHECK", 3)).build());
        }
        return builder.build();
    }

    private PendingIntent actionPendingIntent(String action, int requestCode) {
        Intent intent = new Intent(this, NotificationActionReceiver.class);
        intent.setAction(action);
        return PendingIntent.getBroadcast(this, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(getString(R.string.notification_channel_desc));
        manager.createNotificationChannel(channel);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CHECK.equals(intent.getAction())) {
            requestCheck();
        } else if (intent != null && ACTION_PREVIEW.equals(intent.getAction())) {
            showAlertOverlay("测试悬浮提醒", "这是在其他应用上方显示的提醒预览。", true);
        }
        return START_STICKY;
    }

    private void requestCheck() {
        if (!checking.compareAndSet(false, true)) return;
        checkingUi = true;
        notifySnapshot();
        new Thread(() -> {
            try {
                Profile profile = ProfileStore.getActive(this);
                if (profile != null) {
                    new ControlClient(profile.controlUrl, profile.controlToken).check();
                }
            } catch (Exception e) {
                AppLog.log("service", "check failed " + e.getMessage());
            } finally {
                checkingUi = false;
                checking.set(false);
                tick();
            }
        }, "OpenClashLink-Check").start();
    }

    private void notifySnapshot() {
        String label = checkingUi ? "检测中" : "重新检测";
        notifyOne(lastTitle, lastSpeedLine,
                lastSpeedLine + "\n" + lastIpLine + "\n" + lastDnsLine,
                lastActions, false);
    }

    @Override
    public void onDestroy() {
        if (scheduler != null) scheduler.shutdownNow();
        closeTraffic();
        hideAlertOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
