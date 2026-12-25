# R8 rules for ZLO Mobile. kotlinx.serialization, OkHttp, Compose and ZXing ship their own
# consumer rules; only what the app itself needs is listed here.

# feature/notify reaches the container through reflection (NotifyEntryPoints).
-keep class com.zlo.mobile.ZloApplication { public ** getContainer(); }

# No line tables: from Android 8 on a crash gives the place in the code instead, which mapping.txt
# (kept with each release) turns back into names and lines.

# Short names in one flat package: smaller, and quicker to load.
-repackageclasses ''
-allowaccessmodification

# Checks that Kotlin adds for callers in Java, which this app has none of.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkNotNullParameter(java.lang.Object, java.lang.String);
    static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
    static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
    static void checkExpressionValueIsNotNull(java.lang.Object, java.lang.String);
    static void checkReturnedValueIsNotNull(java.lang.Object, java.lang.String);
}

# Trace markers for the developer tools.
-assumenosideeffects class androidx.compose.runtime.ComposerKt {
    boolean isTraceInProgress();
    void traceEventStart(int, int, int, java.lang.String);
    void traceEventEnd();
}
