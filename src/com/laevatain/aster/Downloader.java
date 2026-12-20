package com.laevatain.aster;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 简单 HTTP 下载：跟随重定向、报告进度、可取消、可续传。 */
public final class Downloader {

    private static final String TAG = "AsterDownload";
    private static final String UA = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    public interface Progress {
        void onProgress(long done, long total);
        boolean isCancelled();
    }

    public static final class Result {
        public final boolean ok;
        public final String message;
        public final File file;
        Result(boolean ok, String message, File file) { this.ok = ok; this.message = message; this.file = file; }
    }

    /** 把 url 下载到 dest（dest 已存在则尝试续传）。 */
    public static Result download(String url, File dest, Progress cb) {
        HttpURLConnection conn = null;
        FileOutputStream fo = null;
        try {
            long existing = dest.exists() ? dest.length() : 0;
            conn = open(url, existing);
            int code = conn.getResponseCode();
            if (code == 416) {   // 已经下完
                return new Result(true, "已存在", dest);
            }
            if (code == 206 && existing > 0) {
                Log.i(TAG, "resume from " + existing);
            } else if (code >= 400) {
                return new Result(false, "HTTP " + code, dest);
            } else {
                existing = 0;   // 服务端不支持续传，重下
            }
            long total = conn.getContentLengthLong();
            if (total > 0) total += existing;

            InputStream in = conn.getInputStream();
            fo = new FileOutputStream(dest, existing > 0);
            byte[] buf = new byte[65536];
            long done = existing;
            int n;
            long lastReport = 0;
            while ((n = in.read(buf)) > 0) {
                if (cb != null && cb.isCancelled()) {
                    try { fo.close(); } catch (Throwable t) { }
                    fo = null;
                    return new Result(false, "已取消", dest);
                }
                fo.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (cb != null && now - lastReport > 120) {
                    lastReport = now;
                    cb.onProgress(done, total > 0 ? total : -1);
                }
            }
            fo.close(); fo = null;
            if (cb != null) cb.onProgress(done, total > 0 ? total : done);
            return new Result(true, "下载完成", dest);
        } catch (Throwable t) {
            Log.e(TAG, "download failed: " + url, t);
            return new Result(false, String.valueOf(t.getMessage()), dest);
        } finally {
            if (fo != null) try { fo.close(); } catch (Throwable t) { }
            if (conn != null) try { conn.disconnect(); } catch (Throwable t) { }
        }
    }

    private static HttpURLConnection open(String url, long rangeStart) throws Exception {
        URL u = new URL(url);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        if (rangeStart > 0) c.setRequestProperty("Range", "bytes=" + rangeStart + "-");
        return c;
    }

    /** 从 URL 猜文件名（用于决定保存名与扩展名）。 */
    public static String guessName(String url) {
        try {
            String path = url;
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            int h = path.indexOf("#");
            if (h >= 0) path = path.substring(0, h);
            int slash = path.lastIndexOf('/');
            String name = slash >= 0 ? path.substring(slash + 1) : path;
            name = java.net.URLDecoder.decode(name, "UTF-8");
            name = ModelStore.sanitize(name.replace('.', '_'));
            return name.length() == 0 ? "download" : name;
        } catch (Throwable t) { return "download"; }
    }

    /** 从 URL 取扩展名（含 .tar.gz 这种双扩展）。 */
    public static String guessExt(String url) {
        try {
            String path = url;
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            String low = path.toLowerCase();
            String[] dual = {".tar.gz", ".tar.bz2", ".tar.xz"};
            for (String d : dual) if (low.endsWith(d)) return d;
            int dot = low.lastIndexOf('.');
            int slash = low.lastIndexOf('/');
            if (dot > slash && dot >= 0) return low.substring(dot);
        } catch (Throwable t) { }
        return "";
    }

    private Downloader() {}
}
