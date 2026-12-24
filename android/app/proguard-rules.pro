# Keep kotlinx.serialization serializers & Retrofit annotations
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class de.sonosmusiccontroller.app.data.model.**$$serializer { *; }
-keepclassmembers class de.sonosmusiccontroller.app.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class de.sonosmusiccontroller.app.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepattributes Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
