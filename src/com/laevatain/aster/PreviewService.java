package com.laevatain.aster;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 用离屏 WebView 渲染模型并截图，作为缩略图。
 * 队列串行处理，完成后写 PNG 到 files/previews 并登记到模型条目。
 */
public class PreviewService extends Service {

    private static final String TAG = "AsterPreviewSvc";
    public static final String ACTION_RUN = "com.laevatain.aster.action.PREVIEW";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView webView;
    private WindowManager wm;

    private final List<String> queue = new ArrayList<String>();
    private String current;
    private int stage = 0;   // 0 空闲 1 加载中 2 等截图

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String id = intent == null ? null : intent.getStringExtra("model");
        if (id != null) queue.add(id);
        next();
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    public static void request(Context c, String modelId) {
        try {
            Intent it = new Intent(c, PreviewService.class).setAction(ACTION_RUN).putExtra("model", modelId);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(it);
            else c.startService(it);
        } catch (Throwable t) {
            try { c.startService(new Intent(c, PreviewService.class).setAction(ACTION_RUN).putExtra("model", modelId)); }
            catch (Throwable t2) { }
        }
    }

    private void next() {
        if (current != null) return;
        if (queue.isEmpty()) { stopSelf(); return; }
        current = queue.remove(0);
        stage = 1;
        final Model m = ModelStore.find(this, current);
        final File page = PetHtml.buildToFile(this, m, true);
        if (page == null) { Log.w(TAG, "no page for " + current); finish(null); return; }

        ui.post(new Runnable() { @Override public void run() {
            try {
                cleanup();
                webView = new WebView(new android.view.ContextThemeWrapper(PreviewService.this,
                        android.R.style.Theme_DeviceDefault_NoActionBar));
                webView.setBackgroundColor(0x00000000);
                try {
                    webView.getSettings().setJavaScriptEnabled(true);
                    webView.getSettings().setAllowFileAccess(true);
                    webView.getSettings().setDomStorageEnabled(true);
                } catch (Throwable t) { }
                webView.addJavascriptInterface(new Bridge(), "AsterNative");
                webView.setWebViewClient(new PetWebClient(page.getParentFile(), null));
                webView.setWebChromeClient(new WebChromeClient());

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
                lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                lp.width = 1; lp.height = 1;
                lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                lp.alpha = 0f;
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
                try {
                    wm.addView(webView, lp);
                } catch (Throwable t) {
                    // 没有悬浮窗权限时退化为不可见尺寸 1x1 的普通 View 挂在窗口外不可行，
                    // 直接放弃（缩略图只是锦上添花）
                    Log.w(TAG, "cannot attach preview webview: " + t);
                    finish(null);
                    return;
                }
                webView.loadUrl(PetWebClient.HOST + "pet.html");
            } catch (Throwable t) {
                Log.e(TAG, "preview start failed", t);
                finish(null);
            }
        }});
    }

    private class Bridge {
        @JavascriptInterface public void onReady() { }
        @JavascriptInterface public void onState(String s) { }
        @JavascriptInterface public void onError(String e) {
            ui.post(new Runnable() { @Override public void run() { finish(null); } });
        }
        @JavascriptInterface public void onPreview(final String dataUrl) {
            ui.post(new Runnable() { @Override public void run() { save(dataUrl); } });
        }
    }

    private void save(String dataUrl) {
        try {
            if (dataUrl == null || !dataUrl.startsWith("data:image")) { finish(null); return; }
            byte[] png = Base64.decode(dataUrl.substring(dataUrl.indexOf(',') + 1), Base64.DEFAULT);
            Bitmap src = BitmapFactory.decodeByteArray(png, 0, png.length);
            if (src == null) { finish(null); return; }

            // 裁掉透明边并缩放成卡片尺寸
            Bitmap trimmed = trim(src);
            Bitmap out = Bitmap.createBitmap(160, 200, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setFilterBitmap(true);
            float s = Math.min(160f / trimmed.getWidth(), 200f / trimmed.getHeight());
            float dw = trimmed.getWidth() * s, dh = trimmed.getHeight() * s;
            float l = (160 - dw) / 2f, t = (200 - dh) / 2f;
            cv.drawBitmap(trimmed, null, new RectF(l, t, l + dw, t + dh), p);
            if (trimmed != src) trimmed.recycle();
            src.recycle();

            File dir = ModelStore.previewsDir(this);
            File f = new File(dir, ModelStore.sanitize(current) + ".png");
            FileOutputStream fo = new FileOutputStream(f);
            out.compress(Bitmap.CompressFormat.PNG, 92, fo);
            fo.close();
            out.recycle();
            finish(f);
        } catch (Throwable t) {
            Log.e(TAG, "save preview failed", t);
            finish(null);
        }
    }

    /** 去掉四周全透明像素 */
    private Bitmap trim(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            src.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) > 8) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return src;
        minX = Math.max(0, minX - 2); minY = Math.max(0, minY - 2);
        maxX = Math.min(w - 1, maxX + 2); maxY = Math.min(h - 1, maxY + 2);
        return Bitmap.createBitmap(src, minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    private void finish(File preview) {
        if (preview != null && current != null) {
            ModelStore.updatePreview(this, current, preview);
            Log.i(TAG, "preview saved for " + current);
        }
        current = null;
        stage = 0;
        cleanup();
        // 上一张收尾到下一张启动之间留一点间隔，让 WebView 彻底释放。
        // 之前 120ms 偏短：连续生成 15 张时，上一个 WebView 的 GL 纹理
        // 还没释放完就建新的，低端机容易 OOM。250ms 更稳，总耗时也只多 2 秒。
        ui.postDelayed(new Runnable() { @Override public void run() { next(); } }, 250);
    }

    private void cleanup() {
        if (webView != null) {
            try { wm.removeView(webView); } catch (Throwable t) { }
            try { webView.destroy(); } catch (Throwable t) { }
            webView = null;
        }
    }
}
