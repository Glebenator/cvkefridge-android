# Keep the constructors that ML Kit calls through reflection in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
