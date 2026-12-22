# Firebase Cloud Messaging & Google Play Services keep rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.google.firebase.messaging.** { *; }
-dontwarn com.google.firebase.messaging.**
-keep class com.google.android.gms.tasks.** { *; }

# Keep AndroidX Custom Tabs
-keep class androidx.browser.customtabs.** { *; }

# Keep GameBridge JavaScript interface methods and push service
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class __PACKAGE_NAME__.GameBridgeNative { *; }
-keep class __PACKAGE_NAME__.DailyDropMessagingService { *; }
-keep class __PACKAGE_NAME__.MainActivity { *; }
