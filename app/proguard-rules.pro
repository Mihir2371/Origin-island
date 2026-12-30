# Keep core Island components referenced by AndroidManifest and ADB scripts
-keep class com.mn.island.IslandApp { *; }
-keep class com.mn.island.MainActivity { *; }
-keep class com.mn.island.IslandForegroundService { *; }
-keep class com.mn.island.IslandAccessibilityService { *; }
-keep class com.mn.island.IslandNotifListener { *; }

# Preserve line numbers for compact crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Aggressive R8 optimization without breaking AndroidX DynamicAnimation reflection
-keep class androidx.dynamicanimation.** { *; }
