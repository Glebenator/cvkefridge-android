# ML Kit discovers ComponentRegistrar classes by reflection through MlKitInitProvider.
# Their bundled consumer rules omit the constructor, so R8 full mode strips <init>()
# and BarcodeScanning.getClient() crashes with a NullPointerException in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
