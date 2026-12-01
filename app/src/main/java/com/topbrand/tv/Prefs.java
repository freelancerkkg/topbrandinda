package com.topbrand.tv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

/** Small persistent settings store. */
public final class Prefs {
    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences("topbrand", Context.MODE_PRIVATE);
    }

    public String serverUrl() {
        String s = sp.getString("server_url", null);
        if (s == null || s.trim().isEmpty() || isOldAddress(s)) {
            s = BuildConfig.SERVER_URL;
        }
        s = s.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    /** Addresses the console used to live at; a screen still pointing there follows the move. */
    private static boolean isOldAddress(String url) {
        String u = url.trim().toLowerCase(java.util.Locale.ROOT);
        return u.contains("://rajarampalli.com") || u.contains("://www.rajarampalli.com");
    }

    public void setServerUrl(String url) {
        sp.edit().putString("server_url", url == null ? null : url.trim()).apply();
    }

    /** Random id created on first launch; identifies this TV to the console. */
    public synchronized String deviceUid() {
        String uid = sp.getString("device_uid", null);
        if (uid == null) {
            uid = newDeviceUid();
        }
        return uid;
    }

    public synchronized String newDeviceUid() {
        String uid = "tb-" + UUID.randomUUID().toString();
        sp.edit().putString("device_uid", uid).apply();
        return uid;
    }

    public String token() {
        return sp.getString("device_token", null);
    }

    public void setToken(String token) {
        sp.edit().putString("device_token", token).apply();
    }

    public String manifest() {
        return sp.getString("manifest", null);
    }

    public void setManifest(String json) {
        sp.edit().putString("manifest", json).apply();
    }

    public boolean startOnBoot() {
        return sp.getBoolean("start_on_boot", true);
    }

    public void setStartOnBoot(boolean on) {
        sp.edit().putBoolean("start_on_boot", on).apply();
    }

    public String pendingPlays() {
        return sp.getString("pending_plays", null);
    }

    public void setPendingPlays(String json) {
        sp.edit().putString("pending_plays", json).apply();
    }
}
