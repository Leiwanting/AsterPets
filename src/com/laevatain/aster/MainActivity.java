package com.laevatain.aster;

import android.app.Activity;
import android.app.AlertDialog;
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

    @Override protected void onDestroy() {
        // 兜底：Activity 被系统回收时不一定走 Dialog.onDismiss，
        // 这里再清一次，防止 LogCat 持有已销毁的 Activity。
        LogCat.setListener(null);
        super.onDestroy();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 显示版本号，方便确认装的是哪一版（Alpha 阶段频繁迭代）
        try {
            TextView tvv = findViewById(R.id.tvVersion);
            if (tvv != null) {
                android.content.pm.PackageInfo pi =
                        getPackageManager().getPackageInfo(getPackageName(), 0);
                String vn = pi.versionName == null ? "?" : pi.versionName;
                String stage = vn.toLowerCase().contains("alpha") ? ""
                        : (vn.toLowerCase().contains("beta") ? "" : " Alpha");
                tvv.setText("桌面宠物 · v" + vn + stage);
            }
        } catch (Throwable t) { }
        setContentView(R.layout.activity_main);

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

        // 启动后延迟检查更新，避免和首屏渲染抢资源
        ui.postDelayed(new Runnable() { @Override public void run() { autoCheckUpdate(); } }, 1200);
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
                if (importRunning) { importCancel = true; setImportStatus("正在取消…"); }
                else closeImport();
            }
        });
        btnPickFile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        });

        buildDrawer();
        buildModelList();
        ensureBuiltinPreviews();
    }

    @Override protected void onResume() {
        super.onResume();
        updateToggleButton();
    }

    // ------------------------------------------------------------- 基础工具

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
        List<Model> all = ModelStore.all(this);
        String cur = Prefs.getModel(this);
        if (!ModelStore.exists(this, cur)) cur = ModelStore.DEFAULT_ID;

        // 内置
        modelList.addView(sectionLabel("内置模型"));
        for (Model m : all) {
            if (!m.isAsset()) continue;
            modelList.addView(modelCard(m, m.id.equals(cur)));
        }
        // 导入
        List<Model> imported = ModelStore.imported(this);
        modelList.addView(sectionLabel("已导入 (" + imported.size() + ")"));
        if (imported.isEmpty()) {
            TextView hint = text("点右上角 ☰ →「下载模型」，粘贴模型地址或压缩包链接即可添加", 12, 0xFF8A8F9C, false);
            hint.setPadding(dp(6), dp(4), dp(6), dp(14));
            modelList.addView(hint);
        } else {
            for (Model m : imported) modelList.addView(modelCard(m, m.id.equals(cur)));
        }
    }

    private TextView sectionLabel(String s) {
        TextView tv = text(s, 12, 0xFF8A8F9C, true);
        tv.setPadding(dp(6), dp(8), dp(6), dp(8));
        return tv;
    }

    private View modelCard(final Model m, boolean selected) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(10), dp(8), dp(12), dp(8));
        card.setBackground(roundRect(selected ? 0xFFEEF4FF : 0xFFFFFFFF, 18,
                selected ? 0xFF3B6CFF : 0xFFE3E6EE));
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
        texts.addView(text(m.name, 17, 0xFF14171F, true));
        TextView skin = text(m.skin, 12, 0xFF8A8F9C, false);
        skin.setPadding(0, dp(3), 0, 0);
        texts.addView(skin);
        TextView tag = text((m.isLive2D() ? "Live2D" : "Spine") + " · " + (m.isAsset() ? "内置" : "导入"),
                10, 0xFFB3B8C4, false);
        tag.setPadding(0, dp(2), 0, 0);
        texts.addView(tag);

        card.addView(iv);
        card.addView(texts);

        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.setModel(MainActivity.this, m.id);
                buildModelList();
                if (PetService.isRunning()) {
                    sendService(PetService.ACTION_RELOAD);
                    // 切换需要重建页面（几十~几百毫秒），给个反馈避免以为没反应
                    ToastUtil.show(MainActivity.this, "正在切换到 " + m.name);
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

    private void loadPreview(ImageView iv, Model m) {
        try {
            Bitmap bm = null;
            String path = ModelStore.previewFor(this, m);
            if (path != null) {
                if (m.isAsset() && path.equals(m.preview)) {
                    InputStream in = getAssets().open(path);
                    bm = BitmapFactory.decodeStream(in);
                    in.close();
                } else {
                    bm = BitmapFactory.decodeFile(path);
                }
            }
            if (bm != null) iv.setImageBitmap(bm);
            else iv.setImageDrawable(roundRect(0xFFF0F2F7, 10, 0));
        } catch (Throwable t) { }
    }

    /** 内置模型缺预览图时，交给设备端真实渲染补一张 */
    private void ensureBuiltinPreviews() {
        for (Model m : ModelStore.BUILTIN) {
            if (ModelStore.previewFor(this, m) == null) PreviewService.request(this, m.id);
        }
    }

    private void showModelActions(final Model m) {
        new AlertDialog.Builder(this)
                .setTitle(m.name + " · " + m.skin)
                .setItems(new String[]{"重命名", "重新生成预览图", "删除"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) renameModel(m);
                        else if (which == 1) {
                            PreviewService.request(MainActivity.this, m.id);
                            Toast.makeText(MainActivity.this, "正在生成预览图…", Toast.LENGTH_SHORT).show();
                            ui.postDelayed(new Runnable() { @Override public void run() { buildModelList(); } }, 4000);
                        } else deleteModel(m);
                    }
                }).show();
    }

    private void renameModel(final Model m) {
        final EditText et = new EditText(this);
        et.setText(m.name);
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("重命名")
                .setView(et)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = et.getText().toString().trim();
                        if (n.length() == 0) return;
                        ModelStore.rename(MainActivity.this, m.id, n, m.skin);
                        buildModelList();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void deleteModel(final Model m) {
        new AlertDialog.Builder(this)
                .setTitle("删除模型")
                .setMessage("确定删除「" + m.name + "」？模型文件会一并移除。")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        ModelStore.remove(MainActivity.this, m.id);
                        if (m.id.equals(Prefs.getModel(MainActivity.this))) {
                            Prefs.setModel(MainActivity.this, ModelStore.DEFAULT_ID);
                            if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                        }
                        buildModelList();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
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

        drawerContent.addView(drawerItem("下载模型", "从链接导入 Spine / Live2D 模型", new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); openImport(); }
        }));

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel("显示"));

        addToggle("充满高度（武器大的角色更明显）", Prefs.getFillHeight(this),
                new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setFillHeight(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        // 实时显示最终窗口尺寸，避免「整体大小 × 基准」的乘法让人算不清
        final TextView sizeHint = text("", 11, 0xFF8A8F9C, false);
        sizeHint.setPadding(dp(4), 0, dp(4), dp(2));
        drawerContent.addView(sizeHint);
        updateSizeHint(sizeHint);

        // 一键预设，省得反复调两个滑条
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.setPadding(0, dp(2), 0, dp(4));
        String[][] ps = {{"小", "180", "240"}, {"中", "240", "320"}, {"大", "300", "400"}, {"超大", "360", "480"}};
        for (final String[] pv : ps) {
            TextView btn = text(pv[0], 13, 0xFF3B6CFF, true);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(4), dp(9), dp(4), dp(9));
            btn.setBackground(roundRect(0xFFF2F5FF, 10, 0xFFD8E2FF));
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
        addSeekRow("整体大小", "×", 210, Math.round((Prefs.getScale(this) - 0.4f) * 100), 0.01f, 40f,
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
        addSeekRow("窗口宽度基准", "dp", 400, Prefs.getWinW(this), 1f, new SeekBar.OnSeekBarChangeListener() {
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
        addSeekRow("窗口高度基准", "dp", 500, Prefs.getWinH(this), 1f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) { Prefs.setWinH(MainActivity.this, p); updateSizeHint(sizeHint); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setWinH(MainActivity.this, sb.getProgress());
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow("不透明度", "%", 70, Math.round((Prefs.getOpacity(this) - 0.3f) * 100), 1f, 30f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setOpacity(MainActivity.this, 0.3f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel("触摸"));

        addToggle("独立触摸区（推荐）", Prefs.getHitLayer(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setHitLayer(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView hitHint = text("开启后渲染窗口不接收触摸，空白处不再挡住其他应用；\n只由下面比例决定的小窗口负责拖动与点击。", 11, 0xFF8A8F9C, false);
        hitHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(hitHint);

        addSeekRow("触摸区比例", "%", 75,
                Math.round((Prefs.getHitRatio(this) - 0.25f) * 100), 1f, 25f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setHitRatio(MainActivity.this, 0.25f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow("触摸区上下偏移", "%", 100, Math.round((Prefs.getHitOffsetY(this) + 0.5f) * 100), 1f, -50f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setHitOffsetY(MainActivity.this, sb.getProgress() / 100f - 0.5f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        addSeekRow("底部留白", "%", 35,
                Math.round(Prefs.getPadBottom(this) * 100), 1f, 0f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setPadBottom(MainActivity.this, sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView padHint = text("模型脚底离窗口底部的距离。\n如果腿被手机底部手势条盖住，把这个调大。", 11, 0xFF8A8F9C, false);
        padHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(padHint);

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel("Live2D"));

        addToggle("摄像头人脸追踪", Prefs.getFaceTrack(this), new CompoundButton.OnCheckedChangeListener() {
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
        TextView faceHint = text("需要摄像头权限。开启后头部转动、眨眼、张嘴会跟随你的表情（仅 Live2D 模型生效）",
                11, 0xFF8A8F9C, false);
        faceHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(faceHint);

        // 追踪灵敏度 / 增益 / 头部角度
        addSeekRow("追踪灵敏度", "%", 90, Math.round((Prefs.getFaceSmooth(this) - 0.1f) * 100), 1f, 10f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceSmooth(MainActivity.this, 0.1f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow("表情幅度", "×", 220, Math.round((Prefs.getFaceGain(this) - 0.3f) * 100), 0.01f, 30f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceGain(MainActivity.this, 0.3f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow("头部转动范围", "°", 50, Prefs.getFaceAngle(this) - 10, 1f, 10f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceAngle(MainActivity.this, 10 + sb.getProgress());
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow("张嘴幅度", "×", 180, Math.round((Prefs.getMouthGain(this) - 0.2f) * 100), 0.01f, 20f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setMouthGain(MainActivity.this, 0.2f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView mouthHint = text("不同模型的口型灵敏度差别很大。\nMao 这类需要调大，Hiyori 保持 1.0 即可。", 11, 0xFF8A8F9C, false);
        mouthHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(mouthHint);

        drawerContent.addView(drawerDivider());
        drawerContent.addView(sectionLabel("动作"));
        addToggle("宽幅动作自动缩放", Prefs.getFitWide(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setFitWide(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView wideHint = text("部分模型（如成就之星/IX）有很宽的演出动作，\n宽度是平时的 4 倍。开启后会自动缩小以显示完整，\n关闭则保持原大小、两侧会被切掉。", 11, 0xFF8A8F9C, false);
        wideHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(wideHint);

        addToggle("窗口随动作调整", Prefs.getAutoResize(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setAutoResize(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView resizeHint = text("躺下、坐下等动作比待机宽。开启后窗口会跟着变宽，\n模型不会被挤在固定窗口里。关闭则窗口尺寸固定。", 11, 0xFF8A8F9C, false);
        resizeHint.setPadding(dp(4), 0, dp(4), dp(6));
        drawerContent.addView(resizeHint);

        addToggle("允许在桌面走动", Prefs.getWalk(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setWalk(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle("允许坐下", Prefs.getSit(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSit(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle("允许睡觉", Prefs.getSleep(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSleep(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle("允许特殊动作", Prefs.getSpecial(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSpecial(MainActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        drawerContent.addView(drawerDivider());
        drawerContent.addView(drawerItem("把桌宠放回中央", "重新启动后生效", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.resetPos(MainActivity.this);
                Toast.makeText(MainActivity.this, "已重置位置", Toast.LENGTH_SHORT).show();
            }
        }));

        drawerContent.addView(drawerItem("查看日志", "渲染出错时把这里的内容发给我", new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        }));

        drawerContent.addView(drawerItem("检查更新", "当前 v" + Updater.currentVersion(this), new View.OnClickListener() {
            @Override public void onClick(View v) { manualCheckUpdate(); }
        }));

        drawerContent.addView(drawerItem("关于", "AsterPets · AGPL-3.0-only", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(MainActivity.this, AboutActivity.class));
                } catch (Throwable t) { showAbout(); }
            }
        }));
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
        Toast.makeText(this, "正在检查更新…", Toast.LENGTH_SHORT).show();
        Updater.check(this, new Updater.Callback() {
            @Override public void onResult(final Updater.UpdateInfo info) {
                if (isFinishing()) return;
                if (info == null) {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("已是最新版本")
                            .setMessage("当前版本 v" + Updater.currentVersion(MainActivity.this)
                                    + "，没有可用的更新。")
                            .setPositiveButton("好", null)
                            .show();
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
        msg.append("新版本：v").append(info.version).append(size).append("\n");
        msg.append("当前版本：v").append(Updater.currentVersion(this)).append("\n\n");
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
                .setTitle(auto ? "发现新版本" : "有可用更新")
                .setMessage(msg.toString())
                .setPositiveButton("立即更新", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Updater.openDownload(MainActivity.this, info);
                    }
                })
                .setNegativeButton("稍后", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        // 本次启动不再自动提示；下次打开会重新检查
                        skippedVersion = info.version;
                    }
                });
        if (info.apkUrl == null) {
            b.setNeutralButton("打开 Releases", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    Updater.openDownload(MainActivity.this, null);
                }
            });
        }
        b.show();
    }

    /** 关于页面 */
    private void showAbout() {
        String ver = Updater.currentVersion(this);
        int code = 0;
        try {
            code = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable t) { }

        String txt =
                "AsterPets\n" +
                "版本 " + ver + " (" + code + ")\n\n" +
                "简约风格的 Android 桌面宠物，支持明日方舟 Spine 模型与 Live2D，\n" +
                "可用摄像头人脸追踪驱动 Live2D 表情。\n\n" +
                "开源协议：AGPL-3.0-only\n" +
                "源码：github.com/Leiwanting/AsterPets\n\n" +
                "模型资源版权归原权利人（鹰角网络、Live2D Inc.）所有，\n" +
                "仅供学习交流，请勿商用。";

        new AlertDialog.Builder(this)
                .setTitle("关于 AsterPets")
                .setMessage(txt)
                .setPositiveButton("关闭", null)
                .setNeutralButton("查看源码", new DialogInterface.OnClickListener() {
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
        row.setBackground(roundRect(0x00000000, 12, 0));
        row.addView(text(title, 15, 0xFF14171F, true));
        if (sub != null) {
            TextView s = text(sub, 11, 0xFF8A8F9C, false);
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
        v.setBackgroundColor(0xFFE3E6EE);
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
        TextView tvTitle = text(title, 14, 0xFF14171F, false);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView tvVal = text("", 13, 0xFF3B6CFF, true);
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
        et.setTextColor(0xFF14171F);
        et.setGravity(Gravity.CENTER);
        et.setPadding(dp(6), dp(6), dp(6), dp(6));
        et.setBackground(roundRect(0xFFF7F8FC, 10, 0xFFE3E6EE));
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
        tv.setText("当前窗口 " + fw + "×" + fh + "dp（占屏宽 "
                + Math.round(fw / swDp * 100) + "%）");
    }

    private static boolean isInt(float f) { return Math.abs(f - Math.round(f)) < 1e-6f; }

    private void addToggle(String title, boolean checked, CompoundButton.OnCheckedChangeListener l) {
        CheckBox cb = new CheckBox(this);
        cb.setText(title);
        cb.setTextColor(0xFF14171F);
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
                Toast.makeText(this, "已开启人脸追踪", Toast.LENGTH_SHORT).show();
                buildDrawer();
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            } else {
                Toast.makeText(this, "未获得摄像头权限", Toast.LENGTH_LONG).show();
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

        final int BG = 0xFFFFFFFF, INK = 0xFF14171F, MUTE = 0xFF8A8F9C;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // ---- 标题栏 ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(8), dp(8));

        TextView title = text("运行日志", 17, INK, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView btnPause = text("暂停", 13, 0xFF2F6BFF, false);
        btnPause.setPadding(dp(10), dp(6), dp(10), dp(6));
        bar.addView(btnPause);

        TextView btnClose = text("关闭", 13, MUTE, false);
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
        tv.setText("(加载中…)");

        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        sv.setBackgroundColor(0xFFFAFBFC);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- 状态：暂停 / 过滤 ----
        final boolean[] paused = {false};
        final String[] filter = {null};      // null = 全部

        btnPause.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                paused[0] = !paused[0];
                btnPause.setText(paused[0] ? "继续" : "暂停");
                btnPause.setTextColor(paused[0] ? 0xFFE05A2B : 0xFF2F6BFF);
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
                            tv.setText(sb.length() == 0 ? "(该分类暂无日志)" : sb.toString());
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
                {"全部", null}, {"PET", "PET"}, {"JS", "JS"}, {"FACE", "FACE"},
                {"SIZE", "SIZE"}, {"HTTP", "HTTP"}, {"ERR", "ERR"}
        };
        final List<TextView> chipViews = new ArrayList<TextView>();
        for (int i = 0; i < TAGS.length; i++) {
            final String label = TAGS[i][0], tag = TAGS[i][1];
            final TextView chip = text(label, 12, i == 0 ? 0xFFFFFFFF : INK, false);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            bg.setColor(i == 0 ? 0xFF2F6BFF : 0xFFEDF0F5);
            chip.setBackground(bg);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    filter[0] = tag;
                    for (int k = 0; k < chipViews.size(); k++) {
                        TextView c2 = chipViews.get(k);
                        boolean on = (c2 == chip);
                        GradientDrawable g2 = new GradientDrawable();
                        g2.setCornerRadius(dp(14));
                        g2.setColor(on ? 0xFF2F6BFF : 0xFFEDF0F5);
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
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFFFFFFFF));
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
            Toast.makeText(this, "请先粘贴模型地址", Toast.LENGTH_SHORT).show();
            return;
        }
        for (String u : urls) {
            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                Toast.makeText(this, "地址需要以 http(s):// 开头", Toast.LENGTH_SHORT).show();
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
                        setImportStatus("下载中 " + (done / 1024) + " KB / " + (total / 1024) + " KB");
                    } else {
                        setImportStatus("下载中 " + (done / 1024) + " KB");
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
                        for (Model m : added) PreviewService.request(MainActivity.this, m.id);
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                        closeImport();
                    } else {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                }});
            }
        });
    }

    private void pickFile() {
        try {
            Intent it = new Intent(Intent.ACTION_GET_CONTENT);
            it.setType("*/*");
            it.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(it, "选择模型压缩包"), REQ_PICK_FILE);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            if (hasOverlay()) sendService(PetService.ACTION_START);
            else Toast.makeText(this, "未获得悬浮窗权限，桌宠无法显示", Toast.LENGTH_LONG).show();
            ui.postDelayed(new Runnable() { @Override public void run() { updateToggleButton(); } }, 700);
            return;
        }
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importFromUri(data.getData());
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
        setImportStatus("读取文件…");

        new Thread(new Runnable() { @Override public void run() {
            File tmp = null;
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
                tmp = new File(getCacheDir(), "picked_" + System.currentTimeMillis() + "_" + ModelStore.sanitize(name));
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
                                for (Model m : added) PreviewService.request(MainActivity.this, m.id);
                                closeImport();
                            }
                            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                        }});
                    }
                });
            } catch (Throwable t) {
                importRunning = false;
                ui.post(new Runnable() { @Override public void run() {
                    importProgress.setVisibility(View.GONE);
                    btnStartImport.setEnabled(true);
                    btnStartImport.setAlpha(1f);
                    setImportStatus("读取失败");
                }});
            } finally {
                if (tmp != null) { }
            }
        }}).start();
    }

    // ------------------------------------------------------------- 启动停止

    private void updateToggleButton() {
        boolean running = PetService.isRunning();
        btnToggle.setText(running ? "停止桌宠" : "启动桌宠");
        btnToggle.setBackgroundResource(running ? R.drawable.bg_btn_ghost : R.drawable.bg_btn_primary);
        btnToggle.setTextColor(running ? 0xFF14171F : 0xFFFFFFFF);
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
            Toast.makeText(this, "需要「显示在其他应用上层」权限", Toast.LENGTH_LONG).show();
            try {
                startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())), REQ_OVERLAY);
            } catch (Throwable t) {
                try { startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), REQ_OVERLAY); }
                catch (Throwable t2) { }
            }
            return;
        }
        sendService(PetService.ACTION_START);
        Toast.makeText(this, "桌宠启动中…", Toast.LENGTH_SHORT).show();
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
