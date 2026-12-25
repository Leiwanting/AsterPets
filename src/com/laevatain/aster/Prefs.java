package com.laevatain.aster;

import android.content.Context;
import android.content.SharedPreferences;

/** 轻量偏好存储 */
public final class Prefs {
    private static final String FILE = "aster_prefs";

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String getModel(Context c) {
        String v = sp(c).getString("model", ModelStore.DEFAULT_ID);
        return ModelStore.exists(c, v) ? v : ModelStore.DEFAULT_ID;
    }
    public static void setModel(Context c, String v) { sp(c).edit().putString("model", v).apply(); }

    public static float getScale(Context c) { return clamp(sp(c).getFloat("scale", 1.0f), 0.4f, 2.5f); }
    public static void setScale(Context c, float v) { sp(c).edit().putFloat("scale", clamp(v, 0.4f, 2.5f)).apply(); }

    /** 渲染窗口宽度（dp），0 表示跟随大小倍率 */
    /**
     * 窗口基准宽度。
     *
     * 语义变更：v1.6.2 之前 win_w/win_h 是「最终像素尺寸」，现在改为「基准尺寸」，
     * 最终尺寸 = 基准 × 整体大小，模型填满窗口。
     * 老版本存的值（<=400）会被重置为 0，走默认基准，避免 0.4× 时窗口缩得过小。
     */
    public static int getWinW(Context c) {
        migrateWinBase(c);
        return Math.max(0, sp(c).getInt("win_w", 0));
    }

    /**
     * 迁移窗口基准尺寸。
     *
     * v1.8.1 之前默认 220x260dp，在 423dp 宽的手机上只占屏宽 35%，
     * 桌宠显得很小。这里一次性把旧的小值重置为 0（走屏幕比例默认值）。
     */
    private static void migrateWinBase(Context c) {
        SharedPreferences p = sp(c);
        if (p.getBoolean("win_base_migrated2", false)) return;
        SharedPreferences.Editor e = p.edit();
        e.putBoolean("win_base_migrated2", true).putBoolean("win_base_migrated", true);
        int w = p.getInt("win_w", 0), h = p.getInt("win_h", 0);
        // 旧值偏小（<300dp）就重置，让新默认值生效
        if (w > 0 && w < 300) { e.putInt("win_w", 0); e.putInt("win_h", 0); }
        e.apply();
    }
    public static void setWinW(Context c, int v) { sp(c).edit().putInt("win_w", Math.max(0, v)).apply(); }

    /** 渲染窗口高度（dp），0 表示跟随大小倍率 */
    public static int getWinH(Context c) { return Math.max(0, sp(c).getInt("win_h", 0)); }
    public static void setWinH(Context c, int v) { sp(c).edit().putInt("win_h", Math.max(0, v)).apply(); }

    /** 触摸判定区相对渲染窗口的比例（0.25 ~ 1.0） */
    public static float getHitRatio(Context c) { return clamp(sp(c).getFloat("hit_ratio", 1.2f), 0.25f, 1.5f); }
    public static void setHitRatio(Context c, float v) { sp(c).edit().putFloat("hit_ratio", clamp(v, 0.25f, 1.5f)).apply(); }

    /** 触摸判定区垂直偏移（占窗口高度的比例，-0.5 ~ 0.5，正值往下） */
    public static float getHitOffsetY(Context c) { return clamp(sp(c).getFloat("hit_offset_y", 0f), -0.5f, 0.5f); }
    public static void setHitOffsetY(Context c, float v) { sp(c).edit().putFloat("hit_offset_y", clamp(v, -0.5f, 0.5f)).apply(); }

    /**
     * 底部留白比例（0 ~ 0.35）。
     *
     * 不同 ROM 的手势导航条高度差别很大（华为 24dp、小米 20dp、三星 16dp），
     * 写死 12% 在某些机器上仍会被盖住一点。做成可调，用户自己拖到合适。
     */
    public static float getPadBottom(Context c) { return clamp(sp(c).getFloat("pad_bottom", 0.04f), 0f, 0.35f); }
    public static void setPadBottom(Context c, float v) { sp(c).edit().putFloat("pad_bottom", clamp(v, 0f, 0.35f)).apply(); }

    /**
     * 窗口是否随动作自动调整尺寸。
     *
     * 躺/坐等动作的包围盒比待机宽（如 Wisadel/1 的 Sleep 比 Idle 宽 15%），
     * 窗口固定时模型只能在窗口内缩放，视觉上像「被挤住」。
     * 开启后窗口会跟着动作变宽/变窄。
     */
    public static boolean getAutoResize(Context c) { return sp(c).getBoolean("auto_resize", false); }
    public static void setAutoResize(Context c, boolean v) { sp(c).edit().putBoolean("auto_resize", v).apply(); }

