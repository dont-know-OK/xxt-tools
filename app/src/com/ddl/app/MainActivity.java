package com.ddl.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {

    private static final int REQ_LOGIN = 1001;

    private WebView web;
    private int pendingIndex = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        web.setBackgroundColor(0xFFFFFBF2);
        web.addJavascriptInterface(new Bridge(), "A");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url == null || url.startsWith("file://")) return false;
                openInDetail(url, "");
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (pendingIndex >= 0) {
                    int idx = pendingIndex;
                    pendingIndex = -1;
                    js("window.__openIndex && window.__openIndex(" + idx + ")");
                }
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/ui.html");
        // Android 13+ 要单独申请通知权限，否则提醒发不出来
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{"android.permission.POST_NOTIFICATIONS"}, 2001);
            }
        } catch (Throwable ignored) {
        }
        try {
            Jobs.ensure(this);
        } catch (Throwable ignored) {
        }
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        js("window.__state && window.__state(" + buildState() + ")");
    }

    private void handleIntent(Intent it) {
        if (it == null || !it.hasExtra("openIndex")) return;
        int idx = it.getIntExtra("openIndex", -1);
        if (idx < 0) return;
        pendingIndex = idx;
        String cur = web.getUrl();
        if (cur != null && cur.startsWith("file://")) {
            pendingIndex = -1;
            js("window.__openIndex && window.__openIndex(" + idx + ")");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_LOGIN && res == RESULT_OK) {
            doRefresh(true);
            // 顺手探一下到底登上了没：登不上就直说，别让它默默显示"没有待交"
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final boolean ok = Xxt.checkLoggedIn();
                    if (ok) return;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "看起来还没登上，再登一次试试", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }).start();
        }
    }

    // ---------------------------------------------------------------- 内部

    private void doRefresh(boolean afterLogin) {
        js("window.__scanStart && window.__scanStart(" + afterLogin + ")");
        ScanEngine.start(this, new ScanEngine.Listener() {
            @Override
            public void onProgress(int done, int total, String name) {
                js("window.__progress && window.__progress(" + done + "," + total + ","
                        + JSONObject.quote(name == null ? "" : name) + ")");
            }

            @Override
            public void onDone(boolean ok, String error) {
                js("window.__done && window.__done(" + ok + ","
                        + JSONObject.quote(error == null ? "" : error) + ")");
                js("window.__state && window.__state(" + buildState() + ")");
            }
        });
    }

    private String buildState() {
        JSONObject o = new JSONObject();
        try {
            o.put("loggedIn", Store.loggedIn(this));
            o.put("lastUpdate", Store.lastUpdate(this));
            o.put("error", Store.lastError(this));
            o.put("running", ScanEngine.isRunning());
            o.put("summary", new JSONObject(Store.summaryJson(this)));
            o.put("diag", new JSONObject(Store.diagJson(this)));
            o.put("courseNames", new JSONArray(Store.lastCoursesJson(this)));
            o.put("selected", new JSONArray(Store.selectedNamesJson(this)));
            o.put("needPick", Store.needPick(this));
            o.put("ddlOn", Store.ddlOn(this));
            o.put("raw", new JSONObject(Store.rawJson(this)));
            o.put("courseLog", new JSONArray(Store.courseLogJson(this)));
            o.put("items", new JSONArray(Store.itemsJson(this)));
        } catch (Exception ignored) {
        }
        return o.toString();
    }

    private void js(final String code) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    web.evaluateJavascript(code, null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void openInDetail(String url, String title) {
        if (url == null || url.isEmpty()) return;
        Intent i = new Intent(this, DetailActivity.class);
        i.putExtra("url", url);
        i.putExtra("title", title == null ? "" : title);
        try {
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- JS 桥

    private class Bridge {

        @JavascriptInterface
        public String state() {
            return buildState();
        }

        @JavascriptInterface
        public void login() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startActivityForResult(
                            new Intent(MainActivity.this, LoginActivity.class), REQ_LOGIN);
                }
            });
        }

        @JavascriptInterface
        public void refresh() {
            doRefresh(false);
        }

        /** 保存"要扫的课"：空数组 = 扫全部。 */
        @JavascriptInterface
        public void setSelected(String json) {
            Store.setSelectedNamesJson(MainActivity.this, json);
            Store.setNeedPick(MainActivity.this, false);
        }

        /** 按课名打开"抓文档"页（课程 id 从上次扫描里取）。 */
        @JavascriptInterface
        public String docs() {
            try {
                return Docs.list(MainActivity.this).toString();
            } catch (Throwable e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public void openDocFile(final String uri) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Docs.open(MainActivity.this, uri);
                    } catch (Throwable e) {
                        Toast.makeText(MainActivity.this, "打不开：" + e.getMessage(),
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        @JavascriptInterface
        public void setDdl(final boolean on) {
            Store.setDdlOn(MainActivity.this, on);
        }

        @JavascriptInterface
        public void testNotify() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Ddl.test(MainActivity.this);
                    } catch (Throwable ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void openDoc(final String name) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        JSONArray arr = new JSONArray(Store.coursesFullJson(MainActivity.this));
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null || !name.equals(o.optString("name"))) continue;
                            Intent it = new Intent(MainActivity.this, DocActivity.class);
                            it.putExtra("name", o.optString("name"));
                            it.putExtra("courseid", o.optString("courseid"));
                            it.putExtra("clazzid", o.optString("clazzid"));
                            it.putExtra("cpi", o.optString("cpi"));
                            startActivity(it);
                            return;
                        }
                        Toast.makeText(MainActivity.this,
                                "没这门课的 id，先扫一次", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this,
                                "打开失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        /**
         * 解除 9010：在学习通的人机验证页里手动输入 4 位验证码。
         * 验证页和抓取用的是同一个 WebView cookie，所以在这里过掉验证，
         * 抓取层的请求也就跟着解封了 —— 同时把冷却清零，回来就能立刻重扫。
         */
        @JavascriptInterface
        public void unlock() {
            Store.setBlockedUntil(MainActivity.this, 0L);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openInDetail("https://mooc1.chaoxing.com/antispiderShowVerify.ac",
                            "解除限流 · 输入验证码");
                }
            });
        }

        @JavascriptInterface
        public void open(final String url, final String title) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openInDetail(url, title);
                }
            });
        }

        @JavascriptInterface
        public void openIndex(final int idx) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        JSONArray a = new JSONArray(Store.itemsJson(MainActivity.this));
                        JSONObject o = a.optJSONObject(idx);
                        if (o != null) {
                            openInDetail(o.optString("url", ""), o.optString("title", ""));
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public String logout() {
            Store.clear(MainActivity.this);
            Jobs.cancel(MainActivity.this);
            try {
                NoteWidget.refresh(MainActivity.this);
            } catch (Throwable ignored) {
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        CookieManager cm = CookieManager.getInstance();
                        cm.removeAllCookies(null);
                        cm.flush();
                    } catch (Throwable ignored) {
                    }
                }
            });
            return buildState();
        }

        @JavascriptInterface
        public void copy(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ClipboardManager cmb =
                                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cmb.setPrimaryClip(ClipData.newPlainText("xxtnote", text));
                        Toast.makeText(MainActivity.this, "已复制到剪贴板",
                                Toast.LENGTH_SHORT).show();
                    } catch (Throwable t) {
                        Toast.makeText(MainActivity.this, "复制失败",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
    }
}
