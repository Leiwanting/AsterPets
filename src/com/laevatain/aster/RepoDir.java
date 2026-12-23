package com.laevatain.aster;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 把「网页目录地址」展开成真实文件直链。
 *
 * <p>用户经常直接粘仓库页面地址，比如：
 * <pre>
 *   https://github.com/owner/repo/tree/main/modules
 *   https://gitee.com/owner/repo/tree/main/res/Ptilopsis
 * </pre>
 * 这些是 HTML 页面，直接下载只会拿到一堆标签，识别模型必然失败。
 *
 * <p>这里识别出 (平台, owner, repo, ref, path)，调对应平台的 contents API
 * 递归列出目录下的文件，再转成 raw 直链交给下载器。
 *
 * <p>只处理「已知 Git 托管平台 + 目录路径」的情况；普通文件直链原样返回。
 */
public final class RepoDir {

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0 Mobile Safari/537.36";

    /** 递归深度上限，防止误点仓库根目录时拉爆 */
    private static final int MAX_DEPTH = 4;
    /** 最多展开的文件数 */
    private static final int MAX_FILES = 120;

    /**
     * 最近一次展开是否因接口限流失败。
     *
     * <p>GitHub 的 contents API 未认证时只有 60 次/小时，展开一个大目录
     * （MAX_DEPTH=4、MAX_FILES=120）很容易打满。打满后 API 返回 403，
     * 这里原来只是静默返回空列表 —— 用户看到的是「没找到模型」，
     * 完全不知道其实是限流。用这个标记让上层给出准确提示。
     */
    private static volatile boolean sRateLimited = false;

    /** 上一次展开是否撞上限流；读之前建议先调 {@link #clearRateLimitFlag()} */
    public static boolean wasRateLimited() { return sRateLimited; }

    public static void clearRateLimitFlag() { sRateLimited = false; }

    /** 一个目录地址的解析结果 */
    public static final class Parsed {
        public final String host;      // github.com / gitee.com
        public final String owner;
        public final String repo;
        public final String ref;       // 分支 / tag，可能为空（走默认分支）
        public final String path;      // 目录路径，可能为空（仓库根）
        public final String kind;      // "tree" 目录 / "blob" 文件 / "raw" 直链

        Parsed(String host, String owner, String repo, String ref, String path, String kind) {
            this.host = host; this.owner = owner; this.repo = repo;
            this.ref = ref; this.path = path; this.kind = kind;
        }

        boolean isDir() { return "tree".equals(kind); }
    }

    private RepoDir() { }

