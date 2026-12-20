package com.laevatain.aster;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * assets 条目索引。
 *
 * 为什么需要它：用 aapt 打包时不会写入目录条目，于是
 * AssetManager.list("models/Hiyori/1/Hiyori.2048") 返回空数组，
 * 导致子目录里的纹理 / 动作文件全都找不到。
 * 这里直接读 APK 的 ZIP 目录拿到完整条目清单，再按前缀过滤。
 */
public final class AssetIndex {

    private static final String TAG = "AsterAssetIndex";
    private static volatile Map<String, List<String>> sIndex;   // dir -> 子项名

    private static Map<String, List<String>> build(Context c) {
        Map<String, List<String>> map = new HashMap<String, List<String>>();
        ZipFile zf = null;
        try {
            ApplicationInfo ai = c.getApplicationInfo();
            zf = new ZipFile(ai.sourceDir);
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                if (!name.startsWith("assets/")) continue;
                String rel = name.substring("assets/".length());
                if (rel.length() == 0) continue;
                boolean isDir = rel.endsWith("/");
                if (isDir) rel = rel.substring(0, rel.length() - 1);
                int slash = rel.lastIndexOf('/');
                String dir = slash >= 0 ? rel.substring(0, slash) : "";
                String leaf = slash >= 0 ? rel.substring(slash + 1) : rel;
                if (leaf.length() == 0) continue;
                // 把 leaf 登记到 dir 下
                add(map, dir, leaf);
                // APK 没有目录条目时，中间目录不会作为别人的 leaf 出现，
                // 这里沿路径向上补齐每一级，保证递归能下钻到子目录。
                String p = dir;
                while (p != null && p.length() > 0) {
                    int s2 = p.lastIndexOf('/');
                    String parent = s2 >= 0 ? p.substring(0, s2) : "";
                    String leaf2 = s2 >= 0 ? p.substring(s2 + 1) : p;
                    add(map, parent, leaf2);
                    p = parent;
                }
                if (isDir && !map.containsKey(rel)) map.put(rel, new ArrayList<String>());
            }
            for (List<String> l : map.values()) Collections.sort(l);
        } catch (Throwable t) {
            Log.e(TAG, "build index failed", t);
        } finally {
            if (zf != null) try { zf.close(); } catch (Throwable t) { }
        }
        return map;
    }

    private static void add(Map<String, List<String>> map, String dir, String leaf) {
        if (leaf == null || leaf.length() == 0) return;
        List<String> kids = map.get(dir);
        if (kids == null) { kids = new ArrayList<String>(); map.put(dir, kids); }
        if (!kids.contains(leaf)) kids.add(leaf);
    }

    private static Map<String, List<String>> index(Context c) {
        Map<String, List<String>> m = sIndex;
        if (m == null) {
            synchronized (AssetIndex.class) {
                m = sIndex;
                if (m == null) { m = build(c); sIndex = m; }
            }
        }
        return m;
    }

    /** 等价于 AssetManager.list(dir)，但能正确处理没有目录条目的情况 */
    public static String[] list(Context c, String dir) {
        String d = dir == null ? "" : dir;
        while (d.endsWith("/")) d = d.substring(0, d.length() - 1);
        List<String> l = index(c).get(d);
        if (l == null || l.isEmpty()) return new String[0];
        return l.toArray(new String[l.size()]);
    }

    /**
     * 递归列出 dir 下所有文件（相对 dir 的路径）。
     * 注意：只把「在索引里没有子项」的条目当作文件，其余当作目录继续下钻。
     */
    public static List<String> listFiles(Context c, String dir) {
        List<String> out = new ArrayList<String>();
        String d = dir == null ? "" : dir;
        while (d.endsWith("/")) d = d.substring(0, d.length() - 1);
        collect(c, d, "", out, 0);
        return out;
    }

    private static void collect(Context c, String base, String rel, List<String> out, int depth) {
        if (depth > 8) return;
        String cur = rel.length() == 0 ? base : base + "/" + rel;
        List<String> kids = index(c).get(cur);
        if (kids == null) return;
        for (String k : kids) {
            String childRel = rel.length() == 0 ? k : rel + "/" + k;
            String childPath = base.length() == 0 ? childRel : base + "/" + childRel;
            List<String> sub = index(c).get(childPath);
            if (sub != null && !sub.isEmpty()) {
                // 有子项 -> 目录，继续下钻
                collect(c, base, childRel, out, depth + 1);
            } else {
                // 没有子项（或空目录条目）-> 当作文件
                out.add(childRel);
            }
        }
    }

    public static void invalidate() { sIndex = null; }

    private AssetIndex() {}
}
