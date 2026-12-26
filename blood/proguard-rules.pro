-keep class org.bloodlang.ui.BloodView { native <methods>; }
# `phone/bridge.c` finds these by name.
-keep class com.zlo.mobile.blood.Bridge {
    public static void call(int, long, byte[], byte[]);
    public static byte[] ask(byte[], byte[], byte[], byte[], byte[], byte[], long, byte[]);
    public static native long work(long);
}
-repackageclasses ''
-allowaccessmodification
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkNotNullParameter(java.lang.Object, java.lang.String);
    static void checkNotNullExpressionValue(java.lang.Object, java.lang.String);
}
