package com.yinji.my;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 手机自己连自己的 adb：无线调试监听在本机 TCP 端口上，用已授权的 key 直接过 A_AUTH，
 * 然后开一条 `shell:` 流跑命令。这样就能读 /sdcard/Android/data/<游戏>/files/DeviceLogs
 * （那个目录只有 shell 的 ext_data_rw 组能读，普通 App 不行）。
 */
public final class AdbTunnel implements Closeable {

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int A_STLS = 0x534c5453; // "STLS" 小端

    private static final int A_VERSION = 0x01000000;
    // AOSP：初始 CNXN 的 arg0 用 0x01000001；回 STLS 的 arg0 用 0x01000000
    private static final int A_VERSION_STLS_REQ = 0x01000001;
    private static final int A_VERSION_STLS_ACK = 0x01000000;
    private static final int MAX_DATA = 256 * 1024;

    private final AdbKey key;
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private int nextLocal = 1;
    public String state = "未连接";

    public AdbTunnel(AdbKey key) {
        this.key = key;
    }

    /** 连上并完成认证（明文 TCP：旧版无线调试 / adb tcpip 5555） */
    public void connect(int port, int timeoutMs) throws Exception {
        close();
        socket = new Socket();
        socket.connect(new InetSocketAddress("127.0.0.1", port), timeoutMs);
        socket.setTcpNoDelay(true);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 32768));
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 32768));
        handshake(timeoutMs);
    }

    /**
     * 连上 Android 11+ 无线调试（_adb-tls-connect）端口。
     *
     * <p>关键：adbd 的 TLS 端口第一次握手前，必须先在明文 TCP 上完成 A_STLS 升级协商：
     * 客户端发 A_CNXN → 设备回 A_STLS → 客户端回 A_STLS → 然后才在同一 socket 上升级到 TLS 1.3。
     * 直接发 TLS ClientHello 会被 adbd 当作 adb 包解析、校验失败后关闭连接，
     * 表现就是「TLS 握手期间连接已关闭」（宽松的 ROM 才碰巧能容忍）。
     *
     * <p>另一个关键点：TLS 完成后由设备发来 A_CNXN，客户端不能再发 A_CNXN，
     * 否则会触发 handle_new_connection 把刚上线的 transport 踢掉，连接立刻被关闭。
     */
    public void connectTls(String host, int port, int timeoutMs) throws Exception {
        close();
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(host, port), timeoutMs);
            raw.setTcpNoDelay(true);
            raw.setSoTimeout(timeoutMs);

            // ---- 明文 A_STLS 升级协商 ----
            DataOutputStream rawOut = new DataOutputStream(
                    new BufferedOutputStream(raw.getOutputStream(), 32768));
            DataInputStream rawIn = new DataInputStream(
                    new BufferedInputStream(raw.getInputStream(), 32768));
            // 1) 客户端声明身份：CNXN
            sendStatic(rawOut, A_CNXN, A_VERSION_STLS_REQ, MAX_DATA,
                    "host::my\u0000".getBytes("UTF-8"));
            // 2) 设备应答：应为 STLS
            Packet stls = readFrom(rawIn);
            if (stls == null || stls.command != A_STLS) {
                throw new IOException("设备未要求升级到 TLS（应答="
                        + (stls == null ? "连接关闭" : Integer.toHexString(stls.command)) + "）");
            }
            // 3) 客户端回 STLS 确认
            sendStatic(rawOut, A_STLS, A_VERSION_STLS_ACK, 0, null);

            // ---- 升级为 TLS 1.3 ----
            javax.net.ssl.SSLSocket tls = AdbTls.wrap(raw, host, port, key, timeoutMs);
            tls.setSoTimeout(timeoutMs);
            this.socket = tls;
            in = new DataInputStream(new BufferedInputStream(tls.getInputStream(), 32768));
            out = new DataOutputStream(new BufferedOutputStream(tls.getOutputStream(), 32768));
        } catch (Exception e) {
            try { raw.close(); } catch (IOException ignored) { }
            throw e;
        }
        // TLS 后：接收设备发来的 CNXN（绝不再发 CNXN）
        state = "已连接";
        Packet banner = read();
        if (banner == null) throw new IOException("TLS 建立后连接被关闭");
        // 有的设备会先补发一条 STLS 通知，再发 CNXN；最多读几条跳过
        int guard = 0;
        while (banner.command != A_CNXN && banner.command != A_AUTH && guard++ < 3) {
            banner = read();
            if (banner == null) throw new IOException("TLS 建立后连接被关闭");
        }
    }

    private void handshake(int timeoutMs) throws Exception {
        send(A_CNXN, A_VERSION, MAX_DATA, "host::my\u0000".getBytes("UTF-8"));
        state = "握手";

        int attempts = 0;
        while (true) {
            Packet p = read();
            if (p == null) throw new IOException("连接被关闭");
            if (p.command == A_CNXN) {
                state = "已连接";
                return;
            }
            if (p.command == A_AUTH && p.arg0 == 1) {
                attempts++;
                if (attempts == 1) {
                    send(A_AUTH, 2, 0, key.sign(p.data));
                    state = "已签名";
                } else if (attempts == 2) {
                    byte[] pub = key.publicKeyPayload();
                    if (pub == null) throw new IOException("密钥未被信任，且没有 adbkey.pub 可回传");
                    socket.setSoTimeout(120000);
                    send(A_AUTH, 3, 0, pub);
                    state = "等待设备上点「允许」";
                } else {
                    throw new IOException("认证被拒绝（密钥未被信任）");
                }
            }
        }
    }

    /** 跑一条 shell 命令，返回标准输出 */
    public String exec(String cmd, int timeoutMs) throws Exception {
        if (socket == null || socket.isClosed()) throw new IOException("未连接");
        socket.setSoTimeout(timeoutMs);
        int local = nextLocal++;
        send(A_OPEN, local, 0, ("shell:" + cmd + "\u0000").getBytes("UTF-8"));

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Integer remote = null;
        while (true) {
            Packet p = read();
            if (p == null) break;
            if (p.command == A_OKAY) {
                if (p.arg1 == local) remote = p.arg0;
            } else if (p.command == A_WRTE) {
                if (p.arg1 != local) continue;
                bos.write(p.data, 0, p.data.length);
                if (remote == null) remote = p.arg0;
                send(A_OKAY, local, remote, null);
            } else if (p.command == A_CLSE) {
                if (p.arg1 != local) continue;
                break;
            } else if (p.command == A_AUTH) {
                throw new IOException("会话被设备撤销，需要重新授权");
            }
        }
        if (remote != null) {
            try {
                send(A_CLSE, local, remote, null);
            } catch (IOException ignored) {
            }
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    // ---------- 端口发现 ----------

    /** 先试系统属性与常见端口，再扫 30000-49999（无线调试的端口是随机分配的） */
    public static int findPort() {
        List<Integer> first = new ArrayList<>();
        Integer p = fromProperty();
        if (p != null) first.add(p);
        first.add(5555);
        first.add(5556);
        for (int port : first) {
            if (probePort(port)) return port;
        }
        return scan();
    }

    private static boolean probePort(int port) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress("127.0.0.1", port), 300);
            return probe(s);
        } catch (Exception e) {
            return false;
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static Integer fromProperty() {
        for (String name : new String[]{"service.adb.tls.port", "service.adb.tcp.port", "service.adb.port"}) {
            try {
                Process pr = new ProcessBuilder("/system/bin/getprop", name).redirectErrorStream(true).start();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] b = new byte[256];
                int n;
                while ((n = pr.getInputStream().read(b)) > 0) bos.write(b, 0, n);
                pr.waitFor(3, TimeUnit.SECONDS);
                String s = bos.toString("UTF-8").trim();
                if (!s.isEmpty() && !s.contains("[")) {
                    int v = Integer.parseInt(s);
                    if (v > 0 && v < 65536) return v;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /** 扫 30000-49999：无线调试的端口是随机分配的 */
    private static int scan() {
        final AtomicInteger found = new AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(96);
        final int lo = 30000, hi = 50000;
        for (int port = lo; port < hi && found.get() == 0; port++) {
            final int p = port;
            pool.submit(new Runnable() {
                @Override public void run() {
                    if (found.get() != 0) return;
                    Socket s = new Socket();
                    try {
                        s.connect(new InetSocketAddress("127.0.0.1", p), 120);
                        if (probe(s)) found.compareAndSet(0, p);
                    } catch (Exception ignored) {
                    } finally {
                        try {
                            s.close();
                        } catch (IOException ignored) {
                        }
                    }
                }
            });
        }
        pool.shutdown();
        try {
            pool.awaitTermination(45, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return found.get();
    }

    /** 发一个 CNXN，看到 A_CNXN 就认为是 adbd */
    private static boolean probe(Socket s) {
        try {
            DataOutputStream os = new DataOutputStream(s.getOutputStream());
            DataInputStream is = new DataInputStream(s.getInputStream());
            sendStatic(os, A_CNXN, A_VERSION, 4096, "host::probe\u0000".getBytes("UTF-8"));
            s.setSoTimeout(600);
            byte[] head = new byte[24];
            is.readFully(head);
            int command = (head[0] & 0xff) | ((head[1] & 0xff) << 8) | ((head[2] & 0xff) << 16) | ((head[3] & 0xff) << 24);
            return command == A_CNXN || command == A_AUTH;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- 报文 ----------

    private static final class Packet {
        int command, arg0, arg1;
        byte[] data;
    }

    private Packet read() throws IOException {
        return readFrom(in);
    }

    /** 从指定流读取一个 adb 报文（协商阶段用局部变量，避免依赖尚未初始化的 this.in） */
    private static Packet readFrom(DataInputStream in) throws IOException {
        byte[] header = new byte[24];
        in.readFully(header);
        int command = readInt(header, 0);
        int arg0 = readInt(header, 4);
        int arg1 = readInt(header, 8);
        int length = readInt(header, 12);
        int magic = readInt(header, 20);
        if ((command ^ 0xFFFFFFFF) != magic) throw new IOException("报文头校验失败");
        if (length < 0 || length > 16 * 1024 * 1024) throw new IOException("报文长度异常 " + length);
        Packet p = new Packet();
        p.command = command;
        p.arg0 = arg0;
        p.arg1 = arg1;
        p.data = new byte[length];
        if (length > 0) in.readFully(p.data);
        return p;
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        sendStatic(out, command, arg0, arg1, data);
    }

    private static void sendStatic(DataOutputStream os, int command, int arg0, int arg1, byte[] data) throws IOException {
        int length = data == null ? 0 : data.length;
        byte[] header = new byte[24];
        writeInt(header, 0, command);
        writeInt(header, 4, arg0);
        writeInt(header, 8, arg1);
        writeInt(header, 12, length);
        writeInt(header, 16, checksum(data));
        writeInt(header, 20, command ^ 0xFFFFFFFF);
        os.write(header);
        if (length > 0) os.write(data);
        os.flush();
    }

    private static int checksum(byte[] data) {
        if (data == null) return 0;
        int sum = 0;
        for (byte b : data) sum += b & 0xFF;
        return sum;
    }

    private static int readInt(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static void writeInt(byte[] b, int off, int v) {
        b[off] = (byte) v;
        b[off + 1] = (byte) (v >> 8);
        b[off + 2] = (byte) (v >> 16);
        b[off + 3] = (byte) (v >> 24);
    }

    @Override public void close() {
        closeQuietly(in);
        closeQuietly(out);
        closeQuietly(socket);
        socket = null;
        in = null;
        out = null;
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 从日志里抽请求头 */
    public static final class Headers {
        public String playerId = "";
        public String credential = "";
        public String masterVersion = "";
        public String logName = "";
    }

    private static final String LOG_DIR = "/sdcard/Android/data/com.bilibili.sirius.official/files/DeviceLogs";

    /** 在已连接的隧道上：找最新日志 → 取尾部 → 抽凭证（失败抛异常，消息可直接展示） */
    public static Headers readHeaders(AdbTunnel t) throws Exception {
        return readHeaders(t, LOG_DIR);
    }

    /** 指定日志目录（默认走国服 com.bilibili.sirius.official） */
    public static Headers readHeaders(AdbTunnel t, String logDir) throws Exception {
        String name = t.exec("ls -t " + logDir + "/*.log 2>/dev/null | head -1", 15000).trim();
        if (name.isEmpty()) throw new IOException("设备上没有找到日志文件（先启动一次游戏）");
        String text = t.exec("tail -c 3000000 '" + name + "'", 30000);
        Headers h = parse(text);
        h.logName = name.substring(name.lastIndexOf('/') + 1);
        if (h.playerId.isEmpty() || h.credential.isEmpty()) {
            throw new IOException("日志里还没有请求头（启动一次游戏，进到主界面再试）");
        }
        return h;
    }

    /** 旧版兼容：直接在 127.0.0.1 上找明文端口并读取日志（无 TLS） */
    public static Headers readLatestHeaders(File keyDir) throws Exception {
        AdbKey key = new AdbKey(keyDir);
        int port = findPort();
        if (port <= 0) {
            throw new IOException("找不到 adb 端口：先在「开发者选项 → 无线调试」里打开开关（页面保持开着）");
        }
        AdbTunnel t = new AdbTunnel(key);
        try {
            t.connect(port, 8000);
            return readHeaders(t);
        } finally {
            t.close();
        }
    }

    /** 取每个字段最后一次出现的值 */
    public static Headers parse(String text) {
        Headers h = new Headers();
        h.playerId = lastOf(text, "x-player-id");
        h.credential = lastOf(text, "x-player-credential");
        h.masterVersion = lastOf(text, "x-master-version");
        return h;
    }

    private static String lastOf(String text, String key) {
        String needle = "\"" + key + "\"";
        int at = text.lastIndexOf(needle);
        if (at < 0) return "";
        int colon = text.indexOf(':', at + needle.length());
        if (colon < 0) return "";
        int q1 = text.indexOf('"', colon);
        if (q1 < 0) return "";
        int q2 = text.indexOf('"', q1 + 1);
        if (q2 < 0) return "";
        return text.substring(q1 + 1, q2);
    }

    private AdbTunnel() {
        this.key = null;
    }

    static List<Integer> candidates() {
        return new ArrayList<>();
    }
}
