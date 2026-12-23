package com.laevatain.aster;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * AI 碎念朗读：把气泡里的那句话念出来。
 *
 * <p>懒加载 —— 只有用户勾了「朗读碎念」且真的有一句话要念时才去初始化
 * {@link TextToSpeech}，没开的话完全不碰它（不占内存、不拖慢服务启动）。
 *
 * <p>全程吞异常：有些 ROM 没装 TTS 引擎、或者引擎初始化失败，
 * 朗读只是锦上添花，绝不能影响桌宠本体。
 */
public final class Tts {

    private static TextToSpeech engine;
    private static boolean ready = false;
    private static boolean failed = false;
    private static String pending;
    private static float pendingRate = 1.0f;

    private Tts() { }

    /** 朗读一段文本（没有引擎时会先初始化，初始化好再念） */
    public static void speak(final Context c, final String text) {
        if (text == null || text.length() == 0) return;
        try {
            final Context app = c.getApplicationContext();
            final float rate = Prefs.getAiTtsRate(app);
            if (engine != null) {
                if (ready) say(text, rate);
                return;
            }
            if (failed) return;
            pending = text;
            pendingRate = rate;
            engine = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    if (status != TextToSpeech.SUCCESS) {
                        failed = true;
                        releaseEngine();
                        return;
                    }
                    ready = true;
                    try { engine.setLanguage(pickLocale(pending == null ? "" : pending)); }
                    catch (Throwable t) { }
                    if (pending != null) {
                        String t = pending;
                        pending = null;
                        say(t, pendingRate);
                    }
                }
            });
        } catch (Throwable t) { }
    }

    /** 立刻停止当前朗读 */
    public static void stop() {
        try { if (engine != null && ready) engine.stop(); } catch (Throwable t) { }
    }

    /** 服务销毁时彻底释放引擎 */
    public static void release() {
        try { if (engine != null) engine.stop(); } catch (Throwable t) { }
        releaseEngine();
    }

    private static void releaseEngine() {
        try { if (engine != null) engine.shutdown(); } catch (Throwable t) { }
        engine = null;
        ready = false;
        pending = null;
    }

    private static void say(String text, float rate) {
        try {
            engine.setSpeechRate(Math.max(0.5f, Math.min(2.0f, rate)));
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aster_say");
        } catch (Throwable t) { }
    }

    /**
     * 按文本内容猜语言：有假名 → 日语；有汉字 → 简体中文；否则跟随系统。
     *
     * <p>系统 TTS 常常只装了一种语言的语音包，选错语言就不出声，
     * 所以这里按内容判断比直接用系统默认更靠谱。
     */
    private static Locale pickLocale(String text) {
        boolean han = false, kana = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= 0x3040 && ch <= 0x30FF) { kana = true; break; }
            if (ch >= 0x4E00 && ch <= 0x9FFF) han = true;
        }
        if (kana) return Locale.JAPANESE;
        if (han) return Locale.SIMPLIFIED_CHINESE;
        return Locale.getDefault();
    }
}
