# Regras de keep para kotlinx.serialization e Media3 (ajustadas conforme o R8 pedir).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.francoestaile.fotosfaceis.**$$serializer { *; }
-keepclassmembers class com.francoestaile.fotosfaceis.** {
    *** Companion;
}
-keepclasseswithmembers class com.francoestaile.fotosfaceis.** {
    kotlinx.serialization.KSerializer serializer(...);
}
