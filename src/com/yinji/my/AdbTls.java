package com.yinji.my;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Android 11+ 无线调试用的 TLS 1.3 客户端通道。
 *
 * <p>adbd 的「无线调试」端口只接受 TLS 1.3，并用 adb 自己的 RSA key 作为客户端证书；
 * 配对（6 位码）时还要从 TLS 通道导出 64 字节 keying material。
 * 系统 JSSE 不暴露 exporter，因此这里用随 APK 打包的 Conscrypt 2.5.3（反射调用，
 * 与系统自带 TLS 实现互不干扰）。
 */
public final class AdbTls {

    private AdbTls() {
    }

    public static boolean isAvailable() {
        try {
            provider();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static Provider provider() throws Exception {
        try {
            Class<?> cls = Class.forName("org.conscrypt.Conscrypt");
            return (Provider) cls.getMethod("newProvider").invoke(null);
        } catch (Throwable t) {
            throw new GeneralSecurityException("Conscrypt 不可用：" + t, t);
        }
    }

    static SSLContext context(AdbKey adbKey) throws Exception {
        final PrivateKey key = adbKey.privateKey();
        final X509Certificate cert = certificate(adbKey, key);
        SSLContext ctx = SSLContext.getInstance("TLSv1.3", provider());

        X509ExtendedKeyManager keys = new X509ExtendedKeyManager() {
            @Override public String[] getClientAliases(String type, Principal[] issuers) {
                return "RSA".equals(type) ? new String[]{"adb"} : null;
            }
            @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket s) {
                if (types != null) for (String t : types) if ("RSA".equals(t)) return "adb";
                return null;
            }
            @Override public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine e) {
                return chooseClientAlias(types, issuers, null);
            }
            @Override public String[] getServerAliases(String type, Principal[] issuers) {
                return getClientAliases(type, issuers);
            }
            @Override public String chooseServerAlias(String type, Principal[] issuers, Socket s) {
                return "RSA".equals(type) ? "adb" : null;
            }
            @Override public String chooseEngineServerAlias(String type, Principal[] issuers, SSLEngine e) {
                return chooseServerAlias(type, issuers, null);
            }
            @Override public X509Certificate[] getCertificateChain(String alias) {
                return "adb".equals(alias) ? new X509Certificate[]{cert} : null;
            }
            @Override public PrivateKey getPrivateKey(String alias) {
                return "adb".equals(alias) ? key : null;
            }
        };

        // adbd 每次启动都用临时自签证书，身份靠 SPAKE2 配对 / adb AUTH 签名保证，这里不做 CA 校验
        X509TrustManager trust = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                require(chain);
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                require(chain);
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            private void require(X509Certificate[] chain) throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("缺少 ADB 证书");
            }
        };
        ctx.init(new javax.net.ssl.KeyManager[]{keys}, new TrustManager[]{trust}, new SecureRandom());
        return ctx;
    }

    /** 把已连接的 TCP socket 包成 TLS 1.3 并完成握手 */
    public static SSLSocket wrap(Socket raw, String host, int port, AdbKey key, int timeoutMs) throws Exception {
        // 关键：adbd 期望客户端不发送 SNI。createSocket(raw, host, ...) 会让 JSSE
        // 自动带上 SNI（这里是 IP/主机名），某些 ROM 会因此拒绝并关闭连接。
        // 通过 SSLParameters 显式清空 SNI 列表（等价于 BoringSSL 的
        // SSL_set_tlsext_host_name(fd, nullptr) / configure().set_use_server_name_indication(false)）。
        SSLSocket s = (SSLSocket) context(key).getSocketFactory().createSocket(raw, host, port, true);
        try {
            javax.net.ssl.SSLParameters params = s.getSSLParameters();
            params.setServerNames(java.util.Collections.<javax.net.ssl.SNIServerName>emptyList());
            s.setSSLParameters(params);
        } catch (Throwable ignored) {
            // 个别 JSSE 实现不支持清空 SNI；adbd 多数版本对此不敏感，继续尝试
        }
        s.setUseClientMode(true);
        s.setEnabledProtocols(new String[]{"TLSv1.3"});
        s.setSoTimeout(timeoutMs);
        s.startHandshake();
        if (!"TLSv1.3".equals(s.getSession().getProtocol())) {
            throw new SSLException("ADB 要求 TLS 1.3，实际 " + s.getSession().getProtocol());
        }
        return s;
    }

    /** 导出 64 字节 keying material（label 必须带结尾 NUL，与 AOSP 的 sizeof("adb-label") 一致） */
    public static byte[] export(SSLSocket socket) throws Exception {
        try {
            Class<?> cls = Class.forName("org.conscrypt.Conscrypt");
            java.lang.reflect.Method m = cls.getMethod("exportKeyingMaterial",
                    SSLSocket.class, String.class, byte[].class, int.class);
            Object out = m.invoke(null, socket, "adb-label\u0000", null, 64);
            if (!(out instanceof byte[]) || ((byte[]) out).length != 64) {
                throw new SSLException("TLS exporter 返回长度异常");
            }
            return (byte[]) out;
        } catch (SSLException e) {
            throw e;
        } catch (Throwable t) {
            throw new SSLException("TLS exporter 不可用：" + t, t);
        }
    }

    /** 用 adb 的 RSA key 现场签一张自签 X.509 证书（最小 DER 编码） */
    static X509Certificate certificate(AdbKey adbKey, PrivateKey key) throws Exception {
        byte[] algorithm = der(0x30, new byte[]{0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86,
                (byte) 0xf7, 0x0d, 0x01, 0x01, 0x0b, 0x05, 0x00});
        byte[] name = der(0x30, der(0x31, der(0x30, concat(
                new byte[]{0x06, 0x03, 0x55, 0x04, 0x03},
                der(0x0c, "MY ADB".getBytes(StandardCharsets.UTF_8))))));
        long now = System.currentTimeMillis();
        byte[] validity = der(0x30, concat(time(new Date(now - 86400000L)),
                time(new Date(now + 315360000000L))));
        byte[] serial = new BigInteger(128, new SecureRandom()).add(BigInteger.ONE).toByteArray();
        byte[] tbs = der(0x30, concat(
                der(0xa0, der(0x02, new byte[]{2})),
                der(0x02, serial),
                algorithm,
                name,
                validity,
                name,
                adbKey.publicKey().getEncoded()));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(key);
        sig.update(tbs);
        byte[] certDer = der(0x30, concat(tbs, algorithm, der(0x03, concat(new byte[]{0}, sig.sign()))));
        X509Certificate cert = (X509Certificate) java.security.cert.CertificateFactory
                .getInstance("X.509").generateCertificate(new ByteArrayInputStream(certDer));
        cert.verify(cert.getPublicKey());
        return cert;
    }

    private static byte[] time(Date value) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return der(0x18, f.format(value).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] concat(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) len += p.length;
        byte[] out = new byte[len];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    private static byte[] der(int tag, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        if (value.length < 128) out.write(value.length);
        else if (value.length < 256) {
            out.write(0x81);
            out.write(value.length);
        } else {
            out.write(0x82);
            out.write(value.length >>> 8);
            out.write(value.length);
        }
        out.write(value, 0, value.length);
        return out.toByteArray();
    }
}