    /**
     * 解析仓库地址。
     *
     * <p>支持的形式：
     * <pre>
     *   https://github.com/o/r/tree/ref/path
     *   https://github.com/o/r/blob/ref/path
     *   https://github.com/o/r/raw/ref/path
     *   https://raw.githubusercontent.com/o/r/ref/path
     *   https://gitee.com/o/r/tree/ref/path
     *   https://gitee.com/o/r/blob/ref/path
     *   https://gitee.com/o/r/raw/ref/path
     * </pre>
     * 解析不出来返回 null（当作普通链接处理）。
     */
    public static Parsed parse(String url) {
        if (url == null) return null;
        try {
            URL u = new URL(url.trim());
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
            String rawPath = u.getPath() == null ? "" : u.getPath();
            // 路径里的 %23 之类要还原成 #，否则 API 查不到
            String path = URLDecoder.decode(rawPath, "UTF-8");
            String[] seg = path.split("/");
            // 去掉开头的空串
            List<String> s = new ArrayList<String>();
            for (String x : seg) if (x != null && x.length() > 0) s.add(x);
            if (s.size() < 2) return null;

            // ---- raw.githubusercontent.com/o/r/ref/path ----
            if (host.equals("raw.githubusercontent.com")) {
                if (s.size() < 3) return null;
                String rest = join(s, 3);
                return new Parsed("github.com", s.get(0), s.get(1), s.get(2), rest, "raw");
            }

            // ---- github.com / gitee.com ----
            if (!host.equals("github.com") && !host.equals("gitee.com")) return null;
            String owner = s.get(0), repo = s.get(1);
            if (s.size() < 3) {
                // 只有 owner/repo，指向仓库根目录
                return new Parsed(host, owner, repo, "", "", "tree");
            }

            String kind = s.get(2);
            // /tree/ /blob/ /raw/ 后面跟 ref，ref 可能带斜杠（如 feature/x），
            // 这里无法完美区分，退而求其次：先当 ref 是单段，剩余当 path。
            if (kind.equals("tree") || kind.equals("blob") || kind.equals("raw")) {
                if (s.size() < 4) return new Parsed(host, owner, repo, "", "", kind);
                String ref = s.get(3);
                String rest = s.size() > 4 ? join(s, 4) : "";
                return new Parsed(host, owner, repo, ref, rest, kind);
            }
            // 其他（issues/pulls/releases 等）不当仓库目录处理
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String join(List<String> s, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < s.size(); i++) {
            if (sb.length() > 0) sb.append('/');
            sb.append(s.get(i));
        }
        return sb.toString();
    }

    /**
     * 把一批用户输入展开成真实文件直链。
     *
     * <p>非目录地址原样保留；目录地址递归展开成文件。
     * 返回的顺序保持输入顺序，目录内按文件名排序。
     */
    public static List<String> expandAll(List<String> input) {
        List<String> out = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();
        for (String u : input) {
            if (u == null || u.trim().length() == 0) continue;
            String t = u.trim();
            Parsed p = parse(t);
            if (p != null && p.isDir()) {
                List<String> files = expandDir(p);
                if (!files.isEmpty()) {
                    for (String f : files) if (seen.add(f)) out.add(f);
                    continue;
                }
                // 展开失败：保留原地址，让上层给出「没找到模型」的提示
            }
            if (seen.add(t)) out.add(t);
        }
        return out;
    }

    /**
     * 递归列出一个目录下的所有文件，转成 raw 直链。
     *
     * <p>GitHub 与 Gitee 的 contents API 结构基本一致：
     * 数组，每项有 {@code type}(file/dir)、{@code name}、{@code path}、{@code download_url}。
     */
    public static List<String> expandDir(Parsed p) {
        List<String> files = new ArrayList<String>();
        try {
            // 社区 Gitee 镜像优先（GitHub API 限流 60/小时，Gitee 宽松得多）
            Parsed mirror = giteeMirror(p);
            if (mirror != null) {
                walk(mirror, mirror.path, 0, files);
                if (!files.isEmpty()) return files;
            }
            walk(p, p.path, 0, files);
        } catch (Throwable t) {
            // 忽略，返回已收集的部分
        }
        return files;
    }

    /**
     * 已知的 Gitee 镜像仓库映射。
     *
     * <p>目前只认 isHarryh/Ark-Models → fuyufjh/Ark-Models（社区维护的镜像，
     * 覆盖 718/977 个模型；镜像没有的模型会自动回落 GitHub API）。
     * 这样即使用户粘的是 GitHub 地址也不会撞 60 次/小时的限流。
     */
    private static Parsed giteeMirror(Parsed p) {
        if (p == null || !"github.com".equals(p.host)) return null;
        if (!"isHarryh".equalsIgnoreCase(p.owner)
                || !"Ark-Models".equalsIgnoreCase(p.repo)) return null;
        return new Parsed("gitee.com", "fuyufjh", "Ark-Models", p.ref, p.path, p.kind);
    }

    private static void walk(Parsed p, String dir, int depth, List<String> files) {
        if (depth > MAX_DEPTH || files.size() >= MAX_FILES) return;
        String api = apiUrl(p, dir);
        String json = httpGet(api);
        if (json == null) return;

        try {
            JSONArray arr = new JSONArray(json);
            // 目录内的文件先收集，再递归子目录，保证「先文件后子目录」的顺序稳定
            List<String[]> subDirs = new ArrayList<String[]>();
            List<String> here = new ArrayList<String>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String type = o.optString("type", "");
                String path = o.optString("path", "");
                String name = o.optString("name", "");
                if ("file".equals(type)) {
                    if (isModelFile(name)) {
                        /*
                         * 不要用 API 返回的 download_url。
                         *
                         * Gitee 返回的 download_url 里 '#' 是未编码的原文
                         * （.../build_char_128_plosis_epoque#3.atlas），
                         * 直接请求会被当成 fragment，服务端只收到 '#' 之前的部分 → 404。
                         * 统一自己拼 raw 直链，由 encodePath() 把 '#' 转成 %23。
                         */
                        here.add(rawUrl(p, path));
                    }
                } else if ("dir".equals(type) || "submodule".equals(type)) {
                    subDirs.add(new String[]{path, name});
                }
            }
            Collections.sort(here);
            files.addAll(here);
            for (String[] d : subDirs) {
                if (files.size() >= MAX_FILES) break;
                walk(p, d[0], depth + 1, files);
            }
        } catch (Throwable t) {
            // JSON 解析失败，忽略
        }
    }

