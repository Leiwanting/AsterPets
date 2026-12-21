package com.laevatain.aster;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import java.util.Locale;

/**
 * 应用内语言切换。
 *
 * <p>不重启进程的做法：给 {@link Context} 套一层只改了 {@code locale} 的
 * Configuration，再拿它的 Resources 取字符串。所有 Activity / Service 都在
 * {@code attachBaseContext()} 里调 {@link #wrap(Context)} 即可。
 *
 * <p>只支持 App 自己声明的四种语言，其余一律回落到英文。
 */
public final class Lang {

    /** 可选语言，顺序即设置页的显示顺序。"" 表示跟随系统。 */
    public static final String[] TAGS = { "", "zh-CN", "zh-TW", "en", "ja" };

    private Lang() { }

    /** 语言标签 -> 该语言下「语言名」的显示（始终用自身语言书写，方便辨识） */
    public static String displayName(Context ctx, String tag) {
        if (tag == null || tag.length() == 0) return ctx.getString(R.string.lang_system);
        if ("zh-CN".equals(tag)) return "简体中文";
        if ("zh-TW".equals(tag)) return "繁體中文";
        if ("en".equals(tag)) return "English";
        if ("ja".equals(tag)) return "日本語";
        return tag;
    }

    /** 语言标签 -> Locale */
    public static Locale locale(String tag) {
        if (tag == null || tag.length() == 0) return Locale.getDefault();
        int i = tag.indexOf('-');
        if (i < 0) return new Locale(tag);
        return new Locale(tag.substring(0, i), tag.substring(i + 1));
    }

    /**
     * 按用户设置包装 Context。
     *
     * <p>API 24+ 用 {@code createConfigurationContext}，更低版本改
     * {@code Resources.updateConfiguration}（已废弃但能用，minSdk 26 下走不到）。
     */
    public static Context wrap(Context base) {
        if (base == null) return null;
        String tag = Prefs.getLang(base);
        if (tag == null || tag.length() == 0) return base;   // 跟随系统，不动

        Locale locale = locale(tag);
        Locale.setDefault(locale);

        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        if (Build.VERSION.SDK_INT >= 24) {
            cfg.setLocales(new LocaleList(locale));
        } else {
            cfg.locale = locale;
        }
        cfg.setLayoutDirection(locale);
        return base.createConfigurationContext(cfg);
    }

    /**
     * 把语言写回系统配置（API 33+ 的 per-app language 需要）。
     *
     * <p>这里只负责 App 内部生效，不改系统设置。
     */
    public static void applyToResources(Resources res, String tag) {
        if (res == null) return;
        Locale locale = locale(tag);
        Configuration cfg = new Configuration(res.getConfiguration());
        if (Build.VERSION.SDK_INT >= 24) {
            cfg.setLocales(new LocaleList(locale));
        } else {
            cfg.locale = locale;
        }
        res.updateConfiguration(cfg, res.getDisplayMetrics());
    }
}
