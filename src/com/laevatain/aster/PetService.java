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
import java.util.List;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;

/**
 * 桌宠悬浮窗服务：每只桌宠一个透明 WebView 悬浮窗（Spine WebGL 渲染），
 * 支持同时养 2 只（{@link Unit} 的 slot 0 / slot 1）。
 */
public class PetService extends Service {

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
    private final Handler ui = new Handler(Looper.getMainLooper());

    private boolean running = false;

    /** 独立触控窗口 / 无障碍状态 / 触摸框比例：两只共用 */
    private boolean useHitLayer = false;
    /** 上次建窗口时无障碍服务是否已就绪，用来判断要不要重建窗口 */
    private boolean lastAccReady = false;
    private float hitRatio = 1.0f;
    private float hitOffsetY = 0f;

    private static final float FLING_GRAVITY = 2600f;   // dp/s²
    private static final float FLING_MIN_SPEED = 550f;  // dp/s，低于此速度不甩出
    private static final float WALK_SPEED_DP = 30f;     // dp / 秒
    private static final long WALK_MAX_MS = 12000;      // 单次行走最长时间

    /** 当前活着的桌宠：slot 0 = 主，slot 1 = 第二只 */
    private final List<Unit> units = new ArrayList<Unit>();
    private final java.util.Random rnd = new java.util.Random();

    // ------------------------------------------------------------ AI 碎念

    /** 下一次自动说话的时间戳（ms）；0 表示未定 */
    private long nextSayAt = 0;
    /** 正在显示气泡时不叠加新的话 */
    private volatile boolean bubbleShown = false;

