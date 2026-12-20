package com.laevatain.aster;

import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 在解压目录里找出模型：
 *  - Spine：同目录下 .skel / .json + .atlas + 至少一张 .png
 *  - Live2D：*.model3.json（Cubism 3/4）或 *.model.json（Cubism 2）
 */
public final class ModelDetector {

    private static final String TAG = "AsterDetector";

    public static final class Found {
        public final int kind;
        public final File dir;
        public final String name;
        public final String skin;
        public final String mainFile;   // Spine: .skel 路径；Live2D: model3.json 路径

        Found(int kind, File dir, String name, String skin, String mainFile) {
            this.kind = kind; this.dir = dir; this.name = name; this.skin = skin; this.mainFile = mainFile;
        }
    }

    /** 递归扫描 root，返回所有找到的模型。 */
    public static List<Found> scan(File root) {
        List<Found> out = new ArrayList<Found>();
        walk(root, out, 0);
        return out;
    }

    private static void walk(File dir, List<Found> out, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 6) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;

        List<File> pngs = new ArrayList<File>();
        List<File> skels = new ArrayList<File>();
        List<File> atlases = new ArrayList<File>();
        List<File> l2d3 = new ArrayList<File>();
        List<File> l2d2 = new ArrayList<File>();

        for (File f : kids) {
            if (f.isDirectory()) continue;
            String n = f.getName().toLowerCase();
            if (n.endsWith(".png")) pngs.add(f);
            else if (n.endsWith(".skel")) skels.add(f);
            else if (n.endsWith(".atlas")) atlases.add(f);
            else if (n.endsWith(".model3.json")) l2d3.add(f);
            else if (n.endsWith(".model.json")) l2d2.add(f);
        }

        // Live2D 优先（模型目录里通常只有一个 model3.json）
        if (!l2d3.isEmpty()) {
            File f = l2d3.get(0);
            out.add(new Found(Model.KIND_LIVE2D, dir, stripExt(f.getName(), ".model3.json"), "Live2D", f.getAbsolutePath()));
        } else if (!l2d2.isEmpty()) {
            File f = l2d2.get(0);
            out.add(new Found(Model.KIND_LIVE2D, dir, stripExt(f.getName(), ".model.json"), "Live2D (Cubism 2)", f.getAbsolutePath()));
        } else if (!skels.isEmpty() && !atlases.isEmpty() && !pngs.isEmpty()) {
            // 一个 Spine 模型 = skel + atlas + png（atlas 内可能引用多张图，但至少有一张）
            String base = stripExt(skels.get(0).getName(), ".skel");
            out.add(new Found(Model.KIND_SPINE, dir, base, "Spine", skels.get(0).getAbsolutePath()));
        }

        for (File f : kids) if (f.isDirectory()) walk(f, out, depth + 1);
    }

    private static String stripExt(String name, String ext) {
        if (name.toLowerCase().endsWith(ext)) return name.substring(0, name.length() - ext.length());
        return name;
    }

    /** 读取 Spine atlas 里引用的第一张 png 文件名（用来确认 png 是否齐全）。 */
    public static String firstAtlasPage(File atlas) {
        try {
            String text = ModelStore.readText(atlas);
            String[] lines = text.split("\r?\n");
            for (String ln : lines) {
                String t = ln.trim();
                if (t.length() == 0) continue;
                if (t.toLowerCase().endsWith(".png")) return t;
                if (t.contains(":")) break;   // 已经进入属性区
            }
        } catch (Throwable t) { Log.w(TAG, "read atlas failed", t); }
        return null;
    }

    private ModelDetector() {}
}
