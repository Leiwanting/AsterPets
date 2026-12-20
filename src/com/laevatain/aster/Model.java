package com.laevatain.aster;

/** 一个可用的桌宠模型（Spine 小人 / 动态立绘 / Live2D）。 */
public final class Model {

    public static final int KIND_SPINE = 0;
    public static final int KIND_LIVE2D = 1;

    public static final int SRC_ASSET = 0;   // 打包在 APK assets 里
    public static final int SRC_FILE = 1;    // 用户导入，放在 files/models 下

    public final String id;      // 唯一 id，例如 "Wisadel/1" 或 "user/abc123"
    public final int kind;
    public final int src;
    public final String name;    // 角色名
    public final String skin;    // 皮肤 / 说明
    public final String dir;     // asset 相对路径 或 绝对目录
    public final String preview; // 预览图（asset 相对路径 / 绝对路径，可为 null）

    public Model(String id, int kind, int src, String name, String skin, String dir, String preview) {
        this.id = id; this.kind = kind; this.src = src;
        this.name = name; this.skin = skin; this.dir = dir; this.preview = preview;
    }

    public boolean isLive2D() { return kind == KIND_LIVE2D; }
    public boolean isAsset() { return src == SRC_ASSET; }

    @Override public String toString() { return id + "(" + name + "/" + skin + ")"; }
}
