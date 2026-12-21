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
        /** 用于取本地化文案；返回 null 时退回英文硬编码 */
        android.content.Context ctx();
    }

    /** 取本地化文案，cb 为空时给英文兜底 */
    private static String msg(Progress cb, int resId, Object... args) {
        if (cb != null) {
            android.content.Context c = cb.ctx();
            if (c != null) {
                try {
                    return args.length == 0 ? c.getString(resId) : c.getString(resId, args);
                } catch (Throwable t) { }
            }
        }
        return "error " + resId;
    }

    public static final class Result {
        public final boolean ok;
        public final String message;
        public final File file;
        Result(boolean ok, String message, File file) { this.ok = ok; this.message = message; this.file = file; }
    }

    /**
     * GitHub 加速镜像。
     *
     * raw.githubusercontent.com 在国内经常被连接重置（Connection reset），
     * 但 GitHub 本身可访问。这里准备几个镜像，原地址失败时自动回退。
     *
     * jsDelivr 是官方 CDN，稳定且有多个节点；gh-proxy 是社区反代。
     * 顺序按实测速度排：jsDelivr 三节点 > gh-proxy。
     */
    private static final String[] GH_MIRRORS = {
            "https://cdn.jsdelivr.net/gh/%s@%s/%s",
            "https://fastly.jsdelivr.net/gh/%s@%s/%s",
            "https://gcore.jsdelivr.net/gh/%s@%s/%s",
            "https://gh-proxy.com/https://raw.githubusercontent.com/%s/%s/%s"
    };

    /**
     * Gitee 镜像源。
     *
     * 我们自己维护的模型镜像仓库，国内直连。
     * 键是 GitHub 上的仓库名，值是 Gitee 上的对应仓库。
     *
     * 注意：Gitee 的 raw 链接对数据中心 IP 有反爬限制（返回 403），
     * 但手机端正常访问没问题，所以这里保留。
     */
    private static final String[][] GITEE_MIRRORS = {
            // { GitHub owner/repo, Gitee owner/repo }
            { "DYXDQ/arkpets-lite", "laevataina/AsterPets-Models" }
    };

    /** 为 GitHub raw 链接生成 Gitee 镜像地址（路径保持不变）。 */
    private static String giteeMirror(String repoFull, String branch, String path) {
        for (int i = 0; i < GITEE_MIRRORS.length; i++) {
            if (GITEE_MIRRORS[i][0].equalsIgnoreCase(repoFull)) {
                return "https://gitee.com/" + GITEE_MIRRORS[i][1] + "/raw/" + branch + "/" + path;
            }
        }
        return null;
    }

    /**
     * 把 raw.githubusercontent.com 的 URL 拆成 (owner/repo, branch, path)，
     * 生成镜像候选列表。非 GitHub raw 链接返回空数组。
     */
    private static String[] mirrorCandidates(String url) {
        try {
            /**
             * 支持两种 GitHub 文件链接：
             *   https://raw.githubusercontent.com/owner/repo/branch/path
             *   https://github.com/owner/repo/raw/branch/path
             * 后者是网页版「Raw」按钮的地址，用户很容易复制到。
             */
            String rest;
            String prefix = "https://raw.githubusercontent.com/";
            String prefix2 = "https://github.com/";
            if (url.startsWith(prefix)) {
                rest = url.substring(prefix.length());
            } else if (url.startsWith(prefix2) && url.contains("/raw/")) {
                rest = url.substring(prefix2.length());
                int ri = rest.indexOf("/raw/");
                if (ri < 0) return new String[0];
                rest = rest.substring(0, ri) + "/" + rest.substring(ri + 5);
            } else {
                return new String[0];
            }
            int s1 = rest.indexOf('/');
            if (s1 < 0) return new String[0];
            int s2 = rest.indexOf('/', s1 + 1);
            if (s2 < 0) return new String[0];
            int s3 = rest.indexOf('/', s2 + 1);
            if (s3 < 0) return new String[0];

            String owner = rest.substring(0, s1);
            String repo = rest.substring(s1 + 1, s2);
            String branch = rest.substring(s2 + 1, s3);
            String path = rest.substring(s3 + 1);
            String repoFull = owner + "/" + repo;

            // Gitee 源优先（国内直连最快），其次 jsDelivr，最后反代
            java.util.ArrayList<String> list = new java.util.ArrayList<String>();
            String gitee = giteeMirror(repoFull, branch, path);
            if (gitee != null) list.add(gitee);
            for (int i = 0; i < GH_MIRRORS.length; i++) {
                list.add(String.format(GH_MIRRORS[i], repoFull, branch, path));
            }
            return list.toArray(new String[0]);
        } catch (Throwable t) {
            return new String[0];
        }
    }

    /**
     * 带镜像回退的下载。
     *
     * 先试原地址，失败（连接重置 / 超时 / 5xx）则依次尝试镜像。
     * 每个镜像都会重新开始，不续传（避免不同源的文件混在一起）。
     */
    public static Result downloadWithMirrors(String url, File dest, Progress cb) {
        Result r = download(url, dest, cb);
        if (r.ok) return r;

        String[] mirrors = mirrorCandidates(url);
        if (mirrors.length == 0) return r;

        String firstErr = r.message;
        for (int i = 0; i < mirrors.length; i++) {
            if (cb != null && cb.isCancelled()) return new Result(false, msg(cb, R.string.import_cancelled), dest);
            // 换源要清掉半截文件，否则续传会拼出坏数据
            try { if (dest.exists()) dest.delete(); } catch (Throwable t) { }

            Result m = download(mirrors[i], dest, cb);
            if (m.ok) {
                Log.i(TAG, "mirror #" + i + " ok");
                return m;
            }
            Log.w(TAG, "mirror #" + i + " failed: " + m.message);
        }
        return new Result(false, cb == null ? "all mirrors failed" : msg(cb, R.string.import_mirrors_failed, String.valueOf(firstErr)), dest);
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
                return new Result(true, cb == null ? "exists" : msg(cb, R.string.import_exists), dest);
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
                    return new Result(false, msg(cb, R.string.import_cancelled), dest);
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
            return new Result(true, cb == null ? "done" : msg(cb, R.string.import_done), dest);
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
