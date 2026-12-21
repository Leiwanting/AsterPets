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
                            // 单文件：放进按文件名命名的目录（Spine 的三个文件同名，天然归到一起）
                            String base = f.getName();
                            int dot = base.lastIndexOf('.');
                            if (dot > 0) base = base.substring(0, dot);
                            // .tar.gz 之类已在 isArchive 分支处理；这里处理 .skel/.atlas/.png/.json
                            File sub = new File(unpack, ModelStore.sanitize(base));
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
                            String name = fd.name;
                            String skin = fd.kind == Model.KIND_LIVE2D ? "Live2D" : ctx.getString(R.string.imported_skin);
                            // 压缩包内常见外层目录名就是角色名，尽量用它
                            if (fd.dir.getParentFile() != null && !fd.dir.getParentFile().equals(unpack)) {
                                String parent = fd.dir.getParentFile().getName();
                                if (parent != null && parent.length() > 0 && !parent.startsWith("arc_")) {
                                    name = parent;
                                }
                            }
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
                        String name = fd.name;
                        if (fd.dir.getParentFile() != null && !fd.dir.getParentFile().equals(unpack)) {
                            String parent = fd.dir.getParentFile().getName();
                            if (parent != null && parent.length() > 0) name = parent;
                        }
                        Model m = ModelStore.register(ctx, fd.dir, fd.kind, name,
                                fd.kind == Model.KIND_LIVE2D ? "Live2D" : ctx.getString(R.string.imported_skin));
                        added.add(m);
                    }
                    cb.onDone(!added.isEmpty(), added.isEmpty()
                        ? ctx.getString(R.string.import_failed)
                        : ctx.getString(R.string.import_ok, added.size()), added);
                } catch (Throwable t) {
                    cb.onDone(false, ctx.getString(R.string.import_fail_detail, String.valueOf(t.getMessage())), added);
                } finally {
                    if (work != null) ModelStore.deleteTree(work);
                }
            }
        }).start();
    }

    private ModelImporter() {}
}
