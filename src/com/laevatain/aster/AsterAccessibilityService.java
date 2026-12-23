package com.laevatain.aster;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * 一个「什么也不做」的无障碍服务，只为拿到 TYPE_ACCESSIBILITY_OVERLAY 窗口权限。
 *
 * <p>背景：Android 12+（targetSdk ≥ 31）对「不可触摸的悬浮窗」做了最大不透明度 0.8
 * 的限制 —— 独立触控窗口开启后，渲染窗口必须是 FLAG_NOT_TOUCHABLE 才能让空白处透传，
 * 于是整个人物会被系统压到 80% 不透明（ArkPets-Lite 的「开了就变淡」也是这个原因）。
 *
 * <p>系统对无障碍窗口豁免这条限制，所以用 {@code TYPE_ACCESSIBILITY_OVERLAY} 就恢复正常。
 * 需要用户在 系统设置 → 无障碍 里手动打开（不开的话仍用旧方式：TYPE_APPLICATION_OVERLAY）。
 *
 * <p>本服务**不读取屏幕内容**（canRetrieveWindowContent=false），也不会收到事件处理逻辑。
 */
public class AsterAccessibilityService extends AccessibilityService {

    private static volatile AsterAccessibilityService sInstance;

    /** 无障碍服务当前是否已连接（用户已开启） */
    public static boolean isReady() {
        return sInstance != null;
    }

    /** 用无障碍服务的 Context 取 WindowManager —— TYPE_ACCESSIBILITY_OVERLAY 必须用它来加窗口 */
    public static WindowManager windowManager() {
        AsterAccessibilityService s = sInstance;
        if (s == null) return null;
        try {
            return (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(android.content.Intent intent) {
        if (sInstance == this) sInstance = null;
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        if (sInstance == this) sInstance = null;
        super.onDestroy();
    }
}
