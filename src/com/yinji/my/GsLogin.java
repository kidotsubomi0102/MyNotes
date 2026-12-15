package com.yinji.my;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;

/**
 * 全球版 SDK（BSGameSDK）邮箱登录 + PlayerLogin，全在手机上完成。
 *
 * <p>协议来自游戏内 com.gs.android.* 的字节码，参数取值来自资源：
 * appid=19625、serverid=18762、merchantid=1045、one_appkey、channel_id=100（getAssetsChannel）。
 *
 * <pre>
 * 1) POST {origin}/gapi/client/rsa     -> rsa_key + hash(salt)
 * 2) POST {origin}/gapi/client/login   -> uid / access_key / id_token
 *    pwd = base64(RSA_PKCS1(salt + 明文密码))，sign = md5(排序后所有 value 拼接 + appKey)
 * 3) gRPC-Web /app.playerlogin.PlayerLoginService/PlayerLogin -> player 凭证
 * </pre>
 */
public final class GsLogin {

    public static final String APP_KEY = "4c8bb7646ec442448930551bb2294dfe";
    public static final String GAME_ID = "19625";
    public static final String SERVER_ID = "18762";
    public static final String MERCHANT_ID = "1045";
    public static final String CHANNEL_ID = "100";
    public static final String SDK_VER = "1.25.0";
    public static final String APP_VER = "1.3.1";
    public static final String PKG = "com.bilibili.sirius.official";
    public static final int GLOBAL_CHANNEL_ID = 2005;
    public static final int BRAND_ID = 5;
    public static final int AREA_ID = 6;

    public static final String[] ORIGINS = {
            "https://l12-sdk-login-intl.biligame.net",
            "https://l11-sdk-login-intl.biligame.net",
            "https://l13-sdk-login-intl.biligame.net",
    };

    public static final class SdkSession {
        public String origin = "";
        public String uid = "";
        public String accessKey = "";
        public String idToken = "";
        public String mid = "";
    }

    public static final class PlayerSession {
        public String playerId = "";
        public String credential = "";
        public String deviceId = "";
        public long profileId;
        public boolean newUser;
        public String sdkUid = "";
    }

    public static final class LoginException extends Exception {
        public final int code;

        LoginException(String msg, int code) {
            super(msg);
            this.code = code;
        }
    }

    // ---------- 1/2：邮箱登录 ----------

    public static SdkSession sdkLogin(Context ctx, String email, String password) throws Exception {
        String udid = deviceId(ctx);
        String last = null;
        for (String origin : ORIGINS) {
            JSONObject rsa;
            try {
                rsa = post(origin, "/gapi/client/rsa", common(ctx, udid));
            } catch (Exception e) {
                last = e.getMessage();
                continue;
            }
            int code = rsa.optInt("code");
            if (code != 0) {
                last = "rsa:" + code + " " + rsa.optString("message");
                continue;
            }
            JSONObject data = rsa.optJSONObject("data");
            if (data == null) {
                last = "rsa:响应没有 data";
                continue;
            }
            String key = data.optString("rsa_key");
            String salt = data.optString("hash");
            if (key.isEmpty() || salt.isEmpty()) {
                last = "rsa:缺少 rsa_key/hash";
                continue;
            }
            Map<String, String> f = common(ctx, udid);
            f.put("user_id", email);
            f.put("pwd", encryptPassword(key, salt, password));
            JSONObject out = post(origin, "/gapi/client/login", f);
            int c2 = out.optInt("code");
            if (c2 != 0) throw new LoginException(describe(c2, out.optString("message")), c2);
            JSONObject sd = out.optJSONObject("data");
            if (sd == null) throw new LoginException("登录响应缺少 data", c2);
            SdkSession s = new SdkSession();
            s.origin = origin;
            s.uid = sd.optString("uid");
            s.accessKey = sd.optString("access_key");
            s.idToken = sd.optString("id_token");
            s.mid = sd.optString("mid");
            if (s.uid.isEmpty() || s.accessKey.isEmpty()) throw new LoginException("登录响应缺少 uid/access_key", c2);
            return s;
        }
        throw new LoginException("连不上登录服务" + (last == null ? "" : "：" + last), -1);
    }

    private static String describe(int code, String message) {
        String extra = message.isEmpty() ? "" : "（" + message + "）";
        switch (code) {
            case 500003: return "账号不存在";
            case 100001: return "签名校验失败";
            case 100002: return "账号或密码错误";
            case -400: return "请求被拒：参数错误";
            default: return "登录失败 " + code + extra;
        }
    }

    // ---------- 3：PlayerLogin ----------

