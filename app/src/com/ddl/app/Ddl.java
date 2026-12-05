package com.ddl.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * DDL 提醒：跟着扫描走，不设闹钟。
 * 每次扫描成功后检查一遍，谁刚跨过「24 小时 / 12 小时」就推一条通知，每级只响一次。
 */
final class Ddl {

    private static final String CH = "ddl";
    private static final long H12 = 12L * 3600L * 1000L;
    private static final long H24 = 24L * 3600L * 1000L;

    private Ddl() {}

    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm =
                (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CH) != null) return;
        NotificationChannel ch = new NotificationChannel(CH, "截止提醒",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("作业/考试快到截止时间时提醒");
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
    }

    /** 扫描成功后调用。 */
    static void check(Context c, List<Xxt.Item> items) {
        if (!Store.ddlOn(c)) return;
        ensureChannel(c);
        // 夜里不打扰：23:00–07:00 直接跳过（不记录，早上扫描时会补提醒）
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int hh = cal.get(java.util.Calendar.HOUR_OF_DAY);
        if (hh >= 23 || hh < 7) return;

        long now = System.currentTimeMillis();
        Set<String> fired = new HashSet<>(Store.ddlFired(c));
        int posted = 0;
        for (Xxt.Item it : items) {
            long dl = it.deadlineMs;
            if (dl <= now) continue;                 // 已过期不提醒
            long left = dl - now;
            String level = null;
            if (left <= H12) level = "12h";
            else if (left <= H24) level = "24h";
            if (level == null) continue;
            String key = hash(it.course + "|" + it.title + "|" + dl) + "|" + level;
            if (fired.contains(key)) continue;       // 这一级已经响过了
            fired.add(key);
            post(c, key.hashCode(), it, left, level);
            posted++;
        }
        if (posted > 0) Store.setDdlFired(c, fired);
    }

    /** 设置里的「发条测试通知」。 */
    static void test(Context c) {
        ensureChannel(c);
        Xxt.Item it = new Xxt.Item();
        it.course = "测试课程";
        it.title = "这是一条测试提醒，收到就说明通知通";
        it.kind = "hw";
        it.url = "";
        post(c, 99001, it, H12, "12h");
    }

    private static void post(Context c, int id, Xxt.Item it, long left, String level) {
        String when;
        if ("12h".equals(level)) {
            when = "还剩 " + Math.max(1, left / 3600000L) + " 小时";
        } else {
            when = "还剩不到 24 小时";
        }
        String kind = "exam".equals(it.kind) ? "考试" : ("quiz".equals(it.kind) ? "单元测验" : "作业");
        String title = when + " · " + it.course;
        String text = it.title + "（" + kind + "）";

        Intent i = new Intent(c, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, id, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.icon)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(pi);

        NotificationManager nm =
                (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(id, b.build());
            } catch (Throwable ignored) {
            }
        }
    }

    private static String hash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < 8; k++) sb.append(String.format("%02x", d[k]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
