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

# gRPC-OkHttp minimal rules for R8 release builds
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn io.perfmark.**
-dontwarn com.google.errorprone.**
-keep class io.grpc.okhttp.OkHttpChannelProvider { *; }
-keep class io.grpc.internal.DnsNameResolverProvider { *; }
-keep class io.grpc.internal.PickFirstLoadBalancerProvider { *; }
-keep class io.grpc.util.SecretRoundRobinLoadBalancerProvider$Provider { *; }
