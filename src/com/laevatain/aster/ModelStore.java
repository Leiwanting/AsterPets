package com.laevatain.aster;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 模型仓库：内置模型（assets）+ 用户导入模型（files/models）。
 * 导入模型的元数据记录在 files/models/index.json。
 */
public final class ModelStore {

    private static final String TAG = "AsterModelStore";
    private static final String INDEX = "index.json";

    /**
     * 内置模型：<b>12 个明日方舟 Spine 模型</b>（维什戴尔 5 + 阿米娅 2 + 陈 1 + 凯尔希 1 + 白面鸮 3）。
     *
     * <p><b>为什么可以内置明日方舟模型</b>：素材版权归鹰角网络所有，
     * 上游 [isHarryh/Ark-Models] 的版权声明原文只有一句：
     * 「本仓库中所有素材其版权归属上海鹰角网络有限公司所有。
     * 不得用于商业用途，不得损害版权方的利益。」—— <b>并没有禁止再分发</b>。
     * 而且 Ark-Models 本身就是全量模型公开仓库、arkpets-lite 也内置白面鸮。
     * 所以这里按「非商业 + 标注版权归属」使用，见 THIRD-PARTY.md。
     *
     * <p><b>为什么不内置 Live2D 示例模型</b>（Hiyori / Mao / 初音未来）：
     * Live2D Free Material License 4.1.1 条是 <b>No Redistribution</b>，
     * 1.10 条对 "Redistribute" 的定义包含「上传到服务器供第三方访问」，
     * 并注明 with or without consideration（免费开源也不例外）。
     * 这是明文禁止，和明日方舟的「仅禁商用」不是一回事，所以这三个不加回来。
     */
    public static final List<Model> BUILTIN;

    static {
        List<Model> l = new ArrayList<Model>();
        // 名字与皮肤用资源 id，切语言后自动跟着变
        l.add(new Model("Wisadel/1", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_wisadel, R.string.skin_default,
                "models/Wisadel/1", "models/previews/Wisadel_1.png"));
        l.add(new Model("Wisadel/2", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_wisadel, R.string.skin_wisadel_2,
                "models/Wisadel/2", "models/previews/Wisadel_2.png"));
        l.add(new Model("Wisadel/3", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_wisadel, R.string.skin_wisadel_3,
                "models/Wisadel/3", "models/previews/Wisadel_3.png"));
        l.add(new Model("Wisadel/4", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_wisadel, R.string.skin_wisadel_4,
                "models/Wisadel/4", "models/previews/Wisadel_4.png"));
        l.add(new Model("Wisadel/5", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_wisadel, R.string.skin_wisadel_5,
                "models/Wisadel/5", "models/previews/Wisadel_5.png"));

        // ---- 其他干员（Spine）----
        l.add(new Model("Amiya/1", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_amiya, R.string.skin_default,
                "models/Amiya/1", "models/previews/Amiya_1.png"));
        l.add(new Model("Amiya/2", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_amiya, R.string.skin_amiya_2,
                "models/Amiya/2", "models/previews/Amiya_2.png"));
        l.add(new Model("Chen/1", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_chen, R.string.skin_default,
                "models/Chen/1", "models/previews/Chen_1.png"));
        l.add(new Model("Kalts/1", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_kaltsit, R.string.skin_default,
                "models/Kalts/1", "models/previews/Kalts_1.png"));
        l.add(new Model("Ptilopsis/1", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_ptilopsis, R.string.skin_default,
                "models/Ptilopsis/1", "models/previews/Ptilopsis_1.png"));
        l.add(new Model("Ptilopsis/2", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_ptilopsis, R.string.skin_ptilopsis_2,
                "models/Ptilopsis/2", "models/previews/Ptilopsis_2.png"));
        l.add(new Model("Ptilopsis/3", Model.KIND_SPINE, Model.SRC_ASSET,
                R.string.model_ptilopsis, R.string.skin_ptilopsis_3,
                "models/Ptilopsis/3", "models/previews/Ptilopsis_3.png"));
        BUILTIN = Collections.unmodifiableList(l);
    }

