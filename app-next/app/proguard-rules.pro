# Keep readable stack traces in release builds
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Android manifest entry points
-keep public class com.poco.opthelper.next.MainActivity { *; }
-keep public class com.poco.opthelper.next.DocOptimizerApp { *; }
-keep public class com.poco.opthelper.next.core.receivers.NightDozeTileService { *; }
-keep public class com.poco.opthelper.next.core.receivers.EngineUpdatedReceiver { *; }

# libsu (uses reflection for shell initialization / internal classes)
-keep class com.topjohnwu.superuser.** { *; }
-dontwarn com.topjohnwu.superuser.**

# Kotlin / Compose / Coroutines
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.compose.**
-dontwarn sun.misc.Unsafe
-dontwarn java.lang.invoke.**
