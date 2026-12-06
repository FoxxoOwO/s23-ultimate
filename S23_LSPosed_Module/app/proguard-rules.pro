-keep class com.s23.enhancements.HookEntry { *; }
-keep class com.s23.enhancements.AppLockHook { *; }
-keep class com.s23.enhancements.PdBypassHook { *; }
-keep class com.s23.enhancements.ShadeLagFixHook { *; }
-keep class com.s23.enhancements.OneHandedModeHook { *; }
-keep class com.s23.enhancements.SystemUiHooks { *; }
-keep class com.s23.enhancements.ChargingInfoHooks { *; }
-keep class com.s23.enhancements.RecentsMenuHooks { *; }
-keep class com.s23.enhancements.StatusBarActions { *; }
-keep class com.s23.enhancements.ui.MainActivity { *; }
-keep class com.s23.enhancements.ui.MainActivity$SettingsFragment { *; }
-keep class com.s23.enhancements.ui.AppLockActivity { *; }
-keep class com.s23.enhancements.ui.PdBypassTileService { *; }
-keep class com.s23.enhancements.ui.PdBypassReceiver { *; }
-keep class com.s23.enhancements.ui.PdBypassDisableReceiver { *; }
-keep class com.s23.enhancements.ui.OutdoorModeTileService { *; }
-keep class com.s23.enhancements.UpdateInstallReceiver { *; }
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
