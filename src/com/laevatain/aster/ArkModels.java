package com.laevatain.aster;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * Ark-Models 模型库索引（isHarryh/Ark-Models 的 models_data.json）。
 *
 * <p>给「内置模型库浏览器」用：把 3331 条索引读出来，用户搜名字点一下，
 * 拼出仓库目录地址交给现有的导入流程（{@link RepoDir} + {@link ModelImporter}）。
 *
 * <p>索引文件约 2 MB，下完缓存到 {@code files/ark_models_index.json}，
 * 24 小时内不重复下载（仓库更新不频繁，省流量）。
 */
public final class ArkModels {

    private static final String URL =
            "https://raw.githubusercontent.com/isHarryh/Ark-Models/main/models_data.json";
    private static final String CACHE = "ark_models_index.json";
    private static final long CACHE_TTL_MS = 24L * 3600 * 1000;

    /** 一条模型索引 */
    public static final class Entry {
        public final String key;         // 目录名，如 285_medic2
        public final String type;        // Operator / Enemy / DynIllust
        public final String dir;         // models / models_enemies / models_illust
        public final String name;        // 干员中文名
        public final String appellation; // 英文名
        public final String skin;        // 皮肤名
        public final String assetId;     // 资源代号

        Entry(String key, String type, String dir, String name,
              String appellation, String skin, String assetId) {
            this.key = key; this.type = type; this.dir = dir;
            this.name = name; this.appellation = appellation;
            this.skin = skin; this.assetId = assetId;
        }

        /** 列表里显示的一行 */
        public String label() {
            String n = name == null ? key : name;
            String s = skin == null ? "" : skin;
            return s.length() > 0 ? n + " · " + s : n;
        }

        /** 搜索匹配：中文名 / 英文名 / 皮肤 / 目录名 */
        public boolean matches(String q) {
            if (q == null || q.length() == 0) return true;
            String hay = (name + " " + appellation + " " + skin + " " + key)
                    .toLowerCase(java.util.Locale.ROOT);
            return hay.contains(q);
        }
    }

    private ArkModels() { }

    public static File cacheFile(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), CACHE);
    }

    /**
     * 读索引文本。缓存过期/不存在时同步下载（调用方必须在后台线程调）。
     *
     * @return JSON 文本；失败返回 null（失败时若旧缓存还在就用旧缓存）
     */
    public static String load(Context c) {
        File f = cacheFile(c);
        boolean fresh = f.exists() && f.length() > 1000
                && System.currentTimeMillis() - f.lastModified() < CACHE_TTL_MS;
        if (!fresh) {
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            try {
                Downloader.Result r = Downloader.downloadWithMirrors(URL, tmp, null);
                if (r != null && r.ok && tmp.length() > 1000) {
                    if (f.exists()) f.delete();
                    tmp.renameTo(f);
                } else {
                    tmp.delete();
                }
            } catch (Throwable t) {
                try { tmp.delete(); } catch (Throwable t2) { }
            }
        }
        if (!f.exists()) return null;
        try { return ModelStore.readText(f); } catch (Throwable t) { return null; }
    }

    /** 解析索引 JSON */
    public static List<Entry> parse(String json) {
        List<Entry> out = new ArrayList<Entry>();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject dirs = root.optJSONObject("storageDirectory");
            JSONObject data = root.optJSONObject("data");
            if (data == null) return out;
            Iterator<String> it = data.keys();
            while (it.hasNext()) {
                String key = it.next();
                JSONObject o = data.optJSONObject(key);
                if (o == null) continue;
                String type = o.optString("type", "Operator");
                String dir = dirs == null ? "models" : dirs.optString(type, "models");
                out.add(new Entry(key, type, dir,
                        o.optString("name", ""),
                        o.optString("appellation", ""),
                        o.optString("skinGroupName", ""),
                        o.optString("assetId", key)));
            }
        } catch (Throwable t) { }
        // 干员在前，同类按名字排序
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                int ta = "Operator".equals(a.type) ? 0 : ("DynIllust".equals(a.type) ? 1 : 2);
                int tb = "Operator".equals(b.type) ? 0 : ("DynIllust".equals(b.type) ? 1 : 2);
                if (ta != tb) return ta - tb;
                return a.label().compareToIgnoreCase(b.label());
            }
        });
        return out;
    }

    /**
     * Gitee 镜像仓库（fuyufjh/Ark-Models）。
     *
     * <p>GitHub 的 contents API 未登录只有 60 次/小时，展开一个模型目录就要 1 次，
     * 很容易打满；Gitee 的 API 不卡这么死，而且国内直连也快。
     * 镜像不是全量（718/977），缺的模型由 RepoDir 自动回落 GitHub。
     */
    public static final String GITEE_OWNER = "fuyufjh";
    public static final String GITEE_REPO = "Ark-Models";

    /** 某条索引对应的目录地址（Gitee 镜像优先；key 里的 # 必须转义） */
    public static String treeUrl(Entry e) {
        return "https://gitee.com/" + GITEE_OWNER + "/" + GITEE_REPO + "/tree/main/"
                + e.dir + "/" + encodeSegment(e.key);
    }

    /** 路径段编码：把 # 等字符转义，不然 URL 解析会把 # 后面当 fragment 丢掉 */
    private static String encodeSegment(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Throwable t) {
            return s;
        }
    }
}
