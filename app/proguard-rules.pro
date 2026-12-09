# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class com.smartagent.clipboard.**$$serializer { *; }
-keepclassmembers class com.smartagent.clipboard.** {
    *** Companion;
}
-keepclasseswithmembers class com.smartagent.clipboard.** {
    kotlinx.serialization.KSerializer serializer(...);
}
