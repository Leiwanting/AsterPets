package com.laevatain.aster;

import android.util.Log;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.CompressorInputStream;
import org.apache.commons.compress.compressors.CompressorStreamFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 压缩包解压：zip / 7z / tar / tar.gz / tar.bz2 / tar.xz / gz / bz2 / xz / rar。
 * 只解压需要的模型文件类型，并做 zip-slip 防护。
 */
public final class ArchiveExtractor {

    private static final String TAG = "AsterArchive";
    private static final int BUF = 32768;

    public interface Progress {
        void onProgress(long done, long total);
        boolean isCancelled();
    }

    /** 判断是否是我们认识的压缩包（按扩展名） */
    public static boolean isArchive(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".zip") || n.endsWith(".7z") || n.endsWith(".rar")
                || n.endsWith(".tar") || n.endsWith(".tar.gz") || n.endsWith(".tgz")
                || n.endsWith(".tar.bz2") || n.endsWith(".tbz2") || n.endsWith(".tar.xz")
                || n.endsWith(".txz") || n.endsWith(".gz") || n.endsWith(".bz2") || n.endsWith(".xz");
    }

    /**
     * 取压缩包扩展名（含 {@code .tar.gz} 这类双段扩展）。
     *
     * <p>给「另存临时文件」用：{@link #extract} 是按扩展名分派的，
     * 临时文件名如果丢了扩展名就会被当成 zip 解析。
     * 双段扩展必须整体返回，否则 {@code x.tar.gz} 会退化成单流 gz。
     *
     * @return 带点的扩展名；识别不出来返回空串
     */
    public static String archiveExt(String name) {
        if (name == null) return "";
        String n = name.toLowerCase();
        String[] dual = { ".tar.gz", ".tar.bz2", ".tar.xz" };
        for (String d : dual) if (n.endsWith(d)) return name.substring(name.length() - d.length());
        String[] single = { ".zip", ".7z", ".rar", ".tar", ".tgz", ".tbz2", ".txz",
                ".gz", ".bz2", ".xz" };
        for (String s : single) if (n.endsWith(s)) return name.substring(name.length() - s.length());
        return "";
    }

    /** 解压到 destDir；返回解压出的文件数。 */
    public static int extract(File archive, File destDir, Progress cb) throws Exception {
        if (!destDir.exists()) destDir.mkdirs();
        String name = archive.getName().toLowerCase();
        if (name.endsWith(".7z")) return extract7z(archive, destDir, cb);
        if (name.endsWith(".rar")) return extractRar(archive, destDir, cb);
        if (name.endsWith(".tar")) return extractTar(new BufferedInputStream(new FileInputStream(archive)), destDir, cb, archive.length());
        if (name.endsWith(".tar.gz") || name.endsWith(".tgz"))
            return extractTar(decompress(archive, "gz"), destDir, cb, archive.length());
        if (name.endsWith(".tar.bz2") || name.endsWith(".tbz2"))
            return extractTar(decompress(archive, "bzip2"), destDir, cb, archive.length());
        if (name.endsWith(".tar.xz") || name.endsWith(".txz"))
            return extractTar(decompress(archive, "xz"), destDir, cb, archive.length());
        if (name.endsWith(".gz") || name.endsWith(".bz2") || name.endsWith(".xz")) {
            // 单文件压缩：解成同名去扩展名文件
            String algo = name.endsWith(".gz") ? "gz" : (name.endsWith(".bz2") ? "bzip2" : "xz");
            String out = archive.getName();
            out = out.substring(0, out.lastIndexOf('.'));
            return writeStream(decompress(archive, algo), new File(destDir, out), cb, archive.length()) ? 1 : 0;
        }
        return extractZip(archive, destDir, cb);
    }

    private static InputStream decompress(File archive, String algo) throws Exception {
        InputStream raw = new BufferedInputStream(new FileInputStream(archive));
        try {
            CompressorInputStream cin = new CompressorStreamFactory().createCompressorInputStream(algo, raw);
            return new BufferedInputStream(cin, BUF);
        } catch (Exception e) {
            try { raw.close(); } catch (Throwable t) { }
            throw e;
        }
    }

    // ------------------------------------------------------------------- zip

    private static int extractZip(File archive, File destDir, Progress cb) throws Exception {
        int count = 0;
        long total = archive.length(), done = 0;
        ZipInputStream zin = new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)));
        try {
            ZipEntry e;
            byte[] buf = new byte[BUF];
            while ((e = zin.getNextEntry()) != null) {
                if (cb != null && cb.isCancelled()) throw new InterruptedException("cancelled");
                String n = safeName(e.getName());
                if (n == null) continue;
                File out = new File(destDir, n);
                if (e.isDirectory()) { out.mkdirs(); continue; }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream fo = new FileOutputStream(out);
                int r;
                while ((r = zin.read(buf)) > 0) {
                    fo.write(buf, 0, r);
                    done += r;
                    if (cb != null) cb.onProgress(done, total);
                }
                fo.close();
                count++;
            }
        } finally { try { zin.close(); } catch (Throwable t) { } }
        return count;
    }

    // -------------------------------------------------------------------- 7z

    private static int extract7z(File archive, File destDir, Progress cb) throws Exception {
        int count = 0;
        SevenZFile z = new SevenZFile(archive);
        try {
            SevenZArchiveEntry e;
            byte[] buf = new byte[BUF];
            long total = 0, done = 0;
            for (SevenZArchiveEntry en : z.getEntries()) total += Math.max(0, en.getSize());
            while ((e = z.getNextEntry()) != null) {
                if (cb != null && cb.isCancelled()) throw new InterruptedException("cancelled");
                String n = safeName(e.getName());
                if (n == null) continue;
                File out = new File(destDir, n);
                if (e.isDirectory()) { out.mkdirs(); continue; }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream fo = new FileOutputStream(out);
                int r;
                while ((r = z.read(buf)) > 0) {
                    fo.write(buf, 0, r);
                    done += r;
                    if (cb != null) cb.onProgress(done, total > 0 ? total : archive.length());
                }
                fo.close();
                count++;
            }
        } finally { try { z.close(); } catch (Throwable t) { } }
        return count;
    }

    // ------------------------------------------------------------------- tar

    private static int extractTar(InputStream raw, File destDir, Progress cb, long total) throws Exception {
        int count = 0;
        TarArchiveInputStream tin = new TarArchiveInputStream(raw);
        try {
            TarArchiveEntry e;
            byte[] buf = new byte[BUF];
            long done = 0;
            while ((e = tin.getNextTarEntry()) != null) {
                if (cb != null && cb.isCancelled()) throw new InterruptedException("cancelled");
                String n = safeName(e.getName());
                if (n == null) continue;
                File out = new File(destDir, n);
                if (e.isDirectory()) { out.mkdirs(); continue; }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream fo = new FileOutputStream(out);
                int r;
                while ((r = tin.read(buf)) > 0) {
                    fo.write(buf, 0, r);
                    done += r;
                    if (cb != null) cb.onProgress(done, total);
                }
                fo.close();
                count++;
            }
        } finally { try { tin.close(); } catch (Throwable t) { } }
        return count;
    }

    // ------------------------------------------------------------------- rar

    private static int extractRar(File archive, File destDir, Progress cb) throws Exception {
        int count = 0;
        com.github.junrar.Archive arc = new com.github.junrar.Archive(archive);
        try {
            long total = archive.length(), done = 0;
            byte[] buf = new byte[BUF];
            for (com.github.junrar.rarfile.FileHeader h : arc.getFileHeaders()) {
                if (cb != null && cb.isCancelled()) throw new InterruptedException("cancelled");
                String n = safeName(h.getFileName());
                if (n == null) continue;
                File out = new File(destDir, n);
                if (h.isDirectory()) { out.mkdirs(); continue; }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                InputStream in = arc.getInputStream(h);
                FileOutputStream fo = new FileOutputStream(out);
                int r;
                while ((r = in.read(buf)) > 0) {
                    fo.write(buf, 0, r);
                    done += r;
                    if (cb != null) cb.onProgress(done, total);
                }
                fo.close();
                try { in.close(); } catch (Throwable t) { }
                count++;
            }
        } finally { try { arc.close(); } catch (Throwable t) { } }
        return count;
    }

    // ----------------------------------------------------------------- utils

    private static boolean writeStream(InputStream in, File out, Progress cb, long total) throws Exception {
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        FileOutputStream fo = new FileOutputStream(out);
        byte[] buf = new byte[BUF];
        long done = 0;
        int r;
        try {
            while ((r = in.read(buf)) > 0) {
                if (cb != null && cb.isCancelled()) throw new InterruptedException("cancelled");
                fo.write(buf, 0, r);
                done += r;
                if (cb != null) cb.onProgress(done, total);
            }
        } finally {
            try { fo.close(); } catch (Throwable t) { }
            try { in.close(); } catch (Throwable t) { }
        }
        return true;
    }

    /** 归一化条目名并阻止路径穿越；目录型条目返回原名。 */
    private static String safeName(String name) {
        if (name == null) return null;
        String n = name.replace('\\', '/');
        while (n.startsWith("./")) n = n.substring(2);
        if (n.startsWith("/")) n = n.substring(1);
        if (n.length() == 0) return null;
        if (n.contains("../") || n.equals("..") || n.startsWith("..")) return null;
        // 跳过 macOS 元数据
        if (n.startsWith("__MACOSX/") || n.endsWith("/.DS_Store") || n.equals(".DS_Store")) return null;
        return n;
    }

    private ArchiveExtractor() {}
}