    private final Runnable sayTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try { maybeSay(pickSayUnit(), false); } catch (Throwable t) { }
            ui.postDelayed(this, 5000L);
        }
    };

    /** 轮到哪只说话：只有一只就是它，两只随机挑一个 */
    private Unit pickSayUnit() {
        if (units.isEmpty()) return null;
        if (units.size() == 1) return units.get(0);
        return units.get(rnd.nextInt(units.size()));
    }

    /** 轻点触发（无论当前是哪种模式，轻点都会说） */
    private void onTapSay(Unit u) {
        try { maybeSay(u, true); } catch (Throwable t) { }
    }

    /**
     * 尝试说一句话。
     *
     * @param byTap 是否由轻点触发
     */
    private void maybeSay(Unit u, boolean byTap) {
        if (u == null || u.webView == null) return;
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
            showBubble(u, line);
            LogCat.log(this, "AI", (byTap ? "tap" : "auto") + (fromAi ? "" : " fallback") + ": " + line);
        }

        scheduleNextSay();

        // 缓存快空了就后台补一批
        if (fromAi || AiConfig.isReady(this)) {
            AiClient.refillAsync(this, currentCharacterName(u));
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
            sec = lo + (int) (Math.random() * (hi - lo + 1));
        } else {
            nextSayAt = 0;   // 仅轻点模式不排期
            return;
        }
        nextSayAt = System.currentTimeMillis() + sec * 1000L;
    }

    /** 让某只宠物显示气泡 */
    private void showBubble(final Unit u, final String text) {
        final int showSec = AiConfig.getShowSec(this);
        bubbleShown = true;
        // 开了朗读就念出来（在 UI 线程发 TTS 请求没副作用）
        if (Prefs.getAiTts(this)) {
            try { Tts.speak(this, text); } catch (Throwable t) { }
        }
        ui.post(new Runnable() { @Override public void run() {
            try {
                // JSONObject.quote 会把引号/换行转义，避免拼出的 JS 语法错误
                u.js("window._say&&window._say(" + JSONObject.quote(text) + "," + showSec + ")");
            } catch (Throwable e) { }
            ui.postDelayed(new Runnable() { @Override public void run() {
                bubbleShown = false;
            }}, showSec * 1000L + 400L);
        }});
    }

    /** 某只宠物的角色名（给 AI 当语气参考） */
    private String currentCharacterName(Unit u) {
        try {
            Model m = ModelStore.find(this, u == null ? Prefs.getModel(this) : u.model);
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
     * 按「定时隐藏」设置显示/隐藏桌宠（所有宠物）。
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
            for (Unit u : units) {
                if (u.webView == null) continue;
                int want = shouldShow ? View.VISIBLE : View.GONE;
                if (u.webView.getVisibility() != want) {
                    u.webView.setVisibility(want);
                    LogCat.log(this, "PET", shouldShow ? "sleep timer: show" : "sleep timer: hide");
                }
            }
        } catch (Throwable t) { }
    }

    /**
     * 按「时间段场景模式」自动切换模型（只作用于主宠物 slot 0）。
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
        if (!units.isEmpty()) units.get(0).loadPage();
    }

    private BroadcastReceiver screenReceiver;

    private void registerScreenReceiver() {
        try {
            screenReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent it) {
                    String a = it == null ? null : it.getAction();
                    if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                        LogCat.log(PetService.this, "PET", "screen off, pause render");
                        ui.post(new Runnable() { @Override public void run() {
                            for (Unit u : units) {
                                try {
                                    if (u.webView != null) {
                                        /**
                                         * 只暂停这个 WebView 的 JS 与渲染。
                                         * 不用 pauseTimers()：它是全局开关，
                                         * 会连带暂停预览生成用的 WebView。
                                         */
                                        u.webView.onPause();
                                    }
                                } catch (Throwable t) { }
                            }
                        }});
                    } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                        LogCat.log(PetService.this, "PET", "screen on, resume render");
                        ui.post(new Runnable() { @Override public void run() {
                            for (Unit u : units) {
                                try { if (u.webView != null) u.webView.onResume(); } catch (Throwable t) { }
                            }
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
        AiClient.refillAsync(this, currentCharacterName(units.isEmpty() ? null : units.get(0)));
        ui.postDelayed(sayTick, 5000L);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_SNAP.equals(action)) {
            // 截图只截主宠物
            if (running && !units.isEmpty()) units.get(0).js("window.__snap&&window.__snap()");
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
            if (running && !units.isEmpty()) {
                // 独立触控窗口 / 无障碍覆盖层开关变了：窗口类型和触摸标志要重建
                boolean needRebuild = (Prefs.getHitLayer(this) != useHitLayer)
                        || (AsterAccessibilityService.isReady() != lastAccReady);
                // 第二只是否启用 / 数量变化 → 也要重建
                boolean petsChanged = !unitsMatchPrefs();
                if (needRebuild || petsChanged) {
                    rebuildUnits();
                    return START_STICKY;
                }
                for (Unit u : units) u.reload();
                return START_STICKY;
            }
            startPet();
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
            running = true;
            createUnits();
            sRunning = true;
            startSleepCheck();
            startSayTick();
        } catch (Throwable t) {
            Log.e(TAG, "startPet failed", t);
            running = false;
            ToastUtil.show(this, getString(R.string.err_start_pet, String.valueOf(t.getMessage())));
            stopSelf();
        }
    }

    /** 这条额外宠物配置是否有效（模型存在） */
    private boolean validExtra(Prefs.ExtraPet p) {
        return p != null && p.model != null && p.model.length() > 0
                && ModelStore.exists(this, p.model);
    }

    /** 当前的 units 和 Prefs 里配的宠物（主 + 额外）是否一致 */
    private boolean unitsMatchPrefs() {
        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(this);
        if (units.isEmpty()) return false;
        String main = Prefs.getModel(this);
        if (!main.equals(units.get(0).model)) return false;
        int k = 1;
        for (int i = 0; i < ex.size(); i++) {
            Prefs.ExtraPet p = ex.get(i);
            if (!validExtra(p)) continue;
            if (k >= units.size()) return false;
            Unit u = units.get(k);
            if (u.slot != i + 1) return false;
            if (!u.model.equals(p.model)) return false;
            if (Math.abs(u.scaleMul - p.scale) > 0.001f) return false;
            k++;
        }
        return k == units.size();
    }

    /** 启动时：主宠物 + 设置里配的额外宠物 */
    private void createUnits() {
        for (Unit u : units) u.removeWindow();
        units.clear();
        units.add(new Unit(0, Prefs.getModel(this), 1f));
        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(this);
        for (int i = 0; i < ex.size(); i++) {
            Prefs.ExtraPet p = ex.get(i);
            if (!validExtra(p)) continue;
            units.add(new Unit(i + 1, p.model, p.scale));
        }
        for (Unit u : units) { u.build(); u.loadPage(); }
    }

    /** 设置变更后重建窗口（尽量保留各只原来的位置） */
    private void rebuildUnits() {
        int[] xs = new int[units.size()], ys = new int[units.size()];
        int[] slots = new int[units.size()];
        for (int i = 0; i < units.size(); i++) {
            Unit u = units.get(i);
            xs[i] = u.posX; ys[i] = u.posY; slots[i] = u.slot;
        }
        for (Unit u : units) { u.stopWalkTick(); ui.removeCallbacks(u.flingTick); u.removeWindow(); }
        units.clear();
        units.add(new Unit(0, Prefs.getModel(this), 1f));
        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(this);
        for (int i = 0; i < ex.size(); i++) {
            Prefs.ExtraPet p = ex.get(i);
            if (!validExtra(p)) continue;
            units.add(new Unit(i + 1, p.model, p.scale));
        }
        for (Unit u : units) {
            u.build();
            // 按 slot 把老位置找回来
            int old = -1;
            for (int i = 0; i < slots.length; i++) if (slots[i] == u.slot) { old = i; break; }
            if (old >= 0) {
                u.posX = u.clampX(xs[old]); u.posY = u.clampY(ys[old]);
                u.moveTo(u.posX, u.posY);
            }
            u.loadPage();
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int walkSpeedPx() { return Math.max(8, dp(WALK_SPEED_DP)); }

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
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowMetrics wme = wm.getMaximumWindowMetrics();
                int n = wme.getWindowInsets().getInsetsIgnoringVisibility(
                        android.view.WindowInsets.Type.navigationBars()).bottom;
                if (n > 0) return n;
            }
        } catch (Throwable t) { }
        try {
            int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (id > 0) {
                int px = getResources().getDimensionPixelSize(id);
                if (px > 0) return px;
            }
        } catch (Throwable t) { }
        return dp(24);
    }

    private int overlayType() {
        // Android 12+ 会把「不可触摸的悬浮窗」压到 80% 不透明度。
        // 无障碍覆盖层不受这条限制，用它就恢复正常。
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

    // ------------------------------------------------------------- lifecycle

    private void stopEverything() {
        running = false; sRunning = false;
        for (Unit u : units) {
            u.state = STATE_IDLE;
            u.loadGen++;
            ui.removeCallbacks(u.walkTick);
            ui.removeCallbacks(u.flingTick);
            u.removeWindow();
        }
        units.clear();
        ui.removeCallbacks(sayTick);
        nextSayAt = 0;
        bubbleShown = false;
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

    // ================================================================ Unit（一只宠物）

    /**
     * 一只桌宠 = 一套窗口（WebView + 可选触摸层）+ 自己的状态机。
     *
     * <p>slot 0 是主宠物（model / pos_x），slot 1 是第二只（model2 / pos2_x）。
     * 模型、位置、大小倍率是各自的；其它显示设置两只共用。
     */
    private final class Unit {

        final int slot;
        /** 这只宠物用的模型 id */
        final String model;
        /** 大小倍率（乘在整体大小上；主宠物固定 1，额外宠物各自可调） */
        final float scaleMul;

        WebView webView;
        WindowManager.LayoutParams lp;
        View hitView;
        WindowManager.LayoutParams hitLp;

        boolean pageReady = false;
        int winW = 200, winH = 240;
        float scale = 1f;

        int state = STATE_IDLE;
        boolean dragging = false;
        int posX = 0, posY = 0;
        float touchX, touchY, winX, winY;
        boolean moved = false;
        long downTime;

        float touchVx = 0, touchVy = 0;
        long lastMoveT = 0;
        float lastRawX = 0, lastRawY = 0;
        boolean flinging = false;
        float flingVx = 0, flingVy = 0;
        long flingLast = 0;

        long walkStartAt = 0;
        long lastTick = 0;

        volatile java.io.File currentRoot;
        volatile int loadGen = 0;

        Unit(int slot, String model, float scaleMul) {
            this.slot = slot; this.model = model; this.scaleMul = scaleMul;
        }

        int savedPosX() {
            if (slot == 0) return Prefs.getPosX(PetService.this);
            java.util.List<Prefs.ExtraPet> l = Prefs.getExtraPets(PetService.this);
            int i = slot - 1;
            return (i >= 0 && i < l.size()) ? l.get(i).x : Integer.MIN_VALUE;
        }
        int savedPosY() {
            if (slot == 0) return Prefs.getPosY(PetService.this);
            java.util.List<Prefs.ExtraPet> l = Prefs.getExtraPets(PetService.this);
            int i = slot - 1;
            return (i >= 0 && i < l.size()) ? l.get(i).y : Integer.MIN_VALUE;
        }
        void savePos() {
            if (slot == 0) Prefs.setPos(PetService.this, posX, posY);
            else Prefs.setExtraPos(PetService.this, slot - 1, posX, posY);
        }

        /** 设置变更后重新适配 + 重载页面（保持原位置） */
        void reload() {
            int oldW = winW, oldH = winH;
            applySize();
            if (lp != null && webView != null && (oldW != winW || oldH != winH)) {
                lp.width = winW; lp.height = winH;
                try { wm.updateViewLayout(webView, lp); } catch (Throwable t) { }
                moveTo(posX, posY);
            }
            loadPage();
        }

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

private void build() {
        removeWindow();
        Context themed = PetService.this;
        try {
            themed = new android.view.ContextThemeWrapper(PetService.this, android.R.style.Theme_DeviceDefault_NoActionBar);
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
        }, new Runnable() {
            @Override public void run() {
                // 服务目录里找不到页面（被清掉/被误删）→ 重建
                recoverPage();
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
        int sx = savedPosX(), sy = savedPosY();
        if (sx == Integer.MIN_VALUE || sy == Integer.MIN_VALUE) {
            if (slot == 0) {
                posX = (screenW - winW) / 2;
                // 贴底，留 8dp 安全边距避免紧贴导航栏
                posY = Math.max(0, screenH - winH - dp(8));
            } else {
                // 第二只默认放左下角，别和主宠物叠在一起
                posX = dp(8);
                posY = Math.max(0, screenH - winH - dp(8));
            }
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

private void addHitWindow() {
        try {
            int hw = Math.max(dp(36), Math.round(winW * hitRatio));
            int hh = Math.max(dp(36), Math.round(winH * hitRatio));
            int offX = (winW - hw) / 2;
            int offY = (winH - hh) / 2 + Math.round(winH * hitOffsetY);

            View v = new View(PetService.this);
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

private void removeWindow() {
        removeHitWindow();
        if (webView != null) {
            try { wm.removeView(webView); } catch (Throwable t) { }
            try { webView.destroy(); } catch (Throwable t) { }
            webView = null;
        }
        // 这只宠物不再使用当前页面目录，取消保护（让 cleanupOldRuns 能回收旧目录）
        if (currentRoot != null) { PetHtml.unpin(currentRoot); currentRoot = null; }
    }

private void applySize() {
        scale = Prefs.getScale(PetService.this) * scaleMul;
        int wDp = Prefs.getWinW(PetService.this);
        int hDp = Prefs.getWinH(PetService.this);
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
        useHitLayer = Prefs.getHitLayer(PetService.this);
        hitRatio = Prefs.getHitRatio(PetService.this);
        hitOffsetY = Prefs.getHitOffsetY(PetService.this);
        lastAccReady = AsterAccessibilityService.isReady();
    }

private int clampX(int x) {
        int sw = screenW();
        return Math.max(0, Math.min(Math.max(0, sw - winW), x));
    }

private int clampY(int y) {
        int sh = screenH();
        return Math.max(0, Math.min(Math.max(0, sh - winH), y));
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

private java.io.File pageRoot() {
        if (currentRoot == null) currentRoot = new java.io.File(getCacheDir(), "petrun");
        return currentRoot;
    }

private void loadPage() {
        if (webView == null) return;
        pageReady = false;
        state = STATE_IDLE;
        final int gen = ++loadGen;
        final Model m = ModelStore.find(PetService.this, model);
        /*
         * 没有可用模型（内置已清空 + 用户还没导入）。
         *
         * 这里不能继续往下走 —— PetHtml.buildToFile(ctx, null, ...) 会 NPE。
         * 提示用户去导入，然后停掉服务。
         */
        if (m == null) {
            ToastUtil.show(PetService.this, getString(R.string.err_no_model));
            if (slot == 0) stopEverything();
            return;
        }
        new Thread(new Runnable() { @Override public void run() {
            final java.io.File page = PetHtml.buildToFile(PetService.this, m, false);
            final java.io.File dir = page == null ? null : page.getParentFile();
            ui.post(new Runnable() { @Override public void run() {
                if (webView == null) { if (dir != null) PetHtml.unpin(dir); return; }
                if (gen != loadGen) { if (dir != null) PetHtml.unpin(dir); return; }   // 期间又切了模型，丢弃这次结果
                if (page == null) { ToastUtil.show(PetService.this, getString(R.string.err_model_read)); return; }
                /*
                 * 防御：极短时间内目录被清掉（系统清缓存 / 极端并发）→ 重新构建。
                 * 绝不能让 WebView 去请求一个不存在的 pet.html（会拿到 assets 里的模板）。
                 */
                if (!new java.io.File(dir, "pet.html").isFile()) {
                    PetHtml.unpin(dir);
                    LogCat.log(PetService.this, "PET", "page vanished after build, retry slot=" + slot);
                    loadPage();
                    return;
                }
                // 页面目录 = 本次构建目录；资源通过 PetWebClient 以 https 同源提供
                java.io.File oldRoot = currentRoot;
                currentRoot = dir;
                // 旧目录没人用了，取消保护；新目录在 buildToFile 里已经 pin 过
                if (oldRoot != null && !oldRoot.equals(dir)) PetHtml.unpin(oldRoot);
                LogCat.log(PetService.this, "PET", "load " + m.id + " kind=" + m.kind + " dir=" + currentRoot.getName());
                webView.loadUrl(PetWebClient.HOST + "pet.html");
            }});
        }}).start();
    }

    private long lastRecoverAt = 0;

    /**
     * 页面目录被清掉（系统清缓存、被误删）时，WebView 再请求 pet.html 会扑空。
     * 由 PetWebClient 回调到这里：带节流地重建页面，而不是加载模板/白屏。
     */
    void recoverPage() {
        if (webView == null) return;
        long now = System.currentTimeMillis();
        if (now - lastRecoverAt < 2000) return;
        lastRecoverAt = now;
        LogCat.log(PetService.this, "PET", "page missing, rebuild slot=" + slot + " model=" + model);
        loadPage();
    }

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
                        PetService.this.onTapSay(Unit.this);          // 轻点说一句话
                    } else if (!wasDrag) {
                        // 长按（≥600ms 没拖动）：特殊动作
                        try { webView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); } catch (Throwable t) { }
                        js("window._onTap&&window._onTap('special')");
                        PetService.this.onTapSay(Unit.this);
                    } else if (wasDrag) {
                        float dens = getResources().getDisplayMetrics().density;
                        float speed = (float) Math.hypot(touchVx, touchVy) / dens;
                        if (Prefs.getPhysOn(PetService.this) && speed > FLING_MIN_SPEED) {
                            startFling(touchVx, touchVy);
                        } else {
                            savePos();
                        }
                    }
                }
                return true;
        }
        return false;
    }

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
            boolean collide = Prefs.getPhysCollide(PetService.this);

            flingVy += FLING_GRAVITY * dens * dt;    // 重力
            float nx = posX + flingVx * dt;
            float ny = posY + flingVy * dt;

            if (nx < 0) { nx = 0; flingVx = collide ? -flingVx * 0.55f : 0; }
            else if (nx > maxX) { nx = maxX; flingVx = collide ? -flingVx * 0.55f : 0; }

            boolean onFloor = false;
            if (ny > maxY) {
                ny = maxY;
                onFloor = true;
                if (collide) {
                    if (Math.abs(flingVy) > 130 * dens) flingVy = -flingVy * 0.45f;
                    else flingVy = 0;
                    flingVx *= 0.82f;                // 地面摩擦
                } else {
                    flingVy = 0;
                    flingVx = 0;                     // 无碰撞：落地就停
                }
            } else if (ny < 0) {
                ny = 0;
                flingVy = collide ? -flingVy * 0.45f : 0;
            }

            // 和其它宠物的碰撞箱（= 窗口矩形）—— 物理碰撞开关打开才生效
            if (collide) {
                for (Unit o : units) {
                    if (o == Unit.this) continue;
                    if (nx < o.posX + o.winW && nx + winW > o.posX
                            && ny < o.posY + o.winH && ny + winH > o.posY) {
                        float dcx = (nx + winW / 2f) - (o.posX + o.winW / 2f);
                        float dcy = (ny + winH / 2f) - (o.posY + o.winH / 2f);
                        if (Math.abs(dcx) * winH > Math.abs(dcy) * winW) flingVx = -flingVx * 0.6f;
                        else flingVy = -flingVy * 0.5f;
                        nx = posX; ny = posY;    // 退回到碰撞前的位置，下一帧再弹开
                        break;
                    }
                }
            }

            moveTo(Math.round(nx), Math.round(ny));

            boolean rest = onFloor
                    && Math.abs(flingVx) < 30 * dens
                    && Math.abs(flingVy) < 30 * dens;
            if (rest) {
                flinging = false;
                savePos();
                return;
            }
            ui.postDelayed(this, 16);
        }
    };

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
        savePos();
        js("window._stopWalk&&window._stopWalk()");
    }

private void js(String script) {
        if (webView == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 19) webView.evaluateJavascript(script, null);
            else webView.loadUrl("javascript:" + script);
        } catch (Throwable t) { }
    }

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
                        savePos();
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
    }
}
