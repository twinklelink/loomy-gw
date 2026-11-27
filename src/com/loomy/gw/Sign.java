package com.loomy.gw;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 讯飞账号服务的 AK/SK 签名 + 极简 POST。 */
final class Sign {
    static final String BASE = "https://account.xfinfr.com";
    static final String AK = "2thryby66wxi53sk";
    static final String SK = "zsak6eadrbawz683wf5r3m2snrwj868r";
    static final String APPID = "GM3LOOMY";

    static String b64(byte[] b) {
        return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
    }

    static String md5B64(String s) throws Exception {
        if (s == null || s.isEmpty()) return "";
        return b64(MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    static String hmac(String secret, String msg) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        return b64(mac.doFinal(msg.getBytes(StandardCharsets.UTF_8)));
    }

    /** {"base":{…},"param":{…}} 请求体，返回原始 JSON。 */
    static String post(String path, String body, int timeoutMs) throws Exception {
        String date = httpDate();
        String nonce = UUID.randomUUID().toString();
        String md5 = md5B64(body);
        String canonical = String.join("\n", "POST", path, "", md5, "application/json", date, nonce, "", "");
        String sig = hmac(SK, canonical);

        HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000);
        c.setReadTimeout(timeoutMs);
        c.setDoOutput(true);
        c.setRequestProperty("Authorization", "account " + AK + ":" + sig);
        c.setRequestProperty("Date", date);
        c.setRequestProperty("Nonce", nonce);
        c.setRequestProperty("Content-Type", "application/json");
        if (!md5.isEmpty()) c.setRequestProperty("Content-MD5", md5);
        OutputStream os = c.getOutputStream();
        os.write(body.getBytes(StandardCharsets.UTF_8));
        os.close();

        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (is != null) { byte[] b = new byte[4096]; int n; while ((n = is.read(b)) > 0) buf.write(b, 0, n); }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String httpDate() {
        SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        return f.format(new Date());
    }

    /** 账号服务要求的 base 段（设备指纹）。 */
    static String base() {
        return "\"appid\":\"" + APPID + "\",\"modelid\":\"Web\",\"version\":\"1.0.0\","
                + "\"devid\":\"web\",\"ua\":\"Loomy|Desktop|Electron|macOS\","
                + "\"traceid\":\"" + UUID.randomUUID().toString().replace("-", "") + "\"";
    }

    static String sendMsgBody(String phone) {
        return "{\"base\":{" + base() + "},\"param\":{\"ccode\":\"86\",\"phone\":\"" + phone + "\",\"expire\":300}}";
    }

    static String checkCodeBody(String phone, String code, String msgid) {
        return "{\"base\":{" + base() + "},\"param\":{\"ccode\":\"86\",\"phone\":\"" + phone
                + "\",\"mcode\":\"" + code + "\",\"msgid\":\"" + msgid + "\",\"expire\":1209600}}";
    }
}
