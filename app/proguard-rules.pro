# R8 rules for ZLO Mobile. kotlinx.serialization, OkHttp, Compose, CameraX and
# ZXing ship their own consumer rules; only app-specific reflection is listed here.

# feature/notify reaches the container through reflection (NotifyEntryPoints).
-keep class com.zlo.mobile.ZloApplication { public ** getContainer(); }

# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
