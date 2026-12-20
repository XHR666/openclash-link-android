package io.github.xhr666.openclashlink;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class NotificationActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        Profile profile = ProfileStore.getActive(context);
        if (profile == null || action == null) return;
        final ControlClient client = new ControlClient(profile.controlUrl, profile.controlToken);
        if (!client.isConfigured()) return;

        if (!"ALLOW".equals(action) && !"BLOCK".equals(action)) {
            Intent check = new Intent(context, LinkService.class);
            check.setAction(LinkService.ACTION_CHECK);
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(check);
                else context.startService(check);
            } catch (Exception e) {
                AppLog.log("notify", "check dispatch failed: " + e.getMessage());
            }
            return;
        }
        if ("ALLOW".equals(action)) {
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    client.action("allow");
                } catch (Exception e) {
                    AppLog.log("notify", "allow failed: " + e.getMessage());
                } finally {
                    pending.finish();
                }
            }, "OpenClashLink-Allow").start();
        }
    }
}
