package com.ddl.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** 桌面便签本体。固定 4 行 —— 稳（不依赖 RemoteViewsService），也够看。 */
public class NoteWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "com.ddl.app.WIDGET_REFRESH";

    private static final int[] ROW = {R.id.row0, R.id.row1, R.id.row2, R.id.row3};
    private static final int[] TITLE = {R.id.r0_title, R.id.r1_title, R.id.r2_title, R.id.r3_title};
    private static final int[] COURSE = {R.id.r0_course, R.id.r1_course, R.id.r2_course, R.id.r3_course};
    private static final int[] DDL = {R.id.r0_ddl, R.id.r1_ddl, R.id.r2_ddl, R.id.r3_ddl};

    private static final int C_EXPIRED = 0xFF9AA0A6;
    private static final int C_HOT = 0xFFC0392B;
    private static final int C_WARM = 0xFFB54708;
    private static final int C_NORMAL = 0xFF7C7458;
    private static final int C_NONE = 0xFF9AA0A6;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) {
            try {
                m.updateAppWidget(id, build(c));
            } catch (Throwable ignored) {
            }
        }
        // 系统每 30 分钟喊一次 onUpdate：顺手去拉一把新数据（ScanEngine 会自己去重）
        try {
            if (Store.loggedIn(c) && !ScanEngine.isRunning()) ScanEngine.start(c, null);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (ACTION_REFRESH.equals(i.getAction())) {
            ScanEngine.start(c, null);
            refresh(c);
            return;
        }
        super.onReceive(c, i);
    }

    static void refresh(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, NoteWidget.class));
            if (ids == null || ids.length == 0) return;
            RemoteViews v = build(c);
            for (int id : ids) m.updateAppWidget(id, v);
        } catch (Throwable ignored) {
        }
    }

    static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        JSONArray arr = new JSONArray();
        try {
            arr = new JSONArray(Store.itemsJson(c));
        } catch (Exception ignored) {
        }
        int n = arr.length();
        boolean logged = Store.loggedIn(c);
        long lu = Store.lastUpdate(c);

        v.setTextViewText(R.id.header_title, logged ? "待交" : "没登录");
        v.setOnClickPendingIntent(R.id.header_title, openApp(c));
        v.setOnClickPendingIntent(R.id.header_refresh, refreshPi(c));
        if (n > 0) {
            v.setTextViewText(R.id.header_count, n + " 项");
        } else {
            v.setTextViewText(R.id.header_count, "");
        }

        // 空状态
        String empty = null;
        if (!logged) {
            empty = "点这里登录学习通，然后点 ⟳ 拉作业";
        } else if (n == 0) {
            empty = lu > 0 ? "全交完了 🎉" : "点 ⟳ 拉一次作业";
        }
        if (empty != null) {
            v.setViewVisibility(R.id.empty_text, View.VISIBLE);
            v.setTextViewText(R.id.empty_text, empty);
            v.setOnClickPendingIntent(R.id.empty_text, openApp(c));
        } else {
            v.setViewVisibility(R.id.empty_text, View.GONE);
        }

        long now = System.currentTimeMillis();
        for (int i = 0; i < ROW.length; i++) {
            if (logged && i < n) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    v.setViewVisibility(ROW[i], View.GONE);
                    continue;
                }
                v.setViewVisibility(ROW[i], View.VISIBLE);
                v.setTextViewText(TITLE[i], nz(o.optString("title", "")));

                String kind = o.optString("kind", "hw");
                String label = "exam".equals(kind) ? "考试" : ("quiz".equals(kind) ? "测验" : "作业");
                v.setTextViewText(COURSE[i], nz(o.optString("course", "")) + " · " + label);

                long ms = o.optLong("deadlineMs", -1L);
                v.setTextViewText(DDL[i], ddlText(ms, now));
                v.setTextColor(DDL[i], ddlColor(ms, now));

                PendingIntent pi = openItem(c, i);
                v.setOnClickPendingIntent(ROW[i], pi);
                v.setOnClickPendingIntent(TITLE[i], pi);
            } else {
                v.setViewVisibility(ROW[i], View.GONE);
            }
        }

        StringBuilder f = new StringBuilder();
        if (lu > 0) {
            f.append(fmtClock(lu)).append(" 更新");
        } else {
            f.append("还没拉过");
        }
        if (n > ROW.length) f.append(" · 还有 ").append(n - ROW.length).append(" 项");
        v.setTextViewText(R.id.footer_text, f.toString());
        v.setOnClickPendingIntent(R.id.footer_text, openApp(c));
        return v;
    }

    // ---------------------------------------------------------------- 文案

    private static String ddlText(long ms, long now) {
        if (ms <= 0) return "无截止";
        long diff = ms - now;
        if (diff < 0) return "已过期";
        if (diff < 6L * 3600_000L) {
            long min = diff / 60000L;
            if (min < 60) return "剩 " + Math.max(1, min) + " 分";
            return "剩 " + (diff / 3600_000L) + " 小时";
        }
        Calendar a = Calendar.getInstance();
        a.setTimeInMillis(now);
        Calendar b = Calendar.getInstance();
        b.setTimeInMillis(ms);
        long dayA = dayStart(a), dayB = dayStart(b);
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.CHINA);
        if (dayA == dayB) return "今天 " + hm.format(new Date(ms));
        if (dayB - dayA == 86400_000L) return "明天 " + hm.format(new Date(ms));
        if (dayB - dayA == 2 * 86400_000L) return "后天 " + hm.format(new Date(ms));
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
    }

    private static int ddlColor(long ms, long now) {
        if (ms <= 0) return C_NONE;
        long diff = ms - now;
        if (diff < 0) return C_EXPIRED;
        if (diff < 24L * 3600_000L) return C_HOT;
        if (diff < 72L * 3600_000L) return C_WARM;
        return C_NORMAL;
    }

    private static long dayStart(Calendar c) {
        Calendar t = (Calendar) c.clone();
        t.set(Calendar.HOUR_OF_DAY, 0);
        t.set(Calendar.MINUTE, 0);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        return t.getTimeInMillis();
    }

    private static String fmtClock(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ms));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    // ---------------------------------------------------------------- 点击

    private static PendingIntent refreshPi(Context c) {
        Intent i = new Intent(c, NoteWidget.class).setAction(ACTION_REFRESH);
        return PendingIntent.getBroadcast(c, 1, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.setData(Uri.parse("xxtnote://app"));
        return PendingIntent.getActivity(c, 2, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openItem(Context c, int index) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.setData(Uri.parse("xxtnote://item/" + index));
        i.putExtra("openIndex", index);
        return PendingIntent.getActivity(c, 100 + index, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
