package com.yinji.my;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.net.InetAddress;
import java.net.NetworkInterface;

/** The notification reply never starts an Activity or stores the code. */
public final class PairReplyReceiver extends BroadcastReceiver {
    private static final String RETRY = "请重新打开系统配对窗口，输入新生成的 6 位码。";
    private static final String MISSING = "未发现本机配对窗口。请先在无线调试中选择「使用配对码配对设备」。";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // All state transitions, including the timeout, run on the main looper.
    private static Attempt active;

    static boolean busy() {
        return active != null;
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !PairNotifier.REPLY.equals(intent.getAction()) || busy()) return;
        Context app = context.getApplicationContext();
        Bundle results = RemoteInput.getResultsFromIntent(intent);
        CharSequence value = results == null ? null : results.getCharSequence(PairNotifier.KEY_CODE);
        String code = value == null ? "" : value.toString().trim();
        if (!code.matches("[0-9]{6}")) {
            PairNotifier.prompt(app, "MyNotes · 配对码格式有误", "请直接输入 6 位数字，包括开头的 0。");
            return;
        }
        active = new Attempt(app, goAsync());
        active.start(code);
    }

    private static final class Attempt {
        final Context app;
        final PendingResult result;
        final Runnable deadline = () -> finish("配对超时", RETRY);

        Attempt(Context app, PendingResult result) {
            this.app = app;
            this.result = result;
        }

        void start(String code) {
            MAIN.postDelayed(deadline, 8500);
            try {
                PairNotifier.progress(app);
                // Discover after submission. The system changes ports when a window is reopened.
                AdbDiscovery.discover(app, 2600, discovery -> {
                    if (active != this) return;
                    AdbDiscovery.Endpoint ep = discovery == null ? null : discovery.pairing;
                    if (ep == null || ep.port <= 0) {
                        finish("未找到配对窗口", MISSING);
                        return;
                    }
                    new Thread(() -> submit(ep, code), "MY-pair").start();
                });
            } catch (RuntimeException error) {
                finish("暂时无法配对", RETRY);
            }
        }

        private void submit(AdbDiscovery.Endpoint ep, String code) {
            try {
                // A nearby device can advertise the same service. Never send a reply to it.
                InetAddress address = InetAddress.getByName(ep.host);
                if (!address.isLoopbackAddress() && NetworkInterface.getByInetAddress(address) == null) {
                    MAIN.post(() -> finish("未找到本机配对窗口", MISSING));
                    return;
                }
                File dir = app.getExternalFilesDir(null);
                if (dir == null) {
                    MAIN.post(() -> finish("应用存储不可用", "请检查本机存储后重试。"));
                    return;
                }
                AdbPairing.pair(ep.host, ep.port, code, new AdbKey(dir), 3000);
                MAIN.post(() -> finish(null, null));
            } catch (Exception | LinkageError error) {
                MAIN.post(() -> finish("配对未完成", RETRY));
            }
        }

        private void finish(String title, String message) {
            if (active != this) return;
            active = null;
            MAIN.removeCallbacks(deadline);
            try {
                if (title == null) PairNotifier.showDone(app);
                else PairNotifier.prompt(app, "MyNotes · " + title, message);
            } finally {
                result.finish();
            }
        }
    }
}
