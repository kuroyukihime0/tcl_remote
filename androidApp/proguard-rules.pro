# Keep Kotlin metadata & Serialization
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep,includedescriptorclasses class com.tcast.cmp.protocol.** { *; }

# Keep NetEase YiDun Captcha SDK & JS Bridge
-keep public class com.netease.nis.captcha.** { *; }
-keep public class com.netease.nis.basesdk.** { *; }
-keep public class android.webkit.** { *; }
-keepattributes SetJavaScriptEnabled, JavascriptInterface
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

# Ktor CIO & Kotlin Coroutines runtime safety
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
