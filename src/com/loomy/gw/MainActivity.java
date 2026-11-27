package com.loomy.gw;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {

    private TextView status, addr, usage, models, result, points, checkin;
    private EditText portIn, keyIn, sessionIn, promptIn, phoneIn, codeIn, labelIn;
    private TextView loginMsg;
    private LinearLayout poolBox;
    private Spinner modelSpinner;
    private ArrayAdapter<String> modelAdapter;
    private Button toggle;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int originPort;

    private static final int C_BG = Color.parseColor("#FFFBFE");
    private static final int C_TXT = Color.parseColor("#1D1B20");
    private static final int C_MUTED = Color.parseColor("#49454F");
    private static final int C_PRIMARY = Color.parseColor("#0B57D0");
    private static final int C_CARD = Color.parseColor("#FFFFFF");
    private static final int C_FIELD = Color.parseColor("#F3EDF7");

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(24), dp(18), dp(24));
        root.setBackgroundColor(C_BG);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Loomy 网关");
        title.setTextSize(26);
        title.setTextColor(C_TXT);
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("把讯飞 Loomy 的额度变成本机 OpenAI 兼容 API");
        sub.setTextSize(13);
        sub.setTextColor(C_MUTED);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        // ---- 状态
        section(root, "状态");
        status = card(root, "运行状态", "未启动");
        addr = card(root, "接口地址", "http://127.0.0.1:" + Prefs.port(this) + "/v1");
        usage = card(root, "已转发请求", "0");
        points = card(root, "积分", "点「刷新积分」获取");
        checkin = card(root, "今日签到", "自动签到时每小时检查一次");
        LinearLayout prow = row(root);
        Button ptsBtn = button(prow, "刷新积分", false);
        Button cinBtn = button(prow, "立即签到", true);
        ptsBtn.setOnClickListener(v -> doPoints(false));
        cinBtn.setOnClickListener(v -> doPoints(true));

        LinearLayout row1 = row(root);
        toggle = button(row1, "启动网关", true);
        Button copyAddr = button(row1, "复制地址", false);
        toggle.setOnClickListener(v -> {
            if (GatewayService.running) {
                stopGateway();
            } else {
                if (!saveSettings(false)) return;
                startGateway();
            }
            ui.postDelayed(this::refresh, 400);
        });
        copyAddr.setOnClickListener(v -> copy("http://127.0.0.1:" +
                (GatewayService.running ? GatewayService.activePort : Prefs.port(this)) + "/v1"));

        // ---- 设置（统一保存）
        section(root, "设置");
        portIn = field(root, "端口（默认 1025，被占用自动顺延）", String.valueOf(Prefs.port(this)), InputType.TYPE_CLASS_NUMBER);

        TextView kl = label(root, "API Key（客户端填这串，留空保存时自动生成）");
        LinearLayout kr = row(root);
        keyIn = new EditText(this);
        keyIn.setText(Prefs.key(this));
        keyIn.setSingleLine(true);
        keyIn.setTextSize(13);
        keyIn.setBackgroundColor(C_FIELD);
        keyIn.setPadding(dp(12), dp(8), dp(12), dp(8));
        kr.addView(keyIn, weight(1));
        Button gen = smallButton(kr, "生成");
        gen.setOnClickListener(v -> { keyIn.setText(Prefs.generate(this)); toast("已填入新 Key，记得点保存"); });
        Button copyKey = smallButton(kr, "复制");
        copyKey.setOnClickListener(v -> copy(keyIn.getText().toString().trim()));

        // ---- 账号池
        section(root, "账号池（轮换使用，出问题自动换下一个）");
        poolBox = new LinearLayout(this);
        poolBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(poolBox);

        label(root, "粘贴 session（32 位）加入账号池");
        sessionIn = new EditText(this);
        sessionIn.setSingleLine(false);
        sessionIn.setMinLines(2);
        sessionIn.setTextSize(13);
        sessionIn.setBackgroundColor(C_FIELD);
        sessionIn.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.addView(sessionIn);
        labelIn = field(root, "备注（可选，比如「手机2」）", "", InputType.TYPE_CLASS_TEXT);

        final android.widget.CheckBox keep = new android.widget.CheckBox(this);
        keep.setText("常驻后台（开机自启，杀掉后自动拉起）");
        keep.setTextSize(13);
        keep.setChecked(Prefs.autoStart(this));
        root.addView(keep);

        final android.widget.CheckBox auto = new android.widget.CheckBox(this);
        auto.setText("每日自动签到");
        auto.setTextSize(13);
        auto.setChecked(Prefs.autoCheckIn(this));
        root.addView(auto);
        keep.setOnCheckedChangeListener((v, on) -> Prefs.setAutoStart(this, on));
        auto.setOnCheckedChangeListener((v, on) -> Prefs.setAutoCheckIn(this, on));

        Button save = button(root, "保存设置", true);
        save.setOnClickListener(v -> saveSettings(true));

        // ---- 短信登录
        section(root, "短信登录（拿 session，不必知道密码）");
        phoneIn = field(root, "手机号", "", InputType.TYPE_CLASS_PHONE);
        codeIn = field(root, "验证码", "", InputType.TYPE_CLASS_NUMBER);
        LinearLayout row3 = row(root);
        Button sendBtn = button(row3, "发送验证码", true);
        Button logBtn = button(row3, "登录", false);
        loginMsg = new TextView(this);
        loginMsg.setTextSize(12);
        loginMsg.setTextColor(C_MUTED);
        loginMsg.setPadding(0, dp(6), 0, 0);
        root.addView(loginMsg);
        final String[] msgid = {""};
        sendBtn.setOnClickListener(v -> {
            final String phone = phoneIn.getText().toString().trim();
            if (phone.length() < 11) { toast("填 11 位手机号"); return; }
            loginMsg.setText("发送中…");
            new Thread(() -> {
                try {
                    String body = Sign.post("/login/phone/sendMsgCode", Sign.sendMsgBody(phone), 30000);
                    String id = jsonField(body, "msgid");
                    if (id == null) id = jsonField(body, "msgId");
                    msgid[0] = id == null ? "" : id;
                    final String show = id == null
                            ? "发码失败：" + cut(body)
                            : "验证码已发送，msgid=" + id.substring(0, Math.min(8, id.length())) + "… 请查收短信";
                    ui.post(() -> loginMsg.setText(show));
                } catch (Exception e) { ui.post(() -> loginMsg.setText("发码失败：" + e.getMessage())); }
            }).start();
        });
        logBtn.setOnClickListener(v -> {
            final String phone = phoneIn.getText().toString().trim();
            final String code = codeIn.getText().toString().trim();
            loginMsg.setText("登录中…");
            new Thread(() -> {
                try {
                    String body = Sign.post("/login/phone/checkCode", Sign.checkCodeBody(phone, code, msgid[0]), 30000);
                    String session = jsonField(body, "session");
                    if (session == null) { ui.post(() -> loginMsg.setText("登录失败：" + cut(body))); return; }
                    Prefs.setSession(this, session);
                    final String lbl = labelIn == null ? "" : labelIn.getText().toString().trim();
                    boolean added = Accounts.add(this, lbl.isEmpty() ? ("手机" + phone.substring(Math.max(0, phone.length() - 4))) : lbl, session);
                    ui.post(() -> {
                        sessionIn.setText(session);
                        renderPool();
                        loginMsg.setText("登录成功，已" + (added ? "加入" : "存在于") + "账号池（" + session.length() + " 位）");
                        toast("已登录并入池");
                    });
                } catch (Exception e) { ui.post(() -> loginMsg.setText("登录失败：" + e.getMessage())); }
            }).start();
        });

        // ---- 测试
        section(root, "测试");
        label(root, "模型（启动后自动从 /v1/models 拉取）");
        modelAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, new java.util.ArrayList<>());
        modelSpinner = new Spinner(this);
        modelSpinner.setAdapter(modelAdapter);
        modelSpinner.setBackgroundColor(C_FIELD);
        root.addView(modelSpinner);
        promptIn = field(root, "提问", "只回复四个字：连接成功", InputType.TYPE_CLASS_TEXT);

        LinearLayout row2 = row(root);
        Button testBtn = button(row2, "测试模型", true);
        Button modelsBtn = button(row2, "刷新模型", false);
        testBtn.setOnClickListener(v -> runTest(false));
        modelsBtn.setOnClickListener(v -> loadModels());

        models = new TextView(this);
        models.setTextSize(12);
        models.setTextColor(C_MUTED);
        models.setPadding(0, dp(8), 0, 0);
        root.addView(models);

        result = new TextView(this);
        result.setTextSize(13);
        result.setTextColor(C_TXT);
        result.setPadding(dp(12), dp(10), dp(12), dp(10));
        result.setBackgroundColor(C_CARD);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        result.setLayoutParams(rlp);
        result.setText("还没测试过。先启动网关，再点「测试模型」。");
        root.addView(result);

        TextView hint = new TextView(this);
        hint.setText("\n客户端配置\nBase URL  http://127.0.0.1:端口/v1\nAPI Key   上面那串\n\n启动后可直接回桌面，通知栏保留常驻通知。");
        hint.setTextSize(12);
        hint.setTextColor(C_MUTED);
        root.addView(hint);

        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 33) {
            try { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1); } catch (Exception ignored) { }
        }
        renderPool();
        if (Prefs.autoStart(this)) startGateway();
    }

    /** 统一保存：端口 / Key / session 一起落盘；running 时改端口会自动重启。 */
    private boolean saveSettings(boolean notify) {
        int p;
        try { p = Integer.parseInt(portIn.getText().toString().trim()); }
        catch (Exception e) { toast("端口必须是数字"); return false; }
        if (p < 1024 || p > 65535) { toast("端口范围 1024-65535"); return false; }
        String k = keyIn.getText().toString().trim();
        Prefs.setPort(this, p);
        Prefs.setKey(this, k.isEmpty() ? Prefs.generate(this) : k);
        String typed = sessionIn.getText().toString().trim();
        if (!typed.isEmpty()) { Accounts.add(this, labelIn == null ? "" : labelIn.getText().toString().trim(), typed); sessionIn.setText(""); }
        keyIn.setText(Prefs.key(this));
        renderPool();
        refresh();
        if (GatewayService.running && p != GatewayService.activePort) {
            stopGateway();
            ui.postDelayed(this::startGateway, 600);
        }
        if (notify) toast("设置已保存");
        return true;
    }

    /** 停网关：必须用 startService 把 ACTION_STOP 送进 onStartCommand（stopService 会丢掉 action）。 */
    private void stopGateway() {
        try {
            startService(new Intent(this, GatewayService.class).setAction(GatewayService.ACTION_STOP));
        } catch (Exception e) {
            stopService(new Intent(this, GatewayService.class));
        }
        GatewayService.running = false;
        GatewayService.activePort = 0;
        ui.postDelayed(this::refresh, 300);
    }

    /** 查积分 / 签到，结果写进卡片。 */
    private void doPoints(boolean checkIn) {
        Accounts.Acc acc = Accounts.pick(this);
        if (acc == null) { toast("账号池是空的，先登录"); return; }
        final String session = acc.session;
        points.setText("查询中…");
        if (checkIn) checkin.setText("签到中…");
        new Thread(() -> {
            try {
                if (checkIn) {
                    String body = Api.checkIn(session);
                    String already = GatewayService.field(body, "alreadyProcessed");
                    String grant = GatewayService.field(body, "registerReward");
                    final String msg = ("true".equals(already))
                            ? "今日已签到" : ("签到成功" + (grant != null ? "  +" + grant : ""));
                    ui.post(() -> { checkin.setText(msg); checkin.setTextColor(Color.parseColor("#146C2E")); });
                }
                String q = Api.quota(session);
                String bal = GatewayService.field(q, "balance");
                String daily = GatewayService.field(q, "dailyBalance");
                String avail = GatewayService.field(q, "availableBalance");
                final String txt = "余额 " + (bal == null ? "-" : bal)
                        + "\n每日 " + (daily == null ? "-" : daily)
                        + "\n可用 " + (avail == null ? "-" : avail);
                ui.post(() -> points.setText(txt));
            } catch (Exception e) {
                final String m = String.valueOf(e.getMessage());
                ui.post(() -> points.setText("失败：" + m));
            }
        }).start();
    }

    /** 重画账号池列表。 */
    private void renderPool() {
        if (poolBox == null) return;
        poolBox.removeAllViews();
        java.util.List<Accounts.Acc> list = Accounts.all(this);
        if (list.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("还没有账号，先短信登录或粘贴 session");
            t.setTextSize(12);
            t.setTextColor(C_MUTED);
            poolBox.addView(t);
            return;
        }
        long now = System.currentTimeMillis();
        for (Accounts.Acc a : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundColor(C_CARD);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            row.setLayoutParams(lp);

            TextView name = new TextView(this);
            name.setTextSize(14);
            name.setTextColor(C_TXT);
            String state;
            if (Accounts.looksDead(a.error)) state = "登录失效";
            else if (a.coolUntil > now) state = "冷却中 " + ((a.coolUntil - now) / 60000 + 1) + " 分钟";
            else if (a.error != null && !a.error.isEmpty()) state = a.error;
            else state = "正常";
            name.setText(a.label + "  ·  " + state);
            row.addView(name);

            TextView meta = new TextView(this);
            meta.setTextSize(11);
            meta.setTextColor(C_MUTED);
            meta.setText(a.session.substring(0, Math.min(8, a.session.length())) + "…  ·  已用 " + a.used + " 次");
            row.addView(meta);

            LinearLayout acts = new LinearLayout(this);
            acts.setOrientation(LinearLayout.HORIZONTAL);
            Button del = smallButton(acts, "删除");
            del.setOnClickListener(v -> { Accounts.remove(this, a.id); renderPool(); toast("已删除 " + a.label); });
            Button test = smallButton(acts, "查询");
            test.setOnClickListener(v -> queryAccount(a));
            row.addView(acts);
            poolBox.addView(row);
        }
    }

    /** 单独查某个账号的积分，顺带验证它是否还活着。 */
    private void queryAccount(Accounts.Acc a) {
        points.setText("查询 " + a.label + " …");
        new Thread(() -> {
            try {
                String q = Api.quota(a.session);
                String bal = GatewayService.field(q, "balance");
                String daily = GatewayService.field(q, "dailyBalance");
                String avail = GatewayService.field(q, "availableBalance");
                if (bal == null && Accounts.looksDead(q)) {
                    Accounts.markError(this, a.id, "登录失效", false);
                    ui.post(() -> { points.setText(a.label + "：登录失效"); renderPool(); });
                    return;
                }
                final String txt = a.label + "\n余额 " + (bal == null ? "-" : bal)
                        + " · 每日 " + (daily == null ? "-" : daily)
                        + " · 可用 " + (avail == null ? "-" : avail);
                ui.post(() -> points.setText(txt));
            } catch (Exception e) {
                final String m = String.valueOf(e.getMessage());
                ui.post(() -> points.setText(a.label + " 查询失败：" + m));
            }
        }).start();
    }

    private void startGateway() {
        Intent i = new Intent(this, GatewayService.class).setAction(GatewayService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i); else startService(i);
    }

    /** GET /v1/models 或 POST /v1/chat/completions，全部经由本机网关，顺带验证 Key。 */
    private void runTest(boolean listOnly) {
        final int port = GatewayService.running ? GatewayService.activePort : Prefs.port(this);
        final String key = Prefs.key(this);
        final String model = modelSpinner.getSelectedItem() == null ? "" : modelSpinner.getSelectedItem().toString();
        final String prompt = promptIn.getText().toString().trim();
        result.setText("请求中…");
        if (listOnly) models.setText("");
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                if (!GatewayService.running) throw new IllegalStateException("网关没启动，先点「启动网关」");
                {
                    String payload = "{\"model\":\"" + model + "\",\"messages\":[{\"role\":\"user\",\"content\":"
                            + quote(prompt) + "}],\"stream\":false}";
                    String body = http("POST", port, key, "/v1/chat/completions", payload);
                    String content = jsonField(body, "content");
                    final String msg = content != null ? content
                            : (body.contains("\"error\"") ? "失败：" + cut(body) : cut(body));
                    final String raw = cut(body);
                    ui.post(() -> result.setText("模型：" + model
                            + "\n提问：" + prompt
                            + "\n耗时：" + (System.currentTimeMillis() - t0) + " ms"
                            + "\n\n返回：\n" + msg + (content == null ? "\n--- 原始响应 ---\n" + raw : "")));
                }
            } catch (Exception e) {
                final String m = String.valueOf(e.getMessage());
                ui.post(() -> result.setText("失败：" + m));
            }
        }).start();
    }

    /** 从 /v1/models 拉取模型，填进下拉框（不需要用户知道模型 ID）。 */
    private void loadModels() {
        final int port = GatewayService.running ? GatewayService.activePort : Prefs.port(this);
        final String key = Prefs.key(this);
        models.setText("拉取模型中…");
        new Thread(() -> {
            try {
                if (!GatewayService.running) throw new IllegalStateException("网关没启动，先点「启动网关」");
                String body = http("GET", port, key, "/v1/models", null);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
                final java.util.List<String> ids = new java.util.ArrayList<>();
                while (m.find()) ids.add(m.group(1));
                ui.post(() -> {
                    modelAdapter.clear();
                    modelAdapter.addAll(ids);
                    modelAdapter.notifyDataSetChanged();
                    models.setText(ids.isEmpty() ? "没拉到模型：" + cut(body)
                            : "已加载 " + ids.size() + " 个模型，下拉选择即可");
                });
            } catch (Exception e) {
                final String msg = String.valueOf(e.getMessage());
                ui.post(() -> models.setText("拉取失败：" + msg));
            }
        }).start();
    }

    private String http(String method, int port, String key, String path, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(10000);
        c.setReadTimeout(120000);
        c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("Content-Type", "application/json");
        if (body != null) { c.setDoOutput(true); c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (is != null) { byte[] b = new byte[4096]; int n; while ((n = is.read(b)) > 0) buf.write(b, 0, n); }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String jsonField(String json, String field) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "\"" + field + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
            if (m.find()) return m.group(1).replace("\\n", "\n").replace("\\\"", "\"");
        } catch (Exception ignored) { }
        return null;
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private static String cut(String s) { return s.length() > 600 ? s.substring(0, 600) + "…" : s; }

    @Override protected void onResume() { super.onResume(); ui.postDelayed(this::refresh, 300); ui.postDelayed(this::renderPool, 200); ui.postDelayed(() -> { if (!Accounts.all(this).isEmpty()) doPoints(false); }, 600); }
    @Override protected void onDestroy() { super.onDestroy(); ui.removeCallbacksAndMessages(null); }

    private void refresh() {
        boolean on = GatewayService.running;
        status.setText(on ? "运行中 · 端口 " + GatewayService.activePort : "未启动"
                + (GatewayService.lastError.isEmpty() ? "" : " · " + GatewayService.lastError));
        status.setTextColor(Color.parseColor(on ? "#146C2E" : "#B3261E"));
        addr.setText("http://127.0.0.1:" + (on ? GatewayService.activePort : Prefs.port(this)) + "/v1");
        usage.setText(String.valueOf(GatewayService.requests));
        if (!GatewayService.pointsText.isEmpty()) points.setText(GatewayService.pointsText);
        if (!GatewayService.checkInText.isEmpty()) checkin.setText(GatewayService.checkInText);
        toggle.setText(on ? "停止网关" : "启动网关");
        if (on && modelAdapter != null && modelAdapter.getCount() == 0) loadModels();
        toggle.setBackgroundColor(on ? Color.parseColor("#B3261E") : C_PRIMARY);
        if (on) ui.postDelayed(this::refresh, 1000);
    }

    // ---- small layout helpers
    private void section(LinearLayout p, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(C_PRIMARY);
        t.setPadding(0, dp(18), 0, dp(6));
        p.addView(t);
    }

    private TextView label(LinearLayout p, String text) {
        TextView l = new TextView(this);
        l.setText(text);
        l.setTextSize(12);
        l.setTextColor(C_MUTED);
        l.setPadding(0, dp(10), 0, dp(4));
        p.addView(l);
        return l;
    }

    private TextView card(LinearLayout parent, String label, String value) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(10));
        box.setBackgroundColor(C_CARD);
        TextView l = new TextView(this);
        l.setText(label); l.setTextSize(11); l.setTextColor(Color.parseColor("#79747E"));
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(16); v.setTextColor(C_TXT);
        box.addView(l); box.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        box.setLayoutParams(lp);
        parent.addView(box);
        return v;
    }

    private LinearLayout row(LinearLayout p) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        p.addView(r);
        return r;
    }

    private static LinearLayout.LayoutParams weight(int w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.weight = w;
        lp.rightMargin = 8;
        return lp;
    }

    private Button button(LinearLayout rowOrRoot, String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(primary ? Color.WHITE : C_PRIMARY);
        b.setBackgroundColor(primary ? C_PRIMARY : C_FIELD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lp.setMargins(dp(3), dp(6), dp(3), dp(6));
        b.setLayoutParams(lp);
        rowOrRoot.addView(b);
        return b;
    }

    private Button smallButton(LinearLayout row, String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setTextColor(C_PRIMARY);
        b.setBackgroundColor(C_FIELD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(40));
        lp.leftMargin = dp(4);
        b.setLayoutParams(lp);
        row.addView(b);
        return b;
    }

    private EditText field(LinearLayout parent, String label, String value, int type) {
        label(parent, label);
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setTextSize(14);
        e.setBackgroundColor(C_FIELD);
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        parent.addView(e);
        return e;
    }

    private void copy(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("loomy", s));
        toast("已复制");
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }
}
