package com.loomy.gw;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** 直接访问上游（带 session），用于积分查询与每日签到。 */
final class Api {
    static final String UPSTREAM = "https://loomyad.xunfei.cn/api/v1";

    static String call(String session, String path, String method, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(UPSTREAM + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("Authorization", "Bearer " + session);
        c.setRequestProperty("token", session);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("traceparent", "00-" + hex(16) + "-" + hex(8) + "-01");
        c.setRequestProperty("loomy-version", "0.9.39");
        c.setRequestProperty("User-Agent", "loomy-gw-android/1.0");
        if ("POST".equals(method)) {
            c.setDoOutput(true);
            OutputStream os = c.getOutputStream();
            os.write((body == null ? "{}" : body).getBytes(StandardCharsets.UTF_8));
            os.close();
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (is != null) { byte[] b = new byte[4096]; int n; while ((n = is.read(b)) > 0) buf.write(b, 0, n); }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    /** GET /points/records?pageSize=1 → {balance, dailyBalance, availableBalance}. */
    static String quota(String session) throws Exception {
        return call(session, "/points/records?record_type=all&pageNo=1&pageSize=1", "GET", null);
    }

    /** POST /points/first-login → 每日签到（幂等，重复调用返回 alreadyProcessed）。 */
    static String checkIn(String session) throws Exception {
        return call(session, "/points/first-login", "POST", "{}");
    }

    private static String hex(int bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes; i++) sb.append(String.format("%02x", (int) (Math.random() * 256)));
        return sb.toString();
    }
}
