package com.laevatain.aster;

/**
 * 明日方舟资源名 → 角色名 的对照表。
 *
 * <p>导入的模型文件名通常是 {@code build_char_128_plosis} 这种内部代号，
 * 直接当模型名显示很难看。这里做一层映射，能识别出来的就用中文/日文名，
 * 识别不出来的保持原样（用户可以长按重命名）。
 *
 * <p>只收录本项目内置过、以及常见的干员，不做全量收录 ——
 * 表格越大维护成本越高，而且新干员会一直出。
 */
public final class CharNames {

    /**
     * 资源代号 → 角色名资源 id。
     *
     * <p>用 switch 而不是「字符串→字段名反射」：
     * R8 会把没有静态引用的字段名裁掉，反射容易在 release 包里失效。
     */
    private static final String[][] MAP = {
            // { 资源名里的代号, 显示用的中文代号（仅调试参考） }
            { "char_1035_wisdel", "wisadel" },
            { "char_002_amiya",   "amiya" },
            { "char_010_chen",    "chen" },
            { "char_003_kalts",   "kaltsit" },
            { "char_128_plosis",  "ptilopsis" },
    };

    /**
     * 皮肤代号 → 可读名。
     *
     * <p>明日方舟的皮肤后缀也是内部代号：
     * {@code epoque} 是「时代」系列，{@code yun} 是「云上」系列。
     * 认不出来的直接显示代号（去掉 #数字 的版本号后缀）。
     */
    private static final String[][] SKIN_MAP = {
            { "epoque", "时代" },
            { "yun",    "云上" },
            { "sale",   "商城" },
            { "iter",   "异格" },
            { "witch",  "巫异" },
    };

    private CharNames() { }

    /**
     * 从资源名猜角色名。
     *
     * @param raw 形如 {@code build_char_128_plosis_epoque#3} 的原始名字
     * @return 角色名的资源 id，认不出来返回 0
     */
    public static int guessNameRes(String raw) {
        String key = guessKey(raw);
        if (key == null) return 0;
        if ("wisadel".equals(key)) return R.string.model_wisadel;
        if ("amiya".equals(key)) return R.string.model_amiya;
        if ("chen".equals(key)) return R.string.model_chen;
        if ("kaltsit".equals(key)) return R.string.model_kaltsit;
        if ("ptilopsis".equals(key)) return R.string.model_ptilopsis;
        return 0;
    }

    /** 认出是哪个干员，返回内部代号 */
    private static String guessKey(String raw) {
        if (raw == null) return null;
        String s = raw.toLowerCase();
        for (String[] e : MAP) {
            if (s.contains(e[0])) return e[1];
        }
        return null;
    }

    /**
     * 从资源名猜皮肤名（取代号后面那段）。
     *
     * <p>{@code build_char_128_plosis_epoque#3} → {@code epoque#3}
     * <p>{@code build_char_128_plosis} → ""（默认服装）
     */
    public static String guessSkin(String raw) {
        if (raw == null) return "";
        String s = raw;
        // 去掉 build_ 前缀
        if (s.startsWith("build_")) s = s.substring(6);
        for (String[] e : MAP) {
            if (s.toLowerCase().startsWith(e[0])) {
                String rest = s.substring(e[0].length());
                // 去掉前导下划线
                while (rest.startsWith("_")) rest = rest.substring(1);
                return prettifySkin(rest);
            }
        }
        return "";
    }

    /**
     * 皮肤代号美化。
     *
     * <p>{@code epoque#3} → 「时代 #3」
     * <p>{@code yun#4} → 「云上 #4」
     * <p>认不出来的代号原样返回（但下划线换空格）。
     */
    private static String prettifySkin(String code) {
        if (code == null || code.length() == 0) return "";
        // 拆出 #编号
        String num = "";
        int h = code.indexOf('#');
        if (h >= 0) {
            num = code.substring(h);       // 含 #
            code = code.substring(0, h);
        }
        String shown = null;
        String low = code.toLowerCase();
        for (String[] e : SKIN_MAP) {
            if (low.startsWith(e[0])) { shown = e[1]; break; }
        }
        if (shown == null) shown = code.replace('_', ' ');
        shown = shown.trim();
        if (shown.length() == 0) return num.length() > 0 ? num.substring(1) : "";
        return num.length() > 0 ? shown + " " + num : shown;
    }

    /**
     * 把资源名整理成可读形式（映射失败时兜底）。
     *
     * <p>去掉 {@code build_} 前缀、把下划线换成空格。
     */
    public static String prettify(String raw) {
        if (raw == null || raw.length() == 0) return "";
        String s = raw;
        if (s.startsWith("build_")) s = s.substring(6);
        return s.replace('_', ' ').trim();
    }
}
