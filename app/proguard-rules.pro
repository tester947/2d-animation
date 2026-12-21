# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.polyform.studio.**$$serializer { *; }
-keepclassmembers class com.polyform.studio.** { *** Companion; }
-keepclasseswithmembers class com.polyform.studio.** { kotlinx.serialization.KSerializer serializer(...); }
