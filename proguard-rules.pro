# ============================================================
# Aster 构建规则
#
# 本项目是开源的（GitHub 上有完整源码），所以**不做名称混淆**。
# 混淆只会让看日志、看堆栈、给 issue 反馈的人更痛苦，没有实际收益。
#
# 这里只保留 R8 的「无用代码消除 + 资源压缩」，让 APK 小一点，
# 同时保留全部类名/方法名，方便调试和二次开发。
# ============================================================

# ---- 关键：关闭名称混淆 ----
-dontobfuscate

# ---- 保留行号和源文件名（崩溃堆栈可读）----
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# ---- JS 桥：即使不混淆也显式保留，防止将来误改规则 ----
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ---- Android 组件（系统按名字实例化）----
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
}

# ---- 枚举 ----
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- Parcelable / Serializable ----
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
}

# ---- 第三方库：内部有反射/ServiceLoader，压缩时保留 ----
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.junrar.**
-dontwarn org.slf4j.**
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-keep class com.github.junrar.** { *; }
-keep class org.slf4j.** { *; }

# ---- 不要删除日志：App 内「查看日志」功能依赖它们 ----
-dontwarn android.webkit.**
-dontwarn javax.annotation.**
