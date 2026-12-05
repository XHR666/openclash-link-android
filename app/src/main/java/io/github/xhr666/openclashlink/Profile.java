package io.github.xhr666.openclashlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

public class Profile {
    public String id;
    public String name;
    public String controllerUrl;
    public String controllerSecret;
    public String controlUrl;
    public String controlToken;
    public long lastConnected;
    public String subscriptionUrl;
    public String subscriptionName;
    public String subscriptionUserinfo;
    public String subscriptionWebsite;
    public long subscriptionUpdated;

    public Profile() {
        this.id = UUID.randomUUID().toString();
        this.name = "";
        this.controllerUrl = "";
        this.controllerSecret = "";
        this.controlUrl = "";
        this.controlToken = "";
        this.lastConnected = 0;
        this.subscriptionUrl = "";
        this.subscriptionName = "";
        this.subscriptionUserinfo = "";
        this.subscriptionWebsite = "";
        this.subscriptionUpdated = 0;
    }

    public boolean isValid() {
        return notEmpty(name) && notEmpty(controllerUrl) && notEmpty(controllerSecret)
                && notEmpty(controlUrl) && notEmpty(controlToken);
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("controller_url", controllerUrl);
        o.put("controller_secret", controllerSecret);
        o.put("control_url", controlUrl);
        o.put("control_token", controlToken);
        o.put("last_connected", lastConnected);
        o.put("subscription_url", subscriptionUrl);
        o.put("subscription_name", subscriptionName);
        o.put("subscription_userinfo", subscriptionUserinfo);
        o.put("subscription_website", subscriptionWebsite);
        o.put("subscription_updated", subscriptionUpdated);
        return o;
    }

    public static Profile fromJson(JSONObject o) {
        Profile p = new Profile();
        p.id = o.optString("id", p.id);
        p.name = o.optString("name", "");
        p.controllerUrl = o.optString("controller_url", "");
        p.controllerSecret = o.optString("controller_secret", "");
        p.controlUrl = o.optString("control_url", "");
        p.controlToken = o.optString("control_token", "");
        p.lastConnected = o.optLong("last_connected", 0);
        p.subscriptionUrl = o.optString("subscription_url", "");
        p.subscriptionName = o.optString("subscription_name", "");
        p.subscriptionUserinfo = o.optString("subscription_userinfo", "");
        p.subscriptionWebsite = o.optString("subscription_website", "");
        p.subscriptionUpdated = o.optLong("subscription_updated", 0);
        return p;
    }
}