    /** 默认模型：维什戴尔默认服装 */
    public static final String DEFAULT_ID = "Wisadel/1";


    public static File modelsDir(Context c) {
        File f = new File(c.getApplicationContext().getFilesDir(), "models");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    public static File previewsDir(Context c) {
        File f = new File(c.getApplicationContext().getFilesDir(), "previews");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    private static File indexFile(Context c) { return new File(modelsDir(c), INDEX); }

    /**
     * 取模型实际可用的预览图路径：
     * 内置模型优先用 assets 里的，其次用 files/previews 下同名文件（由 PreviewService 生成）。
     */
    public static String previewFor(Context c, Model m) {
        if (!m.isAsset()) {
            // 导入模型：优先用 index.json 里记录的路径
            if (m.preview != null) {
                File pf = new File(m.preview);
                if (pf.exists() && pf.length() > 0) return m.preview;
            }
            File f = previewFile(c, m.id);
            if (f.exists() && f.length() > 0) return f.getAbsolutePath();
            // 兼容旧命名（没有 hash 后缀那版生成的）
            File legacy = new File(previewsDir(c), sanitize(m.id) + ".png");
            if (legacy.exists() && legacy.length() > 0) {
                // 顺手迁移到新名字，下次就不用再查旧路径
                try { legacy.renameTo(f); } catch (Throwable t) { }
                return f.exists() ? f.getAbsolutePath() : legacy.getAbsolutePath();
            }
            String fb = fallbackTexture(m);
            if (fb != null) LogCat.log(c, "PREVIEW", "fallback texture: " + m.id);
            return fb;
        }
        if (m.preview != null) {
            try {
                InputStream in = c.getAssets().open(m.preview);
                in.close();
                return m.preview;
            } catch (Throwable t) { }
        }
        File f = previewFile(c, m.id);
        if (f.exists()) return f.getAbsolutePath();
        return fallbackTexture(m);
    }

    /**
     * 缩略图文件路径。
     *
     * <p>{@code sanitize()} 会把 {@code /} 丢掉并截断到 40 字符，
     * 长 id 有可能撞名（例如 user/aaa...bbb 和 user/aaa...ccc 截断后一样）。
     * 这里追加一段 id 的短 hash 保证唯一。
     */
    public static File previewFile(Context c, String id) {
        String base = sanitize(id);
        if (base.length() == 0) base = "model";
        if (base.length() > 32) base = base.substring(0, 32);
        return new File(previewsDir(c), base + "_" + shortHash(id) + ".png");
    }

    /** 8 位十六进制短 hash，用于文件名去重 */
    private static String shortHash(String s) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format(java.util.Locale.US, "%02x", d[i]));
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(s == null ? 0 : s.hashCode());
        }
    }

    /**
     * 是否已经有「真正渲染出来」的缩略图。
     *
     * <p>和 {@link #previewFor} 的区别：previewFor 在没缩略图时会退回贴图兜底，
     * 永远返回非 null，没法用来判断「要不要去生成」。
     *
     * <p>这里只认两种来源：
     * <ul>
     *   <li>内置模型：assets 里打包好的预览图</li>
     *   <li>生成过的：files/previews 或 index.json 里记录的路径</li>
     * </ul>
     */
    public static boolean hasRealPreview(Context c, Model m) {
        if (m.isAsset()) {
            if (m.preview != null) {
                try {
                    InputStream in = c.getAssets().open(m.preview);
                    in.close();
                    return true;
                } catch (Throwable t) { }
            }
            File f = previewFile(c, m.id);
            return f.exists() && f.length() > 0;
        }
        // 导入模型
        if (m.preview != null) {
            File pf = new File(m.preview);
            if (pf.exists() && pf.length() > 0) return true;
        }
        File f = previewFile(c, m.id);
        return f.exists() && f.length() > 0;
    }

    /**
     * 兜底缩略图：直接用模型目录里的第一张贴图。
     *
     * <p>离屏渲染生成缩略图依赖悬浮窗权限和 WebGL，在部分 ROM 上会失败。
     * 失败时至少给个贴图，比空白方块好认 —— 明日方舟的贴图本身就是立绘，
     * 直接显示效果不算差。
     */
    private static String fallbackTexture(Model m) {
        try {
            File dir = new File(m.dir);
            if (!dir.isDirectory()) return null;
            File[] kids = dir.listFiles();
            if (kids == null) return null;
            for (File f : kids) {
                if (f.isFile() && f.getName().toLowerCase().endsWith(".png")) {
                    return f.getAbsolutePath();
                }
            }
        } catch (Throwable t) { }
        return null;
    }

    /** 内置 + 已导入 */
    public static List<Model> all(Context c) {
        List<Model> l = new ArrayList<Model>(BUILTIN);
        l.addAll(imported(c));
        return l;
    }

    public static List<Model> imported(Context c) {
        List<Model> out = new ArrayList<Model>();
        File idx = indexFile(c);
        if (!idx.exists()) return out;
        try {
            String text = readText(idx);
            JSONArray arr = new JSONArray(text);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String id = o.optString("id");
                File dir = new File(o.optString("dir"));
                if (id.length() == 0 || !dir.isDirectory()) continue;   // 目录被删了就跳过
                String prev = o.optString("preview", "");
                File pf = prev.length() == 0 ? null : new File(prev);
                String name = o.optString("name", id);
                String skin = o.optString("skin", "");
                /*
                 * 老数据迁移：alpha.28 之前导入的模型，name 存的是资源代号
                 * （build_char_128_plosis 这种）。这里在读取时顺手美化，
                 * 不用等用户重新导入。
                 */
                if (looksLikeCode(name)) {
                    String pretty = ModelImporter.prettyName(c, name);
                    if (!pretty.equals(name)) {
                        name = pretty;
                        String ps = ModelImporter.prettySkin(c, o.optString("name", id),
                                o.optInt("kind", Model.KIND_SPINE));
                        if (ps.length() > 0) skin = ps;
                    }
                }
                out.add(new Model(id, o.optInt("kind", Model.KIND_SPINE), Model.SRC_FILE,
                        name, skin,
                        dir.getAbsolutePath(), pf != null && pf.exists() ? pf.getAbsolutePath() : null));
            }
        } catch (Throwable t) { Log.w(TAG, "read index failed", t); }
        return out;
    }

    /**
     * 判断这个名字是不是「资源代号」而不是用户起的名字。
     *
     * <p>特征：以 {@code build_} 开头，或者以 {@code char_} 开头。
     * 用户手动重命名后一般不会长这样。
     */
    private static boolean looksLikeCode(String name) {
        if (name == null) return false;
        String s = name.toLowerCase();
        return s.startsWith("build_char_") || s.startsWith("char_")
                || s.startsWith("build_");
    }

    /**
     * 按 id 找模型。
     *
     * @return 找不到时返回 null（内置列表已空，不能再拿 BUILTIN.get(0) 兜底）——
     *         调用方必须处理 null，典型做法是提示用户先导入模型
     */
    public static Model find(Context c, String id) {
        if (id != null) {
            for (Model m : all(c)) if (m.id.equals(id)) return m;
        }
        // 找不到时回退默认模型；列表为空（理论上不会）返回 null，由调用方兜底
        for (Model m : BUILTIN) if (m.id.equals(DEFAULT_ID)) return m;
        return BUILTIN.isEmpty() ? null : BUILTIN.get(0);
    }

    public static boolean exists(Context c, String id) {
        for (Model m : all(c)) if (m.id.equals(id)) return true;
        return false;
    }

    // ------------------------------------------------------------------ write

    /** 把一个已解压好的模型目录登记为导入模型；返回登记后的 Model。 */
    public static Model register(Context c, File modelDir, int kind, String name, String skin) throws Exception {
        String base = sanitize(modelDir.getName());
        if (base.length() == 0) base = kind == Model.KIND_LIVE2D ? "Live2D" : "Spine";
        String id = "user/" + base;
        int n = 2;
        while (exists(c, id) || new File(modelsDir(c), base).exists()) {
            id = "user/" + base + "-" + n;
            n++;
        }
        File dest = new File(modelsDir(c), id.substring("user/".length()));
        if (!moveDir(modelDir, dest)) throw new Exception(c.getString(R.string.err_write_model_dir));
        Model m = new Model(id, kind, Model.SRC_FILE, name, skin, dest.getAbsolutePath(), null);
        saveEntry(c, m);
        return m;
    }

    public static void updatePreview(Context c, String id, File preview) {
        List<Model> list = imported(c);
        for (Model m : list) {
            if (!m.id.equals(id)) continue;
            Model nm = new Model(m.id, m.kind, m.src, m.displayName(c), m.displaySkin(c), m.dir,
                    preview != null && preview.exists() ? preview.getAbsolutePath() : null);
            replaceEntry(c, nm);
            return;
        }
    }

    public static void rename(Context c, String id, String name, String skin) {
        for (Model m : imported(c)) {
            if (!m.id.equals(id)) continue;
            replaceEntry(c, new Model(m.id, m.kind, m.src, name, skin, m.dir, m.preview));
            return;
        }
    }

    public static void remove(Context c, String id) {
        List<Model> list = imported(c);
        List<Model> keep = new ArrayList<Model>();
        for (Model m : list) {
            if (m.id.equals(id)) {
                deleteTree(new File(m.dir));
                if (m.preview != null) { try { new File(m.preview).delete(); } catch (Throwable t) { } }
            } else keep.add(m);
        }
        writeIndex(c, keep);
    }

    private static void saveEntry(Context c, Model m) {
        List<Model> list = imported(c);
        list.add(m);
        writeIndex(c, list);
    }

    private static void replaceEntry(Context c, Model nm) {
        List<Model> list = imported(c);
        List<Model> out = new ArrayList<Model>();
        for (Model m : list) out.add(m.id.equals(nm.id) ? nm : m);
        writeIndex(c, out);
    }

    private static void writeIndex(Context c, List<Model> list) {
        JSONArray arr = new JSONArray();
        for (Model m : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", m.id);
                o.put("kind", m.kind);
                o.put("name", m.displayName(c));
                o.put("skin", m.displaySkin(c));
                o.put("dir", m.dir);
                o.put("preview", m.preview == null ? "" : m.preview);
                arr.put(o);
            } catch (Throwable t) { }
        }
        try {
            FileOutputStream fo = new FileOutputStream(indexFile(c));
            fo.write(arr.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Throwable t) { Log.e(TAG, "write index failed", t); }
    }

    // ------------------------------------------------------------------ utils

    public static String sanitize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && sb.length() < 40; i++) {
            char ch = s.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '_' || (ch >= 0x4e00 && ch <= 0x9fff)) sb.append(ch);
            else if (ch == ' ' || ch == '.' || ch == '#') sb.append('_');
        }
        return sb.toString();
    }

    public static String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    public static boolean moveDir(File src, File dst) {
        if (dst.exists()) deleteTree(dst);
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        if (src.renameTo(dst)) return true;
        // 跨分区：复制后删除
        try {
            copyTree(src, dst);
            deleteTree(src);
            return true;
        } catch (Throwable t) { return false; }
    }

    public static void copyTree(File src, File dst) throws Exception {
        if (src.isDirectory()) {
            if (!dst.exists()) dst.mkdirs();
            File[] kids = src.listFiles();
            if (kids == null) return;
            for (File k : kids) copyTree(k, new File(dst, k.getName()));
        } else {
            File p = dst.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
            InputStream in = new FileInputStream(src);
            OutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close(); out.close();
        }
    }

    public static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        try { f.delete(); } catch (Throwable t) { }
    }

    private ModelStore() {}
}
