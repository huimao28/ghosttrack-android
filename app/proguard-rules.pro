# GhostTrack R8 / ProGuard rules

# kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.huimao.ghosttrack.**$$serializer { *; }
-keepclassmembers class com.huimao.ghosttrack.** {
    *** Companion;
}
-keepclasseswithmembers class com.huimao.ghosttrack.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp optional platform integrations not bundled on Android
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
