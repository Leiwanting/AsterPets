package com.laevatain.aster;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * AI 碎念的配置。
 *
 * <p>分两类存储：
 * <ul>
 *   <li><b>API Key</b> 走 {@link SecretStore}（Keystore 加密）</li>
 *   <li>其余都是普通设置，走 SharedPreferences</li>
 * </ul>
 *
 * <p>人设文件内容不放 SharedPreferences —— 可能很长（几千字），
 * 存成独立文件 {@code files/ai_persona.txt}。
 */
public final class AiConfig {

    private static final String FILE = "aster_prefs";
    /** 人设文本文件 */
    private static final String PERSONA_FILE = "ai_persona.txt";

    /** 触发方式 */
    public static final int MODE_RANDOM = 0;   // 不定时（随机间隔）
    public static final int MODE_FIXED = 1;    // 固定间隔
    public static final int MODE_TAP = 2;      // 仅轻点

    /** 缓存句数上限；一次请求拿满，用完再补 */
    public static final int BATCH = 6;

    private AiConfig() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------ 服务端点

    /** 是否启用 AI 碎念（总开关） */
    public static boolean isEnabled(Context c) { return sp(c).getBoolean("ai_enabled", false); }
    public static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("ai_enabled", v).apply(); }

    /** Base URL，如 https://api.deepseek.com/v1 */
    public static String getBaseUrl(Context c) { return sp(c).getString("ai_base_url", "").trim(); }
    public static void setBaseUrl(Context c, String v) {
        sp(c).edit().putString("ai_base_url", v == null ? "" : v.trim()).apply();
    }

    /** 模型名，如 deepseek-chat */
    public static String getModel(Context c) { return sp(c).getString("ai_model", "").trim(); }
    public static void setModel(Context c, String v) {
        sp(c).edit().putString("ai_model", v == null ? "" : v.trim()).apply();
    }

    /** API Key —— 加密存储 */
    public static String getApiKey(Context c) { return SecretStore.get(c, "ai_api_key"); }
    public static boolean hasApiKey(Context c) { return SecretStore.has(c, "ai_api_key"); }
    public static void setApiKey(Context c, String v) { SecretStore.put(c, "ai_api_key", v); }

    /** 是否已配置完整（能发请求） */
    public static boolean isReady(Context c) {
        return getBaseUrl(c).length() > 0
                && getModel(c).length() > 0
                && hasApiKey(c);
    }

    // ------------------------------------------------------------ 触发方式

    public static int getMode(Context c) { return sp(c).getInt("ai_mode", MODE_RANDOM); }
    public static void setMode(Context c, int v) { sp(c).edit().putInt("ai_mode", v).apply(); }

    /** 不定时模式的随机间隔下限（秒） */
    public static int getMinSec(Context c) { return clampInt(sp(c).getInt("ai_min_sec", 40), 10, 3600); }
    public static void setMinSec(Context c, int v) { sp(c).edit().putInt("ai_min_sec", clampInt(v, 10, 3600)).apply(); }

    /** 不定时模式的随机间隔上限（秒） */
    public static int getMaxSec(Context c) { return clampInt(sp(c).getInt("ai_max_sec", 150), 10, 3600); }
    public static void setMaxSec(Context c, int v) { sp(c).edit().putInt("ai_max_sec", clampInt(v, 10, 3600)).apply(); }

    /** 固定间隔模式的间隔（秒） */
    public static int getFixedSec(Context c) { return clampInt(sp(c).getInt("ai_fixed_sec", 120), 10, 7200); }
    public static void setFixedSec(Context c, int v) { sp(c).edit().putInt("ai_fixed_sec", clampInt(v, 10, 7200)).apply(); }

    /** 每句话在屏幕上停留多久（秒） */
    public static int getShowSec(Context c) { return clampInt(sp(c).getInt("ai_show_sec", 5), 2, 30); }
    public static void setShowSec(Context c, int v) { sp(c).edit().putInt("ai_show_sec", clampInt(v, 2, 30)).apply(); }

    // ------------------------------------------------------------ 人设

    /** 读人设文本；没有则返回空串 */
    public static String getPersona(Context c) {
        try {
            java.io.File f = new java.io.File(c.getApplicationContext().getFilesDir(), PERSONA_FILE);
            if (!f.exists()) return "";
            return ModelStore.readText(f);
        } catch (Throwable t) {
            return "";
        }
    }

    public static void setPersona(Context c, String text) {
        try {
            java.io.File f = new java.io.File(c.getApplicationContext().getFilesDir(), PERSONA_FILE);
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
            fo.write((text == null ? "" : text).getBytes("UTF-8"));
            fo.close();
        } catch (Throwable t) {
            LogCat.log(c, "AI", "write persona failed: " + t);
        }
    }

    /** 导入的人设文件名（仅用于界面显示来源） */
    public static String getPersonaName(Context c) { return sp(c).getString("ai_persona_name", ""); }
    public static void setPersonaName(Context c, String v) {
        sp(c).edit().putString("ai_persona_name", v == null ? "" : v).apply();
    }

    // ------------------------------------------------------------ 工具

    private static int clampInt(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /**
     * 把 Base URL 规范成 chat/completions 的完整地址。
     *
     * <p>用户可能填成各种样子：
     * <pre>
     *   https://api.deepseek.com            -> .../v1/chat/completions
     *   https://api.deepseek.com/v1         -> .../v1/chat/completions
     *   https://api.deepseek.com/v1/        -> .../v1/chat/completions
     *   https://x.com/v1/chat/completions   -> 原样（已完整）
     * </pre>
     */
    public static String chatUrl(String base) {
        if (base == null) return "";
        String b = base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.length() == 0) return "";
        if (b.endsWith("/chat/completions")) return b;
        if (b.endsWith("/v1") || b.endsWith("/v1beta") || b.endsWith("/compatible-mode/v1")) {
            return b + "/chat/completions";
        }
        return b + "/v1/chat/completions";
    }
}
