package com.laevatain.aster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Animation;
import android.view.animation.TranslateAnimation;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 主界面：模型列表 + 右侧抽屉（设置 / 下载导入）。 */
public class MainActivity extends Activity {

    private static final int REQ_OVERLAY = 100;
    private static final int REQ_PICK_FILE = 101;
    private static final int REQ_SETTINGS = 102;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private LinearLayout modelList;
    private LinearLayout drawer, drawerContent;
    private View scrim, importSheet;
    private TextView btnMenu, btnToggle, btnCloseDrawer;
    private TextView importStatus, btnStartImport, btnCancelImport, btnPickFile;
    private EditText urlInput;
    private ProgressBar importProgress;

    /** 用户点了「稍后」的版本，本次运行期间不再自动提示 */
    private String skippedVersion = null;

    private boolean importRunning = false;
    private volatile boolean importCancel = false;

    /** 模型列表搜索关键词，null 表示未搜索 */
    private String searchQuery = null;

    /** 本页创建时生效的语言，用来判断设置页回来后要不要 recreate */
    private String appliedLang = "";

    @Override protected void onDestroy() {
        // 兜底：Activity 被系统回收时不一定走 Dialog.onDismiss，
        // 这里再清一次，防止 LogCat 持有已销毁的 Activity。
        LogCat.setListener(null);
        super.onDestroy();
    }

    /**
     * 语言包装必须在这里做。
     *
     * <p>attachBaseContext 是 Activity 拿到 Context 的第一个时机，
     * 早于 onCreate 里的 setContentView 和任何 getString()，
     * 所以在这里换 Locale 才能让整页文案都跟着变。
     */
    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(Lang.wrap(newBase));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashHandler.install(this);
        enableWebViewDebugIfDebuggable();
        setContentView(R.layout.activity_main);
        appliedLang = Prefs.getLang(this) == null ? "" : Prefs.getLang(this);
        // 显示版本号，方便确认装的是哪一版（Alpha 阶段频繁迭代）
        try {
            TextView tvv = findViewById(R.id.tvVersion);
            if (tvv != null) tvv.setText(getString(R.string.app_subtitle_ver,
                    Updater.currentVersion(this)));
        } catch (Throwable t) { }

        modelList = findViewById(R.id.modelList);
        drawer = findViewById(R.id.drawer);
        drawerContent = findViewById(R.id.drawerContent);
        scrim = findViewById(R.id.scrim);
        importSheet = findViewById(R.id.importSheet);
        btnMenu = findViewById(R.id.btnMenu);
        btnToggle = findViewById(R.id.btnToggle);
        btnCloseDrawer = findViewById(R.id.btnCloseDrawer);
        importStatus = findViewById(R.id.importStatus);
        btnStartImport = findViewById(R.id.btnStartImport);
        btnCancelImport = findViewById(R.id.btnCancelImport);
        btnPickFile = findViewById(R.id.btnPickFile);
        urlInput = findViewById(R.id.urlInput);
        importProgress = findViewById(R.id.importProgress);

