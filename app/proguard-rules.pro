# Keep serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class cn.jlu.schedule.data.** {
    *** Companion;
}
-keepclasseswithmembers class cn.jlu.schedule.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}