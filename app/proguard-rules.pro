# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class fi.esamatti.notification2ynab.**$$serializer { *; }
-keepclassmembers class fi.esamatti.notification2ynab.** {
    *** Companion;
}
-keepclasseswithmembers class fi.esamatti.notification2ynab.** {
    kotlinx.serialization.KSerializer serializer(...);
}
