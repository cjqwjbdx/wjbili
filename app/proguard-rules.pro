# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-keeppackagenames org.jsoup.nodes

# 0.6.e 最轻量 / 0.6.f 全功能：app 自身代码允许 R8 裁剪与混淆
# （原 -keep class com.RobinNotBad.BiliClient.** {*;} 会把整包类名/字段/方法全保留，dex 无法压缩）
-keepattributes Signature
-keepclassmembers class * extends androidx.fragment.app.Fragment {
    public <init>();
}

# WebView JS 桥（极验验证页通过 window.JsBridge 按方法名调用；AGP 默认规则已含，这里显式声明）
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Java 序列化兼容（模型类同时实现 Parcelable / Serializable，保留字段名以防外部按 Serializable 传递）
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
-keep class com.bumptech.glide.GeneratedAppGlideModuleImpl { *; }
-keep class com.RobinNotBad.BiliClient.helper.CustomGlideModule { *; }
-keep class com.RobinNotBad.BiliClient.ui.widget.** {
    <init>(android.content.Context, android.util.AttributeSet);
    <init>(android.content.Context, android.util.AttributeSet, int);
}

# 内置播放器 / 直播弹幕（JNI 按类名与方法名查找，复杂版保留；最轻量版里相关类被裁掉后忽略引用）
-keep class tv.danmaku.ijk.media.** {*;}
-dontwarn tv.danmaku.ijk.media.**
-keep class com.netease.hearttouch.brotlij.** {*;}
-keep class master.flame.danmaku.** {*;}
-keep class com.google.protobuf.** {*;}

-keepattributes *Annotation*
-keepclassmembers class * {
    @org.greenrobot.eventbus.Subscribe <methods>;
}
-keep enum org.greenrobot.eventbus.ThreadMode { *; }
# Only required if you use AsyncExecutor
-keepclassmembers class * extends org.greenrobot.eventbus.util.ThrowableFailureEvent {
    <init>(java.lang.Throwable);
}

# 最轻量：不保留 SourceFile / LineNumberTable（异常栈不含行号）