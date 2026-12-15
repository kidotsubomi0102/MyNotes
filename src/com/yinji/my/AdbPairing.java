package com.yinji.my;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.SSLSocket;

import io.github.muntashirakon.crypto.spake2.Spake2Context;
import io.github.muntashirakon.crypto.spake2.Spake2Role;

/**
 * Android 11+ 无线调试「使用配对码配对设备」的客户端实现。
 *
 * 流程：TLS 1.3 连接到配对端口 → 用 6 位配对码 + TLS exporter 导出材料跑 SPAKE2
 * → HKDF 派生 AES-128-GCM 密钥 → 交换公钥与设备 GUID。成功后设备就把我们的
 * adb key 记入信任列表，之后可用同一把 key 走 TLS 连接「无线调试」端口。
 */
public final class AdbPairing {

    private static final int PEER_INFO_SIZE = 8192;

    private AdbPairing() {
    }

    /** 配对成功后返回设备 GUID */
    public static String pair(String host, int port, String code, AdbKey key, int timeoutMs) throws Exception {
        if (code == null) throw new IllegalArgumentException("请输入 6 位配对码");
        code = code.trim();
        if (code.length() != 6) throw new IllegalArgumentException("配对码必须是 6 位数字");
        for (int i = 0; i < 6; i++) {
            char c = code.charAt(i);
            if (c < '0' || c > '9') throw new IllegalArgumentException("配对码必须是 6 位数字");
        }
        if (port < 1 || port > 65535) throw new IllegalArgumentException("配对端口无效");
        String useHost = (host == null || host.trim().isEmpty()) ? "127.0.0.1" : host.trim();

        byte[] password = new byte[70];
        try {
            for (int i = 0; i < 6; i++) password[i] = (byte) code.charAt(i);

            Socket raw = new Socket();
            SSLSocket tls = null;
            try {
                raw.connect(new InetSocketAddress(useHost, port), timeoutMs);
                raw.setSoTimeout(timeoutMs);
                raw.setTcpNoDelay(true);
                tls = AdbTls.wrap(raw, useHost, port, key, timeoutMs);

                byte[] exported = AdbTls.export(tls);
                try {
                    System.arraycopy(exported, 0, password, 6, 64);
                } finally {
                    Arrays.fill(exported, (byte) 0);
                }

                return exchange(tls.getInputStream(), tls.getOutputStream(),
                        key.publicKeyPayload(), password);
            } finally {
                if (tls != null) try { tls.close(); } catch (IOException ignored) { }
                try { raw.close(); } catch (IOException ignored) { }
            }
        } finally {
            Arrays.fill(password, (byte) 0);
        }
    }

