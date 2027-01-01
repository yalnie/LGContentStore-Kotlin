# Project-specific ProGuard/R8 rules.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Gson models are populated via reflection.
-keep class com.webos.app.discovery.data.model.** { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
