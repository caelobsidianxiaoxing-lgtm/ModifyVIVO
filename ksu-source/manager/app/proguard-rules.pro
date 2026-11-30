# Protobuf
-shrinkunusedprotofields

# Commons-compress
-dontwarn com.github.luben.zstd.**

# LSPosed 模块入口：类名写在 assets/xposed_init 里，不能被混淆/裁剪
-keep class com.modify.vivo.hook.** { *; }
-keep class de.robv.android.xposed.** { *; }
-keepclassmembers class * implements de.robv.android.xposed.IXposedMod { *; }
