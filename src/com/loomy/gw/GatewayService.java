package com.loomy.gw;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class GatewayService extends Service {

    public static final String ACTION_START = "com.loomy.gw.START";
    public static final String ACTION_STOP = "com.loomy.gw.STOP";
    private static final String CHANNEL = "loomy_gw";
    private static final String UPSTREAM = "https://loomyad.xunfei.cn/api/v1";

    static volatile boolean running = false;
    static volatile int activePort = 0;
    static volatile String lastError = "";
    static volatile long requests = 0;
    // 最近一次拿到的积分情况（UI 直接读）
    static volatile String pointsText = "";
    static volatile String checkInText = "";
    static volatile boolean checkedInToday = false;

    private ServerSocket server;
    private Thread acceptor;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onDestroy() {
        stopGateway();
        super.onDestroy();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopGateway();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundNotification();
        startGateway();
        startCheckInLoop();
        return START_STICKY;
    }

    private void startForegroundNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Loomy 网关", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setContentTitle("Loomy 网关运行中")
                .setContentText("http://127.0.0.1:" + Prefs.port(this) + "/v1" + (pointsText.isEmpty() ? "" : " · " + pointsText))
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setOngoing(true);
        startForeground(1, b.build());
    }

    /** 常驻线程：每小时看一次，跨天后自动签到并刷新积分。 */
    private void startCheckInLoop() {
        if (checkInThread != null && checkInThread.isAlive()) return;
        checkInThread = new Thread(() -> {
            while (true) {
                try {
                    Accounts.Acc acc = Accounts.pick(this);
                    String session = acc == null ? "" : acc.session;
                    if (!session.isEmpty()) {
                        refreshPoints(session);
                        if (Prefs.autoCheckIn(this) && !checkedInToday) {
                            doCheckIn(session);
                        }
                    }
                } catch (Exception e) {
                    lastError = String.valueOf(e.getMessage());
                }
                try { Thread.sleep(60L * 60L * 1000L); } catch (InterruptedException e) { return; }
            }
        }, "loomy-checkin");
        checkInThread.setDaemon(true);
        checkInThread.start();
    }

    private Thread checkInThread;

    private static String today() { return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()); }

    private void refreshPoints(String session) {
        try {
            String body = Api.quota(session);
            String bal = field(body, "balance");
            String daily = field(body, "dailyBalance");
            String avail = field(body, "availableBalance");
            pointsText = "余额 " + nz(bal) + " · 每日 " + nz(daily) + " · 可用 " + nz(avail);
        } catch (Exception e) {
            pointsText = "积分获取失败：" + e.getMessage();
        }
    }

    private void doCheckIn(String session) {
        try {
            String body = Api.checkIn(session);
            boolean already = "true".equals(field(body, "alreadyProcessed"));
            checkedInToday = true;
            Prefs.setLastCheckIn(this, today());
            String grant = field(body, "registerReward");
            checkInText = already ? "今日已签到（无需重复）"
                    : ("签到成功" + (grant != null ? " +" + grant : ""));
            refreshPoints(session);
        } catch (Exception e) {
            checkInText = "签到失败：" + e.getMessage();
        }
    }

    /** 从 JSON 里抠一个标量字段。 */
    static String field(String json, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + name + "\"\\s*:\\s*(true|false|null|-?[0-9]+|\"([^\"]*)\")").matcher(json);
        if (m.find()) {
            String v = m.group(1);
            return v.startsWith("\"") ? v.replace("\"", "") : v;
        }
        return null;
    }

    private static String nz(String v) { return v == null ? "-" : v; }

    private synchronized void startGateway() {
        if (running) return;
        lastError = "";
        int want = Prefs.port(this);
        String session = Prefs.session(this).trim();
        String key = Prefs.key(this).trim();
        for (int p = want; p <= want + 20; p++) {
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress("127.0.0.1", p));
                server = ss;
                activePort = p;
                break;
            } catch (IOException e) {
                lastError = "端口 " + p + " 被占用";
            }
        }
        if (server == null) { running = false; lastError = "没有可用端口（" + want + "-" + (want + 20) + "）"; return; }
        running = true;
        acceptor = new Thread(() -> {
            while (running) {
                try {
                    Socket s = server.accept();
                    new Thread(() -> handle(s, key)).start();
                } catch (IOException e) {
                    if (running) lastError = e.getMessage();
                    break;
                }
            }
        }, "loomy-accept");
        acceptor.start();
    }

    private synchronized void stopGateway() {
        running = false;
        activePort = 0;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        server = null;
    }

    /** One proxied request: speaks HTTP/1.1 to the client, HTTPS to the upstream. */
    private void handle(Socket socket, String key) {
        try (Socket s = socket) {
            s.setSoTimeout(300000);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] first = lines[0].split(" ");
            if (first.length < 3) return;
            String method = first[0];
            String path = first[1];
            Map<String, String> hdrs = new LinkedHashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0) hdrs.put(lines[i].substring(0, c).trim().toLowerCase(Locale.ROOT), lines[i].substring(c + 1).trim());
            }
            int len = 0;
            try { len = Integer.parseInt(hdrs.getOrDefault("content-length", "0")); } catch (Exception ignored) { }
            byte[] body = readBody(in, len);

            if (!path.startsWith("/v1/")) {
                byte[] msg = ("{\"ok\":true,\"service\":\"loomy-gw\",\"port\":" + activePort
                        + ",\"requests\":" + requests + ",\"upstream\":\"" + UPSTREAM + "\"}").getBytes(StandardCharsets.UTF_8);
                respond(out, 200, "application/json", msg);
                return;
            }
            String auth = hdrs.getOrDefault("authorization", "");
            String given = auth.startsWith("Bearer ") ? auth.substring(7).trim() : auth.trim();
            if (key != null && !key.isEmpty() && !key.equals(given)) {
                respond(out, 401, "application/json",
                        "{\"error\":{\"message\":\"invalid api key\",\"type\":\"invalid_request_error\"}}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            List<Accounts.Acc> pool = Accounts.all(this);
            if (pool.isEmpty()) {
                respond(out, 503, "application/json",
                        "{\"error\":{\"message\":\"账号池为空：先登录或粘贴 session\",\"type\":\"server_error\"}}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            requests++;
            proxyWithPool(method, path, hdrs, body, out);
        } catch (Exception e) {
            lastError = String.valueOf(e.getMessage());
        }
    }

    /** 账号池轮换：坏号标记冷却，换下一个；流式响应一旦开始就只认当前账号。 */
    private void proxyWithPool(String method, String path, Map<String, String> hdrs,
                               byte[] body, OutputStream out) throws IOException {
        int attempts = Math.min(Accounts.all(this).size(), 8);
        for (int i = 0; i < attempts; i++) {
            Accounts.Acc acc = Accounts.pick(this);
            if (acc == null) break;
            try {
                boolean ok = proxyOnce(method, path, hdrs, body, acc.session, out, acc);
                if (ok) { Accounts.markOk(this, acc.id); return; }
                // 失败且还没写响应：换下一个账号
            } catch (IOException e) {
                Accounts.markError(this, acc.id, e.getMessage(), false);
            }
        }
        respond(out, 502, "application/json",
                "{\"error\":{\"message\":\"所有账号都不可用，请检查登录态\",\"type\":\"upstream_error\"}}".getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 单次转发。返回 false 表示「账号问题、可以换号重试」（仅在还没向客户端写字节时）。
     */
    private boolean proxyOnce(String method, String path, Map<String, String> hdrs, byte[] body,
                              String session, OutputStream out, Accounts.Acc acc) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(UPSTREAM + path.substring(3)).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(600000);
        conn.setDoInput(true);
        conn.setRequestProperty("Authorization", "Bearer " + session);
        conn.setRequestProperty("token", session);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Content-Type", hdrs.getOrDefault("content-type", "application/json"));
        conn.setRequestProperty("traceparent", "00-" + UUID.randomUUID().toString().replace("-", "")
                + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16) + "-01");
        conn.setRequestProperty("loomy-version", "0.9.39");
        conn.setRequestProperty("User-Agent", "loomy-gw-android/1.0");
        if (body.length > 0) { conn.setDoOutput(true); conn.getOutputStream().write(body); }

        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (is == null) { return false; }
        boolean SSE = "text/event-stream".equalsIgnoreCase(conn.getContentType());
        if (SSE) {
            writeHead(out, code, conn.getContentType(), -1, true);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) { out.write(buf, 0, n); out.flush(); }
            is.close();
            return true;
        }
        // 非流式：整段读完，判断是不是账号级错误，再决定要不要换号
        java.io.ByteArrayOutputStream keep = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) keep.write(buf, 0, n);
        is.close();
        String text = new String(keep.toByteArray(), StandardCharsets.UTF_8);
        if (Accounts.looksDead(text)) {
            Accounts.markError(this, acc.id, "登录已失效", false);
            return false;
        }
        if (Accounts.looksQuota(text)) {
            Accounts.markError(this, acc.id, "额度用尽", true);
            return false;
        }
        writeHead(out, code, conn.getContentType(), keep.size(), false);
        out.write(keep.toByteArray());
        out.flush();
        return true;
    }

    private static void writeHead(OutputStream out, int code, String type, long len, boolean sse) throws IOException {
        StringBuilder h = new StringBuilder("HTTP/1.1 " + code + " " + (code == 200 ? "OK" : "Status") + "\r\n");
        h.append("Content-Type: ").append(type == null ? "application/json" : type).append("\r\n");
        h.append("X-Gateway: loomy-gw\r\n");
        if (sse) h.append("Cache-Control: no-cache\r\n");
        if (len >= 0) h.append("Content-Length: ").append(len).append("\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static void respond(OutputStream out, int code, String type, byte[] body) throws IOException {
        String h = "HTTP/1.1 " + code + " Status\r\nContent-Type: " + type
                + "; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int c, state = 0;
        while ((c = in.read()) >= 0) {
            buf.write(c);
            if (c == '\r' && (state == 0 || state == 2)) state++;
            else if (c == '\n' && (state == 1 || state == 3)) { state++; if (state == 4) break; }
            else state = 0;
        }
        return buf.size() == 0 ? null : new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readBody(InputStream in, int len) throws IOException {
        byte[] body = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(body, off, len - off);
            if (n < 0) break;
            off += n;
        }
        return body;
    }
}
