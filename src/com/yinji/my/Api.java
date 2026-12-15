package com.yinji.my;

import java.io.IOException;
import java.util.Map;

/**
 * 服务端入口：主机候选表 + 三个只读接口。
 * 版本接口拿 master/resource version，其余接口用 player id + credential 调用。
 */
public final class Api {

    /** 目前观测到的官方集群（HK）。换区时把新主机加进来即可。 */
    public static final String[] HOSTS = {
            "l12-prod-hk-all-gs-sirius.gamerfusiontech.com",
            "l14-prod-hk-all-gs-sirius.gamerfusiontech.com",
            "l13-prod-hk-all-gs-sirius.gamerfusiontech.com",
    };

    private static final String VERSION = "/app.masterdata.MasterdataService/Version";
    private static final String PLAYER_DATA = "/app.player.PlayerService/GetPlayerData";
    private static final String GACHA_HISTORY = "/app.gacha.GachaService/History";

    public static final class Version {
        public String master = "";
        public String resource = "";
    }

    public static final class Result {
        public String host;
        public Version version = new Version();
        public byte[] playerData;
        public byte[] gacha;
        public String gachaError;
    }

    /** 依次尝试候选主机，第一个能拉到档案的胜出 */
    public static Result fetch(String playerId, String credential, String preferredHost) throws IOException {
        IOException last = null;
        StringBuilder trail = new StringBuilder();
        String[] order = order(preferredHost);
        for (String host : order) {
            Map<String, String> h = Net.headers(playerId, credential);
            try {
                Result r = new Result();
                r.host = host;
                r.version = parseVersion(Net.call(host, VERSION, new byte[0], h));
                if (!r.version.master.isEmpty()) h.put("x-master-version", r.version.master);
                if (!r.version.resource.isEmpty()) h.put("x-resource-version", r.version.resource);
                r.playerData = Net.call(host, PLAYER_DATA, new byte[0], h);
                try {
                    r.gacha = Net.call(host, GACHA_HISTORY, new byte[0], h);
                } catch (IOException e) {
                    r.gachaError = e.getMessage();
                }
                return r;
            } catch (IOException e) {
                last = e;
                trail.append(host).append(": ").append(e.getClass().getSimpleName())
                        .append(' ').append(e.getMessage()).append('\n');
            }
        }
        throw new IOException(last == null ? "没有可用主机" : trail.toString().trim(), last);
    }

    private static String[] order(String preferred) {
        if (preferred == null || preferred.isEmpty()) return HOSTS;
        String[] out = new String[HOSTS.length];
        out[0] = preferred;
        int k = 1;
        for (String h : HOSTS) {
            if (!h.equals(preferred)) out[k++] = h;
        }
        return out;
    }

    /** 逐主机打印 TLS 证书链与 Version 调用结果，用于线上排障 */
    public static String diagnose() {
        StringBuilder sb = new StringBuilder();
        for (String host : HOSTS) {
            sb.append(host).append('\n');
            try {
                javax.net.ssl.SSLSocket s = (javax.net.ssl.SSLSocket)
                        javax.net.ssl.SSLSocketFactory.getDefault().createSocket();
                s.connect(new java.net.InetSocketAddress(host, 443), 8000);
                s.setSoTimeout(8000);
                s.startHandshake();
                java.security.cert.Certificate[] chain = s.getSession().getPeerCertificates();
                java.security.cert.X509Certificate leaf = (java.security.cert.X509Certificate) chain[0];
                sb.append("  TLS OK，链 ").append(chain.length).append(" 张\n  leaf: ")
                        .append(leaf.getSubjectDN()).append("\n  issuer: ").append(leaf.getIssuerDN())
                        .append("\n  到期: ").append(leaf.getNotAfter());
                sb.append('\n');
                s.close();
            } catch (Throwable t) {
                sb.append("  TLS 异常：").append(t.getClass().getSimpleName())
                        .append("：").append(t.getMessage()).append('\n');
            }
            try {
                byte[] b = Net.call(host, VERSION, new byte[0], null);
                sb.append("  Version 通，").append(b.length).append(" 字节\n");
            } catch (Throwable t) {
                sb.append("  Version 异常：").append(t.getClass().getSimpleName())
                        .append("：").append(t.getMessage()).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    public static Version parseVersion(byte[] body) {
        Version v = new Version();
        Pb pb = new Pb(body);
        while (pb.next()) {
            if (pb.field == 1 && pb.wire == 2) v.master = pb.str();
            else if (pb.field == 2 && pb.wire == 2) v.resource = pb.str();
        }
        return v;
    }

    private Api() { }
}
