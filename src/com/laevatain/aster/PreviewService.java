package com.laevatain.aster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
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

    /** 兜底前台通知（正常流程用不到） */
    private static final String CHANNEL_ID = "aster_preview";
    private static final int NOTIF_ID = 0x0A57E2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView webView;
    /** 当前 WebView 使用的页面目录（buildToFile 已 pin，销毁时 unpin） */
    private File webViewDir;
    private WindowManager wm;

    private final List<String> queue = new ArrayList<String>();
    private String current;
    private int stage = 0;   // 0 空闲 1 加载中 2 等截图

    /**
     * 单张预览的超时时间。
     *
     * <p>页面里有 6 秒的截图重试（tries > 40 × 150ms），但那只在
     * {@code ready()} 被调用之后才生效。如果 WebView 加载就失败了
     * （没有悬浮窗权限、纹理 404、JS 报错导致 ready 没执行），
     * 就永远不会有回调，整个队列卡死 —— 后面的模型全都拿不到缩略图。
     *
     * <p>这里在 Java 侧再加一道 12 秒硬超时，超时就放弃这一张、继续下一个。
     */
    private static final long PREVIEW_TIMEOUT_MS = 12000;

    private final Runnable timeoutTask = new Runnable() {
        @Override public void run() {
            if (current == null) return;
            Log.w(TAG, "preview timeout for " + current);
            finish(null);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        /*
         * 兜底：如果这个 Service 是被 startForegroundService() 拉起来的
         * （例如从旧版本升级、或有第三方调用），必须在 5 秒内调 startForeground()，
         * 否则系统抛 ForegroundServiceDidNotStartInTimeException 杀进程。
         *
         * 正常情况下 request() 用的是 startService()，不会走到这里的前台逻辑，
         * 但留着这层保护成本很低。
         */
        ensureForeground(startId);

        LogCat.log(this, "PREVIEW", "onStartCommand queue=" + queue.size());
        if (intent != null) {
            // 批量形式
            ArrayList<String> many = intent.getStringArrayListExtra("models");
            if (many != null) {
                for (String x : many) if (x != null && !queue.contains(x)) queue.add(x);
            }
            // 单个形式（兼容旧调用）
            String id = intent.getStringExtra("model");
            if (id != null && !queue.contains(id)) queue.add(id);
        }
        next();
        return START_NOT_STICKY;
    }

    /** 创建一个极低优先级的前台通知，仅用于满足系统约束 */
    private void ensureForeground(int startId) {
        try {
            if (Build.VERSION.SDK_INT < 26) return;
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                        getString(R.string.notif_preview_channel), NotificationManager.IMPORTANCE_MIN);
                ch.setShowBadge(false);
                ch.setDescription(getString(R.string.notif_preview_channel_desc));
                nm.createNotificationChannel(ch);
            }
            Notification n = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle(getString(R.string.notif_preview_title))
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setPriority(Notification.PRIORITY_MIN)
                    .setOngoing(true)
                    .build();
            startForeground(NOTIF_ID, n);
        } catch (Throwable t) {
            Log.w(TAG, "ensureForeground failed: " + t);
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        cleanup();
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Throwable t) { }
        super.onDestroy();
    }

    /**
     * 请求生成一张预览图。
     *
     * <p>这里**必须**用 {@code startService} 而不是 {@code startForegroundService}。
     *
     * <p>之前用 {@code startForegroundService}，但这个 Service 从头到尾没有调
     * {@code startForeground()}，系统会在 5 秒后抛
     * {@code ForegroundServiceDidNotStartInTimeException} 直接杀掉整个进程 ——
     * 表现就是「导入完成一会儿后突然闪退」。
     *
     * <p>生成本来就是个短任务（几百毫秒到几秒），不需要前台优先级。
     * 如果进程已经在后台、系统不允许启动服务，{@code startService} 会抛异常，
     * 这里吞掉即可：预览图生成失败不影响主功能，下次进界面会重试。
     */
    public static void request(Context c, String modelId) {
        if (modelId == null) return;
        List<String> one = new ArrayList<String>(1);
        one.add(modelId);
        requestAll(c, one);
    }

    /**
     * 一次请求多张预览图。
     *
     * <p>之前是每个模型调一次 {@code startService}，首次进入界面时
     * 内置模型缺图较多，会连发十几次 startService。
     * 合成一次调用，既少唤醒系统、也让队列顺序更可控。
     */
    public static void requestAll(Context c, List<String> modelIds) {
        if (modelIds == null || modelIds.isEmpty()) return;
        try {
            Intent it = new Intent(c, PreviewService.class).setAction(ACTION_RUN);
            it.putStringArrayListExtra("models", new ArrayList<String>(modelIds));
            c.startService(it);
        } catch (Throwable t) {
            Log.w(TAG, "startService rejected: " + t);
        }
    }

    private void next() {
        if (current != null) return;
        if (queue.isEmpty()) { stopSelf(); return; }

        /*
         * 缩略图是靠「1x1 透明悬浮窗 + 离屏 WebView」渲染的，必须先有悬浮窗权限。
         * 没权限时 addView 会抛异常，之前每个模型都要白走一遍建 WebView → 失败 → 清理，
         * 15 个内置模型就是 15 次无谓开销。这里提前判断，直接清空队列退出。
         */
        if (!canDrawOverlay()) {
            /*
             * 只做提示，不直接放弃。
             *
             * canDrawOverlays() 在部分 ROM（含 HarmonyOS）上对 Service 的
             * context 判断不准：明明主界面能显示悬浮窗，Service 里却返回 false。
             * 之前在这里直接 return，导致导入的模型永远拿不到缩略图。
             *
             * 现在改成「记一笔日志，继续尝试」，让 addView 真正失败时再放弃。
             */
            LogCat.log(this, "PREVIEW", "canDrawOverlays=false, will try anyway");
        }
        current = queue.remove(0);
        stage = 1;
        ui.removeCallbacks(timeoutTask);
        ui.postDelayed(timeoutTask, PREVIEW_TIMEOUT_MS);
        final Model m = ModelStore.find(this, current);
        LogCat.log(this, "PREVIEW", "start " + current);
        if (m == null) {
            LogCat.log(this, "PREVIEW", "model not found: " + current);
            finish(null);
            return;
        }
        final File page = PetHtml.buildToFile(this, m, true);
        if (page == null) {
            LogCat.log(this, "PREVIEW", "buildToFile failed: " + current);
            finish(null);
            return;
        }

        ui.post(new Runnable() { @Override public void run() {
            try {
                cleanup();
                webViewDir = page.getParentFile();
                webView = new WebView(new android.view.ContextThemeWrapper(PreviewService.this,
                        android.R.style.Theme_DeviceDefault_NoActionBar));
                webView.setBackgroundColor(0x00000000);
                try {
                    webView.getSettings().setJavaScriptEnabled(true);
                    // 与 PetService 保持一致：页面走 https://aster.local/，不需要 file://
                    webView.getSettings().setAllowFileAccess(false);
                    webView.getSettings().setAllowContentAccess(false);
                    try { webView.getSettings().setAllowFileAccessFromFileURLs(false); } catch (Throwable t) { }
                    try { webView.getSettings().setAllowUniversalAccessFromFileURLs(false); } catch (Throwable t) { }
                    webView.getSettings().setDomStorageEnabled(true);
                } catch (Throwable t) { }
                webView.addJavascriptInterface(new Bridge(), "AsterNative");
                webView.setWebViewClient(new PetWebClient(page.getParentFile(), null));
                webView.setWebChromeClient(new WebChromeClient());

                /*
                 * 之前是 1x1 + alpha=0，两个都错：
                 *
                 *   1) 1x1 的 canvas 根本画不出模型，截出来必然空白；
                 *   2) alpha=0 时部分 ROM（含 HarmonyOS）会直接跳过这层的渲染，
                 *      WebGL 不跑，toDataURL() 拿到的是全透明图。
                 *
                 * 改成正常尺寸（缩略图按 160x200 出，这里给 2 倍余量）+ alpha=0.01：
                 * 视觉上完全看不出，但系统仍会正常合成，WebGL 能跑起来。
                 * 位置放到屏幕外，避免真的挡住任何东西。
                 */
                int pw = Math.max(320, dp(320));
                int ph = Math.max(400, dp(400));
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
                lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                lp.width = pw; lp.height = ph;
                lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                lp.alpha = 0.01f;
                lp.x = -pw - 100;      // 挪到屏幕左外侧
                lp.y = -ph - 100;
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
                try {
                    wm.addView(webView, lp);
                } catch (Throwable t) {
                    // 没有悬浮窗权限时退化为不可见尺寸 1x1 的普通 View 挂在窗口外不可行，
                    // 直接放弃（缩略图只是锦上添花）
                    LogCat.log(PreviewService.this, "PREVIEW", "addView failed: " + t);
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
        @JavascriptInterface public void onReady() {
            LogCat.log(PreviewService.this, "PREVIEW", "page ready");
        }
        @JavascriptInterface public void onState(String s) { }
        @JavascriptInterface public void onError(final String e) {
            LogCat.log(PreviewService.this, "PREVIEW", "JS error: " + e);
            ui.post(new Runnable() { @Override public void run() { finish(null); } });
        }
        @JavascriptInterface public void onPreview(final String dataUrl) {
            ui.post(new Runnable() { @Override public void run() { save(dataUrl); } });
        }
    }

    private void save(String dataUrl) {
        try {
            if (dataUrl == null || !dataUrl.startsWith("data:image")) {
                LogCat.log(this, "PREVIEW", "capture empty for " + current);
                finish(null);
                return;
            }
            byte[] png = Base64.decode(dataUrl.substring(dataUrl.indexOf(',') + 1), Base64.DEFAULT);
            Bitmap src = BitmapFactory.decodeByteArray(png, 0, png.length);
            if (src == null) { finish(null); return; }

            // 裁掉透明边并缩放成卡片尺寸
            Bitmap trimmed = trim(src);
            Bitmap out = Bitmap.createBitmap(160, 200, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setFilterBitmap(true);
            /*
             * 缩放系数上限 1.0 —— 只缩小，绝不放大。
             *
             * 原来没有上限，模型如果本来就小于 160x200（离屏渲染时
             * 窗口 320x400dp、骨架又自带缩放），会被硬拉大，
             * 结果就是锯齿明显、糊成一团。放大不增加任何信息量，
             * 只会让卡片里的缩略图更难看。
             */
            float s = Math.min(Math.min(160f / trimmed.getWidth(), 200f / trimmed.getHeight()), 1.0f);
            float dw = trimmed.getWidth() * s, dh = trimmed.getHeight() * s;
            float l = (160 - dw) / 2f, t = (200 - dh) / 2f;
            cv.drawBitmap(trimmed, null, new RectF(l, t, l + dw, t + dh), p);
            if (trimmed != src) trimmed.recycle();
            src.recycle();

            File f = ModelStore.previewFile(this, current);
            FileOutputStream fo = new FileOutputStream(f);
            out.compress(Bitmap.CompressFormat.PNG, 92, fo);
            fo.close();
            out.recycle();
            LogCat.log(this, "PREVIEW", "saved " + f.getName() + " " + f.length() + "B");
            finish(f);
        } catch (Throwable t) {
            Log.e(TAG, "save preview failed", t);
            LogCat.log(this, "PREVIEW", "save failed: " + t);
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

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 是否已有悬浮窗权限 */
    private boolean canDrawOverlay() {
        try {
            if (Build.VERSION.SDK_INT >= 23) return android.provider.Settings.canDrawOverlays(this);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void finish(File preview) {
        ui.removeCallbacks(timeoutTask);
        if (preview != null && current != null) {
            ModelStore.updatePreview(this, current, preview);
            Log.i(TAG, "preview saved for " + current);
        } else if (current != null) {
            LogCat.log(this, "PREVIEW", "gave up on " + current);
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
        if (webViewDir != null) { PetHtml.unpin(webViewDir); webViewDir = null; }
    }
}