    public static PlayerSession playerLogin(Context ctx, SdkSession s) throws Exception {
        PbOut uuid = new PbOut().str(2, deviceId(ctx));
        byte[] req = new PbOut()
                .str(1, s.uid)
                .str(2, s.accessKey)
                .str(4, Build.MODEL)
                .str(5, "Android " + Build.VERSION.RELEASE)
                .str(6, APP_VER)
                .msg(7, uuid)
                .str(8, PKG)
                .u32(10, GLOBAL_CHANNEL_ID)
                .u32(11, BRAND_ID)
                .u32(12, AREA_ID)
                .str(13, s.idToken)
                .toByteArray();

        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-platform", "android");
        h.put("x-client-version", APP_VER);
        h.put("x-player-bid", s.uid);

        Exception last = null;
        for (String host : Api.HOSTS) {
            byte[] resp;
            try {
                resp = Net.call(host, "/app.playerlogin.PlayerLoginService/PlayerLogin", req, h);
            } catch (Exception e) {
                last = e;
                continue;
            }
            PlayerSession p = new PlayerSession();
            p.sdkUid = s.uid;
            Pb pb = new Pb(resp);
            while (pb.next()) {
                if (pb.field == 1 && pb.wire == 2) {
                    Pb c = pb.sub();
                    while (c.next()) {
                        if (c.field == 1 && c.wire == 2) p.playerId = c.str();
                        else if (c.field == 2 && c.wire == 2) p.credential = c.str();
                        else if (c.field == 3 && c.wire == 2) p.deviceId = c.str();
                        else if (c.field == 4 && c.wire == 0) p.profileId = c.value;
                    }
                } else if (pb.field == 4 && pb.wire == 0) {
                    p.newUser = pb.value != 0;
                }
            }
            if (p.playerId.isEmpty() || p.credential.isEmpty()) {
                throw new LoginException("PlayerLogin 响应缺少凭证", -2);
            }
            return p;
        }
        throw last == null ? new LoginException("没有可用主机", -1) : last;
    }

    // ---------- 工具 ----------

    public static Map<String, String> common(Context ctx, String udid) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("game_id", GAME_ID);
        p.put("server_id", SERVER_ID);
        p.put("merchant_id", MERCHANT_ID);
        p.put("app_ver", APP_VER);
        p.put("sdk_ver", SDK_VER);
        p.put("channel_id", CHANNEL_ID);
        p.put("platform", "android");
        p.put("platform_type", "1");
        p.put("net", "wifi");
        p.put("operators", "0");
        p.put("model", Build.MODEL);
        p.put("pf_ver", Build.VERSION.RELEASE);
        p.put("udid", udid);
        int w = ctx.getResources().getDisplayMetrics().widthPixels;
        int h = ctx.getResources().getDisplayMetrics().heightPixels;
        p.put("dp", w + "*" + h);
        p.put("adid", "");
        p.put("lang", "zh_TW");
        p.put("sdk_log_type", "1");
        p.put("ad_ext", "");
        p.put("time_zone", "+08:00");
        p.put("isRoot", "0");
        p.put("web_code", "6");
        p.put("timestamp", String.valueOf(System.currentTimeMillis()));
        return p;
    }

    /** sign = md5(按 key 排序后拼接所有 value + appKey)，与 SDK 的 createLinkStringByValue 一致 */
    public static String sign(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : new TreeMap<>(params).entrySet()) {
            String k = e.getKey();
            if ("item_name".equalsIgnoreCase(k) || "item_desc".equalsIgnoreCase(k)) continue;
            if (e.getValue() != null) sb.append(e.getValue());
        }
        return md5(sb.toString() + APP_KEY);
    }

    private static String encryptPassword(String pem, String salt, String password) throws Exception {
        String base64 = pem.replaceAll("-----[^-]+-----", "").replaceAll("\\s", "");
        byte[] der = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, key);
        return android.util.Base64.encodeToString(
                c.doFinal((salt + password).getBytes(StandardCharsets.UTF_8)), android.util.Base64.NO_WRAP);
    }

    public static String deviceId(Context ctx) {
        String id = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
        return id == null || id.isEmpty() ? "0a54e0810b0cc381" : id;
    }

    private static JSONObject post(String origin, String path, Map<String, String> params) throws Exception {
        Map<String, String> body = new LinkedHashMap<>(params);
        body.put("sign", sign(params));
        StringBuilder form = new StringBuilder();
        for (Map.Entry<String, String> e : body.entrySet()) {
            if (form.length() > 0) form.append('&');
            form.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), "UTF-8"));
        }
        byte[] raw = form.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection conn = (HttpURLConnection) new URL(origin + path).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setDoOutput(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 BSGameSDK");
        conn.setRequestProperty("Api-Version", "1");
        conn.setRequestProperty("one-sdk-ver", SDK_VER);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setFixedLengthStreamingMode(raw.length);
        OutputStream out = conn.getOutputStream();
        out.write(raw);
        out.close();
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            in.close();
        }
        conn.disconnect();
        String text = buf.toString("UTF-8");
        try {
            return new JSONObject(text);
        } catch (Exception e) {
            throw new java.io.IOException("响应不是 JSON（HTTP " + code + "）：" + text);
        }
    }

    // ---------- 诊断 ----------

    /** 只打 rsa 接口，用于确认签名/参数与入口是否可用（不涉及账号） */
    public static String probeRsa(Context ctx) {
        StringBuilder sb = new StringBuilder();
        for (String origin : ORIGINS) {
            try {
                JSONObject o = post(origin, "/gapi/client/rsa", common(ctx, deviceId(ctx)));
                JSONObject d = o.optJSONObject("data");
                sb.append(origin).append('\n')
                        .append("code=").append(o.optInt("code"))
                        .append(' ').append(o.optString("message"))
                        .append(d == null ? "" : "\nrsa_key " + d.optString("rsa_key").length() + " 字符，salt "
                                + d.optString("hash"))
                        .append("\n\n");
            } catch (Exception e) {
                sb.append(origin).append("\n异常：").append(e.getMessage()).append("\n\n");
            }
        }
        return sb.toString().trim();
    }

    private static String md5(String s) {
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            StringBuilder sb = new StringBuilder();
            for (byte b : d.digest(s.getBytes(StandardCharsets.UTF_8))) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private GsLogin() { }
}
