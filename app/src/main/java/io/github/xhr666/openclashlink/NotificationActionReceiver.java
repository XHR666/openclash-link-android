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
        new Thread(() -> {
            try {
                if ("ALLOW".equals(action)) client.action("allow");
                else if ("BLOCK".equals(action)) client.action("block");
                else client.action("check");
            } catch (Exception ignored) {
            }
        }).start();
    }
}
