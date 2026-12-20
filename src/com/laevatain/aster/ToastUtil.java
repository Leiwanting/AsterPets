package com.laevatain.aster;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

final class ToastUtil {
    private static final Handler H = new Handler(Looper.getMainLooper());
    static void show(final Context c, final String msg) {
        try {
            H.post(new Runnable() { @Override public void run() {
                try { Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_SHORT).show(); } catch (Throwable t) { }
            }});
        } catch (Throwable t) { }
    }
    private ToastUtil() {}
}
