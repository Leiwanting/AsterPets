package com.laevatain.aster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 关于页面。
 *
 * 布局参考 Kazumi：大标题 + 版本 + 一句话描述 + 操作按钮 + 分组列表。
 */
public class AboutActivity extends Activity {

    private static final String REPO = "https://github.com/Leiwanting/AsterPets";
    private static final String ISSUES = REPO + "/issues";
    private static final String TELEGRAM = "https://t.me/AsterPets";
    private static final String QQ_GROUP = "858520095";
    private static final String LICENSE_URL = REPO + "/blob/main/LICENSE";
    private static final String CONTRIBUTING = REPO + "/blob/main/CONTRIBUTING.md";
    private static final String THIRD_PARTY = REPO + "/blob/main/THIRD-PARTY.md";

    // 颜色统一走 Theme，随深色模式切换（不再用 static final 硬编码）
    private int ink()   { return Theme.ink(this); }
    private int muted() { return Theme.muted(this); }
    private int accent(){ return Theme.accent(this); }
    private int accentSoft() { return Theme.accentSoft(this); }
    private int card()  { return Theme.card(this); }

    private LinearLayout content;

    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(Lang.wrap(newBase));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        content = findViewById(R.id.aboutContent);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        buildHeader();
        buildActions();
        buildSection(getString(R.string.about_section_project), new Item[]{
                new Item(R.drawable.ic_code, getString(R.string.about_source), REPO),
                new Item(R.drawable.ic_globe, getString(R.string.about_homepage), REPO),
                new Item(R.drawable.ic_bug, getString(R.string.about_issues), ISSUES),
                new Item(R.drawable.ic_telegram, "Telegram", TELEGRAM),
                new Item(R.drawable.ic_qq, getString(R.string.about_qq_group), null, getString(R.string.about_qq_hint))
        });
        buildSection(getString(R.string.about_section_opensource), new Item[]{
                new Item(R.drawable.ic_contribute, getString(R.string.about_contributing), CONTRIBUTING),
                new Item(R.drawable.ic_heart, getString(R.string.about_thanks), null, null, Item.THANKS),
                new Item(R.drawable.ic_license, getString(R.string.about_license), LICENSE_URL),
                new Item(R.drawable.ic_doc, getString(R.string.about_third_party), null, null, Item.THIRD_PARTY)
        });

