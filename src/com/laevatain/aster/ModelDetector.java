package com.laevatain.aster;

import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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

        /*
         * 一个目录里可能有多套模型（例如用户粘了整个角色目录，里面有默认 + 多个皮肤）。
         * 之前只取第一个，其余全部丢掉。现在按 basename 配对，全部识别。
         *
         * 配对规则：xxx.skel 需要同名的 xxx.atlas，且目录里至少有一张 png
         * （atlas 可能引用多张图，也可能是 xxx.png / xxx2.png 这种命名，所以不强制同名）。
         */

        // Live2D：每个 *.model3.json 都是一个独立模型
        for (File f : l2d3) {
            out.add(new Found(Model.KIND_LIVE2D, dir,
                    stripExt(f.getName(), ".model3.json"), "Live2D", f.getAbsolutePath()));
        }
        for (File f : l2d2) {
            out.add(new Found(Model.KIND_LIVE2D, dir,
                    stripExt(f.getName(), ".model.json"), "Live2D (Cubism 2)", f.getAbsolutePath()));
        }

        // Spine：按 basename 把 skel 与 atlas 配对
        if (!pngs.isEmpty()) {
            Set<String> atlasBase = new java.util.HashSet<String>();
            for (File f : atlases) atlasBase.add(stripExt(f.getName(), ".atlas"));
            for (File sk : skels) {
                String base = stripExt(sk.getName(), ".skel");
                // 同名 atlas 必须存在；只有一个 atlas 时也接受（有些包只放一个）
                if (!atlasBase.contains(base) && atlasBase.size() > 1) continue;
                out.add(new Found(Model.KIND_SPINE, dir, base, "Spine", sk.getAbsolutePath()));
            }
            // 有 atlas 但没有 skel（可能是 json 格式的旧版 Spine），也认一下
            if (skels.isEmpty()) {
                for (File at : atlases) {
                    String base = stripExt(at.getName(), ".atlas");
                    out.add(new Found(Model.KIND_SPINE, dir, base, "Spine", at.getAbsolutePath()));
                }
            }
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
