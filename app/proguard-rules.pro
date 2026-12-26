# Keep JavaScript bridge methods intact if minification is ever enabled
-keepclassmembers class com.pulselog.app.WebAppBridge {
    @android.webkit.JavascriptInterface <methods>;
}
