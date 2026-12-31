# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.engelsizhazirlik.app.**$$serializer { *; }
-keep @kotlinx.serialization.Serializable class com.engelsizhazirlik.app.** { *; }
-keepclassmembers class com.engelsizhazirlik.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.engelsizhazirlik.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room Database
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.engelsizhazirlik.app.data.local.**_Impl { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# WorkManager & Hilt Worker
-keep class * extends androidx.work.ListenableWorker {
    public <init>(...);
}
-keep class com.engelsizhazirlik.app.worker.** { *; }

# PDFBox-Android
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# Google ML Kit Text Recognition (Bundled)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.odml.** { *; }
-dontwarn com.google.mlkit.**

# Jsoup
-keep public class org.jsoup.** { public *; }
-dontwarn org.jsoup.**

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# AndroidX Security / Tink
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite {
    <fields>;
}

# Firebase
-keepattributes Signature
-keepattributes EnclosingMethod
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
