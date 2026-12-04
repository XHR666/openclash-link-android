package io.github.xhr666.openclashlink;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class NotificationActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        SharedPreferences prefs = context.getSharedPreferences("openclash_link", Context.MODE_PRIVATE);
        String base = prefs.getString("leak_url", "");
        String token = prefs.getString("leak_token", "");
        final ControlClient client = new ControlClient(base, token);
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
