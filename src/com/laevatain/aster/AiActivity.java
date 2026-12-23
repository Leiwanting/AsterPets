package com.laevatain.aster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;

/**
 * AI 碎念设置页。
 *
 * <p>四块内容：
 * <ol>
 *   <li>总开关</li>
 *   <li>API 配置（Base URL / 模型 / API Key）+ 测试连接</li>
 *   <li>触发方式（不定时 / 固定间隔 / 仅轻点）+ 间隔与停留时长</li>
 *   <li>人设（导入 md/txt/yml/yaml/json/toml 或直接输入）</li>
 * </ol>
 *
 * <p>API Key 走 {@link SecretStore}（Keystore 加密），界面上不显示明文，
 * 已配置时只显示「已配置」。
 */
public class AiActivity extends Activity {

    private static final int REQ_PICK_PERSONA = 201;

    private LinearLayout content;
    private TextView statusTv;
    private EditText personaEdit;

    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(Lang.wrap(newBase));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ai);

        content = findViewById(R.id.aiContent);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        buildHeader();
        buildEnable();
        buildApi();
        buildTrigger();
        buildPersona();
        buildFooter();

        // 返回时让桌宠重新读取配置
        setResult(RESULT_OK);
    }

    // ---------------------------------------------------------------- 头部

    private void buildHeader() {
        TextView title = new TextView(this);
        title.setText(R.string.ai_title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        title.setTextColor(Theme.accent(this));
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        content.addView(title);

        TextView sub = text(getString(R.string.ai_subtitle), 13, Theme.muted(this), false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        content.addView(sub, lp);
    }

    // ---------------------------------------------------------------- 总开关

    private void buildEnable() {
        CheckBox cb = new CheckBox(this);
        cb.setText(R.string.ai_enable);
        cb.setTextColor(Theme.ink(this));
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        cb.setChecked(AiConfig.isEnabled(this));
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                AiConfig.setEnabled(AiActivity.this, v);
                if (!v) {
                    AiClient.clearCache();
                } else if (AiConfig.isReady(AiActivity.this)) {
                    // 打开就预热一批
                    AiClient.refillAsync(AiActivity.this, null);
                }
                if (!v) AiClient.clearCache();
            }
        });
        content.addView(cb);

        content.addView(hint(getString(R.string.ai_enable_sub)));
    }

    // ---------------------------------------------------------------- API

    private void buildApi() {
        content.addView(sectionLabel(getString(R.string.ai_section_api)));

        // Base URL
        final EditText base = field(AiConfig.getBaseUrl(this),
                getString(R.string.ai_base_url_hint), false);
        content.addView(labeled(getString(R.string.ai_base_url), base));
        base.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    AiConfig.setBaseUrl(AiActivity.this, base.getText().toString());
                    AiClient.clearCache();
                }
            }
        });

        // 模型
        final EditText model = field(AiConfig.getModel(this),
                getString(R.string.ai_model_hint), false);
        content.addView(labeled(getString(R.string.ai_model), model));
        model.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    AiConfig.setModel(AiActivity.this, model.getText().toString());
                    AiClient.clearCache();
                }
            }
        });

        // API Key —— 不回显明文
        final boolean hadKey = AiConfig.hasApiKey(this);
        final EditText key = field("", getString(hadKey
                ? R.string.ai_api_key_set : R.string.ai_api_key_hint), true);
        content.addView(labeled(getString(R.string.ai_api_key), key));
        key.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    String k = key.getText().toString().trim();
                    if (k.length() > 0) {
                        AiConfig.setApiKey(AiActivity.this, k);
                        key.setText("");
                        key.setHint(getString(R.string.ai_api_key_set));
                        AiClient.clearCache();
                    }
                }
            }
        });

        content.addView(hint(getString(R.string.ai_key_optional)));
        content.addView(hint(getString(R.string.ai_api_key_hint)));

        // 自定义请求头 —— 聚合网关常需要（New-Api-User / X-Api-Key / HTTP-Referer 等）
        final EditText headers = new EditText(this);
        headers.setText(AiConfig.getHeaders(this));
        headers.setHint(R.string.ai_headers_hint);
        headers.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        headers.setTextColor(Theme.ink(this));
        headers.setHintTextColor(Theme.faint(this));
        headers.setGravity(Gravity.TOP | Gravity.START);
        headers.setMinLines(3);
        headers.setMaxLines(8);
        headers.setPadding(dp(12), dp(9), dp(12), dp(9));
        headers.setBackground(rounded(Theme.field(this), 10, Theme.line(this)));
        headers.setTypeface(android.graphics.Typeface.MONOSPACE);
        content.addView(labeled(getString(R.string.ai_headers), headers));
        headers.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    AiConfig.setHeaders(AiActivity.this, headers.getText().toString());
                    AiClient.clearCache();
                }
            }
        });
        content.addView(hint(getString(R.string.ai_headers_note)));

        // 测试连接 + 清除密钥
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(4));

        final TextView test = button(getString(R.string.ai_test));
        test.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // 先把输入框里还没失焦的内容存掉
                AiConfig.setBaseUrl(AiActivity.this, base.getText().toString());
                AiConfig.setModel(AiActivity.this, model.getText().toString());
                AiConfig.setHeaders(AiActivity.this, headers.getText().toString());
                String k = key.getText().toString().trim();
                if (k.length() > 0) {
                    AiConfig.setApiKey(AiActivity.this, k);
                    key.setText("");
                    key.setHint(getString(R.string.ai_api_key_set));
                }
                if (!AiConfig.isReady(AiActivity.this)) {
                    Toast.makeText(AiActivity.this, R.string.ai_err_not_configured,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                test.setText(R.string.ai_testing);
                test.setEnabled(false);
                AiClient.testAsync(AiActivity.this, new AiClient.Callback() {
                    @Override public void onDone(final boolean ok, final String msg) {
                        runOnUiThread(new Runnable() { @Override public void run() {
                            test.setText(R.string.ai_test);
                            test.setEnabled(true);
                            String m = msg == null ? "" : msg;
                            if (m.length() > 60) m = m.substring(0, 60) + "…";
                            new AlertDialog.Builder(AiActivity.this)
                                    .setTitle(ok ? R.string.ai_test : R.string.ai_test_fail)
                                    .setMessage(ok ? getString(R.string.ai_test_ok, m)
                                                   : getString(R.string.ai_test_fail, m))
                                    .setPositiveButton(R.string.dialog_close, null)
                                    .show();
                        }});
                    }
                });
            }
        });
        row.addView(test);

        TextView clear = button(getString(R.string.ai_clear_key));
        clear.setTextColor(Theme.danger(this));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                AiConfig.setApiKey(AiActivity.this, "");
                key.setText("");
                key.setHint(getString(R.string.ai_api_key_hint));
                AiClient.clearCache();
                Toast.makeText(AiActivity.this, R.string.ai_clear_key, Toast.LENGTH_SHORT).show();
            }
        });
        row.addView(clear);
        content.addView(row);

        content.addView(hint(getString(R.string.ai_note_lan)));
    }

    // ---------------------------------------------------------------- 触发

    private void buildTrigger() {
        content.addView(sectionLabel(getString(R.string.ai_section_trigger)));

        final String[] names = {
                getString(R.string.ai_mode_random),
                getString(R.string.ai_mode_fixed),
                getString(R.string.ai_mode_tap),
        };
        final int[] modes = { AiConfig.MODE_RANDOM, AiConfig.MODE_FIXED, AiConfig.MODE_TAP };

        int cur = 0;
        int saved = AiConfig.getMode(this);
        for (int i = 0; i < modes.length; i++) if (modes[i] == saved) cur = i;

        final LinearLayout detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);

        // 单选：直接用三个可点的行
        final LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        final TextView[] rows = new TextView[modes.length];
        for (int i = 0; i < modes.length; i++) {
            final int idx = i;
            final TextView t = text(names[i], 14, Theme.ink(this), i == cur);
            t.setPadding(dp(10), dp(10), dp(10), dp(10));
            t.setBackground(rounded(i == cur ? Theme.accentSoft(this) : Theme.transparent(this),
                    10, i == cur ? Theme.accent(this) : Theme.line(this)));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    AiConfig.setMode(AiActivity.this, modes[idx]);
                    for (int j = 0; j < rows.length; j++) {
                        boolean on = (j == idx);
                        rows[j].setTypeface(null, on
                                ? android.graphics.Typeface.BOLD
                                : android.graphics.Typeface.NORMAL);
                        rows[j].setBackground(rounded(on ? Theme.accentSoft(AiActivity.this)
                                : Theme.transparent(AiActivity.this), 10,
                                on ? Theme.accent(AiActivity.this) : Theme.line(AiActivity.this)));
                    }
                    rebuildTriggerDetail(detail);
                }
            });
            rows[i] = t;
            group.addView(t);
        }
        content.addView(group);

        rebuildTriggerDetail(detail);
        content.addView(detail);

        // 每句停留时长（三种模式都适用）
        content.addView(numberRow(getString(R.string.ai_show_sec),
                AiConfig.getShowSec(this), 2, 30, new OnNumber() {
            @Override public void onValue(int v) { AiConfig.setShowSec(AiActivity.this, v); }
        }));

        // 语音朗读（系统 TTS）
        CheckBox tts = new CheckBox(this);
        tts.setText(R.string.ai_tts_enable);
        tts.setTextColor(Theme.ink(this));
        tts.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tts.setChecked(Prefs.getAiTts(this));
        tts.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                Prefs.setAiTts(AiActivity.this, v);
                if (v) {
                    // 试听一句，立刻知道有没有声音
                    try { Tts.speak(AiActivity.this, getString(R.string.ai_tts_enable)); } catch (Throwable t) { }
                } else {
                    try { Tts.stop(); } catch (Throwable t) { }
                }
            }
        });
        content.addView(tts);

        content.addView(numberRow(getString(R.string.ai_tts_rate),
                Math.round(Prefs.getAiTtsRate(this) * 100f), 50, 200, new OnNumber() {
            @Override public void onValue(int v) { Prefs.setAiTtsRate(AiActivity.this, v / 100f); }
        }));
    }

    private interface OnNumber { void onValue(int v); }

    /** 按当前模式重建间隔设置区 */
    private void rebuildTriggerDetail(LinearLayout holder) {
        holder.removeAllViews();
        int mode = AiConfig.getMode(this);
        if (mode == AiConfig.MODE_RANDOM) {
            holder.addView(numberRow(getString(R.string.ai_min_sec),
                    AiConfig.getMinSec(this), 10, 3600, new OnNumber() {
                @Override public void onValue(int v) { AiConfig.setMinSec(AiActivity.this, v); }
            }));
            holder.addView(numberRow(getString(R.string.ai_max_sec),
                    AiConfig.getMaxSec(this), 10, 3600, new OnNumber() {
                @Override public void onValue(int v) { AiConfig.setMaxSec(AiActivity.this, v); }
            }));
        } else if (mode == AiConfig.MODE_FIXED) {
            holder.addView(numberRow(getString(R.string.ai_fixed_sec),
                    AiConfig.getFixedSec(this), 10, 7200, new OnNumber() {
                @Override public void onValue(int v) { AiConfig.setFixedSec(AiActivity.this, v); }
            }));
        }
    }

    // ---------------------------------------------------------------- 人设

    private void buildPersona() {
        content.addView(sectionLabel(getString(R.string.ai_section_persona)));
        content.addView(hint(getString(R.string.ai_persona_hint)));

        statusTv = text("", 12, Theme.muted(this), false);
        statusTv.setPadding(dp(2), dp(4), dp(2), dp(4));
        content.addView(statusTv);

        personaEdit = new EditText(this);
        personaEdit.setText(AiConfig.getPersona(this));
        personaEdit.setHint(R.string.ai_persona_hint);
        personaEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        personaEdit.setTextColor(Theme.ink(this));
        personaEdit.setHintTextColor(Theme.faint(this));
        personaEdit.setGravity(Gravity.TOP | Gravity.START);
        personaEdit.setMinLines(4);
        personaEdit.setMaxLines(10);
        personaEdit.setPadding(dp(12), dp(10), dp(12), dp(10));
        personaEdit.setBackground(rounded(Theme.field(this), 12, Theme.line(this)));
        personaEdit.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    AiConfig.setPersona(AiActivity.this, personaEdit.getText().toString());
                    AiConfig.setPersonaName(AiActivity.this, "");
                    AiClient.clearCache();     // 人设变了，旧句子作废
                    updatePersonaStatus();
                }
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(6);
        content.addView(personaEdit, plp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(4));

        TextView imp = button(getString(R.string.ai_persona_import));
        imp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickPersona(); }
        });
        row.addView(imp);

        TextView clr = button(getString(R.string.ai_persona_clear));
        clr.setTextColor(Theme.danger(this));
        clr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                personaEdit.setText("");
                AiConfig.setPersona(AiActivity.this, "");
                AiConfig.setPersonaName(AiActivity.this, "");
                AiClient.clearCache();
                updatePersonaStatus();
            }
        });
        row.addView(clr);
        content.addView(row);

        updatePersonaStatus();
    }

    private void updatePersonaStatus() {
        String p = personaEdit.getText().toString();
        String name = AiConfig.getPersonaName(this);
        if (p.trim().length() == 0) {
            statusTv.setText(R.string.ai_persona_empty);
        } else if (name != null && name.length() > 0) {
            statusTv.setText(getString(R.string.ai_persona_imported, name)
                    + " · " + getString(R.string.ai_persona_chars, p.length()));
        } else {
            statusTv.setText(getString(R.string.ai_persona_chars, p.length()));
        }
    }

    private void pickPersona() {
        try {
            Intent it = new Intent(Intent.ACTION_GET_CONTENT);
            it.setType("*/*");
            it.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(it, getString(R.string.ai_persona_import)),
                    REQ_PICK_PERSONA);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.import_no_picker, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK_PERSONA || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        new Thread(new Runnable() {
            @Override public void run() {
                String name = "persona";
                String text = null;
                String err = null;
                InputStream in = null;
                try {
                    Cursor c = getContentResolver().query(uri, null, null, null, null);
                    if (c != null) {
                        int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                        if (i >= 0 && c.moveToFirst()) name = c.getString(i);
                        c.close();
                    }
                    String lower = name.toLowerCase();
                    if (!(lower.endsWith(".md") || lower.endsWith(".txt")
                            || lower.endsWith(".yml") || lower.endsWith(".yaml")
                            || lower.endsWith(".json") || lower.endsWith(".toml"))) {
                        err = getString(R.string.ai_err_bad_format);
                    } else {
                        in = getContentResolver().openInputStream(uri);
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        text = AiClient.parsePersona(name, new String(bo.toByteArray(), "UTF-8"));
                    }
                } catch (Throwable t) {
                    err = getString(R.string.ai_err_read_file, String.valueOf(t.getMessage()));
                } finally {
                    if (in != null) try { in.close(); } catch (Throwable t) { }
                }
                final String fName = name, fText = text, fErr = err;
                runOnUiThread(new Runnable() { @Override public void run() {
                    if (fErr != null) {
                        Toast.makeText(AiActivity.this, fErr, Toast.LENGTH_LONG).show();
                        return;
                    }
                    personaEdit.setText(fText);
                    AiConfig.setPersona(AiActivity.this, fText);
                    AiConfig.setPersonaName(AiActivity.this, fName);
                    AiClient.clearCache();
                    updatePersonaStatus();
                }});
            }
        }).start();
    }

    // ---------------------------------------------------------------- 尾部

    private void buildFooter() {
        TextView f = text(getString(R.string.ai_note_lan), 11, Theme.faint(this), false);
        f.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(24);
        content.addView(f, lp);
    }

    // ---------------------------------------------------------------- 控件

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView sectionLabel(String s) {
        TextView tv = text(s, 12, Theme.muted(this), true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(22);
        lp.bottomMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView hint(String s) {
        TextView tv = text(s, 11, Theme.faint(this), false);
        tv.setPadding(dp(2), dp(2), dp(2), dp(6));
        return tv;
    }

    private TextView button(String s) {
        TextView tv = text(s, 13, Theme.accent(this), true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(9), dp(16), dp(9));
        tv.setBackground(rounded(Theme.accentPressed(this), 18, Theme.accentLine(this)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private EditText field(String value, String hintText, boolean password) {
        EditText et = new EditText(this);
        et.setText(value);
        et.setHint(hintText);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setTextColor(Theme.ink(this));
        et.setHintTextColor(Theme.faint(this));
        et.setPadding(dp(12), dp(9), dp(12), dp(9));
        et.setBackground(rounded(Theme.field(this), 10, Theme.line(this)));
        if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        return et;
    }

    private View labeled(String label, View input) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView tv = text(label, 13, Theme.ink(this), false);
        tv.setPadding(dp(2), 0, dp(2), dp(4));
        box.addView(tv);
        box.addView(input);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        box.setLayoutParams(lp);
        return box;
    }

    /** 数字输入行：标签 + 输入框（失焦时提交） */
    private View numberRow(String label, int value, final int lo, final int hi, final OnNumber cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(2));

        TextView tv = text(label, 13, Theme.ink(this), false);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv);

        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(value));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setTextColor(Theme.ink(this));
        et.setGravity(Gravity.CENTER);
        et.setPadding(dp(8), dp(6), dp(8), dp(6));
        et.setBackground(rounded(Theme.field(this), 10, Theme.line(this)));
        et.setLayoutParams(new LinearLayout.LayoutParams(dp(84), dp(38)));
        et.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) return;
                int val;
                try { val = Integer.parseInt(et.getText().toString().trim()); }
                catch (Throwable t) { et.setText(String.valueOf(lo)); cb.onValue(lo); return; }
                val = Math.max(lo, Math.min(hi, val));   // 越界就夹到范围内
                et.setText(String.valueOf(val));
                cb.onValue(val);
            }
        });
        row.addView(et);
        return row;
    }

    private android.graphics.drawable.GradientDrawable rounded(int color, int radiusDp, int stroke) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
