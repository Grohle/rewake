-dontwarn org.jetbrains.annotations.**
-keep class app.rewake.** extends android.app.Service
-keep class app.rewake.** extends android.content.BroadcastReceiver

# Vosk / JNA (native bindings use reflection)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**

# sherpa-onnx (JNI reads the config classes' fields by name)
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.tukaani.xz.**
-dontwarn org.objectweb.asm.**

# TTS audio callback: called from native code by name/signature
-keep class app.rewake.TtsSink { *; }
-keepclassmembers class * implements kotlin.jvm.functions.Function1 { public java.lang.Integer invoke(float[]); }
