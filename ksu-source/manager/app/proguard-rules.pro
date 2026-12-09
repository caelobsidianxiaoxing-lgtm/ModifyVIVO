# ---------------------------------------------------------------- 通用
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontwarn org.jetbrains.annotations.**

# ---------------------------------------------------------------- kotlinx.serialization
# Route 是 @Serializable 的，导航要靠它反序列化恢复栈
-keep,includedescriptorclasses class com.modify.vivo.**$$serializer { *; }
-keepclassmembers class com.modify.vivo.** {
    *** Companion;
}
-keepclasseswithmembers class com.modify.vivo.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.modify.vivo.ui.navigation3.** { *; }

# ---------------------------------------------------------------- Compose / Miuix
-dontwarn androidx.compose.**
-dontwarn top.yukonga.miuix.**

# ---------------------------------------------------------------- 反射用到的（保留）
-keep class com.modify.vivo.util.RootShell { *; }
