package io.github.xhr666.openclashlink;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class NotificationActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        Profile profile = ProfileStore.getActive(context);
        if (profile == null) return;
        final ControlClient client = new ControlClient(profile.controlUrl, profile.controlToken);
        if (!client.isConfigured() || action == null) return;
        if (!"ALLOW".equals(action) && !"BLOCK".equals(action)) {
            Intent check = new Intent(context, LinkService.class);
            check.setAction(LinkService.ACTION_CHECK);
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(check);
                else context.startService(check);
            } catch (Exception ignored) {
            }
            return;
        }
        new Thread(() -> {
            try {
                if ("ALLOW".equals(action)) client.action("allow");
                else client.action("block");
            } catch (Exception ignored) {
            }
        }).start();
    }
}
