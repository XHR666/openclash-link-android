package io.github.xhr666.openclashlink;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class ProfileStore {
    private static final String PREFS = "openclash_link_profiles";
    private static final String KEY_LIST = "profiles";
    private static final String KEY_ACTIVE = "active_id";

    private ProfileStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Profile> load(Context c) {
        List<Profile> out = new ArrayList<>();
        String raw = prefs(c).getString(KEY_LIST, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(Profile.fromJson(o));
            }
        } catch (Exception ignored) {
        }
        if (out.isEmpty()) {
            Profile migrated = migrateLegacy(c);
            if (migrated != null) out.add(migrated);
        }
        return out;
    }

    public static void save(Context c, List<Profile> profiles) {
        JSONArray arr = new JSONArray();
        for (Profile p : profiles) {
            try {
                arr.put(p.toJson());
            } catch (Exception ignored) {
            }
        }
        prefs(c).edit().putString(KEY_LIST, arr.toString()).apply();
    }

    public static void upsert(Context c, Profile profile) {
        List<Profile> list = load(c);
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(profile.id)) {
                list.set(i, profile);
                replaced = true;
                break;
            }
        }
        if (!replaced) list.add(profile);
        save(c, list);
        setActive(c, profile.id);
    }

    public static void delete(Context c, String id) {
        List<Profile> list = load(c);
        list.removeIf(p -> p.id.equals(id));
        save(c, list);
        if (id.equals(getActiveId(c))) {
            prefs(c).edit().remove(KEY_ACTIVE).apply();
        }
    }

    public static Profile find(Context c, String id) {
        if (id == null) return null;
        for (Profile p : load(c)) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    public static Profile getActive(Context c) {
        return find(c, getActiveId(c));
    }

    public static String getActiveId(Context c) {
        return prefs(c).getString(KEY_ACTIVE, "");
    }

    public static void setActive(Context c, String id) {
        prefs(c).edit().putString(KEY_ACTIVE, id).apply();
    }

    public static void touch(Context c, Profile profile) {
        profile.lastConnected = System.currentTimeMillis();
        upsert(c, profile);
    }

    private static Profile migrateLegacy(Context c) {
        SharedPreferences legacy = c.getSharedPreferences("openclash_link", Context.MODE_PRIVATE);
        String controller = legacy.getString("controller_url", "");
        String secret = legacy.getString("controller_secret", "");
        String control = legacy.getString("leak_url", "");
        String token = legacy.getString("leak_token", "");
        if (controller.isEmpty() || secret.isEmpty() || token.isEmpty()) return null;
        Profile p = new Profile();
        p.name = "我的路由器";
        p.controllerUrl = controller;
        p.controllerSecret = secret;
        p.controlUrl = control.isEmpty() ? ControlClient.deriveFromController(controller) : control;
        p.controlToken = token;
        p.lastConnected = 0;
        List<Profile> list = new ArrayList<>();
        list.add(p);
        save(c, list);
        setActive(c, p.id);
        return p;
    }
}