    private static String exchange(InputStream input, OutputStream output, byte[] publicKey, byte[] password)
            throws IOException, GeneralSecurityException {
        if (publicKey.length >= PEER_INFO_SIZE) throw new IOException("adb 公钥过大");
        PairingCrypto crypto = new PairingCrypto(true, password);
        try {
            writePacket(output, 0, crypto.message());
            crypto.initialize(readPacket(input, 0, 32));

            byte[] peerInfo = new byte[PEER_INFO_SIZE];
            peerInfo[0] = 0; // ADB_RSA_PUB_KEY
            System.arraycopy(publicKey, 0, peerInfo, 1, publicKey.length);
            writePacket(output, 1, crypto.encrypt(peerInfo));

            byte[] plain = crypto.decrypt(readPacket(input, 1, PEER_INFO_SIZE + 16));
            try {
                return decodeGuid(plain);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } finally {
            crypto.close();
        }
    }

    private static String decodeGuid(byte[] info) throws IOException {
        // 设备回传的是 ADB_DEVICE_GUID = 1
        if (info.length != PEER_INFO_SIZE || info[0] != 1) {
            throw new IOException("配对响应格式异常");
        }
        int end = 1;
        while (end < info.length && info[end] != 0) {
            int c = info[end] & 0xff;
            if (c < 0x21 || c > 0x7e) throw new IOException("设备 GUID 编码异常");
            end++;
        }
        if (end == 1 || end == info.length) throw new IOException("缺少设备 GUID");
        return new String(info, 1, end - 1, StandardCharsets.US_ASCII);
    }

    private static void writePacket(OutputStream output, int type, byte[] payload) throws IOException {
        DataOutputStream out = new DataOutputStream(output);
        out.writeByte(1);
        out.writeByte(type);
        out.writeInt(payload.length);
        out.write(payload);
        out.flush();
    }

    private static byte[] readPacket(InputStream input, int expectedType, int expectedSize) throws IOException {
        DataInputStream in = new DataInputStream(input);
        int version = in.readUnsignedByte();
        int type = in.readUnsignedByte();
        int size = in.readInt();
        if (version != 1 || type != expectedType || size != expectedSize || size <= 0 || size > 16384) {
            throw new IOException("配对报文头异常（version=" + version + " type=" + type
                    + " size=" + size + "），请确认配对码和端口是当前配对弹窗里的");
        }
        byte[] payload = new byte[size];
        in.readFully(payload);
        return payload;
    }

    /** AOSP pairing_auth：SPAKE2 + HKDF-SHA256 + 序列号 AES-128-GCM */
    private static final class PairingCrypto implements Closeable {
        private static final byte[] CLIENT = "adb pair client\u0000".getBytes(StandardCharsets.UTF_8);
        private static final byte[] SERVER = "adb pair server\u0000".getBytes(StandardCharsets.UTF_8);
        private static final byte[] INFO = "adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.UTF_8);

        private final Spake2Context spake;
        private final byte[] message;
        private byte[] key;
        private long encryptSeq, decryptSeq;
        private boolean closed;

        PairingCrypto(boolean client, byte[] password) {
            spake = new Spake2Context(client ? Spake2Role.Alice : Spake2Role.Bob,
                    client ? CLIENT : SERVER, client ? SERVER : CLIENT);
            message = spake.generateMessage(password);
        }

        byte[] message() {
            return message.clone();
        }

        void initialize(byte[] peerMessage) throws GeneralSecurityException {
            if (closed || key != null) throw new GeneralSecurityException("配对上下文已使用");
            byte[] secret = null, prk = null, expanded = null;
            try {
                secret = spake.processMessage(peerMessage);
                Mac hmac = Mac.getInstance("HmacSHA256");
                hmac.init(new SecretKeySpec(new byte[32], "HmacSHA256"));
                prk = hmac.doFinal(secret);
                hmac.init(new SecretKeySpec(prk, "HmacSHA256"));
                hmac.update(INFO);
                expanded = hmac.doFinal(new byte[]{1});
                key = Arrays.copyOf(expanded, 16);
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new GeneralSecurityException("SPAKE2 消息无效（配对码可能不对）", e);
            } finally {
                wipe(secret);
                wipe(prk);
                wipe(expanded);
                spake.destroy();
            }
        }

        byte[] encrypt(byte[] plain) throws GeneralSecurityException {
            byte[] out = crypt(Cipher.ENCRYPT_MODE, plain, encryptSeq);
            encryptSeq++;
            return out;
        }

        byte[] decrypt(byte[] enc) throws GeneralSecurityException {
            byte[] out = crypt(Cipher.DECRYPT_MODE, enc, decryptSeq);
            decryptSeq++;
            return out;
        }

        private byte[] crypt(int mode, byte[] data, long seq) throws GeneralSecurityException {
            if (closed || key == null) throw new GeneralSecurityException("配对密钥尚未就绪");
            byte[] nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(seq).array();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            return cipher.doFinal(data);
        }

        @Override public void close() {
            closed = true;
            wipe(key);
            wipe(message);
            spake.destroy();
        }

        private static void wipe(byte[] b) {
            if (b != null) Arrays.fill(b, (byte) 0);
        }
    }
}
