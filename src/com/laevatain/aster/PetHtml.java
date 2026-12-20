package com.laevatain.aster;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;

/** 生成桌宠渲染页（Spine / Live2D），PetService 与 PreviewService 共用。 */
public final class PetHtml {

    private static final String TAG = "AsterPetHtml";

    /**
     * 生成页面并落盘。
     *
     * 每次构建使用**独立目录**（cache/petrun/<时间戳>/），因为切换模型时旧页面
     * 还在渲染、仍在读自己的资源；如果复用同一个目录先删后建，旧页面会读到
     * 新模型的半成品文件，表现就是「模型错乱」。
     *
     * 页面通过 https://aster.local/ 访问这些文件（由 WebViewClient 拦截提供），
     * 这样同源、不受 file:// 跨目录限制，Live2D 的纹理也不会被 CORS 拦掉。
     */
    public static File buildToFile(Context ctx, Model m, boolean capture) {
        try {
            File base = new File(ctx.getCacheDir(), "petrun");
            if (!base.exists()) base.mkdirs();
            File dir = new File(base, String.valueOf(System.currentTimeMillis()));
            dir.mkdirs();
            cleanupOldRuns(base, dir);

            String spine = readAssetText(ctx, "spine-webgl.js");
            String tpl = readAssetText(ctx, "pet.html");
            String faceMapJs = readAssetText(ctx, "face-map.js");
            if (faceMapJs == null) faceMapJs = "";
            if (spine == null || tpl == null) return null;

            String l2dJs = "";
            JSONObject cfg = new JSONObject();
            // 传真实窗口尺寸（之前写死 200x240，与窗口无关，纯误导）
            int winWpx = Prefs.getWinW(ctx), winHpx = Prefs.getWinH(ctx);
            cfg.put("kind", m.kind);
            cfg.put("w", winWpx > 0 ? winWpx : 200);
            cfg.put("h", winHpx > 0 ? winHpx : 240);
            cfg.put("scale", capture ? 1.0 : Prefs.getScale(ctx));
            cfg.put("opacity", capture ? 1.0 : Prefs.getOpacity(ctx));
            cfg.put("mix", 0.3);
            cfg.put("walkPx", 30);
            cfg.put("allowWalk", !capture && Prefs.getWalk(ctx));
            cfg.put("allowSit", !capture && Prefs.getSit(ctx));
            cfg.put("allowSleep", !capture && Prefs.getSleep(ctx));
            cfg.put("allowSpecial", !capture && Prefs.getSpecial(ctx));
            cfg.put("padBottom", (double) Prefs.getPadBottom(ctx));
            cfg.put("fitWide", Prefs.getFitWide(ctx));
            cfg.put("autoResize", Prefs.getAutoResize(ctx));
            if (capture) cfg.put("capture", true);
            cfg.put("fillH", Prefs.getFillHeight(ctx));
            if (!capture && m.kind == Model.KIND_LIVE2D && Prefs.getFaceTrack(ctx)) {
                cfg.put("faceTrack", true);
                JSONObject fo = new JSONObject();
                fo.put("smooth", (double) Prefs.getFaceSmooth(ctx));
                fo.put("gain", (double) Prefs.getFaceGain(ctx));
                fo.put("angle", Prefs.getFaceAngle(ctx));
                fo.put("mouth", (double) Prefs.getMouthGain(ctx));
                cfg.put("faceOpt", fo);
            }

            if (m.kind == Model.KIND_LIVE2D) {
                l2dJs = readAssetText(ctx, "l2d/pixi.min.js") + "\n"
                        + readAssetText(ctx, "l2d/live2dcubismcore.min.js") + "\n"
                        + readAssetText(ctx, "l2d/cubism4.min.js");
                if (l2dJs == null || l2dJs.length() < 1000) return null;
                if (!writeLive2DFiles(ctx, m, dir, cfg)) return null;
            } else {
                cfg.put("spineScale", 0.38);
                if (!writeSpineFiles(ctx, m, dir, cfg)) return null;
            }

            String html = tpl.replace("__SPINE_JS__", spine)
                    .replace("__FACE_MAP_JS__", faceMapJs)
                    .replace("__L2D_JS__", l2dJs)
                    .replace("__CFG__", cfg.toString());
            File out = new File(dir, "pet.html");
            writeText(out, html);
            return out;
        } catch (Throwable t) {
            Log.e(TAG, "buildToFile failed", t);
            return null;
        }
    }

    /** 只保留最近两次构建（当前 + 上一次，给正在退出的旧页面留点时间） */
    /** 当前正在被 WebView 使用的目录，绝不能被清理掉 */
    private static volatile File activeDir;

    public static void setActiveDir(File d) { activeDir = d; }

