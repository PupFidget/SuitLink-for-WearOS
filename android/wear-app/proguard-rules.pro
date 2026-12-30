# Strip verbose/debug telemetry logs in Play Store release builds (AGP 9.1+)
-maximumremovedandroidloglevel DEBUG

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class space.suitlink.protocol.**$$serializer { *; }
-keepclassmembers class space.suitlink.protocol.** {
    *** Companion;
}
-keep,includedescriptorclasses class space.suitlink.wear.**$$serializer { *; }
-keepclassmembers class space.suitlink.wear.** {
    *** Companion;
}
