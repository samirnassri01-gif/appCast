# The bridge methods are called from JavaScript by name.
-keepclassmembers class com.beintv.app.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
