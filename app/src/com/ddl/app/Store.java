package com.ddl.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 极简持久化：所有数据都塞 SharedPreferences，够用且不会崩。 */
final class Store {
    private static final String PREF = "xxtnote";

    private Store() {}

    static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static String itemsJson(Context c) {
        return p(c).getString("items", "[]");
    }

    static void setItemsJson(Context c, String s) {
        p(c).edit().putString("items", s == null ? "[]" : s).apply();
    }

    static long lastUpdate(Context c) {
        return p(c).getLong("lastUpdate", 0L);
    }

    static void setLastUpdate(Context c, long t) {
        p(c).edit().putLong("lastUpdate", t).apply();
    }

    static String lastError(Context c) {
        return p(c).getString("lastError", "");
    }

    static void setLastError(Context c, String s) {
        p(c).edit().putString("lastError", s == null ? "" : s).apply();
    }

    static String summaryJson(Context c) {
        return p(c).getString("summary", "{}");
    }

    static void setSummaryJson(Context c, String s) {
        p(c).edit().putString("summary", s == null ? "{}" : s).apply();
    }

    static String diagJson(Context c) {
        return p(c).getString("diag", "{}");
    }

    static void setDiagJson(Context c, String s) {
        p(c).edit().putString("diag", s == null ? "{}" : s).apply();
    }

    static String rawJson(Context c) {
        return p(c).getString("raw", "{}");
    }

    static void setRawJson(Context c, String s) {
        p(c).edit().putString("raw", s == null ? "{}" : s).apply();
    }

    static String courseLogJson(Context c) {
        return p(c).getString("courseLog", "[]");
    }

    /** 用户勾选要扫的课名（空数组 = 扫全部）。 */
    static String selectedNamesJson(Context c) {
        return p(c).getString("selectedNames", "[]");
    }

    static void setSelectedNamesJson(Context c, String s) {
        p(c).edit().putString("selectedNames", s == null ? "[]" : s).apply();
    }

    /** 上次扫到的全部课程名，给勾选列表用。 */
    static String lastCoursesJson(Context c) {
        return p(c).getString("lastCourses", "[]");
    }

    static void setLastCoursesJson(Context c, String s) {
        p(c).edit().putString("lastCourses", s == null ? "[]" : s).apply();
    }

    static boolean needPick(Context c) {
        return p(c).getBoolean("needPick", false);
    }

    static void setNeedPick(Context c, boolean v) {
        p(c).edit().putBoolean("needPick", v).apply();
    }

    /** 全部课程连同 id（抓文档要用 courseid/clazzid/cpi）。 */
    static String coursesFullJson(Context c) {
        return p(c).getString("coursesFull", "[]");
    }

    static void setCoursesFullJson(Context c, String s) {
        p(c).edit().putString("coursesFull", s == null ? "[]" : s).apply();
    }

    /** DDL 通知开关（默认开）。 */
    static boolean ddlOn(Context c) {
        return p(c).getBoolean("ddlOn", true);
    }

    static void setDdlOn(Context c, boolean v) {
        p(c).edit().putBoolean("ddlOn", v).apply();
    }

    /** 已经提醒过的「作业+级别」，防止同一件事每 30 分钟响一次。 */
    static java.util.Set<String> ddlFired(Context c) {
        try {
            return new java.util.HashSet<>(p(c).getStringSet("ddlFired", new java.util.HashSet<String>()));
        } catch (Exception e) {
            return new java.util.HashSet<>();
        }
    }

    static void setDdlFired(Context c, java.util.Set<String> set) {
        java.util.Set<String> copy = new java.util.HashSet<>(set);
        if (copy.size() > 400) {
            java.util.Iterator<String> it = copy.iterator();
            while (copy.size() > 300 && it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        p(c).edit().putStringSet("ddlFired", copy).apply();
    }

    static void setCourseLogJson(Context c, String s) {
        p(c).edit().putString("courseLog", s == null ? "[]" : s).apply();
    }

    /** 触发反爬后的冷却截止时间：到这个点之前不再自动扫描。 */
    static long blockedUntil(Context c) {
        return p(c).getLong("blockedUntil", 0L);
    }

    static void setBlockedUntil(Context c, long t) {
        p(c).edit().putLong("blockedUntil", t).apply();
    }

    static boolean loggedIn(Context c) {
        return p(c).getBoolean("loggedIn", false);
    }

    static void setLoggedIn(Context c, boolean v) {
        p(c).edit().putBoolean("loggedIn", v).apply();
    }

    static void clear(Context c) {
        p(c).edit().clear().apply();
    }
}
