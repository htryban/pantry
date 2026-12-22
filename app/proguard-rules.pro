-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class com.trydent.pantry.**$$serializer { *; }
-keepclassmembers class com.trydent.pantry.** { *** Companion; }
-dontwarn org.jspecify.**
-dontwarn com.google.re2j.**

# --- Anthropic Java SDK + Jackson (the SDK (de)serialises its models reflectively) ---
-keep class com.anthropic.** { *; }
-keep @com.fasterxml.jackson.annotation.JsonCreator class * { *; }
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.* <fields>;
    @com.fasterxml.jackson.annotation.* <methods>;
    @com.fasterxml.jackson.annotation.* <init>(...);
}
-keep class com.fasterxml.jackson.databind.** { *; }
-keepnames class com.fasterxml.jackson.** { *; }
-keep class com.fasterxml.jackson.annotation.** { *; }
-keep class com.fasterxml.jackson.module.kotlin.** { *; }
-keep class com.fasterxml.jackson.datatype.** { *; }
-keepattributes Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault, EnclosingMethod, Exceptions, KotlinMetadata
-keepnames class kotlin.Metadata
-dontwarn com.anthropic.**
-dontwarn com.fasterxml.jackson.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn kotlin.reflect.jvm.internal.**
-dontwarn okhttp3.internal.platform.**
-dontwarn okio.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.auto.value.**
-dontwarn org.checkerframework.**
-dontwarn java.lang.management.**
-dontwarn javax.lang.model.**
-dontwarn org.apache.**
-dontwarn org.joda.**
# Our own @Serializable classes are handled by kotlinx.serialization's consumer rules plus the rules above.
-keep,includedescriptorclasses class com.trydent.pantry.core.ai.**$$serializer { *; }
-dontwarn java.lang.reflect.AnnotatedParameterizedType
-dontwarn java.lang.reflect.AnnotatedType

# WorkManager's Room database is created reflectively (Room.databaseBuilder -> no-arg constructor of *_Impl).
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# ML Kit bundled text recognition: its native code reads Java fields/classes by name (JNI), so
# R8 renaming them breaks OCR at runtime ("getClass() on a null object reference").
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }

# ML Kit bundled barcode scanning: same story. Its native decoder (libbarhopper) calls back into Java by
# name, and its generated protobuf classes are read by reflection, so renaming them breaks scanning.
-keep class com.google.android.gms.internal.mlkit_vision_barcode** { *; }
-keep class com.google.android.libraries.barhopper.** { *; }
