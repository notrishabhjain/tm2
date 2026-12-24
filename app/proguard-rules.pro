# Release builds leave out library code the app never reaches (v1.49). That is
# all they do: the app's own classes stay whole and nothing is renamed, so
# reflection, saved JSON and stack traces behave as in a debug build.
-dontobfuscate
-keep class com.taskmind.** { *; }

# The search model's engine is called from native code by name.
-keep class ai.onnxruntime.** { *; }

# The encrypted key store reads its own messages through reflection.
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { <fields>; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisible*Annotations

# kotlinx.serialization
-keepclassmembers class ** {
    *** Companion;
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
