package com.laevatain.aster;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 模型导入：下载（可选）-> 解压 -> 识别 -> 登记。
 * 支持：
 *  - Spine 单模型：.skel + .atlas + .png（直接给三个文件的直链）
 *  - 压缩包：zip / 7z / rar / tar / tar.gz / tar.bz2 / tar.xz
 *  - Live2D：Cubism 3/4 的 *.model3.json 目录或压缩包
 */
public final class ModelImporter {

    private static final String TAG = "AsterImporter";

    public interface Callback {
        void onStage(String stage);                 // 进度文字
        void onProgress(long done, long total);     // 字节进度（total<=0 表示未知）
        boolean isCancelled();
        void onDone(boolean ok, String message, List<Model> added);
    }

    /** 支持的直链文件后缀（单文件模型 / 压缩包） */
    public static boolean isSupportedFile(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".skel") || n.endsWith(".atlas") || n.endsWith(".png")
                || n.endsWith(".moc3") || n.endsWith(".model3.json") || n.endsWith(".model.json")
                || n.endsWith(".motion3.json") || n.endsWith(".physics3.json")
                || n.endsWith(".pose3.json") || n.endsWith(".cdi3.json") || n.endsWith(".userdata3.json")
                || ArchiveExtractor.isArchive(n);
    }

    /**
     * 从一批 URL 导入。urls 可以是：
     *  - 一个压缩包
     *  - 一个 Spine 模型的 .skel / .atlas / .png 三个直链
     *  - 一个 Live2D 模型的若干 json/png 直链
     *  - 多个压缩包
     */
    public static void importUrls(final Context ctx, final List<String> urls, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                List<Model> added = new ArrayList<Model>();
                File work = null;
                try {
                    if (urls == null || urls.isEmpty()) {
                        cb.onDone(false, ctx.getString(R.string.import_no_url), added);
                        return;
                    }

                    // 先把「网页目录地址」展开成真实文件直链。
                    // 用户经常直接粘 /tree/ 页面地址，那是 HTML，下载下来识别不出模型。
                    List<String> urls0 = urls;
                    boolean hasDir = false;
                    for (String u : urls0) {
                        RepoDir.Parsed rp = RepoDir.parse(u);
                        if (rp != null && rp.isDir()) { hasDir = true; break; }
                    }
                    if (hasDir) {
                        cb.onStage(ctx.getString(R.string.import_expanding));
                        RepoDir.clearRateLimitFlag();
                        List<String> expanded = RepoDir.expandAll(urls0);
                        if (expanded.size() > urls0.size()) {
                            LogCat.log(ctx, "HTTP", "目录已展开为 " + expanded.size() + " 个文件");
                            urls0 = expanded;
                        } else if (RepoDir.wasRateLimited()) {
                            /*
                             * 展开失败且原因是被限流 —— 必须明确告诉用户。
                             * 否则只会看到「压缩包里没有找到模型」，完全误导。
                             */
                            cb.onDone(false, ctx.getString(R.string.import_api_rate_limited), added);
                            return;
                        }
                    }
                    final List<String> urls = urls0;
                    work = new File(ctx.getCacheDir(), "import_" + System.currentTimeMillis());
                    work.mkdirs();
                    File dl = new File(work, "dl");
                    dl.mkdirs();

                    // 1) 下载全部文件
                    List<File> downloaded = new ArrayList<File>();
                    int idx = 0;
                    for (String url : urls) {
                        if (cb.isCancelled()) { cb.onDone(false, ctx.getString(R.string.import_cancelled), added); return; }
                        idx++;
                        String name = Downloader.guessName(url);
                        String ext = Downloader.guessExt(url);
                        File dest = new File(dl, name + ext);
                        final String label = ctx.getString(R.string.import_downloading_n, idx, urls.size());
                        cb.onStage(label);
                        final int fi = idx;
                        // 用带镜像回退的版本：raw.githubusercontent.com 常被重置
                        Downloader.Result r = Downloader.downloadWithMirrors(url, dest, new Downloader.Progress() {
                            @Override public void onProgress(long done, long total) { cb.onProgress(done, total); }
                            @Override public boolean isCancelled() { return cb.isCancelled(); }
                            @Override public Context ctx() { return ctx; }
                        });
                        if (!r.ok) {
                            cb.onDone(false, ctx.getString(R.string.import_download_failed, r.message), added);
                            return;
                        }
                        downloaded.add(dest);
                    }

                    // 2) 解压 / 归位
                    cb.onStage(ctx.getString(R.string.import_extracting));
                    File unpack = new File(work, "unpack");
                    unpack.mkdirs();
                    int totalFiles = 0;
                    for (File f : downloaded) {
                        if (ArchiveExtractor.isArchive(f.getName())) {
                            File sub = new File(unpack, "arc_" + System.currentTimeMillis());
                            sub.mkdirs();
                            totalFiles += ArchiveExtractor.extract(f, sub, new ArchiveExtractor.Progress() {
                                @Override public void onProgress(long done, long total) { cb.onProgress(done, total); }
                                @Override public boolean isCancelled() { return cb.isCancelled(); }
                            });
                        } else {
                            /*
                             * 单文件：放进按文件名命名的目录。
                             *
                             * Spine 三件套共用同一个 basename（xxx.skel/.atlas/.png），
                             * 所以「去掉扩展名当目录名」天然能把它们归到一起。
                             *
                             * 注意不能用 ModelStore.sanitize：它会把 '#' 换成 '_'，
                             * 而明日方舟的资源名里有 epoque#3 这种，转义后
                             * 三件套的 basename 就不再一致，会被拆成三个目录。
                             */
                            String base = f.getName();
                            int dot = base.lastIndexOf('.');
                            if (dot > 0) base = base.substring(0, dot);
                            // .tar.gz 之类已在 isArchive 分支处理；这里处理 .skel/.atlas/.png/.json
                            File sub = new File(unpack, Downloader.safeFileName(base));
                            sub.mkdirs();
                            ModelStore.copyTree(f, new File(sub, f.getName()));
                            totalFiles++;
                        }
                    }
                    if (cb.isCancelled()) { cb.onDone(false, ctx.getString(R.string.import_cancelled), added); return; }

                    // 3) 识别
                    cb.onStage(ctx.getString(R.string.import_detecting));
                    List<ModelDetector.Found> found = ModelDetector.scan(unpack);
                    if (found.isEmpty()) {
                        cb.onDone(false, ctx.getString(R.string.import_no_model_in_zip), added);
                        return;
                    }

                    // 4) 登记
                    cb.onStage(ctx.getString(R.string.import_installing));
                    int n = 0;
                    for (ModelDetector.Found fd : found) {
                        if (cb.isCancelled()) break;
                        n++;
                        try {
                            // 压缩包内常见外层目录名就是角色名，优先用它
                            String raw = fd.name;
                            if (fd.dir.getParentFile() != null && !fd.dir.getParentFile().equals(unpack)) {
                                String parent = fd.dir.getParentFile().getName();
                                if (parent != null && parent.length() > 0 && !parent.startsWith("arc_")) {
                                    raw = parent;
                                }
                            }
                            String name = prettyName(ctx, raw);
                            String skin = prettySkin(ctx, raw, fd.kind);
                            Model m = ModelStore.register(ctx, fd.dir, fd.kind, name, skin);
                            added.add(m);
                        } catch (Throwable t) {
                            Log.e(TAG, "register failed", t);
                        }
                    }
                    if (added.isEmpty()) {
                        cb.onDone(false, ctx.getString(R.string.import_install_failed), added);
                        return;
                    }
                    cb.onDone(true, ctx.getString(R.string.import_ok, added.size()), added);
                } catch (Throwable t) {
                    Log.e(TAG, "import failed", t);
                    cb.onDone(false, ctx.getString(R.string.import_fail_detail, String.valueOf(t.getMessage())), added);
                } finally {
                    if (work != null) ModelStore.deleteTree(work);
                }
            }
        }).start();
    }

    /** 从本地已存在的压缩包导入（给“从文件导入”用） */
    public static void importArchive(final Context ctx, final File archive, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                List<Model> added = new ArrayList<Model>();
                File work = null;
                try {
                    work = new File(ctx.getCacheDir(), "import_" + System.currentTimeMillis());
                    File unpack = new File(work, "unpack");
                    unpack.mkdirs();
                    cb.onStage(ctx.getString(R.string.import_extracting));
                    ArchiveExtractor.extract(archive, unpack, new ArchiveExtractor.Progress() {
                        @Override public void onProgress(long done, long total) { cb.onProgress(done, total); }
                        @Override public boolean isCancelled() { return cb.isCancelled(); }
                    });
                    cb.onStage(ctx.getString(R.string.import_detecting));
                    List<ModelDetector.Found> found = ModelDetector.scan(unpack);
                    if (found.isEmpty()) { cb.onDone(false, ctx.getString(R.string.import_no_model), added); return; }
                    for (ModelDetector.Found fd : found) {
                        if (cb.isCancelled()) break;
                        String raw = fd.name;
                        if (fd.dir.getParentFile() != null && !fd.dir.getParentFile().equals(unpack)) {
                            String parent = fd.dir.getParentFile().getName();
                            if (parent != null && parent.length() > 0) raw = parent;
                        }
                        Model m = ModelStore.register(ctx, fd.dir, fd.kind,
                                prettyName(ctx, raw), prettySkin(ctx, raw, fd.kind));
                        added.add(m);
                    }
                    cb.onDone(!added.isEmpty(), added.isEmpty()
                        ? ctx.getString(R.string.import_failed)
                        : ctx.getString(R.string.import_ok, added.size()), added);
                } catch (Throwable t) {
                    cb.onDone(false, ctx.getString(R.string.import_fail_detail, String.valueOf(t.getMessage())), added);
                } finally {
                    if (work != null) ModelStore.deleteTree(work);
                    // 从「本地文件」导入时传进来的是 cache 里的临时副本，用完删掉
                    try { if (archive != null && archive.exists()) archive.delete(); } catch (Throwable t) { }
                }
            }
        }).start();
    }

    /**
     * 把资源名整理成可读的模型名。
     *
     * <p>{@code build_char_128_plosis_epoque#3} → 「白面鸮」
     * <p>认不出来的代号 → 去掉 build_ 前缀、下划线换空格
     */
    static String prettyName(android.content.Context ctx, String raw) {
        int res = CharNames.guessNameRes(raw);
        if (res != 0) {
            try { return ctx.getString(res); } catch (Throwable t) { }
        }
        String p = CharNames.prettify(raw);
        return p.length() == 0 ? raw : p;
    }

    /**
     * 皮肤名。
     *
     * <p>Live2D 固定显示 "Live2D"；Spine 认得出代号时用资源名后缀，
     * 认不出就用「导入模型」。
     */
    static String prettySkin(android.content.Context ctx, String raw, int kind) {
        if (kind == Model.KIND_LIVE2D) return "Live2D";
        String skin = CharNames.guessSkin(raw);
        if (skin.length() > 0) return skin;
        return ctx.getString(R.string.imported_skin);
    }

    private ModelImporter() {}
}
