# ML Kit discovers its registrars by class name in manifest metadata and calls
# their no-argument constructors via reflection. Keep those constructors in R8.
-keep class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}

# Strip verbose/debug/info Android Log calls in release builds to shrink DEX and reduce runtime overhead.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static boolean isLoggable(java.lang.String, int);
}
