package com.laevatain.aster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.ArrayList;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;

/**
 * 桌宠悬浮窗服务：一个透明的 WebView 悬浮窗，内部用 Spine (WebGL) 渲染明日方舟小人。
 * 窗口本身负责显示与触摸（拖动 / 点击互动），位置移动由本服务的定时器完成。
 */
public class PetService extends Service {

    /**
     * Service 的字符串（通知标题等）也要跟随 App 语言。
     * Service 没有 attachBaseContext 的等价入口，这里覆盖 getBaseContext 的时机
     * 用 attachBaseContext —— 它在 Service 上同样可用。
     */
    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(Lang.wrap(newBase));
    }

    public static final String ACTION_START = "com.laevatain.aster.action.START";
    public static final String ACTION_STOP = "com.laevatain.aster.action.STOP";
    public static final String ACTION_RELOAD = "com.laevatain.aster.action.RELOAD";
    public static final String ACTION_SNAP = "com.laevatain.aster.action.SNAP";
    private static final String TAG = "AsterPet";
    private static final String CHANNEL_ID = "aster_pet";
    private static final int NOTIF_ID = 1001;

    private static final int STATE_IDLE = 0, STATE_WALK_L = 1, STATE_WALK_R = 2;
    private static volatile boolean sRunning = false;

    /** 供 Activity 查询桌宠是否正在运行 */
    public static boolean isRunning() { return sRunning; }

    private WindowManager wm;
    private WebView webView;
    private WindowManager.LayoutParams lp;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private boolean running = false;
    private boolean pageReady = false;
    private int winW = 200, winH = 240;
    private float scale = 1.0f;
    private boolean useHitLayer = false;
    /** 上次建窗口时无障碍服务是否已就绪，用来判断要不要重建窗口 */
    private boolean lastAccReady = false;
    private float hitRatio = 1.0f;
    private float hitOffsetY = 0f;
    private View hitView;
    private WindowManager.LayoutParams hitLp;

    private int state = STATE_IDLE;
    private boolean dragging = false;
    private int posX = 0, posY = 0;
    private float touchX, touchY, winX, winY;
    private boolean moved = false;
    private long downTime;

    // ---- 摸头互动 / 拖拽甩出物理 ----
    /** 拖拽时的瞬时速度（px/s），用于松手后甩出 */
    private float touchVx = 0, touchVy = 0;
    private long lastMoveT = 0;
    private float lastRawX = 0, lastRawY = 0;
    /** 正在惯性飞行中 */
    private boolean flinging = false;
    private float flingVx = 0, flingVy = 0;
    private long flingLast = 0;
    private static final float FLING_GRAVITY = 2600f;   // dp/s²
    private static final float FLING_MIN_SPEED = 550f;  // dp/s，低于此速度不甩出

    private static final float WALK_SPEED_DP = 30f; // dp / 秒
    private static final long WALK_MAX_MS = 12000; // 单次行走最长时间
    private long walkStartAt = 0;
    private long lastTick = 0;

    /**
     * 行走节拍器。
     *
     * 之前 startPet 时无条件启动，空闲状态下每 16ms 唤醒一次（60次/秒），
     * 却什么都不做 —— 待机时白白唤醒 CPU。
     *
     * 现在只在真正行走时运行，停下就 removeCallbacks。
     */
    private final Runnable walkTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            tick();
            // tick 里可能已经结束行走，这时不要再续期
            if (state == STATE_WALK_L || state == STATE_WALK_R) {
                ui.postDelayed(this, 16);
            }
        }
    };

    private void startWalkTick() {
        ui.removeCallbacks(walkTick);
        ui.postDelayed(walkTick, 16);
    }

    private void stopWalkTick() {
        ui.removeCallbacks(walkTick);
    }

    /**
     * 息屏时暂停渲染。
     *
     * 之前 WebView 的 rAF 循环在息屏后照常跑（WebView 不会自动停），
     * 桌宠在锁屏状态下仍以 60fps 满速渲染，白耗电。
     *
     * 这里监听息屏/亮屏广播，息屏时把 WebView 从窗口移除（彻底停掉 rAF），
     * 亮屏再挂回去。比重启页面快，也不丢当前动作状态。
     */
    private BroadcastReceiver screenReceiver;

    // ------------------------------------------------------------ AI 碎念

    /** 下一次自动说话的时间戳（ms）；0 表示未定 */
    private long nextSayAt = 0;
    /** 正在显示气泡时不叠加新的话 */
    private volatile boolean bubbleShown = false;

    /**
     * 碎念调度器。
     *
     * <p>只负责「到点触发」，真正的文本来自 {@link AiClient} 的本地缓存
     * （批量预生成，取一句零延迟）。缓存空时用兜底台词。
     *
     * <p>轮询间隔 5 秒而不是精确到秒：碎念本来就不需要秒级精度，
     * 1 分钟一次的唤醒已经够省电。
     */
    private final Runnable sayTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try { maybeSay(false); } catch (Throwable t) { }
            ui.postDelayed(this, 5000L);
        }
    };

    /** 轻点触发（无论当前是哪种模式，轻点都会说） */
    private void onTapSay() {
        try { maybeSay(true); } catch (Throwable t) { }
    }

    /**
     * 尝试说一句话。
     *
     * @param byTap 是否由轻点触发
     */
    private void maybeSay(boolean byTap) {
        if (!AiConfig.isEnabled(this)) return;
        int mode = AiConfig.getMode(this);

        if (byTap) {
            // 轻点：任何模式下都立即说
        } else {
            // 自动：只有不定时 / 固定间隔模式才生效
            if (mode == AiConfig.MODE_TAP) return;
            if (nextSayAt == 0) { scheduleNextSay(); return; }   // 首次，先排期
            if (System.currentTimeMillis() < nextSayAt) return;
        }

        // 正在显示气泡时不叠加（除非是轻点，用户明确想要回应）
        if (bubbleShown && !byTap) { scheduleNextSay(); return; }

        // 优先用 AI 生成的句子；缓存空时用兜底台词
        String line = AiClient.take();
        boolean fromAi = line != null;
        if (line == null) line = AiLines.fallback(this);

        if (line != null && line.length() > 0) {
            showBubble(line);
            LogCat.log(this, "AI", (byTap ? "tap" : "auto") + (fromAi ? "" : " fallback") + ": " + line);
        }

        scheduleNextSay();

        // 缓存快空了就后台补一批
        if (fromAi || AiConfig.isReady(this)) {
            String name = currentCharacterName();
            AiClient.refillAsync(this, name);
        }
    }

    /** 按当前模式排下一次自动说话的时间 */
    private void scheduleNextSay() {
        if (!AiConfig.isEnabled(this)) { nextSayAt = 0; return; }
        int mode = AiConfig.getMode(this);
        int sec;
        if (mode == AiConfig.MODE_FIXED) {
            sec = AiConfig.getFixedSec(this);
        } else if (mode == AiConfig.MODE_RANDOM) {
            int lo = AiConfig.getMinSec(this), hi = AiConfig.getMaxSec(this);
            if (hi < lo) { int t = lo; lo = hi; hi = t; }
            // 随机区间：lo + [0, hi-lo]
            sec = lo + (int) (Math.random() * (hi - lo + 1));
        } else {
            nextSayAt = 0;   // 仅轻点模式不排期
            return;
        }
        nextSayAt = System.currentTimeMillis() + sec * 1000L;
    }

    /** 让页面显示气泡 */
    private void showBubble(final String text) {
        final int showSec = AiConfig.getShowSec(this);
        bubbleShown = true;
        // 开了朗读就念出来（在 UI 线程发 TTS 请求没副作用）
        if (Prefs.getAiTts(this)) {
            try { Tts.speak(this, text); } catch (Throwable t) { }
        }
        ui.post(new Runnable() { @Override public void run() {
            try {
                // JSONObject.quote 会把引号/换行转义，避免拼出的 JS 语法错误
                js("window._say&&window._say(" + JSONObject.quote(text) + "," + showSec + ")");
            } catch (Throwable e) { }
            ui.postDelayed(new Runnable() { @Override public void run() {
                bubbleShown = false;
            }}, showSec * 1000L + 400L);
        }});
    }

    /** 当前桌宠的角色名（给 AI 当语气参考） */
    private String currentCharacterName() {
        try {
            Model m = ModelStore.find(this, Prefs.getModel(this));
            return m == null ? "" : m.displayName(this);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 定时隐藏的分钟级检查 */
    private final Runnable sleepCheck = new Runnable() {
        @Override public void run() {
            if (!running) return;
            applySleepTimer();
            applySceneMode();
            ui.postDelayed(this, 60000L);     // 每分钟查一次，够用且几乎不耗电
        }
    };

    /**
     * 按「定时隐藏」设置显示/隐藏桌宠。
     *
     * <p>时间区间支持跨零点，例如 23:00 → 07:00：
     * start &gt; end 时判断条件变成 {@code now >= start || now < end}。
     */
    private void applySleepTimer() {
        boolean shouldShow = true;
        if (Prefs.getSleepTimer(this)) {
            int start = Prefs.getSleepStart(this), end = Prefs.getSleepEnd(this);
            if (start != end) {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                int now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
                        + cal.get(java.util.Calendar.MINUTE);
                boolean inRange = start < end
                        ? (now >= start && now < end)
                        : (now >= start || now < end);
                shouldShow = !inRange;
            }
        }
        try {
            if (webView != null) {
                int want = shouldShow ? View.VISIBLE : View.GONE;
                if (webView.getVisibility() != want) {
                    webView.setVisibility(want);
                    LogCat.log(this, "PET", shouldShow ? "sleep timer: show" : "sleep timer: hide");
                }
            }
        } catch (Throwable t) { }
    }

    /**
     * 按「时间段场景模式」自动切换模型。
     *
     * <p>夜间区间支持跨零点（如 19:00 → 07:00）：start &gt; end 时判断条件变成
     * {@code now >= start || now < end}。区间内用「夜间模型」，区间外（白天）用「白天模型」。
     * 任意一边没设置（空串）或对应模型已被删掉时，保持当前模型不动。
     */
    private void applySceneMode() {
        if (!Prefs.getSceneOn(this)) return;
        int start = Prefs.getSceneNightStart(this), end = Prefs.getSceneNightEnd(this);
        if (start == end) return;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
                + cal.get(java.util.Calendar.MINUTE);
        boolean night = start < end
                ? (now >= start && now < end)
                : (now >= start || now < end);
        String target = night ? Prefs.getSceneNightModel(this) : Prefs.getSceneDayModel(this);
        if (target == null || target.length() == 0) return;
        if (!ModelStore.exists(this, target)) return;
        if (target.equals(Prefs.getModel(this))) return;
        Prefs.setModel(this, target);
        LogCat.log(this, "PET", "scene mode: " + (night ? "night" : "day") + " -> " + target);
        loadPage();
    }

    private void registerScreenReceiver() {
        try {
            screenReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent it) {
                    String a = it == null ? null : it.getAction();
                    if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                        LogCat.log(PetService.this, "PET", "screen off, pause render");
                        ui.post(new Runnable() { @Override public void run() {
                            try {
                                if (webView != null) {
                                    /**
                                     * 只暂停这个 WebView 的 JS 与渲染。
                                     * 不用 pauseTimers()：它是全局开关，
                                     * 会连带暂停预览生成用的 WebView，导致预览图空白。
                                     */
                                    webView.onPause();
                                }
                            } catch (Throwable t) { }
                        }});
                    } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                        LogCat.log(PetService.this, "PET", "screen on, resume render");
                        ui.post(new Runnable() { @Override public void run() {
                            try {
                                if (webView != null) {
                                    webView.onResume();
                                }
                            } catch (Throwable t) { }
                        }});
                    }
                }
            };
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            // Android 14+ 要求动态注册的广播指明导出状态；这两个是系统广播，用 NOT_EXPORTED
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenReceiver, f);
            }
        } catch (Throwable t) { LogCat.log(this, "PET", "screen receiver err " + t); }
    }

    @Override public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        createChannel();
        registerScreenReceiver();
    }

    /** 启动定时隐藏检查（由 startPet 调用，running 已置 true） */
    private void startSleepCheck() {
        ui.removeCallbacks(sleepCheck);
        ui.post(sleepCheck);
    }

    /** 启动碎念调度（由 startPet 调用） */
    private void startSayTick() {
        ui.removeCallbacks(sayTick);
        nextSayAt = 0;
        bubbleShown = false;
        if (!AiConfig.isEnabled(this)) return;
        // 先在后台预热一批缓存，避免第一次说话时等 API
        AiClient.refillAsync(this, currentCharacterName());
        ui.postDelayed(sayTick, 5000L);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_SNAP.equals(action)) {
            if (running && webView != null) js("window.__snap&&window.__snap()");
            return START_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            stopEverything();
            return START_NOT_STICKY;
        }
        // 常驻前台通知（Android 8+ 需要 startForeground 才不会被系统回收）
        try {
            startForeground(NOTIF_ID, buildNotification());
        } catch (Throwable t) { Log.w(TAG, "startForeground failed: " + t); }
        if (ACTION_RELOAD.equals(action) || ACTION_START.equals(action) || intent == null) {
            if (running && webView != null) {
                // 独立触控窗口 / 无障碍覆盖层开关变了：窗口类型和触摸标志要重建
                boolean needRebuild = (Prefs.getHitLayer(this) != useHitLayer)
                        || (AsterAccessibilityService.isReady() != lastAccReady);
                if (needRebuild) {
                    int keepX = posX, keepY = posY;
                    removeWindow();
                    buildWindow();
                    posX = keepX; posY = keepY;
                    moveTo(keepX, keepY);
                    loadPage();
                    return START_STICKY;
                }
                // 已运行：重新加载页面（切换模型 / 修改设置后调用）
                int oldW = winW, oldH = winH;
                applySize();
                if (lp != null && webView != null && (oldW != winW || oldH != winH)) {
                    lp.width = winW; lp.height = winH;
                    try { wm.updateViewLayout(webView, lp); } catch (Throwable t) { }
                    moveTo(posX, posY);
                }
                loadPage();
            } else {
                startPet();
            }
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        try { if (screenReceiver != null) unregisterReceiver(screenReceiver); } catch (Throwable t) { }
        screenReceiver = null;
        try { Tts.release(); } catch (Throwable t) { }
        ui.removeCallbacks(sleepCheck);
        stopEverything();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    // ------------------------------------------------------------------ setup

    private void startPet() {
        if (running) return;
        try {
            buildWindow();
            running = true; sRunning = true;
            loadPage();
            startSleepCheck();
            startSayTick();
        } catch (Throwable t) {
            Log.e(TAG, "startPet failed", t);
            running = false;
            ToastUtil.show(this, getString(R.string.err_start_pet, String.valueOf(t.getMessage())));
            stopSelf();
        }
    }

    private void buildWindow() {
        removeWindow();
        Context themed = this;
        try {
            themed = new android.view.ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_NoActionBar);
        } catch (Throwable t) { }
        webView = new WebView(themed);
        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        try {
            webView.getSettings().setJavaScriptEnabled(true);
            webView.getSettings().setDomStorageEnabled(true);
            /*
             * 这里刻意只留「够用」的权限。
             *
             * 页面一律走 https://aster.local/（由 PetWebClient 拦截、从磁盘或 assets 读），
             * 从来不用 file:// 加载，所以下面这几项官方明确建议关掉的开关全部关掉：
             *
             *   setAllowFileAccess(false)               —— 不需要读 file://
             *   setAllowContentAccess(false)            —— 不需要 content://
             *   setAllowFileAccessFromFileURLs(false)   —— 只对 file:// 页面有意义
             *   setAllowUniversalAccessFromFileURLs     —— 同上，而且是最危险的一个
             *
             * 之前四项全开，且没有任何一处真的需要 —— 纯属扩大攻击面。
             * 注意：纹理不会被这个影响，它走的是同源 https 请求。
             */
            webView.getSettings().setAllowFileAccess(false);
            webView.getSettings().setAllowContentAccess(false);
            try { webView.getSettings().setAllowFileAccessFromFileURLs(false); } catch (Throwable t) { }
            try { webView.getSettings().setAllowUniversalAccessFromFileURLs(false); } catch (Throwable t) { }
            webView.getSettings().setUseWideViewPort(false);
            // 关键：不缩放，让 CSS 像素严格等于 dp，避免 canvas 尺寸与窗口不匹配
            webView.setInitialScale(100);
            webView.getSettings().setTextZoom(100);
            webView.getSettings().setLoadWithOverviewMode(false);
            webView.getSettings().setSupportZoom(false);
            webView.getSettings().setBuiltInZoomControls(false);
            webView.getSettings().setDisplayZoomControls(false);
            webView.getSettings().setMediaPlaybackRequiresUserGesture(false);
            try { webView.getSettings().setJavaScriptCanOpenWindowsAutomatically(false); } catch (Throwable t) { }
            if (Build.VERSION.SDK_INT >= 21) webView.getSettings().setMixedContentMode(0);
        } catch (Throwable t) { Log.w(TAG, "settings: " + t); }
        webView.addJavascriptInterface(new JsBridge(), "AsterNative");
        webView.setWebViewClient(new PetWebClient(new PetWebClient.RootProvider() {
            @Override public File get() { return currentRoot; }
        }, new Runnable() {
            @Override public void run() {
                try { if (webView != null) webView.setBackgroundColor(Color.TRANSPARENT); } catch (Throwable t) { }
            }
        }));
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                /**
                 * 只记录有价值的信息。
                 *
                 * pixi / live2d 启动时会打一堆 banner 和内部 INFO，
                 * 把真正的报错淹没了，翻日志很痛苦。
                 */
                String msg = m.message() == null ? "" : m.message();
                int lvl = m.messageLevel() == null ? 0 : m.messageLevel().ordinal();
                boolean isError = lvl >= android.webkit.ConsoleMessage.MessageLevel.ERROR.ordinal();
                boolean isAster = msg.startsWith("[Aster]");
                if (!isError && !isAster) return true;
                // 过滤已知噪声
                if (msg.contains("PixiJS 6.5.10") || msg.contains("Live2D Cubism Core version")
                        || msg.contains("CubismFramework.startUp") || msg.contains("CubismFramework.initialize")) {
                    return true;
                }
                LogCat.log(PetService.this, "JS", "L" + m.lineNumber() + ": " + msg);
                return true;
            }

            // 允许页面用 getUserMedia（摄像头驱动 Live2D 需要）
            @Override public void onPermissionRequest(final android.webkit.PermissionRequest request) {
                try {
                    for (String r : request.getResources()) {
                        if (android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                            request.grant(new String[]{r});
                            LogCat.log(PetService.this, "CAM", "granted video capture");
                            return;
                        }
                    }
                    request.deny();
                } catch (Throwable t) { LogCat.log(PetService.this, "CAM", "grant err " + t); }
            }
        });

        applySize();
        int screenW = screenW(), screenH = screenH();
        int sx = Prefs.getPosX(this), sy = Prefs.getPosY(this);
        if (sx == Integer.MIN_VALUE || sy == Integer.MIN_VALUE) {
            posX = (screenW - winW) / 2;
            // 默认让脚底贴近屏幕底部上方一点
            // 贴底，留 8dp 安全边距避免紧贴导航栏
            posY = Math.max(0, screenH - winH - dp(8));
        } else {
            posX = clampX(sx); posY = clampY(sy);
        }

        lp = new WindowManager.LayoutParams();
        lp.type = overlayType();
        lp.format = PixelFormat.TRANSLUCENT;
        lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = posX; lp.y = posY;
        lp.width = winW; lp.height = winH;
        lp.alpha = 1.0f;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (useHitLayer) {
            // 独立触摸层：渲染窗口不接收触摸（空白处不会挡住其他应用），
            // 由一个小窗口负责拖拽与点击，尺寸/偏移可调。
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            webView.setOnTouchListener(null);
        } else {
            webView.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent ev) {
                    return handleTouch(ev);
                }
            });
        }
        activeWm().addView(webView, lp);

        if (useHitLayer) addHitWindow();
    }

    /** 独立触摸层：一个透明小窗口，只负责接收拖拽/点击 */
    private void addHitWindow() {
        try {
            int hw = Math.max(dp(36), Math.round(winW * hitRatio));
            int hh = Math.max(dp(36), Math.round(winH * hitRatio));
            int offX = (winW - hw) / 2;
            int offY = (winH - hh) / 2 + Math.round(winH * hitOffsetY);

            View v = new View(this);
            v.setBackgroundColor(0x00000000);

            hitLp = new WindowManager.LayoutParams();
            hitLp.type = overlayType();
            hitLp.format = PixelFormat.TRANSLUCENT;
            hitLp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            hitLp.gravity = Gravity.TOP | Gravity.LEFT;
            hitLp.x = posX + offX;
            hitLp.y = posY + offY;
            hitLp.width = hw;
            hitLp.height = hh;
            hitLp.alpha = 1.0f;

            v.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View view, MotionEvent ev) {
                    return handleTouch(ev);
                }
            });
            activeWm().addView(v, hitLp);
            hitView = v;
        } catch (Throwable t) {
            Log.e(TAG, "addHitWindow failed", t);
        }
    }

    private void removeHitWindow() {
        if (hitView != null) {
            try { wm.removeView(hitView); } catch (Throwable t) { }
            hitView = null;
        }
        hitLp = null;
    }

    private int overlayType() {
        // Android 12+ 会把「不可触摸的悬浮窗」压到 80% 不透明度（独立触控窗口启用时
        // 渲染窗口必须 FLAG_NOT_TOUCHABLE）。无障碍覆盖层不受这条限制，用它就恢复正常。
        if (useHitLayer && AsterAccessibilityService.isReady()) {
            return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
        }
        return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;   // minSdk 26
    }

    /** 加窗口用的 WindowManager：无障碍覆盖层模式下要用无障碍服务的那个 */
    private WindowManager activeWm() {
        if (useHitLayer && AsterAccessibilityService.isReady()) {
            WindowManager aw = AsterAccessibilityService.windowManager();
            if (aw != null) return aw;
        }
        return wm;
    }

    private void removeWindow() {
        removeHitWindow();
        if (webView != null) {
            try { wm.removeView(webView); } catch (Throwable t) { }
            try { webView.destroy(); } catch (Throwable t) { }
            webView = null;
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int walkSpeedPx() { return Math.max(8, dp(30)); }

    private void applySize() {
        scale = Prefs.getScale(this);
        int wDp = Prefs.getWinW(this);
        int hDp = Prefs.getWinH(this);
        // 窗口尺寸 = 基准尺寸 × 整体大小。模型填满窗口，
        // 所以缩放窗口就等于缩放模型，不会留下大片透明空白（那片空白会挡住触摸）。
        //
        // 说明：win_w / win_h 是「基准尺寸」，整体大小是倍率。
        // 模型永远填满窗口，两者相乘得到最终大小。
        // 基准尺寸：未手动设置时按屏幕宽度取 55%，高度按 1.32 比例。
        // 这样不同屏幕（423dp / 360dp / 平板）上视觉大小都合适，
        // 不会像固定 220dp 那样在小屏上只占三分之一。
        float baseW, baseH;
        if (wDp > 0) {
            baseW = wDp;
            baseH = (hDp > 0 ? hDp : wDp * 1.32f);
        } else {
            float swDp = screenW() / (getResources().getDisplayMetrics().density);
            baseW = Math.max(180f, Math.min(400f, swDp * 0.55f));
            baseH = baseW * 1.32f;
        }
        int w = Math.max(dp(72), Math.round(dp(baseW * scale)));
        int h = Math.max(dp(72), Math.round(dp(baseH * scale)));
        // 不能超过可用区域，否则窗口被裁掉（模型下半身会看不到）。
        // screenH() 已排除状态栏/导航栏，这里只需再留一点安全边距。
        int availH = screenH() - dp(16);
        w = Math.min(w, screenW());
        h = Math.min(h, Math.max(dp(120), availH));
        winW = w;
        winH = h;
        useHitLayer = Prefs.getHitLayer(this);
        hitRatio = Prefs.getHitRatio(this);
        hitOffsetY = Prefs.getHitOffsetY(this);
        lastAccReady = AsterAccessibilityService.isReady();
    }

    /**
     * 位置限制：窗口必须完整留在屏幕内。
     *
     * 之前用 ±winH/2 做边界，允许窗口一半露出屏幕，
     * 大窗口（如 500dp）时下半身就会被切掉。
     */
    private int clampX(int x) {
        int sw = screenW();
        return Math.max(0, Math.min(Math.max(0, sw - winW), x));
    }

    private int clampY(int y) {
        int sh = screenH();
        return Math.max(0, Math.min(Math.max(0, sh - winH), y));
    }

    /** 屏幕可用宽度（横屏时会扣除导航栏，竖屏通常等于全宽） */
    private int screenW() {
        int w = getResources().getDisplayMetrics().widthPixels;
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            WindowManager wm2 = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (wm2 != null && Build.VERSION.SDK_INT >= 17) {
                wm2.getDefaultDisplay().getMetrics(dm);
                if (dm.widthPixels > 0) w = dm.widthPixels;
            }
        } catch (Throwable t) { }
        return w;
    }

    /**
     * 屏幕可用高度（不含导航栏）。
     *
     * 踩过的坑：
     *   1. getRealMetrics() 含导航栏 → 窗口底被导航栏盖住，腿被切
     *   2. getMetrics() 在 HarmonyOS 手势导航下**也**返回全屏高度(2340)，
     *      实测窗口底边落到 2320，而导航栏从 2279 开始 → 盖住 41px
     *
     * 所以这里必须主动查导航栏高度并扣掉，不能指望 getMetrics。
     */
    private int screenH() {
        int h = getResources().getDisplayMetrics().heightPixels;
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            WindowManager wm2 = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (wm2 != null) {
                wm2.getDefaultDisplay().getMetrics(dm);
                if (dm.heightPixels > 0) h = dm.heightPixels;
            }
        } catch (Throwable t) { }

        // 主动扣掉导航栏高度（手势条 / 三键导航都算）
        int navH = navBarHeight();
        if (navH > 0 && navH < h / 3) {
            h -= navH;
            LogCat.log(this, "SIZE", "screenH=" + h + " (nav=" + navH + ")");
        }
        return h;
    }

    /** 导航栏实际高度（px）。查不到时按手势导航 24dp 估算。 */
    private int navBarHeight() {
        // 优先用 WindowInsets（最准）
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowMetrics wme = wm.getMaximumWindowMetrics();
                int n = wme.getWindowInsets().getInsetsIgnoringVisibility(
                        android.view.WindowInsets.Type.navigationBars()).bottom;
                if (n > 0) return n;
            }
        } catch (Throwable t) { }
        // 退回读系统资源
        try {
            int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (id > 0) {
                int px = getResources().getDimensionPixelSize(id);
                if (px > 0) return px;
            }
        } catch (Throwable t) { }
        // 最后兜底：手势导航条约 24dp
        return dp(24);
    }

    private void moveTo(int x, int y) {
        posX = clampX(x); posY = clampY(y);
        if (lp != null && webView != null) {
            lp.x = posX; lp.y = posY;
            try { wm.updateViewLayout(webView, lp); } catch (Throwable t) { }
        }
        if (hitLp != null && hitView != null) {
            hitLp.x = posX + (winW - hitLp.width) / 2;
            hitLp.y = posY + (winH - hitLp.height) / 2 + Math.round(winH * hitOffsetY);
            try { wm.updateViewLayout(hitView, hitLp); } catch (Throwable t) { }
        }
    }

    private volatile java.io.File currentRoot;

    private java.io.File pageRoot() {
        if (currentRoot == null) currentRoot = new java.io.File(getCacheDir(), "petrun");
        return currentRoot;
    }

    /** 每次 loadPage 递增；后台构建完成后只有最新一代才允许落地 */
    private volatile int loadGen = 0;

    private void loadPage() {
        if (webView == null) return;
        pageReady = false;
        state = STATE_IDLE;
        final int gen = ++loadGen;
        final Model m = ModelStore.find(this, Prefs.getModel(this));
        /*
         * 没有可用模型（内置已清空 + 用户还没导入）。
         *
         * 这里不能继续往下走 —— PetHtml.buildToFile(ctx, null, ...) 会 NPE。
         * 提示用户去导入，然后停掉服务。
         */
        if (m == null) {
            ToastUtil.show(this, getString(R.string.err_no_model));
            stopEverything();
            return;
        }
        new Thread(new Runnable() { @Override public void run() {
            final java.io.File page = PetHtml.buildToFile(PetService.this, m, false);
            ui.post(new Runnable() { @Override public void run() {
                if (webView == null) return;
                if (gen != loadGen) return;      // 期间又切了模型，丢弃这次结果
                if (page == null) { ToastUtil.show(PetService.this, getString(R.string.err_model_read)); return; }
                // 页面目录 = 本次构建目录；资源通过 PetWebClient 以 https 同源提供
                currentRoot = page.getParentFile();
                PetHtml.setActiveDir(currentRoot);   // 告诉清理逻辑别删这个目录
                LogCat.log(PetService.this, "PET", "load " + m.id + " kind=" + m.kind + " dir=" + currentRoot.getName());
                webView.loadUrl(PetWebClient.HOST + "pet.html");
            }});
        }}).start();
    }

    // ------------------------------------------------------------ html builder

    // ------------------------------------------------------------------- touch

    private boolean handleTouch(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // 摸到正在飞的桌宠：立刻停住，不再飞
                if (flinging) { flinging = false; ui.removeCallbacks(flingTick); }
                touchX = ev.getRawX(); touchY = ev.getRawY();
                winX = posX; winY = posY;
                moved = false; dragging = false; downTime = System.currentTimeMillis();
                touchVx = 0; touchVy = 0;
                lastMoveT = ev.getEventTime(); lastRawX = touchX; lastRawY = touchY;
                // 触摸即停止行走并回到待机
                state = STATE_IDLE;
                js("window._stopWalk&&window._stopWalk()");
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getRawX() - touchX, dy = ev.getRawY() - touchY;
                if (!moved && (Math.abs(dx) > 8 || Math.abs(dy) > 8)) moved = true;
                if (moved) {
                    dragging = true;
                    moveTo(Math.round(winX + dx), Math.round(winY + dy));
                    // 速度估算（指数平滑，避免最后一帧抖动影响甩出）
                    long t = ev.getEventTime();
                    float dt = (t - lastMoveT) / 1000f;
                    if (dt > 0.001f && dt < 0.3f) {
                        float nvx = (ev.getRawX() - lastRawX) / dt;
                        float nvy = (ev.getRawY() - lastRawY) / dt;
                        touchVx = touchVx * 0.4f + nvx * 0.6f;
                        touchVy = touchVy * 0.4f + nvy * 0.6f;
                    }
                    lastMoveT = t; lastRawX = ev.getRawX(); lastRawY = ev.getRawY();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean wasDrag = dragging;
                dragging = false;
                if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    long held = System.currentTimeMillis() - downTime;
                    if (!wasDrag && held < 600) {
                        // 轻点：点头部 / 身体（头顶 42% 算头）
                        float localY = ev.getRawY() - posY;
                        boolean head = localY < winH * 0.42f;
                        js("window._onTap&&window._onTap(" + (head ? "'head'" : "'body'") + ")");
                        onTapSay();          // 轻点说一句话
                    } else if (!wasDrag) {
                        // 长按（≥600ms 没拖动）：特殊动作
                        try { webView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); } catch (Throwable t) { }
                        js("window._onTap&&window._onTap('special')");
                        onTapSay();
                    } else if (wasDrag) {
                        float dens = getResources().getDisplayMetrics().density;
                        float speed = (float) Math.hypot(touchVx, touchVy) / dens;
                        if (speed > FLING_MIN_SPEED) {
                            startFling(touchVx, touchVy);
                        } else {
                            Prefs.setPos(this, posX, posY);
                        }
                    }
                }
                return true;
        }
        return false;
    }

    // ------------------------------------------------------------ 甩出物理

    /** 松手后按当前速度甩出去，受重力下落、撞墙/落地反弹，停稳后保存位置 */
    private void startFling(float vx, float vy) {
        flinging = true;
        flingVx = vx;
        flingVy = vy;
        flingLast = 0;
        ui.removeCallbacks(flingTick);
        ui.postDelayed(flingTick, 16);
    }

    private final Runnable flingTick = new Runnable() {
        @Override public void run() {
            if (!running || !flinging) return;
            long now = System.currentTimeMillis();
            if (flingLast == 0) { flingLast = now; ui.postDelayed(this, 16); return; }
            float dt = Math.min((now - flingLast) / 1000f, 0.05f);
            flingLast = now;

            float dens = getResources().getDisplayMetrics().density;
            int maxX = Math.max(0, screenW() - winW);
            int maxY = Math.max(0, screenH() - winH);

            flingVy += FLING_GRAVITY * dens * dt;    // 重力
            float nx = posX + flingVx * dt;
            float ny = posY + flingVy * dt;

            if (nx < 0) { nx = 0; flingVx = -flingVx * 0.55f; }
            else if (nx > maxX) { nx = maxX; flingVx = -flingVx * 0.55f; }

            boolean onFloor = false;
            if (ny > maxY) {
                ny = maxY;
                onFloor = true;
                if (Math.abs(flingVy) > 130 * dens) flingVy = -flingVy * 0.45f;
                else flingVy = 0;
                flingVx *= 0.82f;                // 地面摩擦
            } else if (ny < 0) {
                ny = 0;
                flingVy = -flingVy * 0.45f;
            }

            moveTo(Math.round(nx), Math.round(ny));

            boolean rest = onFloor
                    && Math.abs(flingVx) < 30 * dens
                    && Math.abs(flingVy) < 30 * dens;
            if (rest) {
                flinging = false;
                Prefs.setPos(PetService.this, posX, posY);
                return;
            }
            ui.postDelayed(this, 16);
        }
    };

    // ---------------------------------------------------------------- walking

    private void tick() {
        long now = System.currentTimeMillis();
        if (lastTick == 0) { lastTick = now; return; }
        float dt = Math.min((now - lastTick) / 1000f, 0.05f);
        lastTick = now;
        if (state == STATE_IDLE || dragging || !pageReady) return;
        if (now - walkStartAt > WALK_MAX_MS) { endWalk(); return; }
        int dir = state == STATE_WALK_L ? -1 : 1;
        int nx = posX + Math.round(dir * walkSpeedPx() * dt);
        int clamped = clampX(nx);
        moveTo(clamped, posY);
        if (clamped != nx) endWalk(); // 到达屏幕边缘，停下回到待机
    }

    private void endWalk() {
        state = STATE_IDLE;
        stopWalkTick();
        Prefs.setPos(this, posX, posY);
        js("window._stopWalk&&window._stopWalk()");
    }

    private void js(String script) {
        if (webView == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 19) webView.evaluateJavascript(script, null);
            else webView.loadUrl("javascript:" + script);
        } catch (Throwable t) { }
    }

    // ------------------------------------------------------------- js bridge

    private class JsBridge {
        /** 页面截图回调：dataUrl 是 "data:image/png;base64,..." 透明背景 PNG */
        @JavascriptInterface public void onSnap(final String dataUrl) {
            ui.post(new Runnable() { @Override public void run() {
                try {
                    if (dataUrl == null || dataUrl.length() < 200) return;
                    int comma = dataUrl.indexOf(',');
                    if (comma < 0) return;
                    byte[] bytes = android.util.Base64.decode(
                            dataUrl.substring(comma + 1), android.util.Base64.DEFAULT);
                    String name = "AsterPets_" + new java.text.SimpleDateFormat(
                            "yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".png";
                    if (Build.VERSION.SDK_INT >= 29) {
                        android.content.ContentValues cv = new android.content.ContentValues();
                        cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name);
                        cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
                        cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AsterPets");
                        android.net.Uri uri = getContentResolver().insert(
                                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                        if (uri != null) {
                            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                            os.write(bytes); os.close();
                            ToastUtil.show(PetService.this, getString(R.string.toast_snap_saved, "Pictures/AsterPets/" + name));
                        }
                    } else {
                        java.io.File dir = new java.io.File(getExternalFilesDir(
                                android.os.Environment.DIRECTORY_PICTURES), "AsterPets");
                        dir.mkdirs();
                        java.io.File out = new java.io.File(dir, name);
                        java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
                        fo.write(bytes); fo.close();
                        ToastUtil.show(PetService.this, getString(R.string.toast_snap_saved, out.getAbsolutePath()));
                    }
                } catch (Throwable t) {
                    ToastUtil.show(PetService.this, getString(R.string.toast_snap_failed));
                }
            }});
        }

        @JavascriptInterface public void onReady() {
            ui.post(new Runnable() { @Override public void run() {
                pageReady = true;
                Log.i(TAG, "pet page ready, size=" + winW + "x" + winH);
            }});
        }
        @JavascriptInterface public void onState(final String s) {
            ui.post(new Runnable() { @Override public void run() {
                if ("ML".equals(s)) {
                    if (state == STATE_IDLE) {
                        state = STATE_WALK_L; walkStartAt = System.currentTimeMillis();
                        startWalkTick();
                    }
                } else if ("MR".equals(s)) {
                    if (state == STATE_IDLE) {
                        state = STATE_WALK_R; walkStartAt = System.currentTimeMillis();
                        startWalkTick();
                    }
                } else if ("I".equals(s) || "S".equals(s) || "L".equals(s) || "P".equals(s) || "A".equals(s)) {
                    if (state != STATE_IDLE) {
                        state = STATE_IDLE; stopWalkTick();
                        Prefs.setPos(PetService.this, posX, posY);
                    }
                }
            }});
        }
        /**
         * 页面回报真实可视尺寸。
         *
         * 之前这里会「发现页面比窗口小就把窗口缩小」，但那样会永久改写
         * winW/winH —— 下次 applySize() 基于被改小的值重算，窗口越用越小。
         * 而且腿被切的问题已由 padBottom（底部留白）+ 原生扣除导航栏解决，
         * 这个兜底不再需要，只保留日志用于排查。
         */
        /**
         * 页面请求调整窗口尺寸（「窗口随动作调整」开关打开时）。
         *
         * 传入动作的骨架单位宽高，按当前窗口高度反推合适宽度。
         * 加节流，避免每帧改窗口导致抖动。
         */
        private long lastResizeAt = 0;
        @JavascriptInterface public void onNeedSize(final float bw, final float bh) {
            if (!Prefs.getAutoResize(PetService.this)) return;
            long now = System.currentTimeMillis();
            if (now - lastResizeAt < 400) return;   // 节流
            lastResizeAt = now;
            ui.post(new Runnable() { @Override public void run() {
                try {
                    if (bw <= 0 || bh <= 0) return;
                    // 保持当前高度，按动作宽高比算新宽度
                    int targetW = Math.round(winH * (bw / bh));
                    targetW = Math.max(dp(72), Math.min(screenW(), targetW));
                    if (Math.abs(targetW - winW) < dp(12)) return;   // 变化太小不动
                    winW = targetW;
                    if (lp != null && webView != null) {
                        lp.width = winW;
                        try { wm.updateViewLayout(webView, lp); } catch (Throwable t) { }
                    }
                    if (hitLp != null && hitView != null) {
                        int hw = Math.max(dp(36), Math.round(winW * hitRatio));
                        int hh = Math.max(dp(36), Math.round(winH * hitRatio));
                        hitLp.width = hw; hitLp.height = hh;
                        try { wm.updateViewLayout(hitView, hitLp); } catch (Throwable t) { }
                    }
                    moveTo(posX, posY);
                    LogCat.log(PetService.this, "SIZE", "auto-resize -> " + winW + "x" + winH);
                } catch (Throwable t) { }
            }});
        }

        @JavascriptInterface public void onSize(final int w, final int h, final float dpr) {
            if (Math.abs(w - winW) > 2 || Math.abs(h - winH) > 2) {
                LogCat.log(PetService.this, "SIZE",
                        "mismatch: page " + w + "x" + h + " window " + winW + "x" + winH);
            }
        }

        @JavascriptInterface public void onFaceTrack(final String st) {
            LogCat.log(PetService.this, "FACE", st);
        }
        @JavascriptInterface public void onError(final String e) {
            LogCat.log(PetService.this, "ERR", e);
            ui.post(new Runnable() { @Override public void run() {
                ToastUtil.show(PetService.this, getString(R.string.err_render, e));
            }});
        }
    }

    // ------------------------------------------------------------- lifecycle

    private void stopEverything() {
        running = false; sRunning = false;
        pageReady = false;
        state = STATE_IDLE;      // 复位，避免重启后残留行走状态
        loadGen++;
        ui.removeCallbacks(walkTick);
        ui.removeCallbacks(sayTick);
        nextSayAt = 0;
        bubbleShown = false;
        removeWindow();
        try { stopForeground(true); } catch (Throwable t) { }
        stopSelf();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
                    ch.setShowBadge(false);
                    ch.setDescription(getString(R.string.notif_channel_desc));
                    nm.createNotificationChannel(ch);
                }
            } catch (Throwable t) { }
        }
    }

    private Notification buildNotification() {
        Intent stop = new Intent(this, PetService.class).setAction(ACTION_STOP);
        PendingIntent pi = PendingIntent.getService(this, 1, stop,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_menu_compass)
         .setContentTitle(getString(R.string.notif_title))
         .setContentText(getString(R.string.notif_text))
         .setOngoing(true);
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                b.addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.notif_stop), pi).build());
            } catch (Throwable t) { }
        }
        try {
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent po = PendingIntent.getActivity(this, 2, open,
                    Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT);
            b.setContentIntent(po);
        } catch (Throwable t) { }
        if (Build.VERSION.SDK_INT >= 16) return b.build();
        return b.getNotification();
    }
}
