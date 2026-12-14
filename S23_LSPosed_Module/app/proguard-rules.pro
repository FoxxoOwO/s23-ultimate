-keep class com.s23.enhancements.HookEntry { *; }
-keep class com.s23.enhancements.ui.MainActivity$SettingsFragment { *; }
-keep class com.s23.enhancements.GrantService { *; }
-keep class com.s23.enhancements.IGrantService$Stub { *; }
-keep class rikka.shizuku.** { *; }
# MediaPipe Tasks calls TextSummarizerResult's constructor from native code by name.
-keep class com.google.mediapipe.tasks.text.textsummarizer.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-dontwarn io.github.libxposed.**
-dontwarn android.hardware.input.InputManager
-dontwarn dalvik.system.PathClassLoader
-dontwarn android.os.UserHandle
