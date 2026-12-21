package com.laevatain.aster;

import android.app.Activity;
import android.app.AlertDialog;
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

    private static final int INK = 0xFF14171F;
    private static final int MUTED = 0xFF8A8F9C;
    private static final int ACCENT = 0xFF3B6CFF;
    private static final int ACCENT_SOFT = 0xFFEEF4FF;
    private static final int CARD = 0xFFFFFFFF;

    private LinearLayout content;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        content = findViewById(R.id.aboutContent);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        buildHeader();
        buildActions();
        buildSection("项目", new Item[]{
                new Item(R.drawable.ic_code, "源代码", REPO),
                new Item(R.drawable.ic_globe, "项目主页", REPO),
                new Item(R.drawable.ic_bug, "问题反馈", ISSUES),
                new Item(R.drawable.ic_telegram, "Telegram", TELEGRAM),
                new Item(R.drawable.ic_qq, "QQ 群", null, "点击查看群号")
        });
        buildSection("开源", new Item[]{
                new Item(R.drawable.ic_contribute, "贡献指南", CONTRIBUTING),
                new Item(R.drawable.ic_heart, "致谢", null, null, true),
                new Item(R.drawable.ic_license, "AGPL-3.0 许可证", LICENSE_URL),
                new Item(R.drawable.ic_doc, "第三方许可证", null, null, true)
        });

        buildFooter();
    }

    // ---------------------------------------------------------------- 头部

    private void buildHeader() {
        TextView title = new TextView(this);
        title.setText("AsterPets");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        title.setTextColor(ACCENT);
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
        verTv.setTextColor(MUTED);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(6);
        content.addView(verTv, vlp);

        TextView desc = new TextView(this);
        desc.setText("简约风格的 Android 桌面宠物\n支持明日方舟 Spine 模型与 Live2D");
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        desc.setTextColor(INK);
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
        bg.setColor(ACCENT);
        btn.setBackground(bg);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_refresh);
        icon.setColorFilter(Color.WHITE);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(18), dp(18));
        ilp.rightMargin = dp(8);
        btn.addView(icon, ilp);

        TextView bt = new TextView(this);
        bt.setText("检查更新");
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
        log.setText("更新日志");
        log.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        log.setTextColor(INK);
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
        final int icon;
        final String title;
        final String url;
        final String hint;
        final boolean internal;

        Item(int icon, String title, String url) {
            this(icon, title, url, null, false);
        }

        Item(int icon, String title, String url, String hint) {
            this(icon, title, url, hint, false);
        }

        Item(int icon, String title, String url, String hint, boolean internal) {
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
        label.setTextColor(MUTED);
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
        bg.setColor(CARD);
        card.setBackground(bg);
        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < items.length; i++) {
            final Item it = items[i];
            card.addView(row(it));
            if (i < items.length - 1) {
                View line = new View(this);
                line.setBackgroundColor(0xFFF0F2F7);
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
        ibg.setColor(ACCENT_SOFT);
        iconBox.setBackground(ibg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(it.icon);
        iv.setColorFilter(ACCENT);
        iconBox.addView(iv, new LinearLayout.LayoutParams(dp(19), dp(19)));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
        ilp.rightMargin = dp(14);
        r.addView(iconBox, ilp);

        TextView tv = new TextView(this);
        tv.setText(it.title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTextColor(INK);
        r.addView(tv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView arrow = new ImageView(this);
        arrow.setImageResource(it.internal ? R.drawable.ic_chevron : R.drawable.ic_open);
        arrow.setColorFilter(0xFFB8BDC9);
        r.addView(arrow, new LinearLayout.LayoutParams(dp(16), dp(16)));

        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (it.internal) {
                    if ("致谢".equals(it.title)) showThanks();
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
                            .setTitle("QQ 交流群")
                            .setMessage("群号：" + QQ_GROUP + "\n\n"
                                    + "可在 QQ 里搜索群号加入，或点「复制群号」。")
                            .setPositiveButton("复制群号", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    try {
                                        android.content.ClipboardManager cm =
                                                (android.content.ClipboardManager)
                                                        getSystemService(CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(android.content.ClipData
                                                .newPlainText("QQ群号", QQ_GROUP));
                                        Toast.makeText(AboutActivity.this,
                                                "已复制 " + QQ_GROUP, Toast.LENGTH_SHORT).show();
                                    } catch (Throwable t) {
                                        Toast.makeText(AboutActivity.this,
                                                "复制失败，请手动记录", Toast.LENGTH_SHORT).show();
                                    }
                                }
                            })
                            .setNegativeButton("关闭", null)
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
        String txt =
                "本项目的实现离不开这些开源项目：\n\n" +
                "· spine-webgl — Spine 3.8 WebGL 运行时\n" +
                "· PixiJS 6.5 — 2D 渲染引擎\n" +
                "· Live2D Cubism SDK 5.1 — Live2D 运行时\n" +
                "· pixi-live2d-display — Live2D 与 Pixi 的桥接\n" +
                "· MediaPipe FaceLandmarker — 人脸关键点检测\n" +
                "· Apache Commons Compress — 解压 zip/7z/tar\n" +
                "· junrar — RAR / RAR5 解压\n" +
                "· XZ for Java — xz 解压\n\n" +
                "模型资源来自明日方舟，版权归鹰角网络所有。";
        new AlertDialog.Builder(this)
                .setTitle("致谢")
                .setMessage(txt)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void showThirdParty() {
        String txt =
                "spine-webgl — Spine Runtimes License\n" +
                "PixiJS — MIT License\n" +
                "Live2D Cubism SDK — Live2D Proprietary Software License\n" +
                "pixi-live2d-display — MIT License\n" +
                "MediaPipe — Apache License 2.0\n" +
                "Apache Commons Compress — Apache License 2.0\n" +
                "junrar — UnRAR License\n" +
                "XZ for Java — Public Domain\n" +
                "slf4j — MIT License\n\n" +
                "完整许可证文本见仓库 THIRD-PARTY.md。";
        new AlertDialog.Builder(this)
                .setTitle("第三方许可证")
                .setMessage(txt)
                .setPositiveButton("关闭", null)
                .setNeutralButton("查看详情", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        openUrl(THIRD_PARTY);
                    }
                })
                .show();
    }

    private void checkUpdate() {
        Toast.makeText(this, "正在检查更新…", Toast.LENGTH_SHORT).show();
        Updater.check(this, new Updater.Callback() {
            @Override public void onResult(final Updater.UpdateInfo info) {
                if (isFinishing()) return;
                if (info == null) {
                    new AlertDialog.Builder(AboutActivity.this)
                            .setTitle("已是最新版本")
                            .setMessage("当前版本 v" + Updater.currentVersion(AboutActivity.this)
                                    + "，没有可用的更新。")
                            .setPositiveButton("好", null)
                            .show();
                    return;
                }
                String size = info.size > 0
                        ? String.format(java.util.Locale.US, "（%.1f MB）", info.size / 1024.0 / 1024.0)
                        : "";
                String notes = info.notes == null ? "" : info.notes.trim();
                if (notes.length() > 800) notes = notes.substring(0, 800) + "…";
                new AlertDialog.Builder(AboutActivity.this)
                        .setTitle("发现新版本 v" + info.version)
                        .setMessage("当前 v" + Updater.currentVersion(AboutActivity.this)
                                + "  →  v" + info.version + size + "\n\n" + notes)
                        .setPositiveButton("立即更新", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                Updater.openDownload(AboutActivity.this, info);
                            }
                        })
                        .setNegativeButton("稍后", null)
                        .show();
            }
        });
    }

    // ---------------------------------------------------------------- 尾部

    private void buildFooter() {
        TextView f = new TextView(this);
        f.setText("Copyright © 2025 Laevatain\nAGPL-3.0-only");
        f.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        f.setTextColor(0xFFB0B5C1);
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
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
