package com.laevatain.aster;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 全局崩溃捕获。
 *
 * <p>这个项目的主要用户是「只有手机、没有电脑、装不了 adb」的人。
 * 崩溃后 logcat 拿不到，等于问题永远查不清。所以：
 * <ol>
 *   <li>捕获未处理异常，把堆栈写进 {@code files/last_crash.txt}</li>
 *   <li>同时往 {@link LogCat} 塞一条，方便在「查看日志」里看到</li>
 *   <li>下次启动时由 {@link MainActivity} 检测到文件并弹窗，可直接复制</li>
 * </ol>
 *
 * <p>注意：这里不吞异常。写完之后仍然交回给系统默认处理器，
 * 该闪退还是闪退 —— 只是留了证据。
 */
public final class CrashHandler implements Thread.UncaughtExceptionHandler {

    private static final String FILE = "last_crash.txt";
    private static final String PREFS = "aster_crash";
    private static final String KEY_SEEN = "seen_at";

    private final Context app;
    private final Thread.UncaughtExceptionHandler prev;

    private CrashHandler(Context app, Thread.UncaughtExceptionHandler prev) {
        this.app = app;
        this.prev = prev;
    }

    /** 在 Application / Activity 最早时机调用一次 */
    public static void install(Context ctx) {
        try {
            Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
            if (prev instanceof CrashHandler) return;      // 避免重复安装
            Thread.setDefaultUncaughtExceptionHandler(
                    new CrashHandler(ctx.getApplicationContext(), prev));
        } catch (Throwable t) {
            // 装不上就算了，不能因为装崩溃处理器而崩溃
        }
    }

    @Override public void uncaughtException(Thread t, Throwable e) {
        try { write(t, e); } catch (Throwable ignored) { }
        if (prev != null) prev.uncaughtException(t, e);
    }

    private void write(Thread t, Throwable e) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("time    : " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date()));
        pw.println("version : " + Updater.currentVersion(app));
        pw.println("device  : " + Build.MANUFACTURER + " " + Build.MODEL);
        pw.println("android : " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        pw.println("thread  : " + (t == null ? "?" : t.getName()));
        pw.println();
        e.printStackTrace(pw);
        pw.flush();

        String text = sw.toString();

        // 1) 落盘
        File f = new File(app.getFilesDir(), FILE);
        java.io.FileOutputStream fo = null;
        try {
            fo = new java.io.FileOutputStream(f);
            fo.write(text.getBytes("UTF-8"));
            fo.flush();
        } catch (Throwable ignored) {
        } finally {
            if (fo != null) try { fo.close(); } catch (Throwable ignored) { }
        }

        // 2) 进日志页
        LogCat.log(app, "CRASH", app.getString(R.string.crash_log_line));
    }

    // ---------------------------------------------------------------- 读取

    /** 是否有未查看的崩溃记录 */
    public static boolean hasUnseen(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists() || f.length() == 0) return false;
        long seen = prefs(c).getLong(KEY_SEEN, 0);
        return f.lastModified() > seen;
    }

    /** 读取崩溃内容，没有则返回 null */
    public static String read(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists() || f.length() == 0) return null;
        try {
            byte[] buf = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                int off = 0;
                while (off < buf.length) {
                    int n = in.read(buf, off, buf.length - off);
                    if (n <= 0) break;
                    off += n;
                }
            } finally {
                in.close();
            }
            return new String(buf, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    /** 标记已查看，之后不再弹窗 */
    public static void markSeen(Context c) {
        prefs(c).edit().putLong(KEY_SEEN, System.currentTimeMillis()).apply();
    }

    /** 清空崩溃记录 */
    public static void clear(Context c) {
        try {
            File f = new File(c.getFilesDir(), FILE);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) { }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