    /** 只看模型相关文件，避免把 README / .gitignore 也拉下来 */
    static boolean isModelFile(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        return n.endsWith(".skel") || n.endsWith(".atlas") || n.endsWith(".png")
                || n.endsWith(".moc3") || n.endsWith(".json")
                || n.endsWith(".physics3.json") || n.endsWith(".motion3.json");
    }

    /** contents API 地址 */
    private static String apiUrl(Parsed p, String dir) {
        String ref = p.ref == null || p.ref.length() == 0 ? "" : p.ref;
        String d = dir == null ? "" : dir;
        if ("github.com".equals(p.host)) {
            StringBuilder sb = new StringBuilder("https://api.github.com/repos/")
                    .append(p.owner).append('/').append(p.repo).append("/contents");
            if (d.length() > 0) sb.append('/').append(encodePath(d));
            if (ref.length() > 0) sb.append("?ref=").append(encode(ref));
            return sb.toString();
        }
        // Gitee
        StringBuilder sb = new StringBuilder("https://gitee.com/api/v5/repos/")
                .append(p.owner).append('/').append(p.repo).append("/contents");
        if (d.length() > 0) sb.append('/').append(encodePath(d));
        if (ref.length() > 0) sb.append("?ref=").append(encode(ref));
        return sb.toString();
    }

    /** 生成 raw 直链（API 没给 download_url 时兜底） */
    private static String rawUrl(Parsed p, String path) {
        // ref 为空时用 main 兜底；Gitee 新仓库默认也是 main
        String ref = p.ref == null || p.ref.length() == 0 ? "main" : p.ref;
        if ("github.com".equals(p.host)) {
            return "https://raw.githubusercontent.com/" + p.owner + "/" + p.repo
                    + "/" + ref + "/" + encodePath(path);
        }
        return "https://gitee.com/" + p.owner + "/" + p.repo + "/raw/" + ref + "/"
                + encodePath(path);
    }

    /** 路径按段编码，保留 / */
    private static String encodePath(String path) {
        StringBuilder sb = new StringBuilder();
        for (String seg : path.split("/")) {
            if (sb.length() > 0) sb.append('/');
            sb.append(encode(seg));
        }
        return sb.toString();
    }

    private static String encode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Throwable t) {
            return s;
        }
    }

    private static String httpGet(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            /*
             * 403 / 429 基本都是限流。
             *
             * GitHub 未认证 60 次/小时，打满后返回 403 且 body 里带
             * "API rate limit exceeded"。这里标记一下，让上层能提示用户，
             * 而不是只看到「没找到模型」。
             */
            if (code == 403 || code == 429) {
                sRateLimited = true;
                android.util.Log.w("AsterRepoDir", "API limited: HTTP " + code + " " + url);
            }
            if (code >= 400) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable t) { }
        }
    }
}