    /**
     * 宽幅动作（Special 等）是否自动缩小以完整显示。
     *
     * 背景：Wisadel/3 的 Special 宽 1020 单位，是 Idle(244) 的 4.17 倍。
     *   true  → 自动缩到 0.48 倍，完整可见但整体变小
     *   false → 保持待机大小，只有中间一段可见（两侧切掉）
     *
     * 默认 true，因为「看不到完整演出」是用户最初的抱怨。
     */
    public static boolean getFitWide(Context c) { return sp(c).getBoolean("fit_wide", true); }
    public static void setFitWide(Context c, boolean v) { sp(c).edit().putBoolean("fit_wide", v).apply(); }

    /** 是否启用独立触摸层（渲染层不接收触摸，只由小窗口负责拖拽/点击） */
    /** 摄像头人脸追踪（Live2D 专用） */
    public static boolean getFaceTrack(Context c) { return sp(c).getBoolean("face_track", false); }
    public static void setFaceTrack(Context c, boolean v) { sp(c).edit().putBoolean("face_track", v).apply(); }

    /** 人脸追踪灵敏度（0.1~1.0，越大越跟手） */
    public static float getFaceSmooth(Context c) { return clamp(sp(c).getFloat("face_smooth", 0.5f), 0.1f, 1.0f); }
    public static void setFaceSmooth(Context c, float v) { sp(c).edit().putFloat("face_smooth", clamp(v, 0.1f, 1.0f)).apply(); }

    /** 人脸追踪增益（0.3~2.5） */
    public static float getFaceGain(Context c) { return clamp(sp(c).getFloat("face_gain", 1.0f), 0.3f, 2.5f); }
    public static void setFaceGain(Context c, float v) { sp(c).edit().putFloat("face_gain", clamp(v, 0.3f, 2.5f)).apply(); }

    /** 头部最大转动角度（10~60） */
    public static int getFaceAngle(Context c) { return Math.max(10, Math.min(60, sp(c).getInt("face_angle", 30))); }

    /**
     * 张嘴幅度倍率（0.2 ~ 2.0）。
     *
     * 不同模型的口型参数灵敏度差别很大：
     *   Hiyori 的 ParamMouthOpenY 正常值 0~1，1.0 就张很大
     *   Mao 的 ParamA 是 0~1 但视觉上偏小，需要放大
     * 让用户自己调，比写死一个值适用面更广。
     */
    public static float getMouthGain(Context c) { return clamp(sp(c).getFloat("mouth_gain", 1.0f), 0.2f, 2.0f); }
    public static void setMouthGain(Context c, float v) { sp(c).edit().putFloat("mouth_gain", clamp(v, 0.2f, 2.0f)).apply(); }
    public static void setFaceAngle(Context c, int v) { sp(c).edit().putInt("face_angle", Math.max(10, Math.min(60, v))).apply(); }

    /**
     * 充满高度：只按高度适配，允许两侧超出窗口被裁掉。
     * 适合武器/披风把包围盒撑宽的角色（如维什戴尔的十字武器），
     * 开启后角色本体明显更大。
     */
    public static boolean getFillHeight(Context c) { return sp(c).getBoolean("fill_height", false); }
    public static void setFillHeight(Context c, boolean v) { sp(c).edit().putBoolean("fill_height", v).apply(); }

    public static boolean getHitLayer(Context c) { return sp(c).getBoolean("hit_layer", false); }
    public static void setHitLayer(Context c, boolean v) { sp(c).edit().putBoolean("hit_layer", v).apply(); }

    public static float getOpacity(Context c) { return clamp(sp(c).getFloat("opacity", 1.0f), 0.3f, 1.0f); }
    public static void setOpacity(Context c, float v) { sp(c).edit().putFloat("opacity", clamp(v, 0.3f, 1.0f)).apply(); }

    public static boolean getWalk(Context c) { return sp(c).getBoolean("walk", true); }
    public static void setWalk(Context c, boolean v) { sp(c).edit().putBoolean("walk", v).apply(); }

    public static boolean getSit(Context c) { return sp(c).getBoolean("sit", true); }
    public static void setSit(Context c, boolean v) { sp(c).edit().putBoolean("sit", v).apply(); }

    public static boolean getSleep(Context c) { return sp(c).getBoolean("sleep", true); }
    public static void setSleep(Context c, boolean v) { sp(c).edit().putBoolean("sleep", v).apply(); }

