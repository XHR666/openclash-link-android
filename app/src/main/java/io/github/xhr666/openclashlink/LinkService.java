package io.github.xhr666.openclashlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.xhr666.openclashlink.ui.theme.AppPrefs;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class LinkService extends Service {
    public static final String ACTION_CHECK = "io.github.xhr666.openclashlink.CHECK";
    public static final String ACTION_PREVIEW = "io.github.xhr666.openclashlink.PREVIEW";
    public static final String ACTION_ALERT = "io.github.xhr666.openclashlink.LEAK_ALERT";

    private static final String CHANNEL_STATUS_ID = "openclash_link_status_v3";
    private static final String CHANNEL_ALERT_ID = "openclash_link_alert_v3";
    private static final int NOTIFICATION_ID = 1001;
    private static final int ALERT_NOTIFICATION_ID = 1002;

    private ScheduledExecutorService scheduler;
    private double lastDown = -1;
    private double lastUp = -1;
    private long lastTime = 0;
    private String lastAlertState = "";
    private String lastProfileId = "";

    private final OkHttpClient wsClient = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();
    private final Object socketLock = new Object();
    private WebSocket trafficSocket;
    private String trafficKey = "";

    private WindowManager overlayWindow;
    private View overlayView;
    private volatile boolean overlayPreview = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile double wsDown = -1;
    private volatile double wsUp = -1;
    private volatile long wsAt = 0;
    private volatile long lastWsNotifyAt = 0;
    private volatile boolean checkingUi = false;
    private final Object schedulerLock = new Object();

    private volatile String lastTitle = "OpenClash Link";
    private volatile String lastIpLine = "IP  —";
    private volatile String lastDnsLine = "DNS  —";
    private volatile String lastSpeedLine = "下行 --   上行 --";
    private volatile boolean lastActions = false;
    private final AtomicBoolean checking = new AtomicBoolean(false);
    private String lastGoodIp = "";
    private String lastGoodLoc = "";
    private String lastGoodDns = "";

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
        startForegroundCompat(buildNotification(
                "OpenClash Link · 监控中",
                "正在获取路由器状态…",
                "正在获取路由器状态…\nIP  —\nDNS  —",
                false,
                false
        ));
    }

    private void ensureSchedulerStarted() {
        synchronized (schedulerLock) {
            if (scheduler == null || scheduler.isShutdown()) {
                scheduler = Executors.newSingleThreadScheduledExecutor();
                scheduler.scheduleWithFixedDelay(this::safeTick, 0, 3, TimeUnit.SECONDS);
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Always satisfy startForeground contract on repeated startForegroundService calls (Android 12-16)
        startForegroundCompat(buildNotification(
                lastTitle,
                lastSpeedLine,
                lastSpeedLine + "\n" + lastIpLine + "\n" + lastDnsLine,
                lastActions,
                false
        ));
        boolean notifyOn = AppPrefs.INSTANCE.isNotifyEnabled(this);
        if (intent != null && ACTION_PREVIEW.equals(intent.getAction())) {
            showAlertOverlay("测试悬浮提醒", "这是在其他应用上方显示的提醒预览。", true);
            if (!notifyOn) {
                if (android.os.Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) {
                    stopSelf();
                }
                return START_NOT_STICKY;
            }
            ensureSchedulerStarted();
            return START_STICKY;
        }
        ensureSchedulerStarted();
        if (intent != null && ACTION_CHECK.equals(intent.getAction())) {
            requestCheck();
        }
        return notifyOn ? START_STICKY : START_NOT_STICKY;
    }

    private void safeTick() {
        try {
            tick();
        } catch (Throwable t) {
            android.util.Log.e("OpenClashLink", "tick failed", t);
            AppLog.log("service", "tick failed: " + t);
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
        if (profile == null) {
            closeTraffic();
            resetProfileCache("");
            publishStatus("OpenClash Link · 未添加设备", "下行 --   上行 --",
                    "打开 App 添加路由器", "IP  —", "DNS  —", false, false);
            return;
        }
        if (!profile.id.equals(lastProfileId)) {
            resetProfileCache(profile.id);
        }

        ControlClient control = new ControlClient(profile.controlUrl, profile.controlToken);
        ClashClient clash = new ClashClient(profile.controllerUrl, profile.controllerSecret);

        JSONObject status = null;
        if (control.isConfigured()) {
            try {
                status = control.status();
            } catch (Exception ignored) {
            }
        }

        boolean openclashUp = status != null && status.optBoolean("openclash_up", false);
        String modeWire = status != null ? status.optString("mode", "") : "";
        String modeTag = formatModeTag(modeWire);

        // Only connect Clash :9090 WebSocket/connections when OpenClash is actually running
        // (prevents 16s stalls and WebSocket error storms in pure Kernel AWG or Direct mode!)
        double downRate = -1;
        double upRate = -1;
        long trafficNow = SystemClock.elapsedRealtime();
        if (openclashUp && clash.isConfigured()) {
            ensureTraffic(profile);
            if (wsAt > 0 && trafficNow - wsAt < 5000) {
                downRate = Math.max(0, wsDown);
                upRate = Math.max(0, wsUp);
            } else {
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
        } else {
            closeTraffic();
        }

        String title = "OpenClash Link · " + modeTag;
        String text = "";
        boolean hasAction = false;
        boolean alert = false;
        String state = "";
        boolean dryRun = false;
        boolean direct = false;
        String ip = "";
        String loc = "";
        String dns = "";

        if (status != null) {
            state = status.optString("leak_state", "OK");
            direct = "direct".equals(modeWire) || "direct".equals(status.optString("proxy_mode", ""))
                    || status.optBoolean("direct", false);
            boolean blocked = status.optBoolean("blocked", false);
            dryRun = status.optBoolean("dry_run", false);
            ip = status.optString("egress_ip", "");
            loc = status.optString("egress_loc", "");
            dns = status.optString("dns_geo", "");
            if (dns.isEmpty() || "—".equals(dns)) {
                dns = status.optString("dns_ip", "");
            }
            boolean isAlertState = "LEAK".equalsIgnoreCase(state)
                    || "MISMATCH".equalsIgnoreCase(state)
                    || "SUSPECT".equalsIgnoreCase(state)
                    || "NO_PROXY".equalsIgnoreCase(state)
                    || "AWG_DOWN".equalsIgnoreCase(state)
                    || status.optBoolean("mismatch", false);
            if (!ip.isEmpty() && !"—".equals(ip) && !isAlertState && !blocked && !direct) {
                lastGoodIp = ip;
                lastGoodLoc = loc;
            }
            if (!dns.isEmpty() && !"—".equals(dns) && !isAlertState && !blocked && !direct) {
                lastGoodDns = dns;
            }
            if (!isAlertState && !blocked && !direct) {
                if ((ip.isEmpty() || "—".equals(ip)) && !lastGoodIp.isEmpty()) {
                    ip = lastGoodIp;
                    loc = lastGoodLoc;
                }
                if ((dns.isEmpty() || "—".equals(dns)) && !lastGoodDns.isEmpty()) {
                    dns = lastGoodDns;
                }
            }

            double routerRx = status.optDouble("rx_bps", -1);
            double routerTx = status.optDouble("tx_bps", -1);
            if (downRate < 0 && routerRx >= 0 && routerTx >= 0) {
                downRate = routerRx;
                upRate = routerTx;
            }

            boolean hasEvidence = !ip.isEmpty() && !"—".equals(ip);

            // Evaluate critical states BEFORE !hasEvidence so AWG_DOWN/LEAK/BLOCKED are never hidden!
            if (blocked || "BLOCKED".equalsIgnoreCase(state)) {
                boolean recoverable = status.optBoolean("recoverable", false);
                title = recoverable ? "OpenClash Link · 已恢复一致" : "OpenClash Link · 已手动阻断";
                text = recoverable ? "网络仍阻断，点继续使用恢复" : "局域网已阻断  IP " + ip + "  DNS " + dns;
                hasAction = true;
                alert = true;
            } else if (direct) {
                title = "OpenClash Link · 直连模式";
                text = "未使用代理";
                hasAction = false;
            } else if (isAlertState) {
                title = "AWG_DOWN".equalsIgnoreCase(state)
                        ? "OpenClash Link · AWG 隧道中断"
                        : "OpenClash Link · 检测到异常 (" + state + ")";
                text = "IP " + (ip.isEmpty() ? "—" : ip + (loc.isEmpty() ? "" : " (" + loc + ")"))
                        + "  DNS " + (dns.isEmpty() ? "—" : dns)
                        + (dryRun ? "  DRY-RUN" : "");
                hasAction = true;
                alert = true;
            } else if (!hasEvidence) {
                title = "OpenClash Link · " + modeTag + " · 检测中";
                text = "正在等待首次健康巡检结果";
            } else if (!"OK".equalsIgnoreCase(state) && !"ALLOWED".equalsIgnoreCase(state)) {
                title = "OpenClash Link · " + modeTag + " · " + state;
                text = "IP " + ip + (loc.isEmpty() ? "" : " (" + loc + ")") + "  DNS " + dns;
            } else {
                title = "OpenClash Link · " + modeTag + " · 正常";
                text = "IP " + ip + (loc.isEmpty() ? "" : " (" + loc + ")") + "  DNS " + dns;
            }
        } else {
            ip = lastGoodIp;
            loc = lastGoodLoc;
            dns = lastGoodDns;
            title = "OpenClash Link · 控制端暂不可达";
            text = ip.isEmpty() ? "请检查局域网 WiFi 与路由器 :8081" : "保留上次记录，等待重连";
        }

        boolean newAlert = alert && !state.equals(lastAlertState);
        lastAlertState = alert ? state : "";
        if (newAlert) {
            if (Settings.canDrawOverlays(this)) {
                showAlertOverlay(title, text);
            }
            if (App.isForeground()) {
                Intent broadcast = new Intent(ACTION_ALERT).setPackage(getPackageName());
                broadcast.putExtra("title", title);
                broadcast.putExtra("text", text);
                sendBroadcast(broadcast);
            }
            AppLog.log("service", "alert " + title);
            postHighPriorityAlert(title, text);
        } else if (!alert) {
            cancelHighPriorityAlert();
            if (!overlayPreview) hideAlertOverlay();
        }

        String speedLine = downRate >= 0
                ? "下行 " + formatRate(downRate) + "   上行 " + formatRate(upRate)
                : "下行 --   上行 --";
        String ipLine = direct
                ? "IP  直连（未代理）"
                : "IP  " + (ip.isEmpty() ? "—" : ip + (loc.isEmpty() ? "" : "  " + loc));
        String dnsLine = direct
                ? "DNS  直连（未代理）"
                : "DNS  " + (dns.isEmpty() ? "—" : dns);
        publishStatus(title, speedLine, text, ipLine, dnsLine, hasAction, false);
    }

    private void resetProfileCache(String newId) {
        lastProfileId = newId;
        lastGoodIp = "";
        lastGoodLoc = "";
        lastGoodDns = "";
        lastDown = -1;
        lastUp = -1;
        lastTime = 0;
        lastAlertState = "";
    }

    private static String formatModeTag(String wire) {
        if ("awg".equalsIgnoreCase(wire)) return "内核 AWG";
        if ("hy2".equalsIgnoreCase(wire)) return "纯 Hy2";
        if ("airport".equalsIgnoreCase(wire)) return "机场";
        if ("direct".equalsIgnoreCase(wire)) return "直连";
        return "监控中";
    }

    private void publishStatus(String title, String speedLine, String summary,
                               String ipLine, String dnsLine, boolean hasAction, boolean alert) {
        lastTitle = title;
        lastSpeedLine = speedLine;
        lastIpLine = ipLine;
        lastDnsLine = dnsLine;
        lastActions = hasAction;
        String big = speedLine + "\n" + ipLine + "\n" + dnsLine;
        notifyOne(title, speedLine, big, hasAction, alert);
    }

    private void notifyOne(String title, String summary, String bigText, boolean actions, boolean alert) {
        Notification notification = buildNotification(title, summary, bigText, actions, alert);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification);
    }

    private void postHighPriorityAlert(String title, String body) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        Notification n = buildNotification(title, body, body, true, true);
        manager.notify(ALERT_NOTIFICATION_ID, n);
    }

    private void cancelHighPriorityAlert() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(ALERT_NOTIFICATION_ID);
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
            block.setText("手动断网");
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
        close.setOnClickListener(v -> {
            boolean wasPreview = overlayPreview;
            hideAlertOverlay();
            if (wasPreview && !AppPrefs.INSTANCE.isNotifyEnabled(this)) {
                stopSelf();
            }
        });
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
            AppLog.log("overlay", "shown " + title);
        } catch (Exception e) {
            AppLog.log("overlay", "addView failed: " + e);
            overlayWindow = null;
            overlayView = null;
            overlayPreview = false;
            if (preview && !AppPrefs.INSTANCE.isNotifyEnabled(this)) {
                stopSelf();
            }
        }
    }

    private void overlayAction(String action) {
        Profile p = ProfileStore.getActive(this);
        hideAlertOverlay();
        if (p == null) {
            mainHandler.post(() -> Toast.makeText(this, "操作未发送：未找到设备配置", Toast.LENGTH_LONG).show());
            return;
        }
        if ("block".equals(action)) {
            Intent confirm = new Intent(this, MainActivity.class);
            confirm.setAction(MainActivity.ACTION_CONFIRM_BLOCK);
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(confirm);
            return;
        }
        mainHandler.post(() -> Toast.makeText(this, "正在发送：继续使用…", Toast.LENGTH_SHORT).show());
        new Thread(() -> {
            try {
                new ControlClient(p.controlUrl, p.controlToken).action("allow");
                mainHandler.post(() -> Toast.makeText(this, "已放行恢复", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                mainHandler.post(() -> Toast.makeText(this, "放行失败：" + reason, Toast.LENGTH_LONG).show());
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
    }

    private void ensureTraffic(Profile profile) {
        synchronized (socketLock) {
            String key = profile.id + "|" + profile.controllerUrl + "|" + profile.controllerSecret;
            if (key.equals(trafficKey) && trafficSocket != null) return;
            closeTrafficLocked();
            String base = profile.controllerUrl == null ? "" : profile.controllerUrl.trim();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            String ws;
            if (base.startsWith("https://")) ws = "wss://" + base.substring("https://".length());
            else if (base.startsWith("http://")) ws = "ws://" + base.substring("http://".length());
            else return;
            trafficKey = key;
            Request.Builder reqBuilder = new Request.Builder().url(ws + "/traffic");
            String sec = profile.controllerSecret == null ? "" : profile.controllerSecret.trim();
            if (!sec.isEmpty()) {
                reqBuilder.header("Authorization", "Bearer " + sec);
            }
            Request request = reqBuilder.build();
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
                    synchronized (socketLock) {
                        if (trafficSocket == webSocket) {
                            trafficSocket = null;
                            trafficKey = "";
                        }
                    }
                }

                @Override
                public void onFailure(WebSocket webSocket, Throwable t, okhttp3.Response response) {
                    synchronized (socketLock) {
                        if (trafficSocket == webSocket) {
                            trafficSocket = null;
                            trafficKey = "";
                        }
                    }
                }
            });
        }
    }

    private void publishLiveSpeed() {
        if (wsAt == 0) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastWsNotifyAt < 2500L) return;
        lastWsNotifyAt = now;
        String speed = "下行 " + formatRate(Math.max(0, wsDown))
                + "   上行 " + formatRate(Math.max(0, wsUp));
        lastSpeedLine = speed;
        notifyOne(lastTitle, speed,
                speed + "\n" + lastIpLine + "\n" + lastDnsLine, lastActions, false);
    }

    private void closeTraffic() {
        synchronized (socketLock) {
            closeTrafficLocked();
        }
    }

    private void closeTrafficLocked() {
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
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String channelId = alert ? CHANNEL_ALERT_ID : CHANNEL_STATUS_ID;
        Notification.Builder builder = new Notification.Builder(this, channelId)
                .setContentTitle(title)
                .setContentText(summary)
                .setStyle(new Notification.BigTextStyle().bigText(bigText))
                .setSmallIcon(R.drawable.ic_stat_link)
                .setContentIntent(PendingIntent.getActivity(this, 0, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(!alert)
                .setAutoCancel(alert)
                .setOnlyAlertOnce(!alert);

        if (actions) {
            builder.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_link), "继续使用",
                    actionPendingIntent("ALLOW", 1)).build());
            // Android 12-16 compliant: direct Activity PendingIntent (no blocked BroadcastReceiver trampoline!)
            Intent confirmBlock = new Intent(this, MainActivity.class);
            confirmBlock.setAction(MainActivity.ACTION_CONFIRM_BLOCK);
            confirmBlock.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent blockPi = PendingIntent.getActivity(this, 2, confirmBlock,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_link), "手动断网",
                    blockPi).build());
        } else {
            builder.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_link),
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
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createChannels() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel statusCh = new NotificationChannel(
                CHANNEL_STATUS_ID,
                "状态栏常驻监控",
                NotificationManager.IMPORTANCE_LOW);
        statusCh.setDescription("持续显示路由器当前模式、速率、出口 IP 与 DNS 健康状态（静音常驻）");
        statusCh.setShowBadge(false);
        manager.createNotificationChannel(statusCh);

        NotificationChannel alertCh = new NotificationChannel(
                CHANNEL_ALERT_ID,
                "泄漏与断线告警",
                NotificationManager.IMPORTANCE_HIGH);
        alertCh.setDescription("当检测到出口/DNS 异常或隧道中断时发出高优先级提醒");
        manager.createNotificationChannel(alertCh);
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
        notifyOne(lastTitle, lastSpeedLine,
                lastSpeedLine + "\n" + lastIpLine + "\n" + lastDnsLine,
                lastActions, false);
    }

    @Override
    public void onDestroy() {
        if (scheduler != null) scheduler.shutdownNow();
        closeTraffic();
        try {
            wsClient.dispatcher().executorService().shutdown();
            wsClient.connectionPool().evictAll();
        } catch (Exception ignored) {
        }
        hideAlertOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