        btnMenu.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDrawer(); }
        });
        // 齿轮：独立设置页（侧边栏保留原样，两者并存）
        findViewById(R.id.btnSettings).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivityForResult(new Intent(MainActivity.this, SettingsActivity.class), REQ_SETTINGS);
                } catch (Throwable t) { }
            }
        });

        // 启动后延迟检查更新，避免和首屏渲染抢资源
        ui.postDelayed(new Runnable() { @Override public void run() { autoCheckUpdate(); } }, 1200);
        // 上次崩溃过就先提示，优先级高于更新检查
        ui.postDelayed(new Runnable() { @Override public void run() { maybeShowCrash(); } }, 400);
        btnCloseDrawer.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); }
        });
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); closeImport(); }
        });
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onTogglePet(); }
        });
        btnStartImport.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startImport(); }
        });
        btnCancelImport.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (importRunning) { importCancel = true; setImportStatus(getString(R.string.import_cancelling)); }
                else closeImport();
            }
        });
        btnPickFile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        });
        findViewById(R.id.btnArkBrowse).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openArkBrowser(); }
        });

        buildDrawer();
        buildModelList();
        ensureBuiltinPreviews();
        showSplashIfNeeded();
    }

    @Override protected void onResume() {
        super.onResume();
        updateToggleButton();
        boolean now = AsterAccessibilityService.isReady();
        if (now != accWasReadyMain) {
            accWasReadyMain = now;
            buildDrawer();
            if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
        }
    }

    private boolean accWasReadyMain = false;

    // ------------------------------------------------------------- 启动动画

    /** 启动动画每次进程只播一次（语言切换 / recreate 不会再播） */
    private static boolean sSplashShown = false;

    /**
     * 启动动画：图标弹性放大 + 光晕扩散 + 名称/副标题渐显，整页淡出进入主界面。
     * 用代码而不是布局做，因为只在首帧盖一层、之后整个移除，几乎不占资源。
     */
    private void showSplashIfNeeded() {
        if (sSplashShown) return;
        sSplashShown = true;
        try {
            final android.widget.FrameLayout root = findViewById(R.id.root);
            if (root == null) return;

            final android.widget.FrameLayout overlay = new android.widget.FrameLayout(this);
            overlay.setBackgroundColor(Theme.bg(this));
            root.addView(overlay, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            android.widget.LinearLayout box = new android.widget.LinearLayout(this);
            box.setOrientation(android.widget.LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            overlay.addView(box, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

            // 图标 + 背后的光晕
            android.widget.FrameLayout iconWrap = new android.widget.FrameLayout(this);
            box.addView(iconWrap, new android.widget.LinearLayout.LayoutParams(dp(124), dp(124)));

            final View ring = new View(this);
            GradientDrawable rg = new GradientDrawable();
            rg.setShape(GradientDrawable.OVAL);
            rg.setColor(Theme.accentSoft(this));
            ring.setBackground(rg);
            android.widget.FrameLayout.LayoutParams rlp = new android.widget.FrameLayout.LayoutParams(
                    dp(92), dp(92), Gravity.CENTER);
            iconWrap.addView(ring, rlp);

            final android.widget.ImageView icon = new android.widget.ImageView(this);
            icon.setImageResource(R.mipmap.ic_launcher);
            android.widget.FrameLayout.LayoutParams ilp = new android.widget.FrameLayout.LayoutParams(
                    dp(88), dp(88), Gravity.CENTER);
            iconWrap.addView(icon, ilp);

            final TextView name = new TextView(this);
            name.setText(R.string.app_name);
            name.setTextColor(Theme.ink(this));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            android.widget.LinearLayout.LayoutParams nlp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(16);
            box.addView(name, nlp);

            final TextView sub = new TextView(this);
            sub.setText(R.string.app_subtitle);
            sub.setTextColor(Theme.muted(this));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            android.widget.LinearLayout.LayoutParams slp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(4);
            box.addView(sub, slp);

            // 初始状态
            icon.setAlpha(0f); icon.setScaleX(0.7f); icon.setScaleY(0.7f);
            ring.setAlpha(0f); ring.setScaleX(0.6f); ring.setScaleY(0.6f);
            name.setAlpha(0f); name.setTranslationY(dp(12));
            sub.setAlpha(0f);

            // 图标弹性放大
            icon.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(440)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.3f)).start();
            // 光晕扩散淡出
            ring.animate().alpha(0.95f).scaleX(1f).scaleY(1f).setDuration(260)
                    .setStartDelay(120).withEndAction(new Runnable() {
                @Override public void run() {
                    ring.animate().alpha(0f).scaleX(1.8f).scaleY(1.8f)
                            .setDuration(520).start();
                }
            }).start();
            // 名称与副标题渐显
            name.animate().alpha(1f).translationY(0).setStartDelay(180).setDuration(300).start();
            sub.animate().alpha(1f).setStartDelay(280).setDuration(300).start();

            // 播完淡出，移除整个 overlay
            overlay.postDelayed(new Runnable() {
                @Override public void run() {
                    overlay.animate().alpha(0f).setDuration(240)
                            .withEndAction(new Runnable() {
                        @Override public void run() {
                            try { root.removeView(overlay); } catch (Throwable t) { }
                        }
                    }).start();
                }
            }, 1150L);
        } catch (Throwable t) { }
    }

    // ------------------------------------------------------------- 基础工具

    /**
     * 只在 debuggable 构建里打开 WebView 远程调试。
     *
     * <p>为什么需要显式开：{@code WebView} 的 DevTools 连接默认是关的，
     * 而且**不受** manifest 里 {@code android:debuggable} 标志影响 ——
     * 必须调用 {@link android.webkit.WebView#setWebContentsDebuggingEnabled(boolean)}。
     *
     * <p>为什么用运行时标志判断：正式版不能开这个开关（等于把页面调试入口
     * 暴露给任何插着 USB 的人）。所以只在 {@code FLAG_DEBUGGABLE} 为真时开，
     * 这个标志由 manifest 的 {@code android:debuggable} 决定 ——
     * 也就是说只有 debug 版 APK 才会走进来。
     *
     * <p>调试方法：手机连电脑 → 打开 USB 调试 → 桌面 Chrome 访问
     * {@code chrome://inspect} → 选中本应用 → inspect，就能看到
     * JS 报错、canvas 状态、网络请求。
     */
    private void enableWebViewDebugIfDebuggable() {
        try {
            boolean debuggable = (getApplicationInfo().flags
                    & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
            if (debuggable) {
                android.webkit.WebView.setWebContentsDebuggingEnabled(true);
            }
        } catch (Throwable t) {
            // 调试开关开不了不影响正常使用
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable roundRect(int color, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    // ------------------------------------------------------------- 模型列表

    private void buildModelList() {
        modelList.removeAllViews();
        String cur = Prefs.getModel(this);

        // 搜索框只在模型较多时才有意义，少的时候隐藏省空间
        List<Model> importedAll = ModelStore.imported(this);
        if (importedAll.size() + ModelStore.BUILTIN.size() > 8) modelList.addView(searchBar());

        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(java.util.Locale.ROOT);
        boolean filtering = q.length() > 0;

        // 内置
        List<Model> builtin = new ArrayList<Model>();
        for (Model m : ModelStore.all(this)) {
            if (m.isAsset() && matches(m, q)) builtin.add(m);
        }
        // 已导入
        List<Model> imported = new ArrayList<Model>();
        for (Model m : importedAll) {
            if (matches(m, q)) imported.add(m);
        }
        if (Prefs.getSortRecent(this) && !filtering) {
            sortByRecent(builtin);
            sortByRecent(imported);
        }

        // 内置模型分区（v1.0.2 起内置 12 个明日方舟 Spine 模型）
        if (builtin.size() > 0 || !filtering) {
            modelList.addView(sectionLabel(getString(R.string.section_builtin)));
            if (builtin.isEmpty()) {
                modelList.addView(emptyHint(getString(R.string.log_no_category)));
            }
            for (Model m : builtin) modelList.addView(modelCard(m, m.id.equals(cur)));
        }
        if (imported.size() > 0 || !filtering) {
            modelList.addView(importedHeader(importedAll.size()));
            if (importedAll.isEmpty()) {
                if (ModelStore.BUILTIN.isEmpty()) {
                    // 一个模型都没有（含内置）：给明确的引导，而不是一行灰字
                    modelList.addView(emptyStateGuide());
                } else {
                    // 有内置模型，只是还没导入过：一行轻提示即可
                    TextView hint = text(getString(R.string.hint_import_empty), 12, Theme.muted(this), false);
                    hint.setPadding(dp(6), dp(4), dp(6), dp(14));
                    modelList.addView(hint);
                }
            } else {
                for (Model m : imported) modelList.addView(modelCard(m, m.id.equals(cur)));
            }
        }
        if (filtering && builtin.isEmpty() && imported.isEmpty()) {
            modelList.addView(emptyHint(getString(R.string.log_no_category)));
        }
    }

    /** 「已导入 (N)」标题行，右侧带排序切换与批量管理入口 */
    private View importedHeader(int count) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(8), dp(6), dp(8));

        TextView title = text(getString(R.string.section_imported, count), 12, Theme.muted(this), true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(title);

        if (count > 0) {
            TextView sort = text(getString(Prefs.getSortRecent(this)
                            ? R.string.sort_recent_on : R.string.sort_recent_off),
                    11, Theme.accent(this), false);
            sort.setPadding(dp(8), dp(2), dp(8), dp(2));
            sort.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.setSortRecent(MainActivity.this, !Prefs.getSortRecent(MainActivity.this));
                    buildModelList();
                }
            });
            row.addView(sort);

            TextView manage = text(getString(R.string.action_manage), 11, Theme.accent(this), false);
            manage.setPadding(dp(8), dp(2), dp(4), dp(2));
            manage.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showBatchManage(); }
            });
            row.addView(manage);
        }
        return row;
    }

    /** 批量管理已导入模型：多选删除 */
    private void showBatchManage() {
        final List<Model> list = ModelStore.imported(this);
        if (list.isEmpty()) return;

        final String[] names = new String[list.size()];
        final boolean[] checked = new boolean[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Model m = list.get(i);
            names[i] = m.displayName(this) + " · " + m.displaySkin(this);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_batch_title)
                .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean isChecked) {
                        checked[which] = isChecked;
                    }
                })
                .setPositiveButton(R.string.dialog_batch_delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        int n = 0;
                        String curId = Prefs.getModel(MainActivity.this);
                        boolean curRemoved = false;
                        for (int i = 0; i < list.size(); i++) {
                            if (!checked[i]) continue;
                            Model m = list.get(i);
                            if (m.id.equals(curId)) curRemoved = true;
                            ModelStore.remove(MainActivity.this, m.id);
                            n++;
                        }
                        if (n == 0) return;
                        if (curRemoved) {
                            pickFallbackModel();
                        }
                        previewCache().evictAll();
                        buildModelList();
                        Toast.makeText(MainActivity.this,
                                getString(R.string.toast_batch_deleted, n), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /** 名字或皮肤命中关键词 */
    private boolean matches(Model m, String q) {
        if (q.length() == 0) return true;
        String hay = (m.displayName(this) + " " + m.displaySkin(this) + " " + m.id)
                .toLowerCase(java.util.Locale.ROOT);
        return hay.contains(q);
    }

    /** 最近用过的排前面，没用过的保持原顺序 */
    private void sortByRecent(List<Model> list) {
        final List<String> recent = new ArrayList<String>();
        String raw = Prefs.getRecent(this);
        if (raw != null && raw.length() > 0) {
            for (String s : raw.split(",")) {
                String t = s.trim();
                if (t.length() > 0) recent.add(t);
            }
        }
        if (recent.isEmpty()) return;
        java.util.Collections.sort(list, new java.util.Comparator<Model>() {
            @Override public int compare(Model a, Model b) {
                int ia = recent.indexOf(a.id), ib = recent.indexOf(b.id);
                if (ia < 0) ia = Integer.MAX_VALUE;
                if (ib < 0) ib = Integer.MAX_VALUE;
                return ia - ib;
            }
        });
    }

    /** 记一笔「最近使用」 */
    private void touchRecent(String id) {
        String raw = Prefs.getRecent(this);
        List<String> list = new ArrayList<String>();
        if (raw != null && raw.length() > 0) {
            for (String s : raw.split(",")) {
                String t = s.trim();
                if (t.length() > 0 && !t.equals(id)) list.add(t);
            }
        }
        list.add(0, id);
        while (list.size() > 8) list.remove(list.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(list.get(i));
        }
        Prefs.setRecent(this, sb.toString());
    }

    private View searchBar() {
        EditText et = new EditText(this);
        et.setHint(R.string.hint_search);
        et.setText(searchQuery == null ? "" : searchQuery);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setTextColor(Theme.ink(this));
        et.setHintTextColor(Theme.faint(this));
        et.setPadding(dp(14), dp(9), dp(14), dp(9));
        et.setBackground(roundRect(Theme.field(this), 12, Theme.line(this)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        et.setLayoutParams(lp);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s.toString();
                // 重建列表，但要保住输入框焦点和光标
                ui.removeCallbacks(rebuildList);
                ui.postDelayed(rebuildList, 120);
            }
        });
        return et;
    }

    private final Runnable rebuildList = new Runnable() {
        @Override public void run() {
            View focused = getCurrentFocus();
            buildModelList();
            if (focused != null) focused.requestFocus();
        }
    };

    /**
     * 「一个模型都没有」时的引导卡片。
     *
     * <p>内置模型因为版权原因已全部移除，所以新装用户看到的第一个界面就是这里。
     * 必须说清楚「怎么导入」和「去哪找模型」，否则用户会以为 App 坏了。
     */
    private View emptyStateGuide() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(20), dp(16), dp(20));
        box.setBackground(roundRect(Theme.field(this), 16, Theme.line(this)));

        TextView title = text(getString(R.string.guide_no_model_title), 15,
                Theme.ink(this), true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView body = text(getString(R.string.guide_no_model_body), 12,
                Theme.muted(this), false);
        body.setGravity(Gravity.CENTER);
        body.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        box.addView(body, blp);

        TextView btn = text(getString(R.string.guide_no_model_btn), 14,
                0xFFFFFFFF, true);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(20), dp(10), dp(20), dp(10));
        btn.setBackground(roundRect(Theme.accent(this), 20, 0));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.topMargin = dp(14);
        btn.setLayoutParams(glp);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDrawer(); }
        });
        box.addView(btn);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(14);
        box.setLayoutParams(lp);
        return box;
    }

    private TextView emptyHint(String s) {
        TextView tv = text(s, 12, Theme.muted(this), false);
        tv.setPadding(dp(6), dp(4), dp(6), dp(14));
        return tv;
    }

    private TextView sectionLabel(String s) {
        TextView tv = text(s, 12, Theme.muted(this), true);
        tv.setPadding(dp(6), dp(8), dp(6), dp(8));
        return tv;
    }

    private View modelCard(final Model m, boolean selected) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(10), dp(8), dp(12), dp(8));
        card.setBackground(roundRect(selected ? Theme.accentSoft(this) : Theme.card(this), 18,
                selected ? Theme.accent(this) : Theme.line(this)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(84));
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);

        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(58), dp(68)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        loadPreview(iv, m);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(10), 0, 0, 0);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(m.displayName(this), 17, Theme.ink(this), true));
        TextView skin = text(m.displaySkin(this), 12, Theme.muted(this), false);
        skin.setPadding(0, dp(3), 0, 0);
        texts.addView(skin);
        TextView tag = text((m.isLive2D() ? "Live2D" : "Spine") + " · "
                        + getString(m.isAsset() ? R.string.tag_builtin : R.string.tag_imported),
                10, Theme.faint(this), false);
        tag.setPadding(0, dp(2), 0, 0);
        texts.addView(tag);

        card.addView(iv);
        card.addView(texts);

        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.setModel(MainActivity.this, m.id);
                touchRecent(m.id);
                buildModelList();
                if (PetService.isRunning()) {
                    sendService(PetService.ACTION_RELOAD);
                    // 切换需要重建页面（几十~几百毫秒），给个反馈避免以为没反应
                    ToastUtil.show(MainActivity.this, getString(R.string.toast_switching, m.displayName(MainActivity.this)));
                }
                ui.postDelayed(new Runnable() { @Override public void run() { updateToggleButton(); } }, 200);
            }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (m.isAsset()) return false;
                showModelActions(m);
                return true;
            }
        });
        return card;
    }

    /**
     * 预览图内存缓存。
     *
     * <p>之前每次 buildModelList 都重新 decode 一遍（列表里有 15+ 张 PNG，
     * 每张 264~44KB），滚动和搜索时反复解码会明显卡顿。
     * 用 LRU 缓存已解码的 Bitmap，容量按「张数」限制，8MB 大约够放 20 张缩略图。
     */
    private android.util.LruCache<String, Bitmap> previewCache;
    /** 缩略图目标边长（px），按 58x68dp 的显示尺寸取 2 倍留余量 */
    private int thumbPx;

    private android.util.LruCache<String, Bitmap> previewCache() {
        if (previewCache == null) {
            int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 8);
            previewCache = new android.util.LruCache<String, Bitmap>(Math.min(maxKb, 8 * 1024)) {
                @Override protected int sizeOf(String k, Bitmap v) {
                    return v == null ? 0 : v.getByteCount() / 1024;
                }
            };
        }
        return previewCache;
    }

    private void loadPreview(ImageView iv, Model m) {
        try {
            String path = ModelStore.previewFor(this, m);
            if (path == null) {
                iv.setImageDrawable(roundRect(Theme.lineSoft(this), 10, 0));
                return;
            }
            String key = m.id + "|" + path;
            Bitmap cached = previewCache().get(key);
            if (cached != null) {
                iv.setImageBitmap(cached);
                return;
            }
            if (thumbPx <= 0) thumbPx = dp(120);

            Bitmap bm = decodeSampled(path, m.isAsset() && path.equals(m.preview));
            if (bm != null) {
                previewCache().put(key, bm);
                iv.setImageBitmap(bm);
            } else {
                iv.setImageDrawable(roundRect(Theme.lineSoft(this), 10, 0));
            }
        } catch (Throwable t) {
            iv.setImageDrawable(roundRect(Theme.lineSoft(this), 10, 0));
        }
    }

    /**
     * 按目标尺寸采样解码。
     *
     * <p>原图可能是 1000px 级的立绘，直接 decode 到 ImageView 会占好几 MB，
     * 先用 inJustDecodeBounds 量尺寸，再按 2 的幂降采样到接近显示大小。
     */
    private Bitmap decodeSampled(String path, boolean asset) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            if (asset) {
                InputStream in = getAssets().open(path);
                try { BitmapFactory.decodeStream(in, null, o); } finally { in.close(); }
            } else {
                BitmapFactory.decodeFile(path, o);
            }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;

            int sample = 1;
            while (o.outWidth / (sample * 2) >= thumbPx && o.outHeight / (sample * 2) >= thumbPx) {
                sample *= 2;
            }
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            d.inPreferredConfig = Bitmap.Config.ARGB_8888;
            if (asset) {
                InputStream in = getAssets().open(path);
                try { return BitmapFactory.decodeStream(in, null, d); } finally { in.close(); }
            }
            return BitmapFactory.decodeFile(path, d);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 内置模型缺预览图时，交给设备端真实渲染补一张 */
    /**
     * 给「还没有真正缩略图」的模型补生成。
     *
     * <p>之前只遍历 {@link ModelStore#BUILTIN}，导入的模型完全不管 ——
     * 所以导入后必须手动长按「重新生成预览图」才有图。
     * 现在内置 + 导入一起检查。
     *
     * <p>注意判断条件要用 {@link ModelStore#hasRealPreview} 而不是
     * {@code previewFor() == null}：后者在有贴图兜底时永远非空，
     * 会导致一次都不会触发。
     */
    private void ensureBuiltinPreviews() {
        List<String> need = new ArrayList<String>();
        for (Model m : ModelStore.all(this)) {
            if (!ModelStore.hasRealPreview(this, m)) need.add(m.id);
        }
        // 合成一次请求，避免连发十几次 startService
        if (!need.isEmpty()) PreviewService.requestAll(this, need);
    }

    private void showModelActions(final Model m) {
        new AlertDialog.Builder(this)
                .setTitle(m.displayName(this) + " · " + m.displaySkin(this))
                .setItems(new String[]{
                        getString(R.string.action_rename),
                        getString(R.string.action_regen_preview),
                        getString(R.string.action_delete)
                }, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) renameModel(m);
                        else if (which == 1) {
                            PreviewService.request(MainActivity.this, m.id);
                            Toast.makeText(MainActivity.this,
                                    R.string.toast_generating_preview, Toast.LENGTH_SHORT).show();
                            ui.postDelayed(new Runnable() { @Override public void run() { buildModelList(); } }, 4000);
                        } else deleteModel(m);
                    }
                }).show();
    }

    private void renameModel(final Model m) {
        final EditText et = new EditText(this);
        et.setText(m.displayName(this));
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_rename_title)
                .setView(et)
                .setPositiveButton(R.string.dialog_ok, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = et.getText().toString().trim();
                        if (n.length() == 0) return;
                        ModelStore.rename(MainActivity.this, m.id, n, m.displaySkin(MainActivity.this));
                        buildModelList();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private void deleteModel(final Model m) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_delete_model_title)
                .setMessage(getString(R.string.dialog_delete_model_msg, m.displayName(this)))
                .setPositiveButton(R.string.dialog_delete, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        ModelStore.remove(MainActivity.this, m.id);
                        if (m.id.equals(Prefs.getModel(MainActivity.this))) {
                            pickFallbackModel();
                        }
                        buildModelList();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /**
     * 当前选中的模型被删掉后的兜底。
     *
     * <p>没有内置模型了，所以不能像以前那样回退到 {@link ModelStore#DEFAULT_ID}
     * （现在是空串 = 「没选模型」）。这里改成：还有别的模型就选第一个，
     * 一个都不剩才清空选择。清空后 {@link PetService#loadPage()} 会走
     * 「没有可用模型」提示并停掉服务，不会 NPE。
     */
    private void pickFallbackModel() {
        List<Model> rest = ModelStore.all(this);
        String next = rest.isEmpty() ? ModelStore.DEFAULT_ID : rest.get(0).id;
        Prefs.setModel(this, next);
        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
    }

    // ---------------------------------------------------------------- 抽屉

    private void openDrawer() {
        drawer.setVisibility(View.VISIBLE);
        scrim.setVisibility(View.VISIBLE);
        TranslateAnimation a = new TranslateAnimation(dp(300), 0, 0, 0);
        a.setDuration(200);
        drawer.startAnimation(a);
    }

    private void closeDrawer() {
        if (drawer.getVisibility() != View.VISIBLE) return;
        TranslateAnimation a = new TranslateAnimation(0, dp(300), 0, 0);
        a.setDuration(180);
        a.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation x) { }
            @Override public void onAnimationEnd(Animation x) { drawer.setVisibility(View.GONE); }
            @Override public void onAnimationRepeat(Animation x) { }
        });
        drawer.startAnimation(a);
        scrim.setVisibility(View.GONE);
    }

    private void buildDrawer() {
        drawerContent.removeAllViews();

        drawerContent.addView(drawerItem(getString(R.string.drawer_import_title),
                getString(R.string.drawer_import_sub), new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); openImport(); }
        }));

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel(getString(R.string.section_display)));

        addToggle(getString(R.string.toggle_fill_height), Prefs.getFillHeight(this),
                new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setFillHeight(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        // 实时显示最终窗口尺寸，避免「整体大小 × 基准」的乘法让人算不清
        final TextView sizeHint = text("", 11, Theme.muted(this), false);
        sizeHint.setPadding(dp(4), 0, dp(4), dp(2));
        drawerContent.addView(sizeHint);
        updateSizeHint(sizeHint);

        // 一键预设，省得反复调两个滑条
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.setPadding(0, dp(2), 0, dp(4));
        String[][] ps = {
                {getString(R.string.preset_small), "180", "240"},
                {getString(R.string.preset_medium), "240", "320"},
                {getString(R.string.preset_large), "300", "400"},
                {getString(R.string.preset_xlarge), "360", "480"}
        };
        for (final String[] pv : ps) {
            TextView btn = text(pv[0], 13, Theme.accent(this), true);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(4), dp(9), dp(4), dp(9));
            btn.setBackground(roundRect(Theme.accentPressed(this), 10, Theme.accentLine(this)));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            blp.rightMargin = dp(8);
            btn.setLayoutParams(blp);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.setWinW(MainActivity.this, Integer.parseInt(pv[1]));
                    Prefs.setWinH(MainActivity.this, Integer.parseInt(pv[2]));
                    Prefs.setScale(MainActivity.this, 1.0f);
                    buildDrawer();
                    if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                }
            });
            presets.addView(btn);
        }
        drawerContent.addView(presets);
        addSeekRow(getString(R.string.seek_scale), "×", 210, Math.round((Prefs.getScale(this) - 0.4f) * 100), 0.01f, 40f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) {
                    Prefs.setScale(MainActivity.this, 0.4f + p / 100f);
                    updateSizeHint(sizeHint);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setScale(MainActivity.this, 0.4f + sb.getProgress() / 100f);
                updateSizeHint(sizeHint);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        // 渲染窗口宽/高：0 表示跟随整体大小
        addSeekRow(getString(R.string.seek_win_w), "dp", 400, Prefs.getWinW(this), 1f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) { Prefs.setWinW(MainActivity.this, p); updateSizeHint(sizeHint); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setWinW(MainActivity.this, sb.getProgress());
                updateSizeHint(sizeHint);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_win_h), "dp", 500, Prefs.getWinH(this), 1f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) { Prefs.setWinH(MainActivity.this, p); updateSizeHint(sizeHint); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setWinH(MainActivity.this, sb.getProgress());
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_opacity), "%", 70, Math.round((Prefs.getOpacity(this) - 0.3f) * 100), 1f, 30f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setOpacity(MainActivity.this, 0.3f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel(getString(R.string.section_touch)));

        addToggle(getString(R.string.toggle_hit_layer), Prefs.getHitLayer(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setHitLayer(MainActivity.this, v);
                buildDrawer();
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView hitHint = text(getString(R.string.hint_hit_layer), 11, Theme.muted(this), false);
        hitHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(hitHint);

        if (Prefs.getHitLayer(this)) {
            final boolean accOn = AsterAccessibilityService.isReady();
            drawerContent.addView(drawerItem(getString(R.string.item_acc_overlay),
                    getString(accOn ? R.string.acc_overlay_on : R.string.acc_overlay_off),
                    new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Throwable t) { }
                }
            }));
            TextView accHint = text(getString(R.string.hint_acc_overlay), 11, Theme.muted(this), false);
            accHint.setPadding(dp(4), 0, dp(4), dp(6));
            drawerContent.addView(accHint);
        }

        addSeekRow(getString(R.string.seek_hit_ratio), "%", 125,
                Math.round((Prefs.getHitRatio(this) - 0.25f) * 100), 1f, 25f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setHitRatio(MainActivity.this, 0.25f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_hit_offset), "%", 100, Math.round((Prefs.getHitOffsetY(this) + 0.5f) * 100), 1f, -50f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setHitOffsetY(MainActivity.this, sb.getProgress() / 100f - 0.5f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        addSeekRow(getString(R.string.seek_pad_bottom), "%", 35,
                Math.round(Prefs.getPadBottom(this) * 100), 1f, 0f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setPadBottom(MainActivity.this, sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView padHint = text(getString(R.string.hint_pad_bottom), 11, Theme.muted(this), false);
        padHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(padHint);

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel(getString(R.string.section_live2d)));

        addToggle(getString(R.string.toggle_face_track), Prefs.getFaceTrack(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                if (v && !hasCameraPermission()) {
                    requestCamera();
                    b.setChecked(false);
                    return;
                }
                Prefs.setFaceTrack(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView faceHint = text(getString(R.string.hint_face_track), 11, Theme.muted(this), false);
        faceHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(faceHint);

        // 追踪灵敏度 / 增益 / 头部角度
        addSeekRow(getString(R.string.seek_face_smooth), "%", 90, Math.round((Prefs.getFaceSmooth(this) - 0.1f) * 100), 1f, 10f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceSmooth(MainActivity.this, 0.1f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_face_gain), "×", 220, Math.round((Prefs.getFaceGain(this) - 0.3f) * 100), 0.01f, 30f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceGain(MainActivity.this, 0.3f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_face_angle), "°", 50, Prefs.getFaceAngle(this) - 10, 1f, 10f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceAngle(MainActivity.this, 10 + sb.getProgress());
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_mouth_gain), "×", 180, Math.round((Prefs.getMouthGain(this) - 0.2f) * 100), 0.01f, 20f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setMouthGain(MainActivity.this, 0.2f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView mouthHint = text(getString(R.string.hint_mouth_gain), 11, Theme.muted(this), false);
        mouthHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(mouthHint);

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel(getString(R.string.section_action)));
        addToggle(getString(R.string.toggle_fit_wide), Prefs.getFitWide(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setFitWide(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView wideHint = text(getString(R.string.hint_fit_wide), 11, Theme.muted(this), false);
        wideHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(wideHint);

        addToggle(getString(R.string.toggle_auto_resize), Prefs.getAutoResize(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setAutoResize(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView resizeHint = text(getString(R.string.hint_auto_resize), 11, Theme.muted(this), false);
        resizeHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(resizeHint);

        addToggle(getString(R.string.toggle_walk), Prefs.getWalk(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setWalk(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_sit), Prefs.getSit(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSit(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_sleep), Prefs.getSleep(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSleep(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_special), Prefs.getSpecial(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSpecial(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        // ---------------------------------------------------------- 省电
        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel(getString(R.string.section_power)));

        addToggle(getString(R.string.toggle_sleep_timer), Prefs.getSleepTimer(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSleepTimer(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                buildDrawer();
            }
        });
        TextView sleepHint = text(getString(R.string.hint_sleep_timer), 11, Theme.muted(this), false);
        sleepHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(sleepHint);

        if (Prefs.getSleepTimer(this)) {
            drawerContent.addView(drawerItem(getString(R.string.item_sleep_start),
                    hhmm(Prefs.getSleepStart(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickTime(true); }
            }));
            drawerContent.addView(drawerItem(getString(R.string.item_sleep_end),
                    hhmm(Prefs.getSleepEnd(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickTime(false); }
            }));
        }

        // ---- 场景模式：白天 / 夜间自动换模型 ----
        addToggle(getString(R.string.toggle_scene), Prefs.getSceneOn(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSceneOn(MainActivity.this, v);
                buildDrawer();
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView sceneHint = text(getString(R.string.hint_scene), 11, Theme.muted(this), false);
        sceneHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(sceneHint);

        if (Prefs.getSceneOn(this)) {
            drawerContent.addView(drawerItem(getString(R.string.item_scene_day),
                    sceneModelName(Prefs.getSceneDayModel(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneModel(true); }
            }));
            drawerContent.addView(drawerItem(getString(R.string.item_scene_night),
                    sceneModelName(Prefs.getSceneNightModel(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneModel(false); }
            }));
            drawerContent.addView(drawerItem(getString(R.string.item_scene_night_start),
                    hhmm(Prefs.getSceneNightStart(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneTime(true); }
            }));
            drawerContent.addView(drawerItem(getString(R.string.item_scene_night_end),
                    hhmm(Prefs.getSceneNightEnd(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneTime(false); }
            }));
        }

        // ---------------------------------------------------------- 语言
        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel(getString(R.string.section_language)));
        drawerContent.addView(drawerItem(getString(R.string.item_language),
                Lang.displayName(this, Prefs.getLang(this)), new View.OnClickListener() {
            @Override public void onClick(View v) { pickLanguage(); }
        }));

        // ---------------------------------------------------------- 其他
        drawerContent.addView(drawerDivider());
        drawerContent.addView(drawerItem(getString(R.string.item_snap),
                getString(R.string.item_snap_sub), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!PetService.isRunning()) {
                    Toast.makeText(MainActivity.this, R.string.toast_snap_need_pet, Toast.LENGTH_SHORT).show();
                    return;
                }
                sendService(PetService.ACTION_SNAP);
                closeDrawer();
            }
        }));

        drawerContent.addView(drawerItem(getString(R.string.item_reset_pos),
                getString(R.string.item_reset_pos_sub), new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.resetPos(MainActivity.this);
                Toast.makeText(MainActivity.this, R.string.toast_pos_reset, Toast.LENGTH_SHORT).show();
            }
        }));

        drawerContent.addView(drawerItem(getString(R.string.item_reset_all),
                getString(R.string.item_reset_all_sub), new View.OnClickListener() {
            @Override public void onClick(View v) { confirmResetAll(); }
        }));

        drawerContent.addView(drawerItem(getString(R.string.ai_title),
                getString(R.string.ai_subtitle), new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeDrawer();
                try {
                    startActivity(new Intent(MainActivity.this, AiActivity.class));
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, R.string.ai_title, Toast.LENGTH_SHORT).show();
                }
            }
        }));

        drawerContent.addView(drawerItem(getString(R.string.item_log),
                getString(R.string.item_log_sub), new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        }));

        drawerContent.addView(drawerItem(getString(R.string.item_update),
                getString(R.string.item_update_sub, Updater.currentVersion(this)), new View.OnClickListener() {
            @Override public void onClick(View v) { manualCheckUpdate(); }
        }));

        drawerContent.addView(drawerItem(getString(R.string.item_about),
                getString(R.string.item_about_sub), new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(MainActivity.this, AboutActivity.class));
                } catch (Throwable t) { showAbout(); }
            }
        }));
    }

    // ------------------------------------------------------------ 新增设置项

    /** 分钟数 -> HH:mm */
    private static String hhmm(int min) {
        int m = Math.max(0, Math.min(1439, min));
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    /** 选时间（24 小时制 TimePicker） */
    private void pickTime(final boolean isStart) {
        int cur = isStart ? Prefs.getSleepStart(this) : Prefs.getSleepEnd(this);
        android.widget.TimePicker tp = new android.widget.TimePicker(this);
        tp.setIs24HourView(Boolean.TRUE);
        tp.setCurrentHour(cur / 60);
        tp.setCurrentMinute(cur % 60);

        new AlertDialog.Builder(this)
                .setTitle(isStart ? R.string.item_sleep_start : R.string.item_sleep_end)
                .setView(tp)
                .setPositiveButton(R.string.dialog_ok, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        int v = tp.getCurrentHour() * 60 + tp.getCurrentMinute();
                        if (isStart) Prefs.setSleepStart(MainActivity.this, v);
                        else Prefs.setSleepEnd(MainActivity.this, v);
                        if (Prefs.getSleepStart(MainActivity.this) == Prefs.getSleepEnd(MainActivity.this)) {
                            Toast.makeText(MainActivity.this,
                                    R.string.toast_sleep_range_invalid, Toast.LENGTH_SHORT).show();
                        }
                        buildDrawer();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /** 场景模式里显示的模型名（空串 → 「不切换」） */
    private String sceneModelName(String id) {
        if (id == null || id.length() == 0) return getString(R.string.scene_none);
        Model m = ModelStore.find(this, id);
        if (m == null) return getString(R.string.scene_none);
        String name = m.displayName(this) + " · " + m.displaySkin(this);
        return name;
    }

    /** 选场景模式的模型（白天 / 夜间） */
    private void pickSceneModel(final boolean day) {
        final java.util.List<Model> all = ModelStore.all(this);
        final int n = all.size();
        final String[] names = new String[n + 1];
        names[0] = getString(R.string.scene_none);
        for (int i = 0; i < n; i++) {
            Model m = all.get(i);
            names[i + 1] = m.displayName(this) + " · " + m.displaySkin(this);
        }
        String cur = day ? Prefs.getSceneDayModel(this) : Prefs.getSceneNightModel(this);
        int checked = 0;
        for (int i = 0; i < n; i++) if (all.get(i).id.equals(cur)) checked = i + 1;

        new AlertDialog.Builder(this)
                .setTitle(day ? R.string.item_scene_day : R.string.item_scene_night)
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String id = which == 0 ? "" : all.get(which - 1).id;
                        if (day) Prefs.setSceneDayModel(MainActivity.this, id);
                        else Prefs.setSceneNightModel(MainActivity.this, id);
                        d.dismiss();
                        buildDrawer();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /** 选场景模式的夜间起止时间 */
    private void pickSceneTime(final boolean isStart) {
        int cur = isStart ? Prefs.getSceneNightStart(this) : Prefs.getSceneNightEnd(this);
        android.widget.TimePicker tp = new android.widget.TimePicker(this);
        tp.setIs24HourView(Boolean.TRUE);
        tp.setCurrentHour(cur / 60);
        tp.setCurrentMinute(cur % 60);

        new AlertDialog.Builder(this)
                .setTitle(isStart ? R.string.item_scene_night_start : R.string.item_scene_night_end)
                .setView(tp)
                .setPositiveButton(R.string.dialog_ok, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        int v = tp.getCurrentHour() * 60 + tp.getCurrentMinute();
                        if (isStart) Prefs.setSceneNightStart(MainActivity.this, v);
                        else Prefs.setSceneNightEnd(MainActivity.this, v);
                        buildDrawer();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /** 选语言，选完立刻重启界面生效 */
    private void pickLanguage() {
        final String[] tags = Lang.TAGS;
        String[] names = new String[tags.length];
        for (int i = 0; i < tags.length; i++) names[i] = Lang.displayName(this, tags[i]);

        int checked = 0;
        String cur = Prefs.getLang(this);
        for (int i = 0; i < tags.length; i++) if (tags[i].equals(cur)) checked = i;

        new AlertDialog.Builder(this)
                .setTitle(R.string.item_language)
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        String old = Prefs.getLang(MainActivity.this);
                        String tag = tags[which];
                        if (tag.equals(old == null ? "" : old)) return;
                        Prefs.setLang(MainActivity.this, tag);
                        // recreate() 会重新走 attachBaseContext，语言立即生效
                        recreate();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /** 重置全部设置 */
    private void confirmResetAll() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_reset_all_title)
                .setMessage(R.string.dialog_reset_all_msg)
                .setPositiveButton(R.string.dialog_reset, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Prefs.resetAll(MainActivity.this);
                        buildDrawer();
                        buildModelList();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                        Toast.makeText(MainActivity.this, R.string.toast_reset_done, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    /** 启动时检查上次是否崩溃过 */
    private void maybeShowCrash() {
        if (isFinishing() || !CrashHandler.hasUnseen(this)) return;
        final String text = CrashHandler.read(this);
        if (text == null || text.length() == 0) return;
        CrashHandler.markSeen(this);

        String preview = text.length() > 1200 ? text.substring(0, 1200) + "\n…" : text;
        new AlertDialog.Builder(this)
                .setTitle(R.string.crash_title)
                .setMessage(preview)
                .setPositiveButton(R.string.crash_copy, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("AsterPets crash", text));
                            Toast.makeText(MainActivity.this, R.string.crash_copied, Toast.LENGTH_SHORT).show();
                        } catch (Throwable t) { }
                    }
                })
                .setNeutralButton(R.string.crash_view_log, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { showLog(); }
                })
                .setNegativeButton(R.string.dialog_close, null)
                .show();
    }

    // ------------------------------------------------------------ 更新检查

    /** 启动时自动检查：有新版本才弹窗，无更新或失败静默 */
    private void autoCheckUpdate() {
        Updater.check(this, new Updater.Callback() {
            @Override public void onResult(final Updater.UpdateInfo info) {
                if (isFinishing() || info == null) return;
                if (info.version != null && info.version.equals(skippedVersion)) return;
                showUpdateDialog(info, true);
            }
        });
    }

    /** 手动检查：无论结果都给反馈 */
    private void manualCheckUpdate() {
        Toast.makeText(this, R.string.toast_checking_update, Toast.LENGTH_SHORT).show();
        Updater.check(this, new Updater.Callback() {
            @Override public void onResult(final Updater.UpdateInfo info) {
                if (isFinishing()) return;
                if (info == null) {
                    // 已是最新版本：轻提示即可，不用弹窗打断
                    Toast.makeText(MainActivity.this,
                            getString(R.string.toast_latest_version,
                                    Updater.currentVersion(MainActivity.this)),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                showUpdateDialog(info, false);
            }
        });
    }

    /**
     * 更新提示。
     *
     * @param silentWhenNoUpdate 自动检查时为 true（无更新不打扰），
     *                           这里只在有新版本时才会被调用
     */
    private void showUpdateDialog(final Updater.UpdateInfo info, boolean auto) {
        String size = info.size > 0
                ? String.format(java.util.Locale.US, "（%.1f MB）", info.size / 1024.0 / 1024.0)
                : "";
        StringBuilder msg = new StringBuilder();
        msg.append(getString(R.string.update_new_version, info.version, size)).append("\n");
        msg.append(getString(R.string.update_current_version, Updater.currentVersion(this))).append("\n\n");
        String notes = info.notes == null ? "" : info.notes.trim();
        if (notes.length() > 0) {
            // 去掉 Markdown 标题符号，保留纯文本便于阅读
            notes = notes.replaceAll("(?m)^#{1,6}\\s*", "")
                         .replaceAll("\\*\\*", "")
                         .replaceAll("(?m)^[-*]\\s+", "· ");
            if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
            msg.append(notes);
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(auto ? R.string.update_found_title : R.string.update_available_title)
                .setMessage(msg.toString())
                .setPositiveButton(R.string.btn_update_now, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Updater.openDownload(MainActivity.this, info);
                    }
                })
                .setNegativeButton(R.string.btn_later, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        // 本次启动不再自动提示；下次打开会重新检查
                        skippedVersion = info.version;
                    }
                });
        if (info.apkUrl == null) {
            b.setNeutralButton(R.string.btn_open_releases, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Updater.openDownload(MainActivity.this, null);
                }
            });
        }
        b.show();
    }

    /** 关于页面（AboutActivity 打不开时的兜底弹窗） */
    private void showAbout() {
        String ver = Updater.currentVersion(this);
        int code = 0;
        try {
            code = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable t) { }

        String txt =
                "AsterPets\n" +
                "v" + ver + " (" + code + ")\n\n" +
                getString(R.string.about_desc) + "\n\n" +
                "AGPL-3.0-only\n" +
                "github.com/Leiwanting/AsterPets";

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.about_title) + " AsterPets")
                .setMessage(txt)
                .setPositiveButton(R.string.dialog_close, null)
                .setNeutralButton(R.string.about_source, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/Leiwanting/AsterPets")));
                        } catch (Throwable t) { }
                    }
                })
                .show();
    }

    private View drawerItem(String title, String sub, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(8), dp(12), dp(8), dp(12));
        row.setBackground(roundRect(Theme.transparent(this), 12, 0));
        row.addView(text(title, 15, Theme.ink(this), true));
        if (sub != null) {
            TextView s = text(sub, 11, Theme.muted(this), false);
            s.setPadding(0, dp(3), 0, 0);
            row.addView(s);
        }
        row.setOnClickListener(l);
        return row;
    }

    private View drawerDivider() {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(8); lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        v.setBackgroundColor(Theme.divider(this));
        return v;
    }

    /**
     * @param scale  输入框数值 = 滑条进度 * scale（用于 0.4~2.5 这种小数）
     * @param suffix 单位后缀，如 "%"
     */
    private void addSeekRow(String title, final String suffix, final int max, int initial,
                            final float scale, final SeekBar.OnSeekBarChangeListener l) {
        addSeekRow(title, suffix, max, initial, scale, 0f, l);
    }

    /**
     * @param scale  显示值 = (进度 + offset) * scale
     * @param offset 进度零点对应的偏移（如不透明度 0 进度 = 30%）
     */
    private void addSeekRow(String title, final String suffix, final int max, int initial,
                            final float scale, final float offset,
                            final SeekBar.OnSeekBarChangeListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(2));

        // 标题行：左边标题，右边当前值
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tvTitle = text(title, 14, Theme.ink(this), false);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView tvVal = text("", 13, Theme.accent(this), true);
        head.addView(tvTitle);
        head.addView(tvVal);
        row.addView(head);

        // 滑条 + 输入框
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);

        final SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        int init = Math.max(0, Math.min(max, initial));
        sb.setProgress(init);
        sb.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(sb);

        final EditText et = new EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setTextColor(Theme.ink(this));
        et.setGravity(Gravity.CENTER);
        et.setPadding(dp(6), dp(6), dp(6), dp(6));
        et.setBackground(roundRect(Theme.field(this), 10, Theme.line(this)));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(66), dp(38));
        elp.leftMargin = dp(8);
        et.setLayoutParams(elp);
        body.addView(et);
        row.addView(body);

        final float sc = scale;
        final float off = offset;

        // 进度 -> 显示值（带单位）
        final java.util.function.Function<Integer, String> fmt = new java.util.function.Function<Integer, String>() {
            @Override public String apply(Integer p) {
                float v = (p + off) * sc;
                if (isInt(sc)) return String.valueOf(Math.round(v)) + suffix;
                return String.format(java.util.Locale.US, "%.2f", v) + suffix;
            }
        };
        // 进度 -> 输入框纯数值
        final java.util.function.Function<Integer, String> fmtInput = new java.util.function.Function<Integer, String>() {
            @Override public String apply(Integer p) {
                float v = (p + off) * sc;
                if (isInt(sc)) return String.valueOf(Math.round(v));
                return String.format(java.util.Locale.US, "%.2f", v);
            }
        };

        tvVal.setText(fmt.apply(init));
        et.setText(fmtInput.apply(init));

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                tvVal.setText(fmt.apply(p));
                if (fromUser) et.setText(fmtInput.apply(p));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                l.onStopTrackingTouch(bar);
            }
        });

        // 输入框 -> 进度
        final Runnable commit = new Runnable() {
            @Override public void run() {
                try {
                    float v = Float.parseFloat(et.getText().toString().trim());
                    int p = Math.round(v / sc - off);
                    p = Math.max(0, Math.min(max, p));
                    sb.setProgress(p);
                    tvVal.setText(fmt.apply(p));
                    et.setText(fmtInput.apply(p));
                    l.onStopTrackingTouch(sb);
                } catch (Throwable t) {
                    et.setText(fmtInput.apply(sb.getProgress()));
                }
            }
        };
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent e) {
                commit.run();
                return true;
            }
        });
        et.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) commit.run();
            }
        });

        drawerContent.addView(row);
    }

    /** 显示最终窗口尺寸（基准 × 整体大小），单位 dp */
    private void updateSizeHint(TextView tv) {
        float sc = Prefs.getScale(this);
        int w = Prefs.getWinW(this), h = Prefs.getWinH(this);
        if (w <= 0 || h <= 0) {
            float swDp = getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density;
            int bw = Math.round(Math.max(180f, Math.min(400f, swDp * 0.55f)));
            w = bw; h = Math.round(bw * 1.32f);
        }
        int fw = Math.round(w * sc), fh = Math.round(h * sc);
        float swDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        tv.setText(getString(R.string.hint_window_size, fw, fh,
                Math.round(fw / swDp * 100)));
    }

    private static boolean isInt(float f) { return Math.abs(f - Math.round(f)) < 1e-6f; }

    private void addToggle(String title, boolean checked, CompoundButton.OnCheckedChangeListener l) {
        CheckBox cb = new CheckBox(this);
        cb.setText(title);
        cb.setTextColor(Theme.ink(this));
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cb.setChecked(checked);
        cb.setPadding(0, dp(4), 0, dp(4));
        cb.setOnCheckedChangeListener(l);
        drawerContent.addView(cb);
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void requestCamera() {
        try {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 200);
        } catch (Throwable t) { }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 200) {
            boolean ok = res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (ok) {
                Prefs.setFaceTrack(this, true);
                Toast.makeText(this, R.string.toast_face_on, Toast.LENGTH_SHORT).show();
                buildDrawer();
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            } else {
                Toast.makeText(this, R.string.perm_camera_denied, Toast.LENGTH_LONG).show();
            }
        }
    }

    /**
     * 实时日志面板。
     *
     * 之前是一次性 AlertDialog：打开时读一次文件，之后新日志看不到，
     * 得关掉重开。现在改成：
     *   - 监听 LogCat 写入，新行立刻追加
     *   - 自动滚到底部（用户手动往上翻时暂停跟随）
     *   - 按标签过滤（PET/JS/FACE/ERR...）
     *   - 可暂停，方便复制某段内容
     */
    private void showLog() {
        final android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(true);

        final int BG = Theme.card(this), INK = Theme.ink(this), MUTE = Theme.muted(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // ---- 标题栏 ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(8), dp(8));

        TextView title = text(getString(R.string.log_title), 17, INK, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView btnPause = text(getString(R.string.log_pause), 13, Theme.accent(this), false);
        btnPause.setPadding(dp(10), dp(6), dp(10), dp(6));
        bar.addView(btnPause);

        TextView btnClose = text(getString(R.string.dialog_close), 13, MUTE, false);
        btnClose.setPadding(dp(10), dp(6), dp(10), dp(6));
        bar.addView(btnClose);
        root.addView(bar);

        // ---- 过滤条 ----
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        final LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(dp(12), 0, dp(12), dp(8));
        hs.addView(chips);
        root.addView(hs);

        // ---- 日志正文 ----
        final TextView tv = new TextView(this);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(INK);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(12), dp(4), dp(12), dp(12));
        tv.setText(getString(R.string.log_loading));

        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        sv.setBackgroundColor(Theme.cardPressed(this));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- 状态：暂停 / 过滤 ----
        final boolean[] paused = {false};
        final String[] filter = {null};      // null = 全部

        btnPause.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                paused[0] = !paused[0];
                btnPause.setText(paused[0] ? getString(R.string.log_resume) : getString(R.string.log_pause));
                btnPause.setTextColor(paused[0] ? Theme.danger(MainActivity.this) : Theme.accent(MainActivity.this));
            }
        });
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });

        // 按当前过滤条件重载全文（必须先定义，下面的 chip 点击要用）
        final Runnable reload = new Runnable() {
            @Override public void run() {
                final String f0 = filter[0];
                LogCat.readAsync(MainActivity.this, new LogCat.Callback() {
                    @Override public void onText(String all) {
                        if (dlg.isShowing() == false) return;
                        if (f0 == null) {
                            tv.setText(all);
                        } else {
                            StringBuilder sb = new StringBuilder();
                            String mark = "[" + f0 + "]";
                            for (String ln : all.split("\n")) {
                                if (ln.contains(mark)) sb.append(ln).append('\n');
                            }
                            tv.setText(sb.length() == 0 ? getString(R.string.log_no_category) : sb.toString());
                        }
                        sv.post(new Runnable() {
                            @Override public void run() { sv.fullScroll(View.FOCUS_DOWN); }
                        });
                    }
                });
            }
        };

        // 过滤 chips
        final String[][] TAGS = {
                {getString(R.string.log_all), null}, {"PET", "PET"}, {"JS", "JS"}, {"FACE", "FACE"},
                {"SIZE", "SIZE"}, {"HTTP", "HTTP"}, {"PREVIEW", "PREVIEW"},
                {"ERR", "ERR"}, {"CRASH", "CRASH"}
        };
        final List<TextView> chipViews = new ArrayList<TextView>();
        for (int i = 0; i < TAGS.length; i++) {
            final String label = TAGS[i][0], tag = TAGS[i][1];
            final TextView chip = text(label, 12, i == 0 ? 0xFFFFFFFF : INK, false);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            bg.setColor(i == 0 ? Theme.accent(this) : Theme.divider(this));
            chip.setBackground(bg);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    filter[0] = tag;
                    for (int k = 0; k < chipViews.size(); k++) {
                        TextView c2 = chipViews.get(k);
                        boolean on = (c2 == chip);
                        GradientDrawable g2 = new GradientDrawable();
                        g2.setCornerRadius(dp(14));
                        g2.setColor(on ? Theme.accent(MainActivity.this) : Theme.divider(MainActivity.this));
                        c2.setBackground(g2);
                        c2.setTextColor(on ? 0xFFFFFFFF : INK);
                    }
                    reload.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            chips.addView(chip, lp);
            chipViews.add(chip);
        }
        reload.run();

        // 订阅实时日志
        LogCat.setListener(new LogCat.Listener() {
            @Override public void onLog(final String line) {
                if (paused[0]) return;
                if (filter[0] != null && !line.contains("[" + filter[0] + "]")) return;
                /**
                 * 面板会一直开着，不能无限追加。
                 * 超过约 4000 行时裁掉前 1/4，避免 TextView 越来越卡。
                 */
                if (tv.getText().length() > 300000) {
                    CharSequence cur = tv.getText();
                    int cut = cur.length() / 4;
                    tv.setText(cur.subSequence(cut, cur.length()));
                }
                tv.append(line);
                // 只在用户已经在底部时才跟随，往上翻时不打断阅读
                sv.post(new Runnable() {
                    @Override public void run() {
                        View child = sv.getChildAt(0);
                        if (child == null) return;
                        boolean nearBottom = (sv.getScrollY() + sv.getHeight()
                                >= child.getHeight() - dp(48));
                        if (nearBottom) sv.fullScroll(View.FOCUS_DOWN);
                    }
                });
            }
        });

        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) {
                LogCat.setListener(null);   // 必须解除，否则泄漏 Activity
            }
        });

        dlg.setContentView(root);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Theme.card(this)));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            w.setLayout((int) (dm.widthPixels * 0.94f), (int) (dm.heightPixels * 0.82f));
        }
        dlg.show();

        /**
         * show() 之后才有真实布局尺寸。
         * reload 在 show 之前跑过，那时 ScrollView 高度是 0，
         * fullScroll 不生效，面板会停在最顶上而不是最新日志。
         * 这里补一次滚到底。
         */
        sv.post(new Runnable() {
            @Override public void run() { sv.fullScroll(View.FOCUS_DOWN); }
        });
    }

    // ------------------------------------------------------------ 下载导入

    private void openImport() {
        importSheet.setVisibility(View.VISIBLE);
        scrim.setVisibility(View.VISIBLE);
        TranslateAnimation a = new TranslateAnimation(0, 0, dp(400), 0);
        a.setDuration(200);
        importSheet.startAnimation(a);
    }

    private void closeImport() {
        if (importSheet.getVisibility() != View.VISIBLE) return;
        TranslateAnimation a = new TranslateAnimation(0, 0, 0, dp(400));
        a.setDuration(180);
        a.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation x) { }
            @Override public void onAnimationEnd(Animation x) { importSheet.setVisibility(View.GONE); }
            @Override public void onAnimationRepeat(Animation x) { }
        });
        importSheet.startAnimation(a);
        scrim.setVisibility(View.GONE);
    }

    private void setImportStatus(String s) { importStatus.setText(s); }

    private void startImport() {
        if (importRunning) return;
        String text = urlInput.getText().toString().trim();
        List<String> urls = new ArrayList<String>();
        for (String line : text.split("\n")) {
            String u = line.trim();
            if (u.length() > 0) urls.add(u);
        }
        if (urls.isEmpty()) {
            Toast.makeText(this, R.string.import_need_url, Toast.LENGTH_SHORT).show();
            return;
        }
        for (String u : urls) {
            /*
             * 只接受 https。
             *
             * 从 alpha.31 起默认禁止明文流量（network_security_config.xml），
             * http:// 的模型直链会直接失败。这里提前拦下来并给出明确提示，
             * 而不是让用户等到下载阶段才看到一个莫名其妙的网络错误。
             *
             * 唯一例外：本机调试地址，配置里已放行。
             */
            if (u.startsWith("http://")) {
                if (!u.startsWith("http://localhost") && !u.startsWith("http://127.0.0.1")
                        && !u.startsWith("http://10.0.2.2")) {
                    Toast.makeText(this, R.string.import_need_https, Toast.LENGTH_LONG).show();
                    return;
                }
            } else if (!u.startsWith("https://")) {
                Toast.makeText(this, R.string.import_need_http, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        importRunning = true;
        importCancel = false;
        importProgress.setVisibility(View.VISIBLE);
        importProgress.setProgress(0);
        btnStartImport.setEnabled(false);
        btnStartImport.setAlpha(0.5f);

        ModelImporter.importUrls(this, urls, new ModelImporter.Callback() {
            @Override public void onStage(final String stage) {
                ui.post(new Runnable() { @Override public void run() { setImportStatus(stage); } });
            }
            @Override public void onProgress(final long done, final long total) {
                ui.post(new Runnable() { @Override public void run() {
                    if (total > 0) {
                        int pct = (int) (done * 100 / total);
                        importProgress.setProgress(pct);
                        setImportStatus(getString(R.string.import_download_progress, done / 1024, total / 1024));
                    } else {
                        setImportStatus(getString(R.string.import_download_progress_n, done / 1024));
                    }
                }});
            }
            @Override public boolean isCancelled() { return importCancel; }
            @Override public void onDone(final boolean ok, final String message, final List<Model> added) {
                ui.post(new Runnable() { @Override public void run() {
                    importRunning = false;
                    importProgress.setVisibility(View.GONE);
                    btnStartImport.setEnabled(true);
                    btnStartImport.setAlpha(1f);
                    setImportStatus(message);
                    if (ok && added != null && !added.isEmpty()) {
                        urlInput.setText("");
                        buildModelList();
                        Prefs.setModel(MainActivity.this, added.get(0).id);
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                        List<String> ids = new ArrayList<String>();
                        for (Model m : added) ids.add(m.id);
                        PreviewService.requestAll(MainActivity.this, ids);
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                        closeImport();
                    } else {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                }});
            }
        });
    }

    // ------------------------------------------------------------ Ark-Models 浏览器

    /** 已加载的 Ark-Models 索引（进程内缓存） */
    private List<ArkModels.Entry> arkCache = null;

    private void openArkBrowser() {
        if (arkCache != null) { showArkDialog(arkCache); return; }
        Toast.makeText(this, R.string.ark_loading, Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { @Override public void run() {
            String json = ArkModels.load(MainActivity.this);
            final List<ArkModels.Entry> list = json == null ? null : ArkModels.parse(json);
            ui.post(new Runnable() { @Override public void run() {
                if (isFinishing()) return;
                if (list == null || list.isEmpty()) {
                    Toast.makeText(MainActivity.this, R.string.ark_load_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                arkCache = list;
                showArkDialog(list);
            }});
        }}).start();
    }

    private void showArkDialog(final List<ArkModels.Entry> all) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        final EditText search = new EditText(this);
        search.setHint(R.string.ark_search_hint);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setTextColor(Theme.ink(this));
        search.setHintTextColor(Theme.faint(this));
        box.addView(search);

        final android.widget.ListView lv = new android.widget.ListView(this);
        final java.util.ArrayList<String> labels = new java.util.ArrayList<String>();
        final java.util.ArrayList<ArkModels.Entry> shown = new java.util.ArrayList<ArkModels.Entry>();
        final android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<String>(
                this, android.R.layout.simple_list_item_1, labels);
        lv.setAdapter(adapter);
        box.addView(lv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(400)));

        final Runnable refill = new Runnable() {
            @Override public void run() {
                String q = search.getText().toString().trim()
                        .toLowerCase(java.util.Locale.ROOT);
                labels.clear();
                shown.clear();
                for (int i = 0; i < all.size() && shown.size() < 300; i++) {
                    ArkModels.Entry e = all.get(i);
                    if (!e.matches(q)) continue;
                    shown.add(e);
                    labels.add(e.label());
                }
                adapter.notifyDataSetChanged();
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { refill.run(); }
        });
        refill.run();

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(R.string.ark_title)
                .setView(box)
                .setNegativeButton(R.string.dialog_cancel, null)
                .create();
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= shown.size()) return;
                ArkModels.Entry e = shown.get(pos);
                urlInput.setText(ArkModels.treeUrl(e));
                dlg.dismiss();
                startImport();
            }
        });
        dlg.show();
    }

    private void pickFile() {
        try {
            Intent it = new Intent(Intent.ACTION_GET_CONTENT);
            it.setType("*/*");
            it.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(it, getString(R.string.import_pick_title)), REQ_PICK_FILE);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.import_no_picker, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            if (hasOverlay()) sendService(PetService.ACTION_START);
            else Toast.makeText(this, R.string.perm_overlay_needed, Toast.LENGTH_LONG).show();
            ui.postDelayed(new Runnable() { @Override public void run() { updateToggleButton(); } }, 700);
            return;
        }
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importFromUri(data.getData());
        }
        if (requestCode == REQ_SETTINGS) {
            if (data != null && data.getBooleanExtra("open_import", false)) openImport();
            // 设置页里可能改了语言：语言变了就重建本页，否则只刷新列表
            if (!appliedLang.equals(Prefs.getLang(this))) { recreate(); return; }
            buildModelList();
            buildDrawer();
            updateToggleButton();
        }
    }

    private void importFromUri(final Uri uri) {
        if (importRunning) return;
        importRunning = true;
        importCancel = false;
        importProgress.setVisibility(View.VISIBLE);
        importProgress.setProgress(0);
        btnStartImport.setEnabled(false);
        btnStartImport.setAlpha(0.5f);
        setImportStatus(getString(R.string.import_reading));

        new Thread(new Runnable() { @Override public void run() {
            File tmp = null;
            boolean handed = false;   // 交给 importArchive 之后，临时文件由它删（它是异步的）
            try {
                String name = "picked.zip";
                try {
                    android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
                    if (c != null) {
                        int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (i >= 0 && c.moveToFirst()) name = c.getString(i);
                        c.close();
                    }
                } catch (Throwable t) { }
                /*
                 * 临时文件名必须保留原扩展名。
                 *
                 * ArchiveExtractor 是「按扩展名分派」的：.7z/.rar/.tar.gz 各走各的解压器，
                 * 其余一律当成 zip。ModelStore.sanitize() 会把 '.' 换成 '_'，
                 * 于是 model.7z 变成 ..._model_7z —— 扩展名没了，被当成 zip 解析，
                 * 拿到 0 个文件，最后报「压缩包里没有找到模型」。
                 * 只有 .zip 因为恰好是默认分支才「侥幸能用」。
                 *
                 * 这里只清洗 basename，扩展名原样拼回去。
                 * 注意 .tar.gz / .tar.bz2 / .tar.xz 这类双段扩展名必须整体保留，
                 * 否则中间的 '.' 被吃掉后会退化成单流 gz 解压，同样解不出模型。
                 */
                String base = name;
                String ext = ArchiveExtractor.archiveExt(base);
                String stem = base.substring(0, base.length() - ext.length());
                tmp = new File(getCacheDir(), "picked_" + System.currentTimeMillis() + "_"
                        + ModelStore.sanitize(stem) + ext);
                InputStream in = getContentResolver().openInputStream(uri);
                FileOutputStream fo = new FileOutputStream(tmp);
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
                in.close(); fo.close();

                final File src = tmp;
                ModelImporter.importArchive(MainActivity.this, src, new ModelImporter.Callback() {
                    @Override public void onStage(final String stage) {
                        ui.post(new Runnable() { @Override public void run() { setImportStatus(stage); } });
                    }
                    @Override public void onProgress(final long done, final long total) {
                        ui.post(new Runnable() { @Override public void run() {
                            if (total > 0) importProgress.setProgress((int) (done * 100 / total));
                        }});
                    }
                    @Override public boolean isCancelled() { return importCancel; }
                    @Override public void onDone(final boolean ok, final String msg, final List<Model> added) {
                        ui.post(new Runnable() { @Override public void run() {
                            importRunning = false;
                            importProgress.setVisibility(View.GONE);
                            btnStartImport.setEnabled(true);
                            btnStartImport.setAlpha(1f);
                            setImportStatus(msg);
                            if (ok && !added.isEmpty()) {
                                buildModelList();
                                Prefs.setModel(MainActivity.this, added.get(0).id);
                                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                                List<String> ids = new ArrayList<String>();
                        for (Model m : added) ids.add(m.id);
                        PreviewService.requestAll(MainActivity.this, ids);
                                closeImport();
                            }
                            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                        }});
                    }
                });
                handed = true;
            } catch (Throwable t) {
                importRunning = false;
                ui.post(new Runnable() { @Override public void run() {
                    importProgress.setVisibility(View.GONE);
                    btnStartImport.setEnabled(true);
                    btnStartImport.setAlpha(1f);
                    setImportStatus(getString(R.string.import_read_failed));
                }});
            } finally {
                /*
                 * 临时副本要删 —— 但只能在「没交出去」的时候删。
                 *
                 * ModelImporter.importArchive() 是异步的（自己开线程解压），
                 * 这里如果立刻删，那边读的时候就 ENOENT 了（v1.6.1 的 bug）。
                 * 交出去后由 importArchive 的 finally 负责删。
                 *
                 * 这里曾经是 `if (tmp != null) { }` —— 空语句，等于什么都不做，
                 * 每导入一次就在 cache/ 留一份完整压缩包副本。
                 */
                if (tmp != null && !handed) { try { tmp.delete(); } catch (Throwable t) { } }
            }
        }}).start();
    }

    // ------------------------------------------------------------- 启动停止

    private void updateToggleButton() {
        boolean running = PetService.isRunning();
        btnToggle.setText(running ? R.string.btn_stop_pet : R.string.btn_start_pet);
        btnToggle.setBackgroundResource(running ? R.drawable.bg_btn_ghost : R.drawable.bg_btn_primary);
        btnToggle.setTextColor(running ? Theme.ink(this) : 0xFFFFFFFF);
    }

    private boolean hasOverlay() {
        if (Build.VERSION.SDK_INT >= 23) return Settings.canDrawOverlays(this);
        return true;
    }

    private void onTogglePet() {
        if (PetService.isRunning()) {
            sendService(PetService.ACTION_STOP);
            ui.postDelayed(new Runnable() { @Override public void run() { updateToggleButton(); } }, 300);
            return;
        }
        if (!hasOverlay()) {
            Toast.makeText(this, getString(R.string.perm_overlay_title), Toast.LENGTH_LONG).show();
            try {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())), REQ_OVERLAY);
            } catch (Throwable t) {
                try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), REQ_OVERLAY); }
                catch (Throwable t2) { }
            }
            return;
        }
        // Android 13+：通知是运行时权限，先要一下（不给也能跑，只是看不到前台通知）
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 201);
            } catch (Throwable t) { }
        }
        sendService(PetService.ACTION_START);
        Toast.makeText(this, R.string.btn_starting, Toast.LENGTH_SHORT).show();
        ui.postDelayed(new Runnable() { @Override public void run() { updateToggleButton(); } }, 800);
        ui.postDelayed(new Runnable() { @Override public void run() { updateToggleButton(); } }, 2200);
    }

    private void sendService(String action) {
        Intent it = new Intent(this, PetService.class).setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(it);
            else startService(it);
        } catch (Throwable t) {
            try { startService(it); } catch (Throwable t2) { }
        }
    }

    @Override public void onBackPressed() {
        if (importSheet.getVisibility() == View.VISIBLE) { closeImport(); return; }
        if (drawer.getVisibility() == View.VISIBLE) { closeDrawer(); return; }
        super.onBackPressed();
    }
}