    public static boolean getSpecial(Context c) { return sp(c).getBoolean("special", true); }
    public static void setSpecial(Context c, boolean v) { sp(c).edit().putBoolean("special", v).apply(); }

    // ------------------------------------------------------------ 新增：语言

    /**
     * 界面语言。
     *
     * <p>空字符串表示跟随系统。写入具体语言标签（如 {@code zh-TW}）后，
     * 由 {@link Lang#apply(Context)} 包装 Context 生效。
     */
    public static String getLang(Context c) { return sp(c).getString("lang", ""); }
    public static void setLang(Context c, String v) {
        sp(c).edit().putString("lang", v == null ? "" : v).apply();
    }

    // ------------------------------------------------------------ 新增：定时隐藏

    /** 定时隐藏开关 */
    public static boolean getSleepTimer(Context c) { return sp(c).getBoolean("sleep_timer", false); }
    public static void setSleepTimer(Context c, boolean v) { sp(c).edit().putBoolean("sleep_timer", v).apply(); }

    /** 隐藏开始时间，分钟数（0~1439） */
    public static int getSleepStart(Context c) { return clampInt(sp(c).getInt("sleep_start", 23 * 60), 0, 1439); }
    public static void setSleepStart(Context c, int v) { sp(c).edit().putInt("sleep_start", clampInt(v, 0, 1439)).apply(); }

    /** 恢复时间，分钟数（0~1439） */
    public static int getSleepEnd(Context c) { return clampInt(sp(c).getInt("sleep_end", 7 * 60), 0, 1439); }
    public static void setSleepEnd(Context c, int v) { sp(c).edit().putInt("sleep_end", clampInt(v, 0, 1439)).apply(); }

    // ------------------------------------------------------------ 新增：时间段场景模式

    /** 场景模式开关：按时间段自动切换模型 */
    public static boolean getSceneOn(Context c) { return sp(c).getBoolean("scene_on", false); }
    public static void setSceneOn(Context c, boolean v) { sp(c).edit().putBoolean("scene_on", v).apply(); }

    /** 白天使用的模型 id；空串表示不切换 */
    public static String getSceneDayModel(Context c) { return sp(c).getString("scene_day_model", ""); }
    public static void setSceneDayModel(Context c, String v) {
        sp(c).edit().putString("scene_day_model", v == null ? "" : v).apply();
    }

    /** 夜间使用的模型 id；空串表示不切换 */
    public static String getSceneNightModel(Context c) { return sp(c).getString("scene_night_model", ""); }
    public static void setSceneNightModel(Context c, String v) {
        sp(c).edit().putString("scene_night_model", v == null ? "" : v).apply();
    }

    /** 夜间开始，分钟数（0~1439），默认 19:00 */
    public static int getSceneNightStart(Context c) {
        return clampInt(sp(c).getInt("scene_night_start", 19 * 60), 0, 1439);
    }
    public static void setSceneNightStart(Context c, int v) {
        sp(c).edit().putInt("scene_night_start", clampInt(v, 0, 1439)).apply();
    }

    /** 夜间结束，分钟数（0~1439），默认 07:00 */
    public static int getSceneNightEnd(Context c) {
        return clampInt(sp(c).getInt("scene_night_end", 7 * 60), 0, 1439);
    }
    public static void setSceneNightEnd(Context c, int v) {
        sp(c).edit().putInt("scene_night_end", clampInt(v, 0, 1439)).apply();
    }

    // ------------------------------------------------------------ 新增：TTS 朗读

    /** 是否朗读 AI 碎念（默认关） */
    public static boolean getAiTts(Context c) { return sp(c).getBoolean("ai_tts", false); }
    public static void setAiTts(Context c, boolean v) { sp(c).edit().putBoolean("ai_tts", v).apply(); }

    /** 朗读语速倍率（0.5 ~ 2.0，默认 1.0） */
    public static float getAiTtsRate(Context c) {
        return clamp(sp(c).getFloat("ai_tts_rate", 1.0f), 0.5f, 2.0f);
    }
    public static void setAiTtsRate(Context c, float v) {
        sp(c).edit().putFloat("ai_tts_rate", clamp(v, 0.5f, 2.0f)).apply();
    }

    // ------------------------------------------------------------ 新增：排序与搜索

    /** 最近使用过的模型 id 列表，逗号分隔，最新的在最前 */
    public static String getRecent(Context c) { return sp(c).getString("recent", ""); }
    public static void setRecent(Context c, String v) {
        sp(c).edit().putString("recent", v == null ? "" : v).apply();
    }

