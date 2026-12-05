package com.ddl.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 扫描调度：单线程串行 + 全局去重，避免用户连点刷新把账号刷进风控。 */
final class ScanEngine {

    interface Listener {
        void onProgress(int done, int total, String name);

        void onDone(boolean ok, String error);
    }

    private static final ExecutorService EX = Executors.newSingleThreadExecutor();
    private static volatile boolean running = false;

    private ScanEngine() {}

    static boolean isRunning() {
        return running;
    }

    /** 距离冷却结束还剩多少毫秒（<=0 表示没在冷却）。 */
    static long cooldownLeft(Context ctx) {
        long left = Store.blockedUntil(ctx) - System.currentTimeMillis();
        return left > 0 ? left : 0;
    }

    static void start(final Context ctx, final Listener l) {
        final Handler main = new Handler(Looper.getMainLooper());
        // 刚被反爬拦过就先歇着，别再撞
        if (cooldownLeft(ctx) > 0) {
            if (l != null) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        l.onDone(false, "RATE_LIMITED");
                    }
                });
            }
            return;
        }
        if (running) {
            if (l != null) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        l.onDone(true, "扫描已经在跑了");
                    }
                });
            }
            return;
        }
        running = true;
        final Context app = ctx.getApplicationContext();
        EX.execute(new Runnable() {
            @Override
            public void run() {
                Xxt.Result r = null;
                String fatal = "";
                java.util.Set<String> only = new java.util.HashSet<>();
                try {
                    org.json.JSONArray sel = new org.json.JSONArray(Store.selectedNamesJson(app));
                    for (int i = 0; i < sel.length(); i++) only.add(sel.optString(i));
                } catch (Exception ignored) {
                }
                // 还没拿到过课程列表：这次只列课程，让用户先勾
                boolean listOnly = only.isEmpty();
                try {
                    r = Xxt.scan(only, listOnly, new Xxt.Progress() {
                        @Override
                        public void onCourse(final int done, final int total, final String name) {
                            if (l == null) return;
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    l.onProgress(done, total, name);
                                }
                            });
                        }
                    });
                } catch (Throwable t) {
                    fatal = t.getClass().getSimpleName() + ": " + t.getMessage();
                }

                boolean ok;
                String err;
                if (r == null) {
                    ok = false;
                    err = fatal;
                    Store.setLastError(app, err);
                } else {
                    err = r.error;
                    ok = err == null || err.isEmpty();
                    if (r.allCourses != null && r.allCourses.length() > 0) {
                        Store.setLastCoursesJson(app, r.allCourses.toString());
                    }
                    if (r.allCoursesFull != null && r.allCoursesFull.length() > 0) {
                        Store.setCoursesFullJson(app, r.allCoursesFull.toString());
                    }
                    try {
                        Ddl.check(app, r.items);
                    } catch (Throwable ignored) {
                    }
                    Store.setNeedPick(app, r.needPick);
                    // 只有抓成功才覆盖列表；抓失败（含登录过期）保留上一份，别让便签变空
                    if (ok && !listOnly) {
                        Store.setItemsJson(app, r.itemsJson().toString());
                        Store.setSummaryJson(app, r.summaryJson().toString());
                        Store.setLastUpdate(app, System.currentTimeMillis());
                    }
                    Store.setDiagJson(app, r.diag.toString());
                    Store.setRawJson(app, r.raw.toString());
                    Store.setCourseLogJson(app, r.courseLog.toString());
                    Store.setLastError(app, err);
                    Store.setLoggedIn(app, !"NOT_LOGGED_IN".equals(err));
                    // 被 9010 拦了：冷静 20 分钟，定时任务和小组件都别再去撞
                    if ("RATE_LIMITED".equals(err)) {
                        Store.setBlockedUntil(app,
                                System.currentTimeMillis() + 20L * 60L * 1000L);
                    } else if (ok) {
                        Store.setBlockedUntil(app, 0L);
                    }
                }

                try {
                    NoteWidget.refresh(app);
                } catch (Throwable ignored) {
                }

                running = false;
                final boolean fok = ok;
                final String ferr = err;
                if (l != null) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            l.onDone(fok, ferr);
                        }
                    });
                }
            }
        });
    }
}
