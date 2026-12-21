package com.laevatain.aster;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 轻量日志：写文件，方便在没有电脑时直接在 App 里查看。 */
public final class LogCat {

    private static final String TAG = "AsterLog";

    /** 日志写入时的监听器，供实时日志面板订阅（主线程回调） */
    public interface Listener { void onLog(String line); }
    private static volatile Listener listener;
    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    public static void setListener(Listener l) { listener = l; }
    private static final String FILE = "aster.log";
    private static final long MAX = 512 * 1024;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    public static File file(Context c) { return new File(c.getApplicationContext().getFilesDir(), FILE); }

    public static synchronized void log(Context c, String tag, String msg) {
        try {
            Log.i(tag, msg);
            File f = file(c);
            if (f.exists() && f.length() > MAX) {
                File old = new File(f.getParentFile(), FILE + ".old");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            FileOutputStream fo = new FileOutputStream(f, true);
            final String line = FMT.format(new Date()) + " [" + tag + "] " + msg + "\n";
            fo.write(line.getBytes("UTF-8"));
            fo.close();
            // 通知实时面板（切主线程，避免在渲染线程里碰 UI）
            final Listener l = listener;
            if (l != null) {
                MAIN.post(new Runnable() {
                    @Override public void run() { l.onLog(line); }
                });
            }
        } catch (Throwable t) { }
    }

    public static synchronized void clear(Context c) {
        try { File f = file(c); if (f.exists()) f.delete(); } catch (Throwable t) { }
    }

    /**
     * 异步读取（避免主线程 IO）。
     *
     * 日志上限 512KB，主线程同步读 + 字符串转换约 5~15ms，
     * 打开面板和切过滤时会掉帧。这里丢到后台线程。
     */
    public static void readAsync(final Context c, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                final String txt = read(c);
                MAIN.post(new Runnable() {
                    @Override public void run() { cb.onText(txt); }
                });
            }
        }, "aster-log-read").start();
    }

    public interface Callback { void onText(String text); }

    public static synchronized String read(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return c.getString(R.string.log_empty);
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return c.getString(R.string.log_read_failed, String.valueOf(t));
        }
    }

    private LogCat() {}
}
