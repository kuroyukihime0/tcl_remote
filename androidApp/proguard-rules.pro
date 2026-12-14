# Keep Kotlin metadata & generic signatures for reflection / serialization safety
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Keep NetEase YiDun Captcha SDK & WebView JS Bridge
-keep public class com.netease.nis.captcha.** { *; }
-keep public class com.netease.nis.basesdk.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Glide generated / reflection classes
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule {
    <init>(...);
}
-keep public enum com.bumptech.glide.load.ImageHeaderParser$** {
    **[] $VALUES;
    public *;
}

# Ktor CIO ServiceLoader & runtime reflection safety
-keep class * implements io.ktor.server.config.ConfigLoader {
    public <init>(...);
}
-keep class io.ktor.server.cio.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
