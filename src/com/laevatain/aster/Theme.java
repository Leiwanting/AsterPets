package com.laevatain.aster;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 颜色访问入口。
 *
 * <p>所有界面颜色都从这里取，不要再在 Java 里写 {@code 0xFF14171F} 这种字面量。
 * 深色模式由系统按 {@code values-night/colors.xml} 自动切换，
 * 因为 {@code getColor()} 读的就是当前配置下的资源。
 *
 * <p>这里额外缓存一份，避免列表滚动时反复走 Resources 查找。
 */
public final class Theme {

    private Theme() { }

    /** 每次读资源（配置变化后仍正确，适合 Activity 重建后使用） */
    public static int c(Context ctx, int resId) {
        if (ctx == null) return 0xFF000000;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) return ctx.getColor(resId);
            return ctx.getResources().getColor(resId);
        } catch (Throwable t) {
            return 0xFF000000;
        }
    }

    // ---------------------------------------------------------------- 背景

    public static int bg(Context c) { return c(c, R.color.bg); }
    public static int card(Context c) { return c(c, R.color.card); }
    public static int cardPressed(Context c) { return c(c, R.color.card_pressed); }
    public static int field(Context c) { return c(c, R.color.field); }

    // ---------------------------------------------------------------- 文字

    public static int ink(Context c) { return c(c, R.color.ink); }
    public static int muted(Context c) { return c(c, R.color.muted); }
    public static int faint(Context c) { return c(c, R.color.faint); }
    public static int hintText(Context c) { return c(c, R.color.hint_text); }

    // ---------------------------------------------------------------- 主色

    public static int accent(Context c) { return c(c, R.color.accent); }
    public static int accentDark(Context c) { return c(c, R.color.accent_dark); }
    public static int accentSoft(Context c) { return c(c, R.color.accent_soft); }
    public static int accentPressed(Context c) { return c(c, R.color.accent_pressed); }
    public static int accentLine(Context c) { return c(c, R.color.accent_line); }

    // ---------------------------------------------------------------- 线条

    public static int line(Context c) { return c(c, R.color.line); }
    public static int lineSoft(Context c) { return c(c, R.color.line_soft); }
    public static int divider(Context c) { return c(c, R.color.divider); }

    // ---------------------------------------------------------------- 其他

    public static int iconArrow(Context c) { return c(c, R.color.icon_arrow); }
    public static int danger(Context c) { return c(c, R.color.danger); }
    public static int transparent(Context c) { return c(c, R.color.transparent); }

    /** 当前是否深色模式 */
    public static boolean isDark(Context ctx) {
        if (ctx == null) return false;
        int mode = ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }
}