    private static void cleanupOldRuns(File base, File keep) {
        File[] kids = base.listFiles();
        if (kids == null) return;
        java.util.Arrays.sort(kids, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        File act = activeDir;
        for (int i = 0; i < kids.length; i++) {
            if (kids[i].equals(keep)) continue;
            /**
             * 保留最近 3 个 + 当前活跃目录。
             * 之前只判断 keep，快速切模型时可能把正在渲染的目录删掉，
             * 导致纹理 404、模型白屏。
             */
            if (act != null && kids[i].equals(act)) continue;
            if (i >= 3) ModelStore.deleteTree(kids[i]);
        }
    }

    /** 清理全部构建目录（服务销毁时调用） */
    public static void cleanupAll(Context ctx) {
        ModelStore.deleteTree(new File(ctx.getCacheDir(), "petrun"));
    }

    private static void writeText(File f, String s) throws Exception {
        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
        fo.write(s.getBytes("UTF-8"));
        fo.close();
    }

    /** Spine：skel/atlas/png 复制到 res/ 下，页面用相对路径 */
    private static boolean writeSpineFiles(Context ctx, Model m, File dir, JSONObject cfg) throws Exception {
        String[] files = listModelDir(ctx, m);
        if (files == null) return false;
        String skelName = null, atlasName = null;
        ArrayList<String> pngs = new ArrayList<String>();
        for (String f : files) {
            String low = f.toLowerCase();
            if (low.endsWith(".skel")) skelName = f;
            else if (low.endsWith(".atlas")) atlasName = f;
            else if (low.endsWith(".png")) pngs.add(f);
        }
        if (skelName == null || atlasName == null || pngs.isEmpty()) return false;

        File resDir = new File(dir, "res");
        resDir.mkdirs();
        byte[] skel = readModelBytes(ctx, m, skelName);
        byte[] atlas = readModelBytes(ctx, m, atlasName);
        byte[] png = readModelBytes(ctx, m, pngs.get(0));
        if (skel == null || atlas == null || png == null) return false;

        // 只有纹理走文件（通常 2~5MB），skel/atlas 体积小，内嵌更省事也更稳
        writeBytes(new File(resDir, "s.png"), png);
        cfg.put("skel", b64(skel));
        cfg.put("atlas", b64(atlas));
        cfg.put("pngUrl", "res/s.png");
        return true;
    }

    /** Live2D：整个模型目录复制到 res/ 下，页面用相对路径 */
    private static boolean writeLive2DFiles(Context ctx, Model m, File dir, JSONObject cfg) throws Exception {
        File resDir = new File(dir, "res");
        resDir.mkdirs();
        JSONObject map = new JSONObject();
        String modelJsonName = null;
        ArrayList<String> rels = new ArrayList<String>();

        JSONObject inline = new JSONObject();
        if (m.isAsset()) {
            String base = m.dir + "/";
            collectAssets(ctx, base, rels, 0);
            for (String rel : rels) {
                byte[] data = readAssetBytes(ctx, base + rel);
                if (data == null) continue;
                String low = rel.toLowerCase();
                // 纹理走文件（体积大，避免 base64 膨胀）；页面用 new Image() 预解码，
                // 不经过 pixi 的 crossOrigin 逻辑，HarmonyOS 也不会拦。
                if (isTexture(low)) {
                    writeBytes(new File(resDir, rel), data);
                    map.put(rel, urlPath("res/" + rel));
                } else {
                    inline.put(rel, "data:" + mimeOf(low) + ";base64," + b64(data));
                }
                if (low.endsWith(".model3.json") || low.endsWith(".model.json")) modelJsonName = rel;
            }
        } else {
            File root = new File(m.dir);
            ArrayList<File> all = new ArrayList<File>();
            collectFiles(root, all, 0);
            for (File f : all) {
                String rel = relativize(root, f);
                byte[] data = readFileBytes(f);
                if (data == null) continue;
                String low = rel.toLowerCase();
                if (isTexture(low)) {
                    writeBytes(new File(resDir, rel), data);
                    map.put(rel, urlPath("res/" + rel));
                } else {
                    inline.put(rel, "data:" + mimeOf(low) + ";base64," + b64(data));
                }
                if (low.endsWith(".model3.json") || low.endsWith(".model.json")) modelJsonName = rel;
            }
        }
        if (modelJsonName == null) return false;
        cfg.put("files", inline);
        cfg.put("fileMap", map);
        cfg.put("modelJsonName", modelJsonName);
        cfg.put("modelJson", inline.optString(modelJsonName, ""));
        return true;
    }

    private static void writeBytes(File f, byte[] data) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
        fo.write(data);
        fo.close();
    }

