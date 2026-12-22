package com.laevatain.aster;

import android.content.Context;

/**
 * 兜底台词。
 *
 * <p>AI 碎念在下面几种情况会退回到这里：
 * <ul>
 *   <li>没配 API Key（功能关闭时本来就不会触发，但开着又没配时会走这里）</li>
 *   <li>API 请求失败 / 超时</li>
 *   <li>缓存空了而补货还没回来</li>
 * </ul>
 *
 * <p>有了这层，没配 key 的用户也能看到「会说话」的桌宠，
 * 只是没有随机性 —— 固定 12 句轮换。
 *
 * <p>文案走资源（{@code ai_fallback_0} ~ {@code ai_fallback_11}），
 * 四种语言各一份。
 */
public final class AiLines {

    private static final int COUNT = 12;

    private AiLines() { }

    /**
     * 取一句兜底台词。
     *
     * <p>用「随机但避开上一句」的方式：随机选一句，如果和上次相同就往后挪一格，
     * 这样既不重复，也不会总按固定顺序念。
     *
     * @return 一句话；资源缺失时返回 null
     */
    public static String fallback(Context ctx) {
        try {
            int n = (int) (Math.random() * COUNT);
            if (n == last) n = (n + 1) % COUNT;      // 避开上一句
            last = n;
            int resId = ctx.getResources().getIdentifier(
                    "ai_fallback_" + n, "string", ctx.getPackageName());
            if (resId == 0) return null;
            return ctx.getString(resId);
        } catch (Throwable t) {
            return null;
        }
    }

    private static volatile int last = -1;
}
