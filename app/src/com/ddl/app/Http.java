package com.ddl.app;

import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 只读 HTTP：手工跟随 302（每一跳都按目标 URL 重新取 Cookie），
 * Cookie 全部来自 WebView 的 CookieManager —— 所以「登录」只是让用户在 WebView 里登，
 * 我们永远不接触密码。
 */
final class Http {

    /**
     * 必须是桌面 UA。
     * 用手机 UA 时 i.chaoxing.com/base 会回手机版页面，fid 不在我们能解析的位置，
     * 后面拿错的 courseFid 去查课程就只回来一张登录页 —— 这个坑踩过一次了。
     */
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36";

    /** 上一次请求实际发出去的 Cookie 长度，用来区分「没拿到 cookie」和「cookie 无效」。 */
    static volatile int lastCookieLen = 0;

    /** 上一次请求的 Cookie 原文（只用于取 fid 这类诊断用途）。 */
    static volatile String lastCookie = "";

    /** 上一次请求最终落到的 URL（跟随跳转之后），用来识别被踢去登录页。 */
    static volatile String lastUrl = "";

    private Http() {}

    static String get(String url) throws IOException {
        String cur = url;
        for (int hop = 0; hop < 8; hop++) {
            URL u = new URL(cur);
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept",
                    "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            c.setRequestProperty("Accept-Encoding", "identity");
            String ck = cookieFor(cur);
            lastCookie = ck == null ? "" : ck;
            lastCookieLen = lastCookie.length();
            if (!lastCookie.isEmpty()) c.setRequestProperty("Cookie", lastCookie);

            int code;
            try {
                code = c.getResponseCode();
            } catch (IOException e) {
                c.disconnect();
                throw e;
            }

            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("HTTP " + code + " 没给 Location: " + cur);
                }
                cur = new URL(u, loc).toString();
                continue;
            }

            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = in == null ? "" : readAll(in);
            c.disconnect();
            lastUrl = cur;
            if (code >= 400) throw new IOException("HTTP " + code + " " + cur);
            return body;
        }
        throw new IOException("重定向次数太多: " + url);
    }

    static String cookieFor(String url) {
        try {
            String c = CookieManager.getInstance().getCookie(url);
            return c == null ? "" : c;
        } catch (Throwable t) {
            return "";
        }
    }

    /** POST 表单（只用于拉课表 JSON，没有写操作）。 */
    static String post(String url, String body) throws IOException {
        URL u = new URL(url);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setInstanceFollowRedirects(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        c.setRequestProperty("Accept", "application/json, text/plain, */*");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        c.setRequestProperty("Accept-Encoding", "identity");
        String ck = cookieFor(url);
        lastCookie = ck == null ? "" : ck;
        lastCookieLen = lastCookie.length();
        if (!lastCookie.isEmpty()) c.setRequestProperty("Cookie", lastCookie);

        byte[] data = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(data.length);
        try {
            java.io.OutputStream os = c.getOutputStream();
            os.write(data);
            os.close();
        } catch (IOException e) {
            c.disconnect();
            throw e;
        }

        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String resp = in == null ? "" : readAll(in);
        c.disconnect();
        lastUrl = url;
        if (code >= 400) throw new IOException("HTTP " + code + " " + url);
        return resp;
    }

    /** 流式下载到文件；返回 "contentType|bytes"。手工跟 302，每跳重取 Cookie。 */
    static String download(String url, java.io.File out) throws IOException {
        String cur = url;
        for (int hop = 0; hop < 8; hop++) {
            URL u = new URL(cur);
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("Referer", "https://mooc1.chaoxing.com/");
            String ck = cookieFor(cur);
            lastCookie = ck == null ? "" : ck;
            lastCookieLen = lastCookie.length();
            if (!lastCookie.isEmpty()) c.setRequestProperty("Cookie", lastCookie);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("HTTP " + code + " 无 Location");
                cur = new URL(u, loc).toString();
                continue;
            }
            String ct = c.getContentType();
            if (ct == null) ct = "";
            InputStream in = c.getInputStream();
            long n = 0;
            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
            try {
                byte[] buf = new byte[65536];
                int k;
                while ((k = in.read(buf)) > 0) {
                    fo.write(buf, 0, k);
                    n += k;
                }
            } finally {
                try { fo.close(); } catch (Exception ignored) { }
                try { in.close(); } catch (Exception ignored) { }
            }
            c.disconnect();
            lastUrl = cur;
            if (code >= 400) throw new IOException("HTTP " + code);
            return ct + "|" + n;
        }
        throw new IOException("重定向太多");
    }

    /** 看头 5 个字节是不是 %PDF —— 别再拿图片当成功。 */
    static boolean isPdf(java.io.File f) {
        try {
            java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r");
            byte[] b = new byte[5];
            int n = r.read(b);
            r.close();
            return n == 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F';
        } catch (Exception e) {
            return false;
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }
}
