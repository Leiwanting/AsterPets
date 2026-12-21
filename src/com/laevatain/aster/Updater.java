package com.laevatain.aster;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 版本更新检查。
 *
 * 走 GitHub Releases API，读取最新 Release 的 tag_name 与 APK 附件。
 * 支持「立即更新」（跳浏览器下载）与「稍后」（本次启动不再提示）。
 *
 * 说明：不做静默安装。Android 8+ 的 REQUEST_INSTALL_PACKAGES 需要用户
 * 在系统设置里单独授权，且部分 ROM（含 HarmonyOS）会额外弹窗拦截，
 * 体验比跳浏览器还差，所以这里只做「引导到下载页」。
 */
public final class Updater {

    private static final String API =
            "https://api.github.com/repos/Leiwanting/AsterPets/releases?per_page=10";
    private static final String RELEASES_PAGE =
            "https://github.com/Leiwanting/AsterPets/releases/latest";

    public interface Callback {
        /** @param info null 表示没有新版本或检查失败 */
        void onResult(UpdateInfo info);
    }

    public static class UpdateInfo {
        public String tag;          // v1.0.0 / v1.1.0-alpha.2
        public String version;      // 1.0.0  / 1.1.0-alpha.2
        public String notes;        // Release 说明
        public String apkUrl;       // APK 直链，可能为 null
        public long size;
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 后台线程检查更新，回调在主线程。 */
    public static void check(final Context ctx, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                UpdateInfo info = null;
                try {
                    info = fetchLatest(ctx);
                } catch (Throwable t) {
                    LogCat.log(ctx, "UPDATE", "check failed: " + t);
                }
                final UpdateInfo f = info;
                MAIN.post(new Runnable() {
                    @Override public void run() { cb.onResult(f); }
                });
            }
        }, "aster-updater").start();
    }

    private static UpdateInfo fetchLatest(Context ctx) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(API).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "AsterPets-Updater");
            int code = c.getResponseCode();
            if (code != 200) {
                LogCat.log(ctx, "UPDATE", "HTTP " + code);
                return null;
            }
            String body = readAll(c.getInputStream());
            JSONArray arr = new JSONArray(body);
            String current = currentVersion(ctx);

            for (int i = 0; i < arr.length(); i++) {
                JSONObject rel = arr.optJSONObject(i);
                if (rel == null) continue;
                if (rel.optBoolean("draft", false)) continue;

                String tag = rel.optString("tag_name", "");
                String ver = tag.startsWith("v") ? tag.substring(1) : tag;
                if (ver.length() == 0) continue;

                // 只比第一个（最新）非草稿版本
                if (compareVersion(ver, current) <= 0) return null;

                UpdateInfo info = new UpdateInfo();
                info.tag = tag;
                info.version = ver;
                info.notes = rel.optString("body", "");

                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) {
                    for (int j = 0; j < assets.length(); j++) {
                        JSONObject a = assets.optJSONObject(j);
                        if (a == null) continue;
                        String nm = a.optString("name", "");
                        if (nm.endsWith(".apk")) {
                            info.apkUrl = a.optString("browser_download_url", null);
                            info.size = a.optLong("size", 0);
                            break;
                        }
                    }
                }
                return info;
            }
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable t) { }
        }
    }

    /**
     * 版本比较。
     *
     * 支持 1.1.0-alpha.2 这类 SemVer 预发布标识：
     *   1.0.0 < 1.1.0-alpha.1 < 1.1.0-alpha.2 < 1.1.0
     * 数字段逐位比较，预发布标识按字符串比较（同一阶段内递增）。
     */
    static int compareVersion(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";

        String aMain = a, aPre = null;
        String bMain = b, bPre = null;
        int ai = a.indexOf('-'), bi = b.indexOf('-');
        if (ai > 0) { aMain = a.substring(0, ai); aPre = a.substring(ai + 1); }
        if (bi > 0) { bMain = b.substring(0, bi); bPre = b.substring(bi + 1); }

        String[] ap = aMain.split("\\.");
        String[] bp = bMain.split("\\.");
        int n = Math.max(ap.length, bp.length);
        for (int i = 0; i < n; i++) {
            int x = i < ap.length ? parseIntSafe(ap[i]) : 0;
            int y = i < bp.length ? parseIntSafe(bp[i]) : 0;
            if (x != y) return x > y ? 1 : -1;
        }

        // 主版本相同，比较预发布
        if (aPre == null && bPre == null) return 0;
        if (aPre == null) return 1;    // 正式版 > 预发布
        if (bPre == null) return -1;

        String[] ax = aPre.split("\\.");
        String[] bx = bPre.split("\\.");
        int m = Math.max(ax.length, bx.length);
        for (int i = 0; i < m; i++) {
            String x = i < ax.length ? ax[i] : "";
            String y = i < bx.length ? bx[i] : "";
            int xn = parseIntSafe(x), yn = parseIntSafe(y);
            boolean xNum = x.matches("\\d+"), yNum = y.matches("\\d+");
            if (xNum && yNum) {
                if (xn != yn) return xn > yn ? 1 : -1;
            } else {
                int r = x.compareTo(y);
                if (r != 0) return r > 0 ? 1 : -1;
            }
        }
        return 0;
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return 0; }
    }

    public static String currentVersion(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) { return "0"; }
    }

    /** 打开 APK 直链；没有附件时退到 Releases 页面。 */
    public static void openDownload(Context ctx, UpdateInfo info) {
        String url = (info != null && info.apkUrl != null) ? info.apkUrl : RELEASES_PAGE;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            ToastUtil.show(ctx, ctx.getString(R.string.err_open_browser));
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private Updater() { }
}
