# Kotlinx serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class dev.linuxlator.** {
    *** Companion;
}
-keepclasseswithmembers class dev.linuxlator.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.linuxlator.**$$serializer { *; }
