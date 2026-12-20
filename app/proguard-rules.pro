-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class cz.cng.stanice.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
