# Add project specific ProGuard rules here.
-keep class com.flipkart.autolister.** { *; }
-keepclasseswithmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
