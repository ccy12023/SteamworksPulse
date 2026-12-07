# kotlinx.serialization
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.steampulse.monitor.data.model.**$$serializer {
    *;
}
-keepclassmembers class com.steampulse.monitor.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.steampulse.monitor.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.steampulse.monitor.data.model.** { *; }

# AndroidManifest components
-keep class com.steampulse.monitor.SteamPulseApp { *; }
-keep class com.steampulse.monitor.MainActivity { *; }
-keep class com.steampulse.monitor.service.** { *; }
-keep class com.steampulse.monitor.widget.** { *; }

# OkHttp & Okio optional platform classes
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Jsoup optional annotations
-dontwarn javax.annotation.**
