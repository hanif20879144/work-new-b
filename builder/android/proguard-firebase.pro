# Firebase Cloud Messaging & Google Play Services keep rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.google.firebase.messaging.** { *; }
-dontwarn com.google.firebase.messaging.**
-keep class com.google.android.gms.tasks.** { *; }

# Google Mobile Ads (AdMob) keep rules
-keep public class com.google.android.gms.ads.** { public *; }
-keep public class com.google.ads.** { public *; }
-dontwarn com.google.android.gms.ads.**

# Unity Ads SDK keep rules
-keepattributes SourceFile,LineNumberTable
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.unity3d.ads.** { *; }
-keep class com.unity3d.services.** { *; }
-dontwarn com.unity3d.ads.**
-dontwarn com.unity3d.services.**
-dontwarn com.google.ar.core.**

# AndroidX Custom Tabs keep rules
-keep class androidx.browser.customtabs.** { *; }

# App native bridge, push service, and runtime ad manager keep rules
-keep class __PACKAGE_NAME__.GameBridgeNative { *; }
-keep class __PACKAGE_NAME__.DailyDropMessagingService { *; }
-keep class __PACKAGE_NAME__.MainActivity { *; }
-keep class __PACKAGE_NAME__.AdConfig { *; }
-keep class __PACKAGE_NAME__.AdConfig$NetworkConfig { *; }
-keep class __PACKAGE_NAME__.AdAdapter { *; }
-keep class __PACKAGE_NAME__.AdAdapter$* { *; }
-keep class __PACKAGE_NAME__.AdMobAdapter { *; }
-keep class __PACKAGE_NAME__.UnityAdsAdapter { *; }
-keep class __PACKAGE_NAME__.AdManager { *; }
-keep class __PACKAGE_NAME__.AdManager$* { *; }
