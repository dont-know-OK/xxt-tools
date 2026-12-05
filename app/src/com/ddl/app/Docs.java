package com.ddl.app;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/** 「我的文档」：列出存进系统下载目录的 PDF（老系统退回私有目录）。 */
final class Docs {

    private Docs() {}

    static JSONArray list(Context c) {
        JSONArray a = new JSONArray();
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor cur = null;
            try {
                String[] proj = {
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.DATE_ADDED
                };
                cur = c.getContentResolver().query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj,
                        MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                        new String[]{"Download/学习通便签%"},
                        MediaStore.MediaColumns.DATE_ADDED + " DESC");
                if (cur != null) {
                    while (cur.moveToNext() && a.length() < 100) {
                        JSONObject o = new JSONObject();
                        o.put("name", cur.getString(1));
                        o.put("uri", android.content.ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI, cur.getLong(0)).toString());
                        o.put("size", cur.getLong(2));
                        o.put("time", cur.getLong(3) * 1000L);
                        a.put(o);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (cur != null) {
                    try {
                        cur.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        if (a.length() == 0) {
            File dir = new File(c.getExternalFilesDir(null), "docs");
            File[] fs = dir.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (!f.isFile() || !f.getName().toLowerCase().endsWith(".pdf")) continue;
                    try {
                        JSONObject o = new JSONObject();
                        o.put("name", f.getName());
                        o.put("uri", "");
                        o.put("size", f.length());
                        o.put("time", f.lastModified());
                        a.put(o);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return a;
    }

    static void open(Context c, String uriStr) {
        try {
            Uri u = Uri.parse(uriStr);
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            i.setDataAndType(u, "application/pdf");
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable t) {
            throw new RuntimeException("没有能打开 PDF 的应用");
        }
    }
}
