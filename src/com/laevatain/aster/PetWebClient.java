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
    /** 页面目录里找不到 pet.html 时回调（用于让服务重建页面） */
    private final Runnable onPageMissing;

    public PetWebClient(RootProvider rootProvider, Runnable onPageFinished) {
        this(rootProvider, onPageFinished, null);
    }

    public PetWebClient(RootProvider rootProvider, Runnable onPageFinished, Runnable onPageMissing) {
        this.rootProvider = rootProvider;
        this.onPageFinished = onPageFinished;
        this.onPageMissing = onPageMissing;
    }

    public PetWebClient(final File fixedRoot, Runnable onPageFinished) {
        this(new RootProvider() {
            @Override public File get() { return fixedRoot; }
        }, onPageFinished, null);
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
            boolean isPage = "pet.html".equals(path);
            if (f.exists() && f.isFile()) {
                in = new FileInputStream(f);
            } else if (isPage) {
                /*
                 * 找不到生成的 pet.html —— 绝对不能回退到 assets/pet.html。
                 *
                 * assets 里那份是**未替换占位符的模板**（__SPINE_JS__ / __CFG__ ...），
                 * 谁把它当页面加载，就是满屏 ReferenceError 且什么都不显示。
                 * 以前目录被并发清理 / 系统清缓存时就会走到这条回退路径。
                 *
                 * 现在：通知服务重建页面，并先返回一张空白页顶住。
                 */
                LogCat.log(view.getContext(), "HTTP", "missing page: " + path);
                if (onPageMissing != null) {
                    try { view.post(onPageMissing); } catch (Throwable t) { }
                }
                return new WebResourceResponse(mime, "utf-8", 200, "OK", noStoreHeaders(),
                        new ByteArrayInputStream(BLANK_PAGE.getBytes("UTF-8")));
            } else if (path.startsWith("face/")) {
                // 只有人脸追踪资源（face/*）在 APK assets 里，其它资源一律以构建目录为准
                in = openAsset(view.getContext(), path);
            }
            if (in == null) {
                LogCat.log(view.getContext(), "HTTP", "404 " + path);
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                        emptyHeaders(), new ByteArrayInputStream(new byte[0]));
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

    /**
     * 导航白名单。
     *
     * <p>{@link #shouldInterceptRequest} 只负责把 {@code aster.local} 的子资源换成磁盘内容，
     * 返回 null 时真实网络请求照发。如果页面里出现外链、或模型自带的 JSON 里藏了跳转，
     * WebView 会真的导航过去 —— 而 {@code AsterNative} 这个 JS bridge 是挂在
     * WebView 上而不是绑定 origin 的，导航到第三方页面后对方同样能调。
     *
     * <p>所以主框架导航一律限制在 {@link #HOST} 内，其他一律拦掉。
     */
    @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
        return url == null || !url.startsWith(HOST);
    }

    @Override public boolean shouldOverrideUrlLoading(WebView view,
                                                     android.webkit.WebResourceRequest request) {
        if (request == null) return true;
        android.net.Uri u = request.getUrl();
        return u == null || !u.toString().startsWith(HOST);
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

    /** 页面丢了时先顶上的空白页（透明、不报错），等服务重建后重新加载 */
    private static final String BLANK_PAGE =
            "<!doctype html><html><head><meta charset=\"utf-8\">"
            + "<style>html,body{margin:0;padding:0;background:transparent;overflow:hidden}</style>"
            + "</head><body></body></html>";

    private static Map<String, String> noStoreHeaders() {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Cache-Control", "no-store");
        h.put("Access-Control-Allow-Origin", "*");
        return h;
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
