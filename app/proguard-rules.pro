# MWA and Seeker Connect load classes reflectively (Solana Mobile dApp Store publishing guide).
-keep class com.solana.mobilewalletadapter.** { *; }
-keep class com.solanamobile.** { *; }

-keepclassmembers @kotlinx.serialization.Serializable class app.wary.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class app.wary.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