        buildFooter();
    }

    // ---------------------------------------------------------------- 头部

    private void buildHeader() {
        TextView title = new TextView(this);
        title.setText("AsterPets");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        title.setTextColor(accent());
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        content.addView(title);

        String ver = Updater.currentVersion(this);
        int code = 0;
        try {
            code = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Throwable t) { }

        TextView verTv = new TextView(this);
        verTv.setText(ver + " (" + code + ")");
        verTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        verTv.setTextColor(muted());
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(6);
        content.addView(verTv, vlp);

        TextView desc = new TextView(this);
        desc.setText(getString(R.string.about_desc));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        desc.setTextColor(ink());
        desc.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(14);
        content.addView(desc, dlp);
    }

    // ---------------------------------------------------------------- 按钮

    private void buildActions() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(18);
        content.addView(row, rlp);

        // 检查更新（实心按钮）
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(18), dp(11), dp(20), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(accent());
        btn.setBackground(bg);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_refresh);
        icon.setColorFilter(Color.WHITE);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
        ilp.rightMargin = dp(8);
        btn.addView(icon, ilp);

        TextView bt = new TextView(this);
        bt.setText(R.string.about_check_update);
        bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bt.setTextColor(Color.WHITE);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        btn.addView(bt);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(); }
        });
        row.addView(btn);

        // 更新日志（文字按钮）
        TextView log = new TextView(this);
        log.setText(R.string.about_changelog);
        log.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        log.setTextColor(ink());
        log.setPadding(dp(18), dp(11), dp(18), dp(11));
        log.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openUrl(REPO + "/releases");
            }
        });
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.leftMargin = dp(6);
        row.addView(log, llp);
    }

    // ---------------------------------------------------------------- 列表

    private static class Item {
        /** 内部弹窗类型，避免用标题文字做判断（切换语言后会失配） */
        static final int NONE = 0;
        static final int THANKS = 1;
        static final int THIRD_PARTY = 2;

        final int icon;
        final String title;
        final String url;
        final String hint;
        final int internal;

        Item(int icon, String title, String url) {
            this(icon, title, url, null, NONE);
        }

        Item(int icon, String title, String url, String hint) {
            this(icon, title, url, hint, NONE);
        }

        Item(int icon, String title, String url, String hint, int internal) {
            this.icon = icon;
            this.title = title;
            this.url = url;
            this.hint = hint;
            this.internal = internal;
        }
    }

    private void buildSection(String name, Item[] items) {
        TextView label = new TextView(this);
        label.setText(name);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setTextColor(muted());
        label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(26);
        lp.bottomMargin = dp(10);
        lp.leftMargin = dp(4);
        content.addView(label, lp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(card());
        card.setBackground(bg);
        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < items.length; i++) {
            final Item it = items[i];
            card.addView(row(it));
            if (i < items.length - 1) {
                View line = new View(this);
                line.setBackgroundColor(Theme.divider(this));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.7f)));
                llp.leftMargin = dp(58);
                card.addView(line, llp);
            }
        }
    }

    private View row(final Item it) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(14), dp(14), dp(14));
        r.setBackgroundColor(0x00000000);

        // 图标（圆角底色）
        LinearLayout iconBox = new LinearLayout(this);
        iconBox.setGravity(Gravity.CENTER);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setCornerRadius(dp(11));
        ibg.setColor(accentSoft());
        iconBox.setBackground(ibg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(it.icon);
        iv.setColorFilter(accent());
        iconBox.addView(iv, new LinearLayout.LayoutParams(dp(19), dp(19)));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
        ilp.rightMargin = dp(14);
        r.addView(iconBox, ilp);

        TextView tv = new TextView(this);
        tv.setText(it.title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTextColor(ink());
        r.addView(tv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView arrow = new ImageView(this);
        arrow.setImageResource(it.internal != Item.NONE ? R.drawable.ic_chevron : R.drawable.ic_open);
        arrow.setColorFilter(Theme.iconArrow(this));
        r.addView(arrow, new LinearLayout.LayoutParams(dp(16), dp(16)));

        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (it.internal != Item.NONE) {
                    if (it.internal == Item.THANKS) showThanks();
                    else showThirdParty();
                    return;
                }
                if (it.hint != null) {
                    /**
                     * QQ 群：显示群号并提供复制。
                     *
                     * 不做「一键加群」跳转 —— QQ 的加群 URL scheme 在各版本
                     * 差异很大（tim://、mqqapi://、qun.qq.com），部分机型
                     * 会直接失败或跳到应用商店。复制群号更可靠。
                     */
                    new AlertDialog.Builder(AboutActivity.this)
                            .setTitle(R.string.about_qq_dialog_title)
                            .setMessage(getString(R.string.about_qq_dialog_msg, QQ_GROUP))
                            .setPositiveButton(R.string.about_copy_qq, new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    try {
                                        android.content.ClipboardManager cm =
                                                (android.content.ClipboardManager)
                                                        getSystemService(CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(android.content.ClipData
                                                .newPlainText(getString(R.string.clip_qq_label), QQ_GROUP));
                                        Toast.makeText(AboutActivity.this,
                                                getString(R.string.about_copied, QQ_GROUP),
                                                Toast.LENGTH_SHORT).show();
                                    } catch (Throwable t) {
                                        Toast.makeText(AboutActivity.this,
                                                R.string.about_copy_failed, Toast.LENGTH_SHORT).show();
                                    }
                                }
                            })
                            .setNegativeButton(R.string.dialog_close, null)
                            .show();
                    return;
                }
                openUrl(it.url);
            }
        });
        return r;
    }

    // ---------------------------------------------------------------- 弹窗

    private void showThanks() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.about_thanks)
                .setMessage(R.string.about_thanks_body)
                .setPositiveButton(R.string.dialog_close, null)
                .show();
    }

    /**
     * 打包进 APK 的许可证文本（与仓库根目录 {@code licenses/} 同源，构建时由
     * build.sh 一并打进去）。顺序即弹窗里的显示顺序。
     */
    private static final String[][] LOCAL_LICENSES = {
            {"Spine-Runtimes-License-Agreement.txt", "Spine Runtimes License"},
            {"UnRAR-License.txt", "junrar · UnRAR License"},
            {"MIT-PixiJS.txt", "PixiJS · MIT License"},
            {"MIT-pixi-live2d-display.txt", "pixi-live2d-display · MIT License"},
            {"Live2D-Cubism-Core-NOTICE.txt", "Live2D Cubism Core · Notice"}
    };

    private void showThirdParty() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.about_third_party)
                .setMessage(R.string.about_third_party_body)
                .setPositiveButton(R.string.dialog_close, null)
                .setNeutralButton(R.string.about_view_details, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        showLicenseList();
                    }
                })
                .show();
    }

    /** 应用内附带的许可证全文列表 */
    private void showLicenseList() {
        final java.util.ArrayList<String> files = new java.util.ArrayList<String>();
        final java.util.ArrayList<String> titles = new java.util.ArrayList<String>();
        for (String[] e : LOCAL_LICENSES) {
            if (assetExists("licenses/" + e[0])) {
                files.add(e[0]);
                titles.add(e[1]);
            }
        }
        if (files.isEmpty()) {
            // 老构造物没有打包 licenses/ 时退回线上文档
            openUrl(THIRD_PARTY);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.about_third_party)
                .setItems(titles.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        showLicense(files.get(which), titles.get(which));
                    }
                })
                .setPositiveButton(R.string.dialog_close, null)
                .setNeutralButton(R.string.about_view_details, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        openUrl(THIRD_PARTY);
                    }
                })
                .show();
    }

    private boolean assetExists(String path) {
        java.io.InputStream in = null;
        try {
            in = getAssets().open(path);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable t) { }
        }
    }

    /** 用可滚动的等宽文本展示一份许可证原文 */
    private void showLicense(String file, String title) {
        String text;
        java.io.InputStream in = null;
        try {
            in = getAssets().open("licenses/" + file);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            text = new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            Toast.makeText(this, R.string.about_open_failed, Toast.LENGTH_SHORT).show();
            return;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable t) { }
        }

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(ink());
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(dp(20), dp(6), dp(20), dp(6));
        tv.setTextIsSelectable(true);

        ScrollView sv = new ScrollView(this);
        sv.addView(tv, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton(R.string.dialog_close, null)
                .show();
    }

    private void checkUpdate() {
        Toast.makeText(this, R.string.toast_checking_update, Toast.LENGTH_SHORT).show();
        Updater.check(this, new Updater.Callback() {
            @Override public void onResult(final Updater.UpdateInfo info) {
                if (isFinishing()) return;
                if (info == null) {
                    // 已是最新版本：轻提示即可，不用弹窗打断
                    Toast.makeText(AboutActivity.this,
                            getString(R.string.toast_latest_version,
                                    Updater.currentVersion(AboutActivity.this)),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                String size = info.size > 0
                        ? getString(R.string.update_size, info.size / 1024.0 / 1024.0)
                        : "";
                String notes = info.notes == null ? "" : info.notes.trim();
                if (notes.length() > 800) notes = notes.substring(0, 800) + "…";
                new AlertDialog.Builder(AboutActivity.this)
                        .setTitle(getString(R.string.about_new_version_title, info.version))
                        .setMessage(getString(R.string.about_update_msg,
                                Updater.currentVersion(AboutActivity.this), info.version, size, notes))
                        .setPositiveButton(R.string.btn_update_now, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                Updater.openDownload(AboutActivity.this, info);
                            }
                        })
                        .setNegativeButton(R.string.btn_later, null)
                        .show();
            }
        });
    }

    // ---------------------------------------------------------------- 尾部

    private void buildFooter() {
        TextView f = new TextView(this);
        f.setText(R.string.about_footer);
        f.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        f.setTextColor(Theme.faint(this));
        f.setGravity(Gravity.CENTER);
        f.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(32);
        content.addView(f, lp);
    }

    // ---------------------------------------------------------------- 工具

    private void openUrl(String url) {
        if (url == null) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Toast.makeText(this, R.string.about_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
