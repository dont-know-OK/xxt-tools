package com.ddl.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 抓文档（探测版）。
 * 思路：不自己解析任务点结构，直接把课程的章节页用 WebView 打开，
 * 用户在里面点开那份 PPT，这里负责把 objectid 抓出来、试一下 status 接口。
 * 先看清楚真实返回，再决定怎么落地成"存 PDF"。
 */
public class DocActivity extends Activity {

    private static final Pattern P_OBJ = Pattern.compile("objectid=([0-9a-zA-Z]{6,})");

    private static final Pattern P_CH = Pattern.compile("chapterId=(\\d+)");
    private static final Pattern P_CID = Pattern.compile("courseId=(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_CLZ = Pattern.compile("clazzid=(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern P_CPI = Pattern.compile("cpi=(\\d+)");

    private WebView web;
    private final List<String> seen = new ArrayList<>();
    private final List<String> interesting = new ArrayList<>();
    private android.net.Uri lastUri;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final String courseid = getIntent().getStringExtra("courseid");
        final String clazzid = getIntent().getStringExtra("clazzid");
        final String cpi = getIntent().getStringExtra("cpi");
        String name = getIntent().getStringExtra("name");
        setTitle(name == null ? "抓资料" : name);

        FrameLayout root = new FrameLayout(this);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setUserAgentString(Http.UA);
        try {
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        } catch (Throwable ignored) {
        }
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                note(req.getUrl() == null ? "" : req.getUrl().toString());
                return false;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                note(url);
                return false;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                note(url);
            }

            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView v, WebResourceRequest req) {
                try {
                    String u = req.getUrl() == null ? "" : req.getUrl().toString();
                    if (looksLikeDoc(u)) {
                        if (!interesting.contains(u) && interesting.size() < 150) {
                            interesting.add(u);
                        }
                    }
                } catch (Throwable ignored) {
                }
                return null;   // 不拦，让页面正常加载
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Button batchBtn = new Button(this);
        batchBtn.setText("整章全下");
        batchBtn.setAllCaps(false);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        blp.setMargins(0, 0, 28, 132);
        root.addView(batchBtn, blp);
        batchBtn.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                batch();
            }
        });

        Button btn = new Button(this);
        btn.setText("存这份 PDF（探测）");
        btn.setAllCaps(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        lp.setMargins(0, 0, 28, 56);
        root.addView(btn, lp);
        btn.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                probe();
            }
        });

        setContentView(root);

        // 章节页要 enc/openc 签名，从课程中间页取一次
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String mid = Http.get(Xxt.URL_STUMIDDLE + "?courseid=" + courseid
                            + "&clazzid=" + clazzid + "&cpi=" + cpi + "&ismooc2=1&v=2");
                    String enc = Xxt.hidden(mid, "enc");
                    String openc = Xxt.hidden(mid, "openc");
                    final String url = Xxt.URL_CHAPTER + "?courseid=" + courseid
                            + "&clazzid=" + clazzid + "&cpi=" + cpi
                            + "&enc=" + enc + "&openc=" + openc
                            + "&fromMiddle=1&ut=s&t=" + System.currentTimeMillis();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            web.loadUrl(url);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(DocActivity.this,
                                    "打开章节页失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void note(String url) {
        if (url == null || url.isEmpty()) return;
        if (!url.contains("objectid=")) return;
        if (seen.size() >= 40) return;
        if (!seen.contains(url)) seen.add(url);
    }

    private String pickObjectId() {
        List<String> all = new ArrayList<>(seen);
        String cur = web == null ? "" : web.getUrl();
        if (cur != null && !cur.isEmpty()) all.add(cur);
        // 从后往前找：最后出现的那个通常就是刚点开的那份
        for (int i = all.size() - 1; i >= 0; i--) {
            Matcher m = P_OBJ.matcher(all.get(i));
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /** 在页面里跑：扫自身和所有同域 iframe，找 objectid 或能看到它的位置。 */
    private static final String JS_PROBE =
            "(function(){function c(w,d,o){if(d>3)return;var doc;try{doc=w.document}"
          + "catch(e){o.push('[L'+d+'] 跨域');return}var h='';try{h=doc.documentElement.outerHTML}catch(e){}"
          + "var k=h.indexOf('objectid');if(k>=0)o.push('[L'+d+'] html@'+k+': '+h.substring(Math.max(0,k-70),k+150));"
          + "var l='';try{l=String(w.location.href)}catch(e){}"
          + "if(l.indexOf('objectid')>=0)o.push('[L'+d+'] URL: '+l);"
          + "var fs=[];try{fs=doc.querySelectorAll('iframe')}catch(e){}"
          + "for(var i=0;i<fs.length;i++){var s='';try{s=fs[i].getAttribute('src')||''}catch(e){}"
          + "o.push('[L'+d+'] if'+i+': '+s.slice(0,200));"
          + "try{c(fs[i].contentWindow,d+1,o)}catch(e){o.push('[L'+d+'] if'+i+' 跨域')}}}"
          + "var o=[];try{c(window,0,o)}catch(e){o.push('ERR '+e)}return o.join(' || ')})()";

    /** 把这一页（含同域子帧）里所有 32 位 objectid 捞出来。 */
    private static final String JS_OBJLIST =
            "(function(){var out={},res=[];"
          + "function scan(w,d){if(d>3)return;var doc;try{doc=w.document}catch(e){return}"
          + "var h='';try{h=doc.documentElement.outerHTML}catch(e){}"
          + "var re=/objectid[^0-9a-f]{1,4}([0-9a-f]{32})/g,m;"
          + "while((m=re.exec(h))){if(!out[m[1]]){out[m[1]]=1;res.push(m[1]);}}"
          + "var fs=[];try{fs=doc.querySelectorAll('iframe')}catch(e){}"
          + "for(var i=0;i<fs.length;i++){try{scan(fs[i].contentWindow,d+1)}catch(e){}}}"
          + "scan(window,0);return res.join(',');})()";

    private void probe() {
        final String curUrl = web == null ? "" : web.getUrl();
        String oid = pickObjectId();
        if (oid != null) {
            statusAndShow(oid, curUrl);
            return;
        }
        // 先在页面里翻一遍：同域的 iframe 是能读到的
        try {
            web.evaluateJavascript(JS_PROBE, new android.webkit.ValueCallback<String>() {
                @Override
                public void onReceiveValue(String v) {
                    probeDeep(curUrl, unquoteJs(v));
                }
            });
        } catch (Throwable e) {
            probeDeep(curUrl, "注入失败: " + e.getMessage());
        }
    }

    /** 页面自己请求过的文件地址就是最靠得住的线索，直接用。 */
    private void downloadBest() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.util.List<String> queue = new java.util.ArrayList<>(interesting);
                java.util.Collections.sort(queue, new java.util.Comparator<String>() {
                    @Override
                    public int compare(String a, String b) {
                        return docScore(b) - docScore(a);
                    }
                });
                StringBuilder sb = new StringBuilder();
                sb.append("共截获 ").append(queue.size()).append(" 条，全列：\n");
                for (int i = 0; i < queue.size(); i++) {
                    sb.append("  ").append(i + 1).append(") [").append(docScore(queue.get(i)))
                      .append("] ").append(shorten(queue.get(i))).append("\n");
                }
                sb.append("\n=== 挨个试（最多 12 个）===\n");
                java.io.File dir = new java.io.File(getExternalFilesDir(null), "docs");
                dir.mkdirs();
                String okPath = null;
                int tried = 0;
                java.util.List<String> innerAll = new java.util.ArrayList<>();
                for (int i = 0; i < queue.size() && tried < 12 && okPath == null; i++) {
                    String u = queue.get(i);
                    String l = u.toLowerCase();
                    if (l.contains("/log/setlog") || l.contains("kaptcha") || l.contains("robot-lc")
                            || l.contains("noteyd") || l.contains("mirrorconfig")
                            || l.contains("qrcode") || l.contains("getcartoonsetting")) continue;
                    tried++;
                    java.io.File out = new java.io.File(dir, "t" + tried + ".bin");
                    try {
                        String r = Http.download(u, out);
                        sb.append(tried).append(") ").append(r).append("  <- ").append(shorten(u)).append("\n");
                        if (Http.isPdf(out)) {
                            java.io.File pdf = new java.io.File(dir,
                                    "doc_" + System.currentTimeMillis() + ".pdf");
                            out.renameTo(pdf);
                            okPath = pdf.getAbsolutePath();
                            break;
                        }
                        for (String x : urlsIn(readText(out))) {
                            if (!innerAll.contains(x)) innerAll.add(x);
                        }
                    } catch (Exception e) {
                        sb.append(tried).append(") 失败 ").append(e.getMessage()).append("\n");
                    }
                }
                if (okPath == null && !innerAll.isEmpty()) {
                    sb.append("\n壳里抽到 ").append(innerAll.size()).append(" 个地址，再试前 6 个：\n");
                    int k = 0;
                    for (String u : innerAll) {
                        if (k >= 6 || okPath != null) break;
                        k++;
                        java.io.File out = new java.io.File(dir, "i" + k + ".bin");
                        try {
                            String r = Http.download(u, out);
                            sb.append("  i").append(k).append(") ").append(r)
                              .append("  <- ").append(shorten(u)).append("\n");
                            if (Http.isPdf(out)) {
                                java.io.File pdf = new java.io.File(dir,
                                        "doc_" + System.currentTimeMillis() + ".pdf");
                                out.renameTo(pdf);
                                okPath = pdf.getAbsolutePath();
                            }
                        } catch (Exception e) {
                            sb.append("  i").append(k).append(") 失败 ").append(e.getMessage()).append("\n");
                        }
                    }
                }
                if (okPath != null) sb.append("\n>>> 拿到文件了：").append(okPath).append("\n");
                else sb.append("\n全试完了，没有一条是文件。\n");
                final String rep = sb.toString();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        show("结果", rep);
                    }
                });
            }
        }).start();
    }

    private static String readText(java.io.File f) {
        try {
            int len = (int) Math.min(f.length(), 300000);
            byte[] b = new byte[len];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            return new String(b, 0, Math.max(0, n), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** 从壳页面里把 http 开头的地址捞出来。 */
    private static java.util.List<String> urlsIn(String html) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (html == null || html.isEmpty()) return out;
        String h = html.replace("\\/", "/").replace("&amp;", "&");
        String[] toks = h.split("[ \"'<>()]+");
        for (String tok : toks) {
            String u = tok.trim();
            if (u.startsWith("//")) u = "https:" + u;
            if (!u.startsWith("http")) continue;
            if (u.length() < 20 || u.length() > 400) continue;
            String l = u.toLowerCase();
            if (l.endsWith(".js") || l.endsWith(".css") || l.endsWith(".png")
                    || l.endsWith(".jpg") || l.endsWith(".svg")) continue;
            if (!out.contains(u)) out.add(u);
            if (out.size() >= 40) break;
        }
        return out;
    }

    private static boolean looksLikeDoc(String u) {
        if (u == null || u.isEmpty()) return false;
        String l = u.toLowerCase();
        if (l.contains("common-modules")) return false;
        String[] bad = {".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".svg",
                ".woff", ".woff2", ".ttf", ".ico", ".map"};
        for (String b : bad) {
            if (l.endsWith(b) || l.contains(b + "?")) return false;
        }
        return true;
    }

    private static int docScore(String u) {
        if (u == null) return 0;
        String l = u.toLowerCase();
        if (l.endsWith(".pdf") || l.contains(".pdf?")) return 5;
        if (l.contains("screen/file")) return 4;
        if (l.contains("signature=")) return 3;
        if (l.contains("objectid=")) return 2;
        return 1;
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() > 170 ? s.substring(0, 170) + "…" : s;
    }

    private void probeDeep(final String curUrl, final String jsOut) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append("=== 页面内 JS 扫描 ===\n").append(jsOut).append("\n\n");

                String oid = regexObjectId(jsOut);
                if (oid != null) {
                    sb.append("从 JS 结果里取到 objectid：").append(oid).append("\n\n");
                    downloadViaStatus(oid, sb);
                    final String r = sb.toString();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            show("探测结果", r);
                        }
                    });
                    return;
                }

                // JS 也没找到：再试 chapterId 反查（保底）
                String ch = firstOf(P_CH, curUrl);
                sb.append("=== chapterId 反查 ===\n");
                if (ch.isEmpty()) {
                    sb.append("当前 URL 里没有 chapterId\n");
                } else {
                    String courseId = firstOf(P_CID, curUrl);
                    String clazzid = firstOf(P_CLZ, curUrl);
                    String cpi = firstOf(P_CPI, curUrl);
                    sb.append("chapterId=").append(ch).append(" courseId=").append(courseId)
                            .append(" clazzid=").append(clazzid).append("\n");
                    String studyHtml = tryFetch(curUrl, "1) studentstudy", sb);
                    String cardsUrl = "https://mooc1.chaoxing.com/mooc-ans/knowledge/cards"
                            + "?clazzid=" + clazzid + "&courseid=" + courseId
                            + "&knowledgeid=" + ch
                            + "&num=0&ut=s&cpi=" + cpi + "&v=20160407-1";
                    String cardsHtml = tryFetch(cardsUrl, "2) knowledge/cards", sb);
                    String oid2 = firstObjectId(cardsHtml);
                    if (oid2 == null) oid2 = firstObjectId(studyHtml);
                    if (oid2 != null) {
                        sb.append("\n用这个 objectid 试 status：").append(oid2).append("\n\n");
                        sb.append(statusText(oid2));
                    }
                }
                final String r = sb.toString();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        show("探测结果", r);
                    }
                });
            }
        }).start();
    }

    private static String unquoteJs(String s) {
        if (s == null || s.isEmpty() || "null".equals(s)) return "";
        try {
            return new org.json.JSONArray("[" + s + "]").getString(0);
        } catch (Exception e) {
            return s;
        }
    }

    private static String regexObjectId(String s) {
        if (s == null) return null;
        Matcher m = P_OBJ.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    /** 2026 版的新接口：/ananas/status/<objectid>?flag=normal（不再是 ?objectid=）。 */
    /** evaluateJavascript 必须在主线程调用，别的线程一碰就抛 Throwable。 */
    private void runJsOnMain(final String js, final android.webkit.ValueCallback<String> cb) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (web != null) web.evaluateJavascript(js, cb);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 存进系统「下载/学习通便签」：文件管理器里能看能改名能删。 */
    private String publishToDownloads(java.io.File src, String name) throws Exception {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
            cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_DOWNLOADS + "/学习通便签");
            android.net.Uri uri = getContentResolver()
                    .insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("插入下载目录失败");
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            java.io.FileInputStream in = new java.io.FileInputStream(src);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            } finally {
                try { os.close(); } catch (Exception ignored) { }
                try { in.close(); } catch (Exception ignored) { }
            }
            lastUri = uri;
            return "下载/学习通便签/" + name;
        }
        java.io.File dir = new java.io.File(getExternalFilesDir(null), "docs");
        dir.mkdirs();
        java.io.File dst = new java.io.File(dir, name);
        java.io.FileInputStream in = new java.io.FileInputStream(src);
        java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try { out.close(); } catch (Exception ignored) { }
            try { in.close(); } catch (Exception ignored) { }
        }
        return dst.getAbsolutePath();
    }

    private void showWithOpen(String text) {
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("下载完成")
                .setMessage(text)
                .setNegativeButton("关闭", null);
        if (lastUri != null) {
            b.setPositiveButton("打开", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface d, int w) {
                    try {
                        android.content.Intent i =
                                new android.content.Intent(android.content.Intent.ACTION_VIEW);
                        i.setDataAndType(lastUri, "application/pdf");
                        i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Throwable e) {
                        Toast.makeText(DocActivity.this, "没找到能打开 PDF 的应用",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
        b.show();
    }

    private void downloadViaStatus(final String oid, final StringBuilder sb) {
        // 让页面自己发这个请求：同源 + 自带 Referer/Origin/UA，403 就没了
        String js = "(function(){var x=new XMLHttpRequest();"
                + "x.open('GET','/ananas/status/" + oid + "?flag=normal&_dc='+Date.now(),false);"
                + "try{x.send();}catch(e){return 'ERR|'+e;}"
                + "return x.status+'|'+x.responseText;})()";
        final String head = sb.toString();
        try {
            runJsOnMain(js, new android.webkit.ValueCallback<String>() {
                @Override
                public void onReceiveValue(String v) {
                    final String raw = unquoteJs(v);
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            StringBuilder out = new StringBuilder(head);
                            out.append("页面内 XHR 结果：").append(shorten(raw)).append("\n\n");
                            try {
                                int p = raw.indexOf('|');
                                String body = p >= 0 ? raw.substring(p + 1) : raw;
                                JSONObject o = new JSONObject(body);
                                String pdf = o.optString("pdf", "");
                                String dl = o.optString("download", "");
                                out.append("filename = ").append(o.optString("filename", "")).append("\n");
                                out.append("pdf      = ").append(shorten(pdf)).append("\n");
                                out.append("download = ").append(shorten(dl)).append("\n\n");
                                String target = !pdf.isEmpty() ? pdf : dl;
                                if (target.isEmpty()) {
                                    out.append("两个字段都是空的\n");
                                } else {
                                    if (target.startsWith("//")) target = "https:" + target;
                                    java.io.File dir = new java.io.File(getExternalFilesDir(null), "docs");
                                    dir.mkdirs();
                                    java.io.File f = new java.io.File(dir,
                                            "doc_" + System.currentTimeMillis() + ".pdf");
                                    String r = Http.download(target, f);
                                    out.append("下载：").append(r).append("\n");
                                    if (Http.isPdf(f)) {
                                        String nice = o.optString("filename", "文档");
                                        nice = nice.replaceAll("(?i)\\.(ppt|pptx|doc|docx|pdf|txt)$", "");
                                        if (nice.isEmpty()) nice = "文档";
                                        nice = nice.replaceAll("[\\\\/:*?\"<>|]", "_");
                                        if (nice.length() > 60) nice = nice.substring(0, 60);
                                        String saved = publishToDownloads(f, nice + ".pdf");
                                        out.append(">>> 已存到：").append(saved).append("\n");
                                        final String rep1 = out.toString();
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                showWithOpen(rep1);
                                            }
                                        });
                                        try { f.delete(); } catch (Throwable ignored) { }
                                        return;
                                    } else {
                                        out.append(">>> 不是 PDF：").append(f.getAbsolutePath()).append("\n");
                                    }
                                }
                            } catch (Exception e) {
                                out.append("解析/下载失败：").append(e.getMessage()).append("\n");
                            }
                            final String rep = out.toString();
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    show("结果", rep);
                                }
                            });
                        }
                    }).start();
                }
            });
        } catch (Throwable e) {
            sb.append("注入失败：").append(e.getMessage()).append("\n");
            final String rep = sb.toString();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    show("结果", rep);
                }
            });
        }
    }

    /** 整章批量：列出所有 objectid，逐个查 status 再下载。 */
    private void batch() {
        runJsOnMain(JS_OBJLIST, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                final String raw = unquoteJs(v);
                final java.util.List<String> ids = new java.util.ArrayList<>();
                if (raw != null && !raw.isEmpty()) {
                    for (String s : raw.split(",")) {
                        String x = s.trim();
                        if (x.matches("[0-9a-f]{32}") && !ids.contains(x)) ids.add(x);
                    }
                }
                if (ids.isEmpty()) {
                    show("没找到文档", "这一页里没有 objectid，\n先点开一份 PPT 再试。");
                    return;
                }
                batchStep(ids, 0, new StringBuilder());
            }
        });
    }

    private void batchStep(final java.util.List<String> ids, final int i,
                           final StringBuilder sb) {
        if (i >= ids.size() || i >= 12) {
            sb.append("\n共 ").append(ids.size()).append(" 个，处理了 ").append(Math.min(i, 12)).append(" 个");
            show("批量结果", sb.toString());
            return;
        }
        final String oid = ids.get(i);
        String js = "(function(){var x=new XMLHttpRequest();"
                + "x.open('GET','/ananas/status/" + oid + "?flag=normal&_dc='+Date.now(),false);"
                + "try{x.send();}catch(e){return 'ERR|'+e;}"
                + "return x.status+'|'+x.responseText;})()";
        runJsOnMain(js, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                final String raw = unquoteJs(v);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String line = handleStatus(raw, oid);
                        sb.append(i + 1).append(") ").append(line).append("\n");
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        batchStep(ids, i + 1, sb);
                                    }
                                }, 600);
                    }
                }).start();
            }
        });
    }

    private String handleStatus(String raw, String oid) {
        try {
            int p = raw.indexOf('|');
            String body = p >= 0 ? raw.substring(p + 1) : raw;
            JSONObject o = new JSONObject(body);
            String pdf = o.optString("pdf", "");
            String fn = o.optString("filename", oid);
            if (pdf.isEmpty()) return "无 pdf 字段";
            if (pdf.startsWith("//")) pdf = "https:" + pdf;
            String nice = fn.replaceAll("(?i)\\.(ppt|pptx|doc|docx|pdf|txt)$", "");
            if (nice.isEmpty()) nice = oid;
            nice = nice.replaceAll("[\\\\/:*?\"<>|]", "_");
            if (nice.length() > 58) nice = nice.substring(0, 58);
            java.io.File dir = new java.io.File(getExternalFilesDir(null), "docs");
            dir.mkdirs();
            java.io.File f = new java.io.File(dir, "b_" + System.currentTimeMillis() + ".pdf");
            String r = Http.download(pdf, f);
            if (!Http.isPdf(f)) {
                try { f.delete(); } catch (Throwable ignored) { }
                return "不是 PDF（" + r + "）";
            }
            publishToDownloads(f, nice + ".pdf");
            try { f.delete(); } catch (Throwable ignored) { }
            return "✓ " + nice + ".pdf";
        } catch (Exception e) {
            return "失败：" + e.getMessage();
        }
    }

    private void statusAndShow(final String oid, final String curUrl) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String r = "objectid: " + oid + "\n当前页面: " + curUrl + "\n\n" + statusText(oid);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        show("探测结果", r);
                    }
                });
            }
        }).start();
    }

    private String tryFetch(String url, String label, StringBuilder sb) {
        try {
            String html = Http.get(url);
            int n = countObjectId(html);
            sb.append(label).append(": len=").append(html.length())
                    .append("，objectid ").append(n).append(" 次\n");
            if (n == 0) {
                sb.append("   头部: ").append(oneline(html, 220)).append("\n");
            } else {
                Matcher m = P_OBJ.matcher(html);
                if (m.find()) {
                    int st = Math.max(0, m.start() - 200);
                    sb.append("   片段: ").append(oneline(html.substring(st,
                            Math.min(html.length(), m.start() + 260)), 380)).append("\n");
                }
            }
            return html;
        } catch (Exception e) {
            sb.append(label).append(": 请求失败 ").append(e.getMessage()).append("\n");
            return "";
        }
    }

    private String statusText(String oid) {
        try {
            String json = Http.get("https://mooc1.chaoxing.com/ananas/status?objectid=" + oid);
            StringBuilder sb = new StringBuilder();
            try {
                JSONObject o = new JSONObject(json);
                sb.append("status 字段: ");
                Iterator<String> it = o.keys();
                while (it.hasNext()) sb.append(it.next()).append("  ");
                sb.append("\n\n");
                sb.append("pdf      = ").append(o.optString("pdf", "(无)")).append("\n");
                sb.append("download = ").append(o.optString("download", "(无)")).append("\n");
                sb.append("filename = ").append(o.optString("filename", "(无)")).append("\n");
                sb.append("status   = ").append(o.optString("status", "(无)")).append("\n");
            } catch (Exception e) {
                sb.append("status 返回不是 JSON\n");
            }
            sb.append("\n=== 原始前 300 字 ===\n");
            sb.append(json, 0, Math.min(300, json.length()));
            return sb.toString();
        } catch (Exception e) {
            return "status 请求失败: " + e.getMessage();
        }
    }

    private static String firstOf(Pattern p, String s) {
        if (s == null) return "";
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1) : "";
    }

    private static String firstObjectId(String html) {
        if (html == null) return null;
        Matcher m = P_OBJ.matcher(html);
        return m.find() ? m.group(1) : null;
    }

    private static int countObjectId(String html) {
        if (html == null) return 0;
        int n = 0;
        Matcher m = P_OBJ.matcher(html);
        while (m.find()) n++;
        return n;
    }

    private static String oneline(String s, int max) {
        if (s == null) return "";
        String x = s.replaceAll("\\s+", " ");
        return x.length() > max ? x.substring(0, max) : x;
    }

    private void show(String title, String text) {
        final String t = text;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton("复制", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        try {
                            ClipboardManager cm =
                                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("doc", t));
                            Toast.makeText(DocActivity.this, "已复制", Toast.LENGTH_SHORT).show();
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }
}
