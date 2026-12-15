package com.yinji.my;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * gRPC-Web over HTTP/1.1（application/grpc-web+proto）。
 *
 * <p>为什么不直接上 HTTP/2：Android 自带的 HttpURLConnection 只到 1.1，
 * 而服务端同时开放了 grpc-web 入口，用 HTTP/1.1 就能拿到同样的 protobuf 响应，
 * 省掉一整套 HTTP/2 + HPACK 实现。
 *
 * <p>帧格式：每帧 = 1 字节标志 + 4 字节大端长度 + 负载；
 * 标志最高位为 1 是 trailer 帧（文本 "grpc-status: 0"），否则是消息帧。
 */
public final class Net {

    public static final class RpcException extends IOException {
        public final int http;
        public final String grpcStatus;

        RpcException(String msg, int http, String grpcStatus) {
            super(msg);
            this.http = http;
            this.grpcStatus = grpcStatus;
        }
    }

    /** 一次 unary 调用：请求体是原始 protobuf，返回解帧后的 protobuf 字节 */
    public static byte[] call(String host, String path, byte[] request, Map<String, String> headers)
            throws IOException {
        byte[] framed = frame(request);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("https://" + host + path).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Content-Type", "application/grpc-web+proto");
            conn.setRequestProperty("x-grpc-web", "1");
            conn.setRequestProperty("te", "trailers");
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        conn.setRequestProperty(e.getKey(), e.getValue());
                    }
                }
            }
            conn.setFixedLengthStreamingMode(framed.length);
            OutputStream out = conn.getOutputStream();
            out.write(framed);
            out.flush();
            out.close();

            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) throw new RpcException("HTTP " + code + "，无响应体", code, null);
            byte[] raw = readAll(in);
            in.close();

            Parsed p = unframeAll(raw, conn.getHeaderField("grpc-encoding"));
            // grpc-web 的「trailers-only」响应不带消息帧，状态直接放在 HTTP 头里
            if (p.status == null) p.status = conn.getHeaderField("grpc-status");
            if (p.message.isEmpty()) {
                String gm = conn.getHeaderField("grpc-message");
                if (gm != null) p.message = decodePercent(gm);
            }
            String sirius = conn.getHeaderField("x-sirius-error-code");
            if (code != 200) {
                throw new RpcException("HTTP " + code + (p.message.isEmpty() ? "" : "：" + p.message), code,
                        p.status);
            }
            if (p.status != null && !"0".equals(p.status)) {
                throw new RpcException(friendly(p.status, p.message, sirius), code, p.status);
            }
            if (p.payload == null) {
                throw new RpcException("服务端没有返回数据帧（HTTP " + code + "，" + raw.length + " 字节）",
                        code, p.status);
            }
            return p.payload;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 把 grpc 状态翻成人话 */
    private static String friendly(String status, String message, String sirius) {
        StringBuilder sb = new StringBuilder();
        if ("TOKEN_ILLEGAL".equals(sirius) || "authentication failed".equalsIgnoreCase(message)
                || "16".equals(status)) {
            sb.append("凭证已失效");
        } else if ("2".equals(status)) {
            sb.append("服务端拒绝了这次调用");
        } else if ("13".equals(status)) {
            sb.append("服务端内部错误");
        } else if ("14".equals(status)) {
            sb.append("服务端暂时不可用");
        } else {
            sb.append("服务端返回 grpc-status=").append(status);
        }
        if (sirius != null && sirius.length() > 0) sb.append("[").append(sirius).append(']');
        if (message != null && message.length() > 0) sb.append("（").append(message).append('）');
        return sb.toString();
    }

    public static Map<String, String> headers(String playerId, String credential) {        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-player-id", playerId);
        h.put("x-player-credential", credential);
        h.put("x-platform", "android");
        h.put("x-client-version", "1.3.1");
        return h;
    }

    private static byte[] frame(byte[] msg) {
        byte[] out = new byte[msg.length + 5];
        out[0] = 0;
        out[1] = (byte) (msg.length >>> 24);
        out[2] = (byte) (msg.length >>> 16);
        out[3] = (byte) (msg.length >>> 8);
        out[4] = (byte) msg.length;
        System.arraycopy(msg, 0, out, 5, msg.length);
        return out;
    }

    private static final class Parsed {
        byte[] payload;
        String status;
        String message = "";
    }

    private static Parsed unframeAll(byte[] raw, String encoding) throws IOException {
        Parsed out = new Parsed();
        ByteArrayOutputStream acc = null;
        int i = 0;
        while (i + 5 <= raw.length) {
            int flag = raw[i] & 0xff;
            int n = ((raw[i + 1] & 0xff) << 24) | ((raw[i + 2] & 0xff) << 16)
                    | ((raw[i + 3] & 0xff) << 8) | (raw[i + 4] & 0xff);
            i += 5;
            if (n < 0 || i + n > raw.length) break;
            byte[] body = new byte[n];
            System.arraycopy(raw, i, body, 0, n);
            i += n;
            if ((flag & 0x80) != 0) {
                parseTrailers(out, new String(body, StandardCharsets.UTF_8));
            } else {
                if ((flag & 1) != 0 || "gzip".equalsIgnoreCase(encoding)) {
                    body = gunzip(body);
                }
                if (acc == null) acc = new ByteArrayOutputStream();
                acc.write(body, 0, body.length);
            }
        }
        if (acc != null) out.payload = acc.toByteArray();
        return out;
    }

    private static void parseTrailers(Parsed out, String text) {
        for (String line : text.split("\r?\n")) {
            int c = line.indexOf(':');
            if (c <= 0) continue;
            String k = line.substring(0, c).trim().toLowerCase();
            String v = line.substring(c + 1).trim();
            if ("grpc-status".equals(k)) out.status = v;
            else if ("grpc-message".equals(k)) out.message = decodePercent(v);
        }
    }

    private static String decodePercent(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static byte[] gunzip(byte[] body) throws IOException {
        GZIPInputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(body));
        byte[] r = readAll(in);
        in.close();
        return r;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private Net() { }
}
