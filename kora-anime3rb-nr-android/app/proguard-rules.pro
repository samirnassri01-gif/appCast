# The bridge methods are called from JavaScript by name.
-keepclassmembers class com.anime3rb.nr.MainActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
