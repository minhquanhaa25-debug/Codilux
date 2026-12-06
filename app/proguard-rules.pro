-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.example.bookreader.**$$serializer { *; }
-keepclassmembers class com.example.bookreader.** { *** Companion; }
-keepclasseswithmembers class com.example.bookreader.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Readium tạo navigator/parser qua factory + reflection, không có consumer rule.
-keep class org.readium.r2.** { *; }
-keepclassmembers class org.readium.r2.** { *; }

# Cầu JNI của TTS (sherpa-onnx) và LiteRT-LM.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }

# Thư viện tuỳ chọn của OkHttp.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
