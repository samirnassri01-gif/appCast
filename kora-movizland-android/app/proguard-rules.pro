# The bridge methods are called from JavaScript by name.
-keepclassmembers class com.movizland.tv.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
