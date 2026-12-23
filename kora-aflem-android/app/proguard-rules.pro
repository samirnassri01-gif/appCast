# The bridge methods are called from JavaScript by name.
-keepclassmembers class com.aflem.tv.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
