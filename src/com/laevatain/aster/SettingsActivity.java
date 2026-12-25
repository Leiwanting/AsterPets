package com.laevatain.aster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 设置页：原来侧边栏（抽屉）里的全部设置项都搬到这里。
 *
 * <p>布局：顶栏返回 + 可滚动内容。内容和侧边栏用的是同一套控件
 * （{@link #drawerItem} / {@link #addSeekRow} / {@link #addToggle}），
 * 所以视觉风格保持一致；侧边栏代码仍保留在 MainActivity 里，以后还可能用。
 */
public class SettingsActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout content;
    /** 用户点了「稍后」的版本，本次运行期间不再自动提示 */
    private String skippedVersion = null;

    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(Lang.wrap(newBase));
    }

    private boolean accWasReady = false;

    @Override protected void onResume() {
        super.onResume();
        boolean now = AsterAccessibilityService.isReady();
        if (now != accWasReady) {
            accWasReady = now;
            buildSettings();     // 从系统无障碍设置回来，刷新「已开启/未开启」
            if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        content = findViewById(R.id.settingsContent);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        buildSettings();
    }

    /** 「下载模型」：回主界面并打开导入面板 */
    private void openImportAndFinish() {
        setResult(RESULT_OK, new Intent().putExtra("open_import", true));
        finish();
    }

private void buildSettings() {
        content.removeAllViews();

        content.addView(drawerItem(getString(R.string.drawer_import_title),
                getString(R.string.drawer_import_sub), new View.OnClickListener() {
            @Override public void onClick(View v) { openImportAndFinish(); }
        }));

        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_display)));

        addToggle(getString(R.string.toggle_fill_height), Prefs.getFillHeight(this),
                new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setFillHeight(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        // 实时显示最终窗口尺寸，避免「整体大小 × 基准」的乘法让人算不清
        final TextView sizeHint = text("", 11, Theme.muted(this), false);
        sizeHint.setPadding(dp(4), 0, dp(4), dp(2));
        content.addView(sizeHint);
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
                    Prefs.setWinW(SettingsActivity.this, Integer.parseInt(pv[1]));
                    Prefs.setWinH(SettingsActivity.this, Integer.parseInt(pv[2]));
                    Prefs.setScale(SettingsActivity.this, 1.0f);
                    buildSettings();
                    if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                }
            });
            presets.addView(btn);
        }
        content.addView(presets);
        addSeekRow(getString(R.string.seek_scale), "×", 210, Math.round((Prefs.getScale(this) - 0.4f) * 100), 0.01f, 40f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) {
                    Prefs.setScale(SettingsActivity.this, 0.4f + p / 100f);
                    updateSizeHint(sizeHint);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setScale(SettingsActivity.this, 0.4f + sb.getProgress() / 100f);
                updateSizeHint(sizeHint);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        // 渲染窗口宽/高：0 表示跟随整体大小
        addSeekRow(getString(R.string.seek_win_w), "dp", 400, Prefs.getWinW(this), 1f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) { Prefs.setWinW(SettingsActivity.this, p); updateSizeHint(sizeHint); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setWinW(SettingsActivity.this, sb.getProgress());
                updateSizeHint(sizeHint);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_win_h), "dp", 500, Prefs.getWinH(this), 1f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) { Prefs.setWinH(SettingsActivity.this, p); updateSizeHint(sizeHint); }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setWinH(SettingsActivity.this, sb.getProgress());
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_opacity), "%", 70, Math.round((Prefs.getOpacity(this) - 0.3f) * 100), 1f, 30f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setOpacity(SettingsActivity.this, 0.3f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_touch)));

        addToggle(getString(R.string.toggle_hit_layer), Prefs.getHitLayer(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setHitLayer(SettingsActivity.this, v);
                buildSettings();          // 让下面的无障碍覆盖层条目显示/隐藏
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView hitHint = text(getString(R.string.hint_hit_layer), 11, Theme.muted(this), false);
        hitHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(hitHint);

        if (Prefs.getHitLayer(this)) {
            final boolean accOn = AsterAccessibilityService.isReady();
            content.addView(drawerItem(getString(R.string.item_acc_overlay),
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
            content.addView(accHint);
        }

        addSeekRow(getString(R.string.seek_hit_ratio), "%", 125,
                Math.round((Prefs.getHitRatio(this) - 0.25f) * 100), 1f, 25f, new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setHitRatio(SettingsActivity.this, 0.25f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_hit_offset), "%", 100, Math.round((Prefs.getHitOffsetY(this) + 0.5f) * 100), 1f, -50f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setHitOffsetY(SettingsActivity.this, sb.getProgress() / 100f - 0.5f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });

        addSeekRow(getString(R.string.seek_pad_bottom), "%", 35,
                Math.round(Prefs.getPadBottom(this) * 100), 1f, 0f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setPadBottom(SettingsActivity.this, sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView padHint = text(getString(R.string.hint_pad_bottom), 11, Theme.muted(this), false);
        padHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(padHint);

        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_live2d)));

        addToggle(getString(R.string.toggle_face_track), Prefs.getFaceTrack(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                if (v && !hasCameraPermission()) {
                    requestCamera();
                    b.setChecked(false);
                    return;
                }
                Prefs.setFaceTrack(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView faceHint = text(getString(R.string.hint_face_track), 11, Theme.muted(this), false);
        faceHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(faceHint);

        // 追踪灵敏度 / 增益 / 头部角度
        addSeekRow(getString(R.string.seek_face_smooth), "%", 90, Math.round((Prefs.getFaceSmooth(this) - 0.1f) * 100), 1f, 10f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceSmooth(SettingsActivity.this, 0.1f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_face_gain), "×", 220, Math.round((Prefs.getFaceGain(this) - 0.3f) * 100), 0.01f, 30f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceGain(SettingsActivity.this, 0.3f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_face_angle), "°", 50, Prefs.getFaceAngle(this) - 10, 1f, 10f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setFaceAngle(SettingsActivity.this, 10 + sb.getProgress());
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addSeekRow(getString(R.string.seek_mouth_gain), "×", 180, Math.round((Prefs.getMouthGain(this) - 0.2f) * 100), 0.01f, 20f,
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                Prefs.setMouthGain(SettingsActivity.this, 0.2f + sb.getProgress() / 100f);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView mouthHint = text(getString(R.string.hint_mouth_gain), 11, Theme.muted(this), false);
        mouthHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(mouthHint);

        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_action)));
        addToggle(getString(R.string.toggle_fit_wide), Prefs.getFitWide(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setFitWide(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView wideHint = text(getString(R.string.hint_fit_wide), 11, Theme.muted(this), false);
        wideHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(wideHint);

        addToggle(getString(R.string.toggle_auto_resize), Prefs.getAutoResize(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setAutoResize(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView resizeHint = text(getString(R.string.hint_auto_resize), 11, Theme.muted(this), false);
        resizeHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(resizeHint);

        addToggle(getString(R.string.toggle_walk), Prefs.getWalk(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setWalk(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_sit), Prefs.getSit(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSit(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_sleep), Prefs.getSleep(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSleep(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_special), Prefs.getSpecial(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSpecial(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        addToggle(getString(R.string.toggle_phys), Prefs.getPhysOn(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setPhysOn(SettingsActivity.this, v);
            }
        });
        TextView physHint = text(getString(R.string.hint_phys), 11, Theme.muted(this), false);
        physHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(physHint);

        addToggle(getString(R.string.toggle_phys_collide), Prefs.getPhysCollide(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setPhysCollide(SettingsActivity.this, v);
            }
        });
        TextView physCollideHint = text(getString(R.string.hint_phys_collide), 11, Theme.muted(this), false);
        physCollideHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(physCollideHint);

        // ---------------------------------------------------------- 多宠物
        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_multi)));

        TextView petHint = text(getString(R.string.hint_multi), 11, Theme.muted(this), false);
        petHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(petHint);

        content.addView(drawerItem(getString(R.string.item_pet_manage),
                getString(R.string.item_pet_manage_sub, 1 + Prefs.getExtraPets(this).size()),
                new View.OnClickListener() {
            @Override public void onClick(View v) { showPetManage(); }
        }));

        content.addView(drawerItem(getString(R.string.item_pet_add),
                getString(R.string.item_pet_add_sub),
                new View.OnClickListener() {
            @Override public void onClick(View v) { addExtraPet(); }
        }));

        // ---------------------------------------------------------- 省电
        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_power)));

        addToggle(getString(R.string.toggle_sleep_timer), Prefs.getSleepTimer(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSleepTimer(SettingsActivity.this, v);
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                buildSettings();
            }
        });
        TextView sleepHint = text(getString(R.string.hint_sleep_timer), 11, Theme.muted(this), false);
        sleepHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(sleepHint);

        if (Prefs.getSleepTimer(this)) {
            content.addView(drawerItem(getString(R.string.item_sleep_start),
                    hhmm(Prefs.getSleepStart(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickTime(true); }
            }));
            content.addView(drawerItem(getString(R.string.item_sleep_end),
                    hhmm(Prefs.getSleepEnd(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickTime(false); }
            }));
        }

        // ---- 场景模式：白天 / 夜间自动换模型 ----
        addToggle(getString(R.string.toggle_scene), Prefs.getSceneOn(this), new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setSceneOn(SettingsActivity.this, v);
                buildSettings();
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            }
        });
        TextView sceneHint = text(getString(R.string.hint_scene), 11, Theme.muted(this), false);
        sceneHint.setPadding(dp(4), 0, dp(4), dp(6));
        content.addView(sceneHint);

        if (Prefs.getSceneOn(this)) {
            content.addView(drawerItem(getString(R.string.item_scene_day),
                    sceneModelName(Prefs.getSceneDayModel(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneModel(true); }
            }));
            content.addView(drawerItem(getString(R.string.item_scene_night),
                    sceneModelName(Prefs.getSceneNightModel(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneModel(false); }
            }));
            content.addView(drawerItem(getString(R.string.item_scene_night_start),
                    hhmm(Prefs.getSceneNightStart(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneTime(true); }
            }));
            content.addView(drawerItem(getString(R.string.item_scene_night_end),
                    hhmm(Prefs.getSceneNightEnd(this)), new View.OnClickListener() {
                @Override public void onClick(View v) { pickSceneTime(false); }
            }));
        }

        // ---------------------------------------------------------- 语言
        content.addView(drawerDivider());
        content.addView(sectionLabel(getString(R.string.section_language)));
        content.addView(drawerItem(getString(R.string.item_language),
                Lang.displayName(this, Prefs.getLang(this)), new View.OnClickListener() {
            @Override public void onClick(View v) { pickLanguage(); }
        }));

        // ---------------------------------------------------------- 其他
        content.addView(drawerDivider());
        content.addView(drawerItem(getString(R.string.item_snap),
                getString(R.string.item_snap_sub), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!PetService.isRunning()) {
                    Toast.makeText(SettingsActivity.this, R.string.toast_snap_need_pet, Toast.LENGTH_SHORT).show();
                    return;
                }
                sendService(PetService.ACTION_SNAP);
                finish();
            }
        }));

        content.addView(drawerItem(getString(R.string.item_reset_pos),
                getString(R.string.item_reset_pos_sub), new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.resetPos(SettingsActivity.this);
                Toast.makeText(SettingsActivity.this, R.string.toast_pos_reset, Toast.LENGTH_SHORT).show();
            }
        }));

        content.addView(drawerItem(getString(R.string.item_reset_all),
                getString(R.string.item_reset_all_sub), new View.OnClickListener() {
            @Override public void onClick(View v) { confirmResetAll(); }
        }));

        content.addView(drawerItem(getString(R.string.ai_title),
                getString(R.string.ai_subtitle), new View.OnClickListener() {
            @Override public void onClick(View v) {
                finish();
                try {
                    startActivity(new Intent(SettingsActivity.this, AiActivity.class));
                } catch (Throwable t) {
                    Toast.makeText(SettingsActivity.this, R.string.ai_title, Toast.LENGTH_SHORT).show();
                }
            }
        }));

        content.addView(drawerItem(getString(R.string.item_log),
                getString(R.string.item_log_sub), new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        }));

        content.addView(drawerItem(getString(R.string.item_update),
                getString(R.string.item_update_sub, Updater.currentVersion(this)), new View.OnClickListener() {
            @Override public void onClick(View v) { manualCheckUpdate(); }
        }));

        content.addView(drawerItem(getString(R.string.item_about),
                getString(R.string.item_about_sub), new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(SettingsActivity.this, AboutActivity.class));
                } catch (Throwable t) { showAbout(); }
            }
        }));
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

