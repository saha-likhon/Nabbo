# ---- Yoink ProGuard / R8 rules ----

# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# youtubedl-android (yt-dlp wrapper) and the Jackson models it parses
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.* <fields>;
    @com.fasterxml.jackson.annotation.* <methods>;
}
# commons-io/compress are used by youtubedl-common ZipUtils/FileUtils on the
# FFmpeg/Python extraction path (first download start). Keep real names so
# no renamed-reference mismatch can break extraction under R8.
-keep class org.apache.commons.io.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-dontwarn org.tukaani.xz.**
-dontwarn java.beans.**
-dontwarn javax.annotation.**

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Kotlin coroutines
-dontwarn kotlinx.coroutines.debug.**

# App models serialized by name (history export, command templates)
-keep class com.sahalikhon.yoink.data.model.** { *; }

# CRASH FIX 15 Dec 2026 (beta.1 kicked out on open): R8 renamed the
# coroutines ServiceLoader registrations
# (META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory -> f3.a),
# so Dispatchers.Main could not be found at startup. Keep the service
# interfaces and Android implementations by their real names.
-keep class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidExceptionPreHandler { *; }
-keep class kotlinx.coroutines.android.** { *; }

# Room generated implementations are loaded by name (database + DAOs)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class **_Impl { *; }

# ---- beta.5 size-reduction hardening (16 Dec 2026) ----
# App code is small next to the libraries; keep it unrenamed so every
# name-based lookup (Class.forName MainActivity, Room, notifications,
# service intents) keeps working. R8 still tree-shakes the libraries,
# which is where the dex bloat lives (material-icons-extended, Compose,
# Jackson surface).
-keep class com.sahalikhon.yoink.** { *; }

# Startup-path AndroidX surfaces that use reflection / ServiceLoader /
# generated code: keep names, let R8 strip only truly unreachable code.
-keep class androidx.lifecycle.** { *; }
-keep class androidx.savedstate.** { *; }
-keep class androidx.navigation.** { *; }
-keep class androidx.datastore.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class androidx.room.** { *; }
-keep class androidx.sqlite.** { *; }
-keep class coil.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# Enum values()/valueOf() and Kotlin metadata used by libraries at runtime
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class kotlin.Metadata { *; }
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations
