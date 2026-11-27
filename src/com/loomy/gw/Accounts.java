package com.loomy.gw;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 账号池：多个 session 轮换使用，一个出问题自动换下一个，旧的永不丢。 */
final class Accounts {

    static final class Acc {
        String id;
        String label;
        String session;
        long added;
        long used;
        String error = "";
        long coolUntil = 0;
        int strikes = 0;

        boolean usable(long now) { return coolUntil <= now && session != null && !session.isEmpty(); }
    }

    private static final String KEY = "pool";

    // 内存缓存：网关每个请求都要挑号，不能每次都解析 JSON。
    private static List<Acc> cache;
    private static int saveTick;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("loomy_gw", Context.MODE_PRIVATE);
    }

    /** 读池子；老版本只有一个 session 的自动迁移进来。 */
    static synchronized List<Acc> all(Context c) {
        if (cache != null) return cache;
        List<Acc> out = new ArrayList<>();
        String raw = sp(c).getString(KEY, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Acc a = new Acc();
                    a.id = o.optString("id");
                    a.label = o.optString("label");
                    a.session = o.optString("session");
                    a.added = o.optLong("added");
                    a.used = o.optLong("used");
                    a.error = o.optString("error", "");
                    a.coolUntil = o.optLong("cool");
                    a.strikes = o.optInt("strikes");
                    if (a.id.isEmpty() || a.session.isEmpty()) continue;
                    out.add(a);
                }
            } catch (Exception ignored) { }
        }
        // 迁移：老数据里的单个 session
        String legacy = Prefs.session(c).trim();
        if (!legacy.isEmpty()) {
            boolean exists = false;
            for (Acc a : out) if (a.session.equals(legacy)) exists = true;
            if (!exists) {
                Acc a = new Acc();
                a.id = "acc" + System.currentTimeMillis();
                a.label = "本机登录";
                a.session = legacy;
                a.added = System.currentTimeMillis();
                out.add(a);
                cache = out;
                persist(c);
                return out;
            }
        }
        cache = out;
        return out;
    }

    static synchronized void save(Context c, List<Acc> list) {
        cache = list;
        persist(c);
    }

    /** 真正落盘（apply 是异步的，热路径上不会阻塞）。 */
    private static void persist(Context c) {
        List<Acc> list = cache == null ? new ArrayList<>() : cache;
        JSONArray arr = new JSONArray();
        for (Acc a : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", a.id);
                o.put("label", a.label);
                o.put("session", a.session);
                o.put("added", a.added);
                o.put("used", a.used);
                o.put("error", a.error == null ? "" : a.error);
                o.put("cool", a.coolUntil);
                o.put("strikes", a.strikes);
            } catch (Exception ignored) { }
            arr.put(o);
        }
        sp(c).edit().putString(KEY, arr.toString()).apply();
    }

    /** 新增（同 session 不重复加）。返回是否真的新增了。 */
    static synchronized boolean add(Context c, String label, String session) {
        session = session == null ? "" : session.trim();
        if (session.isEmpty()) return false;
        List<Acc> list = all(c);
        for (Acc a : list) if (a.session.equals(session)) { return false; }
        Acc a = new Acc();
        a.id = "acc" + System.currentTimeMillis();
        a.label = (label == null || label.trim().isEmpty()) ? ("账号" + (list.size() + 1)) : label.trim();
        a.session = session;
        a.added = System.currentTimeMillis();
        list.add(a);
        save(c, list);
        return true;
    }

    static synchronized void remove(Context c, String id) {
        List<Acc> list = all(c);
        List<Acc> keep = new ArrayList<>();
        for (Acc a : list) if (!a.id.equals(id)) keep.add(a);
        save(c, keep);
    }

    static synchronized void rename(Context c, String id, String label) {
        List<Acc> list = all(c);
        for (Acc a : list) if (a.id.equals(id)) a.label = label;
        save(c, list);
    }

    static synchronized void clearError(Context c) {
        List<Acc> list = all(c);
        for (Acc a : list) { a.error = ""; a.coolUntil = 0; a.strikes = 0; }
        save(c, list);
    }

    // ---- 轮换 ----
    private static int cursor = 0;

    /** 按轮次挑一个可用账号（跳过冷却中的）。全部不可用则返回 null。 */
    static synchronized Acc pick(Context c) {
        List<Acc> list = all(c);
        long now = System.currentTimeMillis();
        int n = list.size();
        if (n == 0) return null;
        for (int i = 0; i < n; i++) {
            int idx = (cursor + i) % n;
            Acc a = list.get(idx);
            if (a.usable(now)) {
                cursor = (idx + 1) % n;
                return a;
            }
        }
        // 全在冷却：挑最早恢复的那个，别让请求直接饿死
        Acc best = null;
        for (Acc a : list) if (best == null || a.coolUntil < best.coolUntil) best = a;
        return best;
    }

    /** 指定账号（用户手动选的）。 */
    static synchronized Acc byId(Context c, String id) {
        for (Acc a : all(c)) if (a.id.equals(id)) return a;
        return null;
    }

    /** 记一次成功：使用计数 +1，清错误。 */
    static synchronized void markOk(Context c, String id) {
        List<Acc> list = all(c);
        boolean changed = false;
        for (Acc a : list) {
            if (a.id.equals(id)) {
                a.used++;
                if (!a.error.isEmpty() || a.coolUntil != 0 || a.strikes != 0) {
                    a.error = ""; a.coolUntil = 0; a.strikes = 0; changed = true;
                }
            }
        }
        // 计数每 10 次落一次盘，避免每个请求都写一次
        if (changed || (++saveTick % 10) == 0) persist(c);
    }

    /** 记一次失败：第一次冷却 2 分钟，连续失败翻倍，最长 1 小时。 */
    static synchronized void markError(Context c, String id, String msg, boolean hardQuota) {
        List<Acc> list = all(c);
        for (Acc a : list) {
            if (!a.id.equals(id)) continue;
            a.error = msg == null ? "error" : msg;
            a.strikes++;
            long base = hardQuota ? 30L * 60 * 1000 : 2L * 60 * 1000;
            long cool = base << Math.min(a.strikes - 1, 5);
            if (cool > 60L * 60 * 1000) cool = 60L * 60 * 1000;
            a.coolUntil = System.currentTimeMillis() + cool;
        }
        save(c, list);
    }

    /** 判断一个响应体是不是「账号不可用、该换下一个」。 */
    static boolean looksDead(String body) {
        if (body == null) return false;
        return body.contains("100002") || body.contains("020002")
                || body.contains("登录已失效") || body.contains("session无效");
    }

    static boolean looksQuota(String body) {
        if (body == null) return false;
        return body.contains("余额不足") || body.contains("积分不足")
                || body.contains("quota") && body.contains("exhaust");
    }
}