    /** capture=true 时页面会在渲染完成后回传截图，用于生成缩略图。 */
    public static String build(Context ctx, Model m, boolean capture) {
        String spine = readAssetText(ctx, "spine-webgl.js");
        String tpl = readAssetText(ctx, "pet.html");
        if (spine == null || tpl == null) return null;

        String l2dJs = "";
        JSONObject cfg = new JSONObject();
        try {
            int winWpx = Prefs.getWinW(ctx), winHpx = Prefs.getWinH(ctx);
            cfg.put("kind", m.kind);
            cfg.put("w", winWpx > 0 ? winWpx : 200);
            cfg.put("h", winHpx > 0 ? winHpx : 240);
            cfg.put("scale", capture ? 1.0 : Prefs.getScale(ctx));
            cfg.put("opacity", capture ? 1.0 : Prefs.getOpacity(ctx));
            cfg.put("mix", 0.3);
            cfg.put("walkPx", 30);
            cfg.put("allowWalk", !capture && Prefs.getWalk(ctx));
            cfg.put("allowSit", !capture && Prefs.getSit(ctx));
            cfg.put("allowSleep", !capture && Prefs.getSleep(ctx));
            cfg.put("allowSpecial", !capture && Prefs.getSpecial(ctx));
            cfg.put("padBottom", (double) Prefs.getPadBottom(ctx));
            cfg.put("fitWide", Prefs.getFitWide(ctx));
            cfg.put("autoResize", Prefs.getAutoResize(ctx));
            if (capture) cfg.put("capture", true);
            if (!capture && m.kind == Model.KIND_LIVE2D && Prefs.getFaceTrack(ctx)) {
                cfg.put("faceTrack", true);
                JSONObject fo = new JSONObject();
                fo.put("smooth", (double) Prefs.getFaceSmooth(ctx));
                fo.put("gain", (double) Prefs.getFaceGain(ctx));
                fo.put("angle", Prefs.getFaceAngle(ctx));
                fo.put("mouth", (double) Prefs.getMouthGain(ctx));
                cfg.put("faceOpt", fo);
            }

            if (m.kind == Model.KIND_LIVE2D) {
                l2dJs = readAssetText(ctx, "l2d/pixi.min.js") + "\n"
                        + readAssetText(ctx, "l2d/live2dcubismcore.min.js") + "\n"
                        + readAssetText(ctx, "l2d/cubism4.min.js");
                if (l2dJs.length() < 1000) return null;
                if (!buildLive2DCfg(ctx, m, cfg)) return null;
            } else {
                cfg.put("spineScale", 0.38);
                if (!buildSpineCfg(ctx, m, cfg)) return null;
            }
        } catch (Throwable t) {
            Log.e(TAG, "build cfg failed", t);
            return null;
        }

        String faceMapJs2 = readAssetText(ctx, "face-map.js");
        if (faceMapJs2 == null) faceMapJs2 = "";
        return tpl.replace("__SPINE_JS__", spine)
                .replace("__FACE_MAP_JS__", faceMapJs2)
                .replace("__L2D_JS__", l2dJs)
                .replace("__CFG__", cfg.toString());
    }

    private static boolean buildSpineCfg(Context ctx, Model m, JSONObject cfg) throws Exception {
        String[] files = listModelDir(ctx, m);
        if (files == null) return false;
        String skelName = null, atlasName = null;
        ArrayList<String> pngs = new ArrayList<String>();
        for (String f : files) {
            String low = f.toLowerCase();
            if (low.endsWith(".skel")) skelName = f;
            else if (low.endsWith(".atlas")) atlasName = f;
            else if (low.endsWith(".png")) pngs.add(f);
        }
        if (skelName == null || atlasName == null || pngs.isEmpty()) return false;

        byte[] skel = readModelBytes(ctx, m, skelName);
        String atlas = readModelText(ctx, m, atlasName);
        byte[] png = readModelBytes(ctx, m, pngs.get(0));
        if (skel == null || atlas == null || png == null) return false;

        cfg.put("skel", b64(skel));
        cfg.put("atlas", b64(atlas.getBytes("UTF-8")));
        cfg.put("png", b64(png));
        return true;
    }

    private static boolean buildLive2DCfg(Context ctx, Model m, JSONObject cfg) throws Exception {
        JSONObject files = new JSONObject();
        String modelJsonName = null, modelJson = null;

        if (m.isAsset()) {
            String base = m.dir + "/";
            ArrayList<String> all = new ArrayList<String>();
            collectAssets(ctx, base, all, 0);
            for (String rel : all) {
                String low = rel.toLowerCase();
                byte[] data = readAssetBytes(ctx, base + rel);
                if (data == null) continue;
                files.put(rel, "data:" + mimeOf(low) + ";base64," + b64(data));
                if (low.endsWith(".model3.json") || low.endsWith(".model.json")) {
                    modelJsonName = rel; modelJson = b64(data);
                }
            }
        } else {
            File root = new File(m.dir);
            ArrayList<File> all = new ArrayList<File>();
            collectFiles(root, all, 0);
            for (File f : all) {
                String rel = relativize(root, f);
                String low = rel.toLowerCase();
                byte[] data = readFileBytes(f);
                if (data == null) continue;
                files.put(rel, "data:" + mimeOf(low) + ";base64," + b64(data));
                if (low.endsWith(".model3.json") || low.endsWith(".model.json")) {
                    modelJsonName = rel; modelJson = b64(data);
                }
            }
        }
        if (modelJsonName == null) return false;
        cfg.put("files", files);
        cfg.put("modelJsonName", modelJsonName);
        cfg.put("modelJson", modelJson);
        return true;
    }