    /** 是否按最近使用排序 */
    public static boolean getSortRecent(Context c) { return sp(c).getBoolean("sort_recent", false); }
    public static void setSortRecent(Context c, boolean v) { sp(c).edit().putBoolean("sort_recent", v).apply(); }

    // ------------------------------------------------------------ 新增：重置

    /**
     * 重置所有显示/触摸/动作设置。
     *
     * <p>刻意不动这些：
     * <ul>
     *   <li>{@code model} —— 用户选的模型</li>
     *   <li>{@code pos_x/pos_y} —— 桌宠位置</li>
     *   <li>{@code lang} —— 语言</li>
     * </ul>
     * 重置设置不该顺手把语言变回英文，也不该让桌宠跳回屏幕中央。
     */
    public static void resetAll(Context c) {
        sp(c).edit()
                .remove("scale").remove("win_w").remove("win_h")
                .remove("hit_ratio").remove("hit_offset_y").remove("pad_bottom")
                .remove("auto_resize").remove("fit_wide").remove("fill_height")
                .remove("hit_layer").remove("opacity")
                .remove("face_track").remove("face_smooth").remove("face_gain")
                .remove("face_angle").remove("mouth_gain")
                .remove("walk").remove("sit").remove("sleep").remove("special")
                .remove("sort_recent")
                .apply();
    }

    private static int clampInt(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    public static int getPosX(Context c) { return sp(c).getInt("pos_x", Integer.MIN_VALUE); }
    public static int getPosY(Context c) { return sp(c).getInt("pos_y", Integer.MIN_VALUE); }
    public static void setPos(Context c, int x, int y) {
        sp(c).edit().putInt("pos_x", x).putInt("pos_y", y).apply();
    }
    public static void resetPos(Context c) { sp(c).edit().remove("pos_x").remove("pos_y").apply(); }

    // ------------------------------------------------------------ 多宠物（额外宠物）

    /** 额外宠物（第二只及以后）的一条记录 */
    public static final class ExtraPet {
        public String model = "";
        public float scale = 1f;
        public int x = Integer.MIN_VALUE;
        public int y = Integer.MIN_VALUE;
    }

    /** 读额外宠物列表（JSON 存在 prefs 里） */
    public static java.util.List<ExtraPet> getExtraPets(Context c) {
        java.util.List<ExtraPet> out = new java.util.ArrayList<ExtraPet>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(sp(c).getString("extra_pets", "[]"));
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                ExtraPet p = new ExtraPet();
                p.model = o.optString("model", "");
                p.scale = (float) o.optDouble("scale", 1.0);
                p.x = o.optInt("x", Integer.MIN_VALUE);
                p.y = o.optInt("y", Integer.MIN_VALUE);
                out.add(p);
            }
        } catch (Throwable t) { }
        return out;
    }

    public static void setExtraPets(Context c, java.util.List<ExtraPet> list) {
        try {
            org.json.JSONArray a = new org.json.JSONArray();
            for (ExtraPet p : list) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("model", p.model == null ? "" : p.model);
                o.put("scale", p.scale);
                o.put("x", p.x);
                o.put("y", p.y);
                a.put(o);
            }
            sp(c).edit().putString("extra_pets", a.toString()).apply();
        } catch (Throwable t) { }
    }

    /** 某只额外宠物（index 从 0 起）记位置 */
    public static void setExtraPos(Context c, int index, int x, int y) {
        java.util.List<ExtraPet> list = getExtraPets(c);
        if (index < 0 || index >= list.size()) return;
        list.get(index).x = x;
        list.get(index).y = y;
        setExtraPets(c, list);
    }

    public static void resetExtraPos(Context c, int index) {
        java.util.List<ExtraPet> list = getExtraPets(c);
        if (index < 0 || index >= list.size()) return;
        list.get(index).x = Integer.MIN_VALUE;
        list.get(index).y = Integer.MIN_VALUE;
        setExtraPets(c, list);
    }

    // ------------------------------------------------------------ 物理

    /** 物理引擎（甩出）：关掉后松手不会飞出去 */
    public static boolean getPhysOn(Context c) { return sp(c).getBoolean("phys_on", true); }
    public static void setPhysOn(Context c, boolean v) { sp(c).edit().putBoolean("phys_on", v).apply(); }

    /** 物理碰撞：关掉后撞到屏幕边缘直接停，也不和其它宠物碰撞 */
    public static boolean getPhysCollide(Context c) { return sp(c).getBoolean("phys_collide", true); }
    public static void setPhysCollide(Context c, boolean v) { sp(c).edit().putBoolean("phys_collide", v).apply(); }

    private static float clamp(float v, float lo, float hi) {
        if (Float.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    private Prefs() {}
}
