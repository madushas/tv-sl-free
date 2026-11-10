# kotlinx.serialization (plugin-generated serializers)
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers class dev.madusha.sltv.** {
    *** Companion;
}
-keepclasseswithmembers class dev.madusha.sltv.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.madusha.sltv.**$$serializer { *; }
# OkHttp / Okio / Media3 / Room / Coil ship their own consumer rules.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