    private static boolean isTexture(String low) {
        return low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg")
                || low.endsWith(".webp");
    }

    private static String mimeOf(String low) {
        if (low.endsWith(".png")) return "image/png";
        if (low.endsWith(".jpg") || low.endsWith(".jpeg")) return "image/jpeg";
        if (low.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    /** 列出 base 下所有文件（相对 base）。用 AssetIndex，避免 aapt 没写目录条目导致 list() 为空。 */
    private static void collectAssets(Context ctx, String base, ArrayList<String> out, int depth) {
        try {
            out.addAll(AssetIndex.listFiles(ctx, base));
        } catch (Throwable t) { Log.w(TAG, "collectAssets " + base, t); }
    }

    private static void collectFiles(File dir, ArrayList<File> out, int depth) {
        if (dir == null || depth > 4) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            if (f.isDirectory()) collectFiles(f, out, depth + 1);
            else out.add(f);
        }
    }

    private static String relativize(File root, File f) {
        String r = root.getAbsolutePath(), p = f.getAbsolutePath();
        if (p.startsWith(r)) {
            p = p.substring(r.length());
            if (p.length() > 0 && (p.charAt(0) == '/' || p.charAt(0) == 92)) p = p.substring(1);
        }
        return p.replace((char) 92, '/');
    }

    private static String[] listModelDir(Context ctx, Model m) {
        if (m.isAsset()) {
            try { return AssetIndex.list(ctx, m.dir); } catch (Throwable t) { return null; }
        }
        File[] kids = new File(m.dir).listFiles();
        if (kids == null) return null;
        String[] names = new String[kids.length];
        for (int i = 0; i < kids.length; i++) names[i] = kids[i].getName();
        return names;
    }

    private static byte[] readModelBytes(Context ctx, Model m, String name) {
        if (m.isAsset()) return readAssetBytes(ctx, m.dir + "/" + name);
        return readFileBytes(new File(m.dir, name));
    }

    private static String readModelText(Context ctx, Model m, String name) {
        byte[] b = readModelBytes(ctx, m, name);
        if (b == null) return null;
        try { return new String(b, "UTF-8"); } catch (Throwable t) { return null; }
    }

    /**
     * 静态资源缓存。
     *
     * spine-webgl.js 有 400KB、pet.html 40KB，每次切模型都要重新读一遍，
     * 快速切换时 IO 压力明显（还会反复 GC 大字符串）。
     * 这些文件在 APK 内不会变，缓存起来即可。
     */
    private static final java.util.HashMap<String, String> TEXT_CACHE =
            new java.util.HashMap<String, String>();

    static String readAssetText(Context ctx, String path) {
        synchronized (TEXT_CACHE) {
            String hit = TEXT_CACHE.get(path);
            if (hit != null) return hit;
        }
        byte[] b = readAssetBytes(ctx, path);
        if (b == null) return null;
        String v;
        try { v = new String(b, "UTF-8"); } catch (Throwable t) { return null; }
        // 只缓存静态模板/脚本，模型自身的文件不缓存（体积大且可能被替换）
        if (path.endsWith(".js") || path.endsWith(".html")) {
            synchronized (TEXT_CACHE) { TEXT_CACHE.put(path, v); }
        }
        return v;
    }

    static byte[] readAssetBytes(Context ctx, String path) {
        try {
            InputStream in = ctx.getAssets().open(path);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) {
            LogCat.log(ctx, "ASSET", "open failed: " + path + " (" + t + ")");
            return null;
        }
    }

    static byte[] readFileBytes(File f) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }

    static String b64(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }

    /**
     * 路径转义。
     *
     * 明日方舟的模型文件名常带 #（例如 build_char_1035_wisdel_sale#14.png），
     * 直接拼进 URL 时浏览器会把 # 之后当锚点，导致请求 404。
     * 这里只转义会破坏 URL 的字符，保留 / 作为路径分隔。
     */
    static String urlPath(String p) {
        StringBuilder sb = new StringBuilder(p.length() + 8);
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            switch (c) {
                case '#': sb.append("%23"); break;
                case '?': sb.append("%3F"); break;
                case '%': sb.append("%25"); break;
                case ' ': sb.append("%20"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    private PetHtml() {}
}