private TextView sectionLabel(String s) {
        TextView tv = text(s, 12, Theme.muted(this), true);
        tv.setPadding(dp(6), dp(8), dp(6), dp(8));
        return tv;
    }

private static String hhmm(int min) {
        int m = Math.max(0, Math.min(1439, min));
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60);
    }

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
                        if (isStart) Prefs.setSleepStart(SettingsActivity.this, v);
                        else Prefs.setSleepEnd(SettingsActivity.this, v);
                        if (Prefs.getSleepStart(SettingsActivity.this) == Prefs.getSleepEnd(SettingsActivity.this)) {
                            Toast.makeText(SettingsActivity.this,
                                    R.string.toast_sleep_range_invalid, Toast.LENGTH_SHORT).show();
                        }
                        buildSettings();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

private String sceneModelName(String id) {
        if (id == null || id.length() == 0) return getString(R.string.scene_none);
        Model m = ModelStore.find(this, id);
        if (m == null) return getString(R.string.scene_none);
        String name = m.displayName(this) + " · " + m.displaySkin(this);
        return name;
    }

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
                        if (day) Prefs.setSceneDayModel(SettingsActivity.this, id);
                        else Prefs.setSceneNightModel(SettingsActivity.this, id);
                        d.dismiss();
                        buildSettings();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    // ------------------------------------------------------------ 多宠物管理

    private void showPetManage() {
        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(this);
        final String[] names = new String[1 + ex.size()];
        Model mm = ModelStore.find(this, Prefs.getModel(this));
        names[0] = getString(R.string.pet_main) + " · "
                + (mm == null ? Prefs.getModel(this) : mm.displayName(this) + " " + mm.displaySkin(this));
        for (int i = 0; i < ex.size(); i++) {
            Prefs.ExtraPet p = ex.get(i);
            Model m = ModelStore.find(this, p.model);
            String nm = m == null ? p.model : m.displayName(this) + " " + m.displaySkin(this);
            names[1 + i] = nm + " · " + Math.round(p.scale * 100) + "%";
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.item_pet_manage)
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        showPetMenu(which - 1);   // -1 = 主宠物
                    }
                })
                .setNegativeButton(R.string.dialog_close, null)
                .show();
    }

    /** 某只宠物的管理菜单（idx = -1 主宠物；>=0 额外宠物下标） */
    private void showPetMenu(final int idx) {
        final boolean main = idx < 0;
        java.util.ArrayList<String> opts = new java.util.ArrayList<String>();
        if (!main) opts.add(getString(R.string.pet_menu_change_model));
        if (!main) opts.add(getString(R.string.pet_menu_size));
        opts.add(getString(R.string.pet_menu_reset_pos));
        if (!main) opts.add(getString(R.string.pet_menu_delete));
        final String[] arr = opts.toArray(new String[0]);

        new AlertDialog.Builder(this)
                .setTitle(main ? R.string.pet_main : R.string.section_multi)
                .setItems(arr, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String act = arr[which];
                        if (act.equals(getString(R.string.pet_menu_change_model))) {
                            pickExtraModel(idx);
                        } else if (act.equals(getString(R.string.pet_menu_size))) {
                            editExtraScale(idx);
                        } else if (act.equals(getString(R.string.pet_menu_reset_pos))) {
                            if (main) Prefs.resetPos(SettingsActivity.this);
                            else Prefs.resetExtraPos(SettingsActivity.this, idx);
                            if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                            Toast.makeText(SettingsActivity.this, R.string.toast_pos_reset, Toast.LENGTH_SHORT).show();
                        } else if (act.equals(getString(R.string.pet_menu_delete))) {
                            java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(SettingsActivity.this);
                            if (idx >= 0 && idx < ex.size()) {
                                ex.remove(idx);
                                Prefs.setExtraPets(SettingsActivity.this, ex);
                                buildSettings();
                                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                            }
                        }
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private void addExtraPet() {
        final java.util.List<Model> all = ModelStore.all(this);
        final String[] names = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Model m = all.get(i);
            names[i] = m.displayName(this) + " · " + m.displaySkin(this);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.item_pet_add)
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(SettingsActivity.this);
                        Prefs.ExtraPet p = new Prefs.ExtraPet();
                        p.model = all.get(which).id;
                        p.scale = 1f;
                        ex.add(p);
                        Prefs.setExtraPets(SettingsActivity.this, ex);
                        buildSettings();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private void pickExtraModel(final int idx) {
        final java.util.List<Model> all = ModelStore.all(this);
        final String[] names = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Model m = all.get(i);
            names[i] = m.displayName(this) + " · " + m.displaySkin(this);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.pet_menu_change_model)
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(SettingsActivity.this);
                        if (idx >= 0 && idx < ex.size()) {
                            ex.get(idx).model = all.get(which).id;
                            Prefs.setExtraPets(SettingsActivity.this, ex);
                            buildSettings();
                            if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                        }
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

    private void editExtraScale(final int idx) {
        java.util.List<Prefs.ExtraPet> ex = Prefs.getExtraPets(this);
        if (idx < 0 || idx >= ex.size()) return;
        final EditText et = new EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(Math.round(ex.get(idx).scale * 100)));
        new AlertDialog.Builder(this)
                .setTitle(R.string.pet_menu_size)
                .setView(et)
                .setPositiveButton(R.string.dialog_ok, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        int v;
                        try { v = Integer.parseInt(et.getText().toString().trim()); }
                        catch (Throwable t) { return; }
                        v = Math.max(40, Math.min(250, v));
                        java.util.List<Prefs.ExtraPet> l = Prefs.getExtraPets(SettingsActivity.this);
                        if (idx >= 0 && idx < l.size()) {
                            l.get(idx).scale = v / 100f;
                            Prefs.setExtraPets(SettingsActivity.this, l);
                            buildSettings();
                            if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                        }
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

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
                        if (isStart) Prefs.setSceneNightStart(SettingsActivity.this, v);
                        else Prefs.setSceneNightEnd(SettingsActivity.this, v);
                        buildSettings();
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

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
                        String old = Prefs.getLang(SettingsActivity.this);
                        String tag = tags[which];
                        if (tag.equals(old == null ? "" : old)) return;
                        Prefs.setLang(SettingsActivity.this, tag);
                        // recreate() 会重新走 attachBaseContext，语言立即生效
                        recreate();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
                .show();
    }

private void confirmResetAll() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_reset_all_title)
                .setMessage(R.string.dialog_reset_all_msg)
                .setPositiveButton(R.string.dialog_reset, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Prefs.resetAll(SettingsActivity.this);
                        buildSettings();
                        
                        if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
                        Toast.makeText(SettingsActivity.this, R.string.toast_reset_done, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.dialog_cancel, null)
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

private void addSeekRow(String title, final String suffix, final int max, int initial,
                            final float scale, final SeekBar.OnSeekBarChangeListener l) {
        addSeekRow(title, suffix, max, initial, scale, 0f, l);
    }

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

        content.addView(row);
    }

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
        content.addView(cb);
    }

