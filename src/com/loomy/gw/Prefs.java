package com.loomy.gw;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

final class Prefs {
    private static final String NAME = "loomy_gw";
    static final int DEFAULT_PORT = 1025;
    static final String DEFAULT_SESSION = "";  // 不内置任何登录态，必须由用户在 App 内登录或粘贴
    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(NAME, Context.MODE_PRIVATE); }

    static int port(Context c) { return sp(c).getInt("port", DEFAULT_PORT); }
    static void setPort(Context c, int p) { sp(c).edit().putInt("port", p).apply(); }

    static String key(Context c) {
        String k = sp(c).getString("key", "");
        if (k == null || k.isEmpty()) { k = generate(c); }
        return k;
    }
    static void setKey(Context c, String k) { sp(c).edit().putString("key", k).apply(); }
    static String generate(Context c) {
        byte[] b = new byte[12]; new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder("sk-loomy-");
        for (byte x : b) sb.append(String.format("%02x", x));
        String k = sb.toString();
        sp(c).edit().putString("key", k).apply();
        return k;
    }

    static String session(Context c) { return sp(c).getString("session", DEFAULT_SESSION); }
    static void setSession(Context c, String s) { sp(c).edit().putString("session", s).apply(); }

    static boolean autoCheckIn(Context c) { return sp(c).getBoolean("autocheckin", true); }
    static void setAutoCheckIn(Context c, boolean v) { sp(c).edit().putBoolean("autocheckin", v).apply(); }

    static String lastCheckIn(Context c) { return sp(c).getString("lastcheckin", ""); }
    static void setLastCheckIn(Context c, String d) { sp(c).edit().putString("lastcheckin", d).apply(); }

    static boolean autoStart(Context c) { return sp(c).getBoolean("autostart", true); }
    static void setAutoStart(Context c, boolean v) { sp(c).edit().putBoolean("autostart", v).apply(); }
}
