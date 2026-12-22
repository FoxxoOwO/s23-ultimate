-keep class com.s23.enhancements.HookEntry {
    public <init>();
    public void onModuleLoaded(...);
    public void onSystemServerStarting(...);
    public void onPackageReady(...);
}
-keep class com.s23.enhancements.ui.MainActivity$SettingsFragment {
    public <init>();
}
-keep class com.s23.enhancements.GrantService {
    public <init>();
}
-keep class com.s23.enhancements.IGrantService$Stub { *; }
# MediaPipe Tasks calls TextSummarizerResult's constructor from native code by name.
-keep class com.google.mediapipe.tasks.text.textsummarizer.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-dontwarn io.github.libxposed.**
-dontwarn android.hardware.input.InputManager
-dontwarn com.google.auto.value.AutoValue
-dontwarn com.google.auto.value.AutoValue$Builder
