# kotlinx.serialization: keep serializers of our own classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class io.github.kaptanlimonata.iz.**$$serializer { *; }
-keepclassmembers class io.github.kaptanlimonata.iz.** { *** Companion; }
-keepclasseswithmembers class io.github.kaptanlimonata.iz.** { kotlinx.serialization.KSerializer serializer(...); }
