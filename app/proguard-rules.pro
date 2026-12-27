-optimizationpasses 5
-keepattributes SourceFile,LineNumberTable,InnerClasses,Signature,Exceptions,*Annotation*,EnclosingMethod
-renamesourcefileattribute S

-keep class com.netsync.utility.MainActivity { *; }
-keep class com.netsync.utility.ProxyForegroundService { *; }
-keep class com.netsync.utility.BootReceiver { *; }

# lifecycle-runtime-compose 2.8.x reflectively resolves this Compose UI getter.
-keep class androidx.compose.ui.platform.AndroidCompositionLocals_androidKt { *; }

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
