# ML Kit discovers its registrars by class name in manifest metadata and calls
# their no-argument constructors via reflection. Keep those constructors in R8.
-keep class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
