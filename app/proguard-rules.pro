# kotlinx.serialization: keep generated serializers for protocol messages.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class io.github.amruthwo.roadtriphero.**$$serializer { *; }
-keepclassmembers class io.github.amruthwo.roadtriphero.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.amruthwo.roadtriphero.** {
    kotlinx.serialization.KSerializer serializer(...);
}
