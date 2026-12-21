package com.laevatain.aster;

import android.content.Context;

/**
 * 一个可用的桌宠模型（Spine 小人 / 动态立绘 / Live2D）。
 *
 * <p>名字与皮肤有两种来源：
 * <ul>
 *   <li>内置模型：存资源 id（{@link #nameRes}/{@link #skinRes}），显示时按当前语言解析</li>
 *   <li>导入模型：存用户输入的字符串</li>
 * </ul>
 * 所以不要直接读 {@code name}/{@code skin} 字段，用 {@link #displayName(Context)}
 * 和 {@link #displaySkin(Context)}，否则切语言后内置模型名不会变。
 */
public final class Model {

    public static final int KIND_SPINE = 0;
    public static final int KIND_LIVE2D = 1;

    public static final int SRC_ASSET = 0;   // 打包在 APK assets 里
    public static final int SRC_FILE = 1;    // 用户导入，放在 files/models 下

    public final String id;      // 唯一 id，例如 "Wisadel/1" 或 "user/abc123"
    public final int kind;
    public final int src;
    public final String dir;     // asset 相对路径 或 绝对目录
    public final String preview; // 预览图（asset 相对路径 / 绝对路径，可为 null）

    /** 内置模型的资源 id，0 表示没有 */
    public final int nameRes;
    public final int skinRes;

    /** 导入模型的名字（内置模型为 null） */
    private final String rawName;
    private final String rawSkin;

    /** 内置模型构造：名字走资源，随语言变化 */
    public Model(String id, int kind, int src, int nameRes, int skinRes,
                 String dir, String preview) {
        this.id = id; this.kind = kind; this.src = src;
        this.nameRes = nameRes; this.skinRes = skinRes;
        this.rawName = null; this.rawSkin = null;
        this.dir = dir; this.preview = preview;
    }

    /** 导入模型构造：名字是用户输入的字符串 */
    public Model(String id, int kind, int src, String name, String skin,
                 String dir, String preview) {
        this.id = id; this.kind = kind; this.src = src;
        this.nameRes = 0; this.skinRes = 0;
        this.rawName = name == null ? id : name;
        this.rawSkin = skin == null ? "" : skin;
        this.dir = dir; this.preview = preview;
    }

    /** 显示用角色名 */
    public String displayName(Context c) {
        if (nameRes != 0) {
            try { return c.getString(nameRes); } catch (Throwable t) { }
        }
        return rawName == null ? id : rawName;
    }

    /** 显示用皮肤名 */
    public String displaySkin(Context c) {
        if (skinRes != 0) {
            try { return c.getString(skinRes); } catch (Throwable t) { }
        }
        return rawSkin == null ? "" : rawSkin;
    }

    public boolean isLive2D() { return kind == KIND_LIVE2D; }
    public boolean isAsset() { return src == SRC_ASSET; }

    @Override public String toString() { return id; }
}
