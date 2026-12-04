package io.github.xhr666.openclashlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.graphics.drawable.Icon;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class LinkService extends Service {
    private static final String CHANNEL_ID = "openclash_link_status";
    private static final String ALERT_CHANNEL_ID = "openclash_link_alert";
    private static final int ALERT_ID = 1002;
    private static final int NOTIFICATION_ID = 1001;
    private ScheduledExecutorService scheduler;

    private double lastDown = -1;
    private double lastUp = -1;
    private long lastTime = 0;
    private String lastAlertState = "";

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForegroundCompat(buildNotification(CHANNEL_ID, "正在连接…", "OpenClash Link", false));
        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(this::tick, 0, 3, TimeUnit.SECONDS);
    }

    private void tick() {
        Profile profile = ProfileStore.getActive(this);
        String title = "OpenClash Link · 未添加设备";
        String text = "打开 App 添加路由器";
        boolean hasAction = false;
        if (profile == null) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.notify(NOTIFICATION_ID,
                    buildNotification(CHANNEL_ID, text, title, false));
            return;
        }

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
        if (clash.isConfigured()) {
            try {
                JSONObject conn = clash.connections();
                double down = conn.optDouble("downloadTotal", -1);
                double up = conn.optDouble("uploadTotal", -1);
                long now = SystemClock.elapsedRealtime();
                if (lastTime > 0 && down >= 0 && up >= 0) {
                    double seconds = Math.max(1, (now - lastTime) / 1000.0);
                    downRate = Math.max(0, (down - lastDown) / seconds);
                    upRate = Math.max(0, (up - lastUp) / seconds);
                }
                lastDown = down;
                lastUp = up;
                lastTime = now;
            } catch (Exception ignored) {
            }
        }

        if (status != null) {
            String state = status.optString("leak_state", "OK");
            boolean blocked = status.optBoolean("blocked", false);
            boolean dryRun = status.optBoolean("dry_run", false);
            String ip = status.optString("egress_ip", "—");
            String loc = status.optString("egress_loc", "—");
            String dns = status.optString("dns_geo", "—");
            double routerRx = status.optDouble("rx_bps", -1);
            double routerTx = status.optDouble("tx_bps", -1);
            if (routerRx >= 0 && routerTx >= 0) {
                downRate = routerRx;
                upRate = routerTx;
            }
            boolean hasEvidence = !"".equals(ip) && !"—".equals(ip) && !"".equals(dns) && !"—".equals(dns);
            if (!hasEvidence && !blocked) {
                title = "OpenClash Link · LeakGuard 数据不足";
                text = "守护进程未运行或尚未完成检测";
            } else if (blocked || "BLOCKED".equalsIgnoreCase(state)) {
                boolean recoverable = status.optBoolean("recoverable", false);
                title = recoverable ? "OpenClash Link · 已恢复一致" : "OpenClash Link · 已断开";
                text = recoverable ? "网络仍断开；点继续使用恢复" : "正在重新检测 · IP " + ip + " · DNS " + dns;
                hasAction = true;
            } else if ("LEAK".equalsIgnoreCase(state) || "SUSPECT".equalsIgnoreCase(state)) {
                title = "OpenClash Link · 检测到不一致";
                text = "IP " + ip + " (" + loc + ") · DNS " + dns + (dryRun ? " · DRY-RUN" : "");
                hasAction = true;
            } else {
                title = "OpenClash Link · 正常";
                text = "IP " + ip + " (" + loc + ") · DNS " + dns;
            }
        } else if (clash.isConfigured()) {
            title = "OpenClash Link · 控制器已连接";
            text = "LeakGuard 未配置";
        }

        if (downRate >= 0) {
            text = "↓ " + formatRate(downRate) + "  ↑ " + formatRate(upRate) + " · " + text;
        }

        Notification notification = buildNotification(CHANNEL_ID, text, title, hasAction);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification);

        String state = status != null ? status.optString("leak_state", "") : "";
        boolean alert = "LEAK".equalsIgnoreCase(state) || "SUSPECT".equalsIgnoreCase(state) || "BLOCKED".equalsIgnoreCase(state);
        if (alert && !state.equals(lastAlertState)) {
            lastAlertState = state;
            Notification alertNotification = buildNotification(ALERT_CHANNEL_ID, text, title, true);
            if (manager != null) manager.notify(ALERT_ID, alertNotification);
        } else if (!alert && !lastAlertState.isEmpty()) {
            lastAlertState = "";
            if (manager != null) manager.cancel(ALERT_ID);
        }
    }

    private static String formatRate(double bytesPerSecond) {
        if (bytesPerSecond < 1024) return String.format(Locale.US, "%.0f B/s", bytesPerSecond);
        if (bytesPerSecond < 1024 * 1024) return String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024);
        return String.format(Locale.US, "%.2f MB/s", bytesPerSecond / 1024 / 1024);
    }

    private Notification buildNotification(String channel, String text, String title, boolean actions) {
        Notification.Builder builder = new Notification.Builder(this, channel)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_stat_link)
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, ControlActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (actions) {
            builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_link), "继续使用",
                    actionPendingIntent("ALLOW", 1)).build());
            builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_link), "立即断网",
                    actionPendingIntent("BLOCK", 2)).build());
        } else {
            builder.addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat_link), "重新检测",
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
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_desc));
        manager.createNotificationChannel(channel);

        NotificationChannel alert = new NotificationChannel(
                ALERT_CHANNEL_ID,
                "泄漏警报",
                NotificationManager.IMPORTANCE_HIGH);
        alert.setDescription("IP/DNS 不一致或已断开网络");
        manager.createNotificationChannel(alert);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (scheduler != null) scheduler.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
