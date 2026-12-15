package com.yinji.my;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

/** Keep Settings in the foreground until the user has finished pairing. */
public final class PairNotifier {
    static final String CHANNEL = "adb_pair";
    static final String EXTRA_PAIR_DONE = "pair_done";
    static final String REPLY = "com.yinji.my.PAIR_REPLY";
    static final String KEY_CODE = "pair_code";
    private static final int ID = 0x50A1;

    private PairNotifier() {}

    static boolean enabled(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "无线调试配对", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("在通知内输入配对码，无需离开系统设置");
        nm.createNotificationChannel(channel);
        NotificationChannel actual = nm.getNotificationChannel(CHANNEL);
        return actual != null && actual.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    private static Notification.Builder base(Context c, String title, String message) {
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.mynotes_notification)
                .setLargeIcon(Icon.createWithResource(c, R.drawable.mynotes_logo))
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setLocalOnly(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(180_000);
        if (Build.VERSION.SDK_INT >= 29) b.setAllowSystemGeneratedContextualActions(false);
        return b;
    }

    static boolean show(Context c) {
        // A new pairing request must not reuse a notification left by an earlier build.
        cancel(c);
        return prompt(c, "MyNotes · 无线调试配对", "保留系统配对窗口，展开通知，点「输入配对码」。");
    }

    static boolean prompt(Context c, String title, String message) {
        // Only this explicit, single-use broadcast needs to accept RemoteInput.
        Intent intent = new Intent(c, PairReplyReceiver.class).setAction(REPLY);
        int flags = PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_ONE_SHOT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent reply = PendingIntent.getBroadcast(c, ID, intent, flags);
        RemoteInput input = new RemoteInput.Builder(KEY_CODE)
                .setLabel("6 位配对码").setAllowFreeFormInput(true).build();
        Notification.Action.Builder action = new Notification.Action.Builder(
                Icon.createWithResource(c, R.drawable.mynotes_notification), "输入配对码", reply)
                .addRemoteInput(input).setAllowGeneratedReplies(false);
        if (Build.VERSION.SDK_INT >= 28) action.setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY);
        if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true);
        return post(c, base(c, title, message)
                .addAction(action.build()).setOngoing(true).build());
    }

    static void progress(Context c) {
        post(c, base(c, "MyNotes · 正在配对", "请保持系统配对窗口打开。")
                .setProgress(0, 0, true).setOngoing(true).build());
    }

    static void showDone(Context c) {
        Intent it = new Intent(c, MainActivity.class).setAction(Intent.ACTION_VIEW)
                .putExtra(EXTRA_PAIR_DONE, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent done = PendingIntent.getActivity(c, ID, it,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        post(c, base(c, "MyNotes · 配对成功", "点按返回 MyNotes 并同步档案")
                .setContentIntent(done).setAutoCancel(true).build());
    }

    private static boolean post(Context c, Notification n) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm == null || !nm.areNotificationsEnabled()) return false;
            nm.notify(ID, n);
            return true;
        } catch (SecurityException denied) {
            return false;
        }
    }

    static void cancel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(ID);
    }
}
