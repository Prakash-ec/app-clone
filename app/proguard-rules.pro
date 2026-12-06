-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.wavechord.player.youtube.YouTubeJsBridge { *; }
-keepclassmembers class com.wavechord.player.youtube.YouTubeJsBridge { *; }

# Kotlinx Serialization
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keepclassmembers class com.wavechord.** {
    *** Companion;
}
-keepclassmembers class com.wavechord.**$$serializer { *; }
-dontwarn kotlinx.serialization.**

# AppAuth & Credential Manager
-keep class net.openid.appauth.** { *; }
-dontwarn net.openid.appauth.**

# Strip verbose/debug Android logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
