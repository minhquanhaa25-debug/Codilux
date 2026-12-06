-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.example.bookreader.**$$serializer { *; }
-keepclassmembers class com.example.bookreader.** { *** Companion; }
-keepclasseswithmembers class com.example.bookreader.** {
    kotlinx.serialization.KSerializer serializer(...);
}
