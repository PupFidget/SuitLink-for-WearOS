# Strip verbose and debug telemetry logs in Play Store release builds (AGP 9.1+)
-maximumremovedandroidloglevel DEBUG

# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.unofficial.mobiglas.protocol.**$$serializer { *; }
-keepclassmembers class com.unofficial.mobiglas.protocol.** {
    *** Companion;
}
