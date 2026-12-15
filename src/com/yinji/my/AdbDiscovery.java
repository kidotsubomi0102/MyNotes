package com.yinji.my;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * 用系统 mDNS（NsdManager）发现本机「无线调试」的两个端口：
 *  - _adb-tls-connect._tcp  → 连接端口（shell / 读日志用）
 *  - _adb-tls-pairing._tcp  → 配对端口（打开「使用配对码配对设备」弹窗时才出现）
 *
 * 端口每次开关无线调试都会变，所以不能写死；发现失败时界面上仍可手动填。
 */
public final class AdbDiscovery {

    public static final class Endpoint {
        public final String host;
        public final int port;
        public Endpoint(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    public static final class Result {
        public Endpoint connect;
        public Endpoint pairing;
    }

    public interface Callback {
        void onDone(Result result);
    }

    private static final class Found {
        final NsdServiceInfo info;
        final int kind; // 1=connect 2=pairing
        Found(NsdServiceInfo info, int kind) {
            this.info = info;
            this.kind = kind;
        }
    }

    private AdbDiscovery() {
    }

    /** 发现最多 timeoutMs 毫秒后回调（主线程），返回找到的端口（可能为空） */
    public static void discover(Context context, long timeoutMs, final Callback cb) {
        final Context app = context.getApplicationContext();
        final NsdManager nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        final Handler main = new Handler(Looper.getMainLooper());
        final Result result = new Result();

        if (nsd == null) {
            cb.onDone(result);
            return;
        }

        final List<NsdManager.DiscoveryListener> listeners = new ArrayList<>();
        final List<Found> pending = new ArrayList<>();
        final boolean[] done = {false};
        final boolean[] resolving = {false};
        final int[] currentKind = {0};

        final Runnable finish = new Runnable() {
            @Override public void run() {
                if (done[0]) return;
                done[0] = true;
                for (NsdManager.DiscoveryListener l : listeners) {
                    try { nsd.stopServiceDiscovery(l); } catch (Exception ignored) { }
                }
                cb.onDone(result);
            }
        };

        final NsdManager.ResolveListener resolver = new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo info, int errorCode) {
                resolving[0] = false;
                drain(nsd, this, pending, resolving, currentKind, result);
            }
            @Override public void onServiceResolved(NsdServiceInfo info) {
                try {
                    int kind = currentKind[0];
                    if (kind == 0) {
                        kind = info.getServiceType() != null
                                && info.getServiceType().contains("pairing") ? 2 : 1;
                    }
                    String host = hostOf(info);
                    if (host == null || host.isEmpty()) host = "127.0.0.1";
                    Endpoint ep = new Endpoint(host, info.getPort());
                    if (kind == 1) {
                        if (result.connect == null) result.connect = ep;
                    } else {
                        if (result.pairing == null) result.pairing = ep;
                    }
                } catch (Exception ignored) {
                } finally {
                    resolving[0] = false;
                    drain(nsd, this, pending, resolving, currentKind, result);
                }
            }
        };

        final String[] types = {"_adb-tls-connect._tcp", "_adb-tls-pairing._tcp"};
        boolean started = false;
        for (int i = 0; i < types.length; i++) {
            final int kind = i + 1;
            final NsdManager.DiscoveryListener l = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String serviceType) { }
                @Override public void onServiceFound(NsdServiceInfo info) {
                    synchronized (pending) { pending.add(new Found(info, kind)); }
                    drain(nsd, resolver, pending, resolving, currentKind, result);
                }
                @Override public void onServiceLost(NsdServiceInfo info) { }
                @Override public void onDiscoveryStopped(String serviceType) { }
                @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) { }
                @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) { }
            };
            listeners.add(l);
            try {
                nsd.discoverServices(types[i], NsdManager.PROTOCOL_DNS_SD, l);
                started = true;
            } catch (Exception e) {
                // 个别机型要求类型带结尾点
                try {
                    nsd.discoverServices(types[i] + ".", NsdManager.PROTOCOL_DNS_SD, l);
                    started = true;
                } catch (Exception ignored) {
                }
            }
        }
        if (!started) {
            cb.onDone(result);
            return;
        }
        main.postDelayed(finish, timeoutMs);
    }

    private static void drain(NsdManager nsd, NsdManager.ResolveListener r,
                              List<Found> pending, boolean[] resolving,
                              int[] currentKind, Result result) {
        // resolveService 同一时间只能有一个，排队串行解析
        if (resolving[0]) return;
        Found f;
        synchronized (pending) {
            if (pending.isEmpty()) return;
            f = pending.remove(0);
        }
        resolving[0] = true;
        currentKind[0] = f.kind;
        try {
            nsd.resolveService(f.info, r);
        } catch (Exception e) {
            resolving[0] = false;
        }
    }

    private static String hostOf(NsdServiceInfo info) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                java.util.List<InetAddress> all = info.getHostAddresses();
                if (all != null && !all.isEmpty()) return clean(all.get(0).getHostAddress());
            }
        } catch (Throwable ignored) {
        }
        try {
            InetAddress h = info.getHost();
            return h == null ? null : clean(h.getHostAddress());
        } catch (Throwable t) {
            return null;
        }
    }

    private static String clean(String host) {
        if (host == null) return null;
        int pct = host.indexOf('%');
        return pct >= 0 ? host.substring(0, pct) : host;
    }
}
