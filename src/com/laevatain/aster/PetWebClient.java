package com.laevatain.aster;

import android.util.Log;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 让页面从 https://aster.local/ 加载，实际文件由这里从磁盘读出来返回。
 *
 * 为什么不用 file:// ：
 *  - file:// 下 WebView 对跨目录子资源有严格限制，Live2D 的纹理经常被拦掉，
 *    表现为 "Texture loading error"；
 *  - 同源 http(s) 页面没有这个问题，且 fetch/XHR 也能正常工作。
 */
public class PetWebClient extends WebViewClient {

    private static final String TAG = "AsterWebClient";
    public static final String HOST = "https://aster.local/";

    /** 页面根目录提供者：切换模型时根目录会变，所以每次请求都现取 */
    public interface RootProvider { File get(); }

    private final RootProvider rootProvider;
    private final Runnable onPageFinished;

    public PetWebClient(RootProvider rootProvider, Runnable onPageFinished) {
        this.rootProvider = rootProvider;
        this.onPageFinished = onPageFinished;
    }

    public PetWebClient(final File fixedRoot, Runnable onPageFinished) {
        this(new RootProvider() {
            @Override public File get() { return fixedRoot; }
        }, onPageFinished);
    }

    @Override public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
        try {
            if (url == null || !url.startsWith(HOST)) return null;
            String path = url.substring(HOST.length());
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            int h = path.indexOf('#');
            if (h >= 0) path = path.substring(0, h);
            path = java.net.URLDecoder.decode(path, "UTF-8");
            while (path.startsWith("/")) path = path.substring(1);
            if (path.length() == 0) path = "pet.html";

            File root = rootProvider.get();
            if (root == null) return null;
            File f = new File(root, path);
            // 防目录穿越
            String canonRoot = root.getCanonicalPath();
            String canonFile = f.getCanonicalPath();
            if (!canonFile.equals(canonRoot) && !canonFile.startsWith(canonRoot + File.separator)) {
                Log.w(TAG, "blocked traversal: " + path);
                return new WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyHeaders(), new ByteArrayInputStream(new byte[0]));
            }
            String mime = mimeOf(path);
            InputStream in = null;
            if (f.exists() && f.isFile()) {
                in = new FileInputStream(f);
            } else {
                // 页面目录里没有 -> 回退到 APK assets（face 追踪资源放在那里）
                in = openAsset(view.getContext(), path);
                if (in == null) {
                    LogCat.log(view.getContext(), "HTTP", "404 " + path);
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                            emptyHeaders(), new ByteArrayInputStream(new byte[0]));
                }
            }
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Cache-Control", "no-store");
            headers.put("Access-Control-Allow-Origin", "*");
            // 文本类给 charset，二进制类不能给（否则部分 ROM 会破坏数据）
            String enc = null;
            if (mime.startsWith("text/") || mime.equals("application/javascript")
                    || mime.equals("application/json")) enc = "utf-8";
            return new WebResourceResponse(mime, enc, 200, "OK", headers, in);
        } catch (Throwable t) {
            Log.e(TAG, "intercept failed: " + url, t);
            return null;
        }
    }

    @Override public void onPageFinished(WebView view, String url) {
        if (onPageFinished != null) onPageFinished.run();
    }

    /** 从 APK assets 读取（用于 face/ 下的追踪资源） */
    private static InputStream openAsset(android.content.Context ctx, String path) {
        try {
            String p = path;
            while (p.startsWith("/")) p = p.substring(1);
            return ctx.getAssets().open(p);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Map<String, String> emptyHeaders() {
        return new HashMap<String, String>();
    }

    static String mimeOf(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".html") || p.endsWith(".htm")) return "text/html";
        // .mjs 必须给 JS 的 MIME，否则浏览器会拒绝作为 module 加载
        if (p.endsWith(".mjs")) return "application/javascript";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".task") || p.endsWith(".bin") || p.endsWith(".data")) return "application/octet-stream";
        return "application/octet-stream";
    }
}
