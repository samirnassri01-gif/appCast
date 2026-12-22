# The bridge methods are called from JavaScript by name.
-keepclassmembers class com.kora.iptv.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