private boolean hasCameraPermission() {
        return checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

private void requestCamera() {
        try {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 200);
        } catch (Throwable t) { }
    }

public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 200) {
            boolean ok = res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (ok) {
                Prefs.setFaceTrack(this, true);
                Toast.makeText(this, R.string.toast_face_on, Toast.LENGTH_SHORT).show();
                buildSettings();
                if (PetService.isRunning()) sendService(PetService.ACTION_RELOAD);
            } else {
                Toast.makeText(this, R.string.perm_camera_denied, Toast.LENGTH_LONG).show();
            }
        }
    }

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
                btnPause.setTextColor(paused[0] ? Theme.danger(SettingsActivity.this) : Theme.accent(SettingsActivity.this));
            }
        });
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); }
        });

        // 按当前过滤条件重载全文（必须先定义，下面的 chip 点击要用）
        final Runnable reload = new Runnable() {
            @Override public void run() {
                final String f0 = filter[0];
                LogCat.readAsync(SettingsActivity.this, new LogCat.Callback() {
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
                        g2.setColor(on ? Theme.accent(SettingsActivity.this) : Theme.divider(SettingsActivity.this));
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

private void manualCheckUpdate() {
        Toast.makeText(this, R.string.toast_checking_update, Toast.LENGTH_SHORT).show();
        Updater.check(this, new Updater.Callback() {
            @Override public void onResult(final Updater.UpdateInfo info) {
                if (isFinishing()) return;
                if (info == null) {
                    // 已是最新版本：轻提示即可，不用弹窗打断
                    Toast.makeText(SettingsActivity.this,
                            getString(R.string.toast_latest_version,
                                    Updater.currentVersion(SettingsActivity.this)),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                showUpdateDialog(info, false);
            }
        });
    }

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
                        Updater.openDownload(SettingsActivity.this, info);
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
                    Updater.openDownload(SettingsActivity.this, null);
                }
            });
        }
        b.show();
    }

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

private void sendService(String action) {
        Intent it = new Intent(this, PetService.class).setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(it);
            else startService(it);
        } catch (Throwable t) {
            try { startService(it); } catch (Throwable t2) { }
        }
    }
}
