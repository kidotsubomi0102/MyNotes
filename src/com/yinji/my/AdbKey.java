package com.yinji.my;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;

/**
 * adb 认证密钥。
 *
 * <p>两种来源：目录里放着 `adbkey`（PEM，从电脑拷来的已授权密钥）就直接用，不弹窗；
 * 没有就自己生成一对并落盘 —— 首次连接时设备会弹「允许 USB 调试吗」，
 * 勾「一律允许」之后这个 App 就像一台电脑一样被信任，<b>全程不需要电脑</b>。
 *
 * <p>公钥要用 adb 私有格式编码（words / n0inv / modulus / RR / exponent 的 32 位小端结构），
 * 不是 X.509。
 */
public final class AdbKey {

    private static final BigInteger TWO_32 = BigInteger.valueOf(1L << 32);

    private final PrivateKey key;
    private final byte[] publicBlob;
    private final RSAPublicKey pub;

    public AdbKey(File dir) throws Exception {
        File pem = new File(dir, "adbkey");
        File pemPub = new File(dir, "adbkey.pub");
        if (pem.isFile()) {
            String text = new String(readAll(pem), "UTF-8");
            String base64 = text.replaceAll("-----[^-]+-----", "").replaceAll("\\s", "");
            byte[] der = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
            key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
            byte[] raw = pemPub.isFile() ? readAll(pemPub) : new byte[0];
            publicBlob = raw.length > 0 ? trimPub(raw) : blob((RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(((RSAPrivateCrtKey) key).getModulus(),
                            ((RSAPrivateCrtKey) key).getPublicExponent())));
        } else {
            File store = new File(dir, "adbkey.pk8");
            KeyPair pair;
            if (store.isFile()) {
                PrivateKey priv = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(readAll(store)));
                KeyFactory f = KeyFactory.getInstance("RSA");
                RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
                PublicKey p = f.generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
                pair = new KeyPair(p, priv);
            } else {
                KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
                g.initialize(2048);
                pair = g.generateKeyPair();
                FileOutputStream out = new FileOutputStream(store);
                out.write(pair.getPrivate().getEncoded());
                out.close();
            }
            key = pair.getPrivate();
            publicBlob = blob((RSAPublicKey) pair.getPublic());
        }
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) key;
        pub = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
    }

    /** TLS 客户端证书用的私钥 */
    public PrivateKey privateKey() { return key; }

    /** TLS 客户端证书用的公钥（X.509 SubjectPublicKeyInfo） */
    public RSAPublicKey publicKey() { return pub; }

    /** 是否导入了电脑上的已授权 key（决定提示语） */
    public static boolean imported(File dir) {
        return new File(dir, "adbkey").isFile();
    }

    public static boolean present(File dir) {
        return new File(dir, "adbkey").isFile() || new File(dir, "adbkey.pk8").isFile();
    }

    /** 对设备下发的 token 签名（SHA1 + RSA PKCS#1 v1.5） */
    public byte[] sign(byte[] token) throws Exception {
        Signature s = Signature.getInstance("SHA1withRSA");
        s.initSign(key);
        s.update(token);
        return s.sign();
    }

    /** 设备未信任该 key 时回传，设备会弹授权框 */
    public byte[] publicKeyPayload() {
        return publicBlob;
    }

    private static byte[] trimPub(byte[] raw) {
        int end = raw.length;
        while (end > 0 && (raw[end - 1] == 0 || raw[end - 1] == '\n' || raw[end - 1] == '\r')) end--;
        byte[] out = new byte[end + 1];
        System.arraycopy(raw, 0, out, 0, end);
        out[end] = 0;
        return out;
    }

    /** 按 adb 的 RSAPublicKey 结构拼公钥 blob */
    private static byte[] blob(RSAPublicKey pub) {
        BigInteger n = pub.getModulus();
        BigInteger e = pub.getPublicExponent();
        int len = (n.bitLength() + 7) / 8;
        int words = len / 4;

        byte[] modulus = le(n, len);
        byte[] rr = le(BigInteger.ONE.shiftLeft(len * 16).mod(n), len);
        long n0 = n.mod(TWO_32).longValue() & 0xFFFFFFFFL;
        BigInteger n0inv = TWO_32.subtract(BigInteger.valueOf(n0).modInverse(TWO_32)).mod(TWO_32);

        byte[] raw = new byte[8 + len * 2 + 4];
        putLe32(raw, 0, words);
        putLe32(raw, 4, n0inv.longValue());
        System.arraycopy(modulus, 0, raw, 8, len);
        System.arraycopy(rr, 0, raw, 8 + len, len);
        putLe32(raw, 8 + len * 2, e.longValue());

        String text = android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP) + " my@android";
        byte[] textBytes = text.getBytes();
        byte[] out = new byte[textBytes.length + 1];
        System.arraycopy(textBytes, 0, out, 0, textBytes.length);
        out[textBytes.length] = 0;
        return out;
    }

    private static byte[] le(BigInteger value, int len) {
        byte[] be = value.toByteArray();
        byte[] out = new byte[len];
        int n = Math.min(be.length, len);
        for (int i = 0; i < n; i++) out[i] = be[be.length - 1 - i];
        return out;
    }

    private static void putLe32(byte[] buf, int off, long v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >> 8) & 0xFF);
        buf[off + 2] = (byte) ((v >> 16) & 0xFF);
        buf[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }
}
