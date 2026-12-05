package com.ddl.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * 登录只做一件事：把学习通网页版打开，让用户自己登。
 * 成功后 App 从 CookieManager 里拿 cookie —— 全程不接触密码。
 */
public class LoginActivity extends Activity {

    private WebView web;
    private final Handler h = new Handler();
    private int ticks = 0;
    private boolean done = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFFFFBF2);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        // 默认 UA 带 "wv" 标记，有些站点会把 WebView 当异常客户端；套个普通手机 Chrome
        s.setUserAgentString(Http.UA);
        web.setWebViewClient(new WebViewClient());
        try {
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        } catch (Throwable ignored) {
        }
        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button ok = new Button(this);
        ok.setText("我已经登录好了");
        ok.setAllCaps(false);
        ok.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                succeed();
            }
        });
        root.addView(ok, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        // 用桌面版登录页：抓取层发的是桌面 UA，登录也用同一个入口，
        // 免得登进去的是手机站、后续请求全被当成未登录
        web.loadUrl("https://passport2.chaoxing.com/login?refer=https%3A%2F%2Fi.chaoxing.com");
        h.postDelayed(poll, 900);
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (done) return;
            String ck = Http.cookieFor("https://i.chaoxing.com");
            String u = web == null ? null : web.getUrl();
            boolean onBase = u != null && u.contains("i.chaoxing.com") && !u.contains("passport");
            boolean hasCookie = ck != null && ck.contains("_uid=");
            if (hasCookie || (onBase && ck != null && ck.length() > 40)) {
                succeed();
                return;
            }
            ticks++;
            if (ticks < 600) h.postDelayed(this, 900);
        }
    };

    private void succeed() {
        if (done) return;
        done = true;
        try {
            CookieManager.getInstance().flush();
        } catch (Throwable ignored) {
        }
        setResult(RESULT_OK);
        finish();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(poll);
        try {
            if (web != null) {
                web.stopLoading();
                web.destroy();
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
