-allowaccessmodification
-repackageclasses 'o'
-optimizationpasses 5
-keepattributes SourceFile,LineNumberTable,InnerClasses,Signature,Exceptions,Annotation
-renamesourcefileattribute S

-keep class com.netsync.utility.MainActivity { *; }
-keep class com.netsync.utility.ProxyForegroundService { *; }
-keep class com.netsync.utility.BootReceiver { *; }

-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

-dontwarn kotlinx.coroutines.debug.**
-dontwarn org.jetbrains.annotations.**
