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

# Preserve source/line numbers for readable release crash traces (e.g. last_crash.txt)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep Kotlin metadata, annotations, generic signatures, and inner/enclosing class info
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlin.Metadata { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-dontwarn com.google.gson.**

# Preserve CameraX & Camera2 reflection providers, initializers, and extensions
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }
-keepclassmembers class * implements androidx.camera.core.CameraXConfig$Provider { *; }
-keepclassmembers class * extends androidx.camera.core.impl.Config$Option { *; }

# Preserve WorkManager & all worker subclasses instantiated via reflection
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class androidx.work.** { *; }
-dontwarn androidx.work.**

# Preserve AndroidX Startup initializers & Room/SQLite internals used by WorkManager
-keep class androidx.startup.** { *; }
-keep class * implements androidx.startup.Initializer { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**

# Preserve OpenCV classes, native methods, and callbacks
-keep class org.opencv.** { *; }
-keepclassmembers class org.opencv.** { *; }
-dontwarn org.opencv.**

# Preserve ML Kit segmentation & Play Services base
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# Preserve Coil video/image decoders
-keep class coil.** { *; }
-dontwarn coil.**

# Preserve app data models, draft JSON, diagnostics, workers, pipelines, and UI
-keep class com.example.data.** { *; }
-keep class com.example.model.** { *; }
-keep class com.example.oem.** { *; }
-keep class com.example.portrait.** { *; }
-keep class com.example.night.** { *; }
-keep class com.example.mode.** { *; }
-keep class com.example.dual.** { *; }
-keep class com.example.spotcolor.** { *; }
-keep class com.example.util.** { *; }
-keep class com.example.ui.** { *; }
-keep class com.example.editor.** { *; }
-keep class com.example.viewmodel.** { *; }
